package com.minrime.ime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import com.minrime.ime.R
import com.minrime.ime.core.EnterAction
import com.minrime.ime.core.InputLang
import com.minrime.ime.core.ShiftState
import kotlin.math.abs

/**
 * Single custom Canvas view for the dual-layer 26-key QWERTY layout.
 * - Tap for letter, swipe up for half-width digits/symbols
 * - Short tap Shift = once; long press Shift = CapsLock
 * - Hold or drag Space horizontally for responsive cursor movement
 * - Backspace auto-repeat, zero vibration
 */
class QwertyKeyboardView(context: Context) : View(context) {

    interface Callbacks {
        fun onPrimaryLetter(letter: Char)
        fun onSwipeUpChar(text: String)
        fun onMainPunctuation(ch: Char)
        fun onShiftTap()
        fun onShiftLongPress()
        fun onBackspace()
        fun onClearComposing()
        fun onOpenNumber()
        fun onOpenSymbol()
        fun onBacktickLookup()
        fun onSpace()
        fun onSpaceSlide(steps: Int)
        fun onToggleLanguage()
        fun onEnter()
    }

    private enum class KeyKind {
        LETTER,
        SHIFT,
        BACKSPACE,
        NUMBERS,
        SYMBOL,
        COMMA,
        SPACE,
        PERIOD,
        LANG,
        ENTER,
    }

    private data class KeySpec(
        val kind: KeyKind,
        val primary: String,
        val swipeUp: String? = null,
        val weight: Float = 1f,
        val rect: RectF = RectF(),
    )

    private data class ActivePointer(
        val pointerId: Int,
        val key: KeySpec,
        val downX: Float,
        val downY: Float,
        var isSwipingUp: Boolean = false,
        var isSpaceSliding: Boolean = false,
        var lastSlideX: Float = downX,
        var backspaceSwipeCleared: Boolean = false,
    )

    var callbacks: Callbacks? = null

    private var lang: InputLang = InputLang.PINYIN
    private var shift: ShiftState = ShiftState.OFF
    private var enterAction: EnterAction = EnterAction.DEFAULT
    private var swipeBackspaceClearEnabled: Boolean = false

    private val density = resources.displayMetrics.density
    private val keyRadius = 7.5f * density
    private val keyGapX = 3.5f * density
    private val keyGapY = 5f * density
    private val padX = 4f * density
    private val padTop = 6f * density
    private val padBottom = 6f * density
    private val swipeUpThresholdPx = 22f * density
    private val backspaceSwipeClearPx = 30f * density

    // Responsive Space cursor gliding: short deadzone + sensitive 7.5dp per character step.
    private val spaceSlideStartPx = 8f * density
    private val spaceSlideStepPx = 7.5f * density

    private val rows: List<List<KeySpec>> = listOf(
        // Row 1: Q-P with half-width 1-0 swipe-up
        listOf(
            KeySpec(KeyKind.LETTER, "q", "1"),
            KeySpec(KeyKind.LETTER, "w", "2"),
            KeySpec(KeyKind.LETTER, "e", "3"),
            KeySpec(KeyKind.LETTER, "r", "4"),
            KeySpec(KeyKind.LETTER, "t", "5"),
            KeySpec(KeyKind.LETTER, "y", "6"),
            KeySpec(KeyKind.LETTER, "u", "7"),
            KeySpec(KeyKind.LETTER, "i", "8"),
            KeySpec(KeyKind.LETTER, "o", "9"),
            KeySpec(KeyKind.LETTER, "p", "0"),
        ),
        // Row 2: A-L with half-width symbol swipe-up (!@#$% aligned under 1-5, plus - _ + ())
        listOf(
            KeySpec(KeyKind.LETTER, "a", "!"),
            KeySpec(KeyKind.LETTER, "s", "@"),
            KeySpec(KeyKind.LETTER, "d", "#"),
            KeySpec(KeyKind.LETTER, "f", "$"),
            KeySpec(KeyKind.LETTER, "g", "%"),
            KeySpec(KeyKind.LETTER, "h", "-"),
            KeySpec(KeyKind.LETTER, "j", "_"),
            KeySpec(KeyKind.LETTER, "k", "+"),
            KeySpec(KeyKind.LETTER, "l", "()"),
        ),
        // Row 3: Shift, Z-M (/ \ : ; " ' ?), Backspace
        listOf(
            KeySpec(KeyKind.SHIFT, "⇧", weight = 1.5f),
            KeySpec(KeyKind.LETTER, "z", "/"),
            KeySpec(KeyKind.LETTER, "x", "\\"),
            KeySpec(KeyKind.LETTER, "c", ":"),
            KeySpec(KeyKind.LETTER, "v", ";"),
            KeySpec(KeyKind.LETTER, "b", "\""),
            KeySpec(KeyKind.LETTER, "n", "'"),
            KeySpec(KeyKind.LETTER, "m", "?"),
            KeySpec(KeyKind.BACKSPACE, "⌫", weight = 1.5f),
        ),
        // Row 4: 123, 符, ,, Space, ., 中/En, Enter
        listOf(
            KeySpec(KeyKind.NUMBERS, "123", weight = 1.35f),
            KeySpec(KeyKind.SYMBOL, "符", weight = 1.15f),
            KeySpec(KeyKind.COMMA, ",", weight = 0.95f),
            KeySpec(KeyKind.SPACE, " ", weight = 3.10f),
            KeySpec(KeyKind.PERIOD, ".", weight = 0.95f),
            KeySpec(KeyKind.LANG, "中/En", weight = 1.20f),
            KeySpec(KeyKind.ENTER, "Enter", weight = 1.30f),
        ),
    )

    private val activePointers = LinkedHashMap<Int, ActivePointer>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var backspacePointerId: Int? = null
    private val backspaceRepeater = object : Runnable {
        override fun run() {
            if (backspacePointerId != null) {
                callbacks?.onBackspace()
                mainHandler.postDelayed(this, BACKSPACE_REPEAT_MS)
            }
        }
    }

    private var shiftPointerId: Int? = null
    private var shiftLongPressFired: Boolean = false
    private val shiftLongPressRunnable = Runnable {
        if (shiftPointerId != null) {
            shiftLongPressFired = true
            callbacks?.onShiftLongPress()
            invalidate()
        }
    }

    private var spacePointerId: Int? = null
    private val spaceHoldRunnable = Runnable {
        val pid = spacePointerId ?: return@Runnable
        val pointer = activePointers[pid] ?: return@Runnable
        if (!pointer.isSpaceSliding) {
            pointer.isSpaceSliding = true
            invalidate()
        }
    }

    private val bgColor = MinRimeColors.BgKeyboard.toArgb()
    private val keySurfaceColor = MinRimeColors.KeySurface.toArgb()
    private val keyPressedColor = MinRimeColors.KeySurfacePressed.toArgb()
    private val keyFuncColor = MinRimeColors.KeyFuncSurface.toArgb()
    private val keyAccentColor = MinRimeColors.KeyAccentSurface.toArgb()
    private val keyAccentPressedColor = MinRimeColors.KeyAccentPressed.toArgb()
    private val toggleActiveBgColor = MinRimeColors.ToggleActiveBg.toArgb()
    private val toggleActiveBorderColor = MinRimeColors.ToggleActiveBorder.toArgb()
    private val shiftOnceBorderColor = MinRimeColors.ShiftOnceBorder.toArgb()
    private val accentMutedColor = MinRimeColors.AccentMuted.toArgb()
    private val textPrimaryColor = MinRimeColors.TextPrimary.toArgb()
    private val textSecondaryColor = MinRimeColors.TextSecondary.toArgb()
    private val keySubLabelColor = MinRimeColors.KeySubLabel.toArgb()
    private val keyEdgeShadowColor = MinRimeColors.KeyEdgeShadow.toArgb()
    private val previewBubbleBgColor = MinRimeColors.PreviewBubbleBg.toArgb()
    private val iconIdleColor = MinRimeColors.IconIdle.toArgb()

    private val shiftOffIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_shift_off)?.mutate()
    private val shiftOnIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_shift_on)?.mutate()
    private val backspaceIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_backspace)?.mutate()
    private val enterIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_enter)?.mutate()

    private val bgPaint = Paint().apply {
        style = Paint.Style.FILL
        color = bgColor
    }
    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val keyBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        color = toggleActiveBorderColor
    }
    private val keyEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = keyEdgeShadowColor
    }
    private val lockIndicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = AndroidColor.WHITE
    }
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textPrimaryColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondaryColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val bubbleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = previewBubbleBgColor
    }
    private val bubbleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        color = toggleActiveBorderColor
    }
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textPrimaryColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val langActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textPrimaryColor
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val langInactivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textSecondaryColor
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private val tempRect = RectF()
    private val mainGlyphBounds = AndroidRect()
    private val subGlyphBounds = AndroidRect()

    fun updateState(
        lang: InputLang,
        shift: ShiftState,
        enterAction: EnterAction,
        swipeBackspaceClearEnabled: Boolean = false,
    ) {
        if (this.lang == lang &&
            this.shift == shift &&
            this.enterAction == enterAction &&
            this.swipeBackspaceClearEnabled == swipeBackspaceClearEnabled
        ) {
            return
        }
        this.lang = lang
        this.shift = shift
        this.enterAction = enterAction
        this.swipeBackspaceClearEnabled = swipeBackspaceClearEnabled
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys(w.toFloat(), h.toFloat())
    }

    private fun layoutKeys(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        val contentWidth = width - padX * 2f
        val contentHeight = height - padTop - padBottom
        val rowCount = rows.size
        val rowHeight = (contentHeight - keyGapY * (rowCount - 1)) / rowCount
        val unitWidth = contentWidth / 10f

        rows.forEachIndexed { rowIdx, row ->
            val top = padTop + rowIdx * (rowHeight + keyGapY)
            val bottom = top + rowHeight
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val rowWidth = totalWeight * unitWidth
            var left = padX + (contentWidth - rowWidth) / 2f

            for (key in row) {
                val cellWidth = key.weight * unitWidth
                key.rect.set(
                    left + keyGapX / 2f,
                    top,
                    left + cellWidth - keyGapX / 2f,
                    bottom,
                )
                left += cellWidth
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Draw strictly within this View's bounds; canvas.drawColor() would overdraw sibling Compose layers.
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val rowHeight = rows.firstOrNull()?.firstOrNull()?.rect?.height() ?: return

        val letterSize = (rowHeight * 0.40f).coerceIn(15f * density, 22f * density)
        val funcSize = (rowHeight * 0.26f).coerceIn(11f * density, 14.5f * density)
        val subSize = (rowHeight * 0.195f).coerceIn(9.5f * density, 11.5f * density)
        subTextPaint.textSize = subSize

        val hasActive = activePointers.isNotEmpty()
        for (row in rows) {
            for (key in row) {
                val active = if (hasActive) findActivePointer(key) else null
                drawKey(canvas, key, active, letterSize, funcSize)
            }
        }

        if (hasActive) {
            for (pointer in activePointers.values) {
                if (pointer.key.kind == KeyKind.LETTER ||
                    (pointer.key.kind == KeyKind.COMMA && pointer.isSwipingUp)
                ) {
                    drawPreviewBadge(canvas, pointer, letterSize * 1.25f)
                }
            }
        }
    }

    private fun findActivePointer(key: KeySpec): ActivePointer? {
        for (pointer in activePointers.values) {
            if (pointer.key === key) return pointer
        }
        return null
    }

    private fun drawKey(
        canvas: Canvas,
        key: KeySpec,
        active: ActivePointer?,
        letterSize: Float,
        funcSize: Float,
    ) {
        val isPressed = active != null
        val isCapsLock = key.kind == KeyKind.SHIFT && shift == ShiftState.CAPS_LOCK
        val isShiftOnce = key.kind == KeyKind.SHIFT && shift == ShiftState.ONCE
        val isSpaceSlide = key.kind == KeyKind.SPACE && active?.isSpaceSliding == true

        keyFillPaint.color = when {
            isCapsLock -> toggleActiveBgColor
            isShiftOnce -> keyAccentColor
            isSpaceSlide -> accentMutedColor
            key.kind == KeyKind.ENTER && isPressed -> keyAccentPressedColor
            key.kind == KeyKind.ENTER -> keyAccentColor
            isPressed -> keyPressedColor
            key.kind == KeyKind.LETTER || key.kind == KeyKind.SPACE -> keySurfaceColor
            else -> keyFuncColor
        }

        tempRect.set(key.rect.left, key.rect.top + density, key.rect.right, key.rect.bottom + density)
        canvas.drawRoundRect(tempRect, keyRadius, keyRadius, keyEdgePaint)
        canvas.drawRoundRect(key.rect, keyRadius, keyRadius, keyFillPaint)

        // High-contrast border for active toggle states (Shift Once/CapsLock, Space cursor glide).
        if (isCapsLock || isShiftOnce || isSpaceSlide) {
            keyBorderPaint.color = if (isCapsLock) toggleActiveBorderColor else shiftOnceBorderColor
            canvas.drawRoundRect(key.rect, keyRadius, keyRadius, keyBorderPaint)
        }

        val cx = key.rect.centerX()

        if (key.kind == KeyKind.LETTER) {
            mainTextPaint.textSize = letterSize
            mainTextPaint.color = textPrimaryColor
            val label = if (shift != ShiftState.OFF) key.primary.uppercase() else key.primary
            val swipe = key.swipeUp

            if (swipe != null) {
                drawDualLabel(canvas, key, label, swipe, active?.isSwipingUp == true)
            } else {
                val cy = key.rect.centerY() - (mainTextPaint.ascent() + mainTextPaint.descent()) / 2f
                canvas.drawText(label, cx, cy, mainTextPaint)
            }
        } else {
            val iconSizePx = (key.rect.height() * 0.36f).coerceIn(19f * density, 23f * density).toInt()
            when {
                key.kind == KeyKind.SHIFT -> {
                    val icon = if (shift == ShiftState.OFF) shiftOffIcon else shiftOnIcon
                    val tint = if (shift == ShiftState.OFF) iconIdleColor else AndroidColor.WHITE
                    val iconCy = if (isCapsLock) key.rect.centerY() - 2.5f * density else key.rect.centerY()
                    drawCenteredIcon(canvas, icon, cx, iconCy, iconSizePx, tint)

                    if (isCapsLock) {
                        val barW = 14f * density
                        val barH = 2.5f * density
                        val barTop = iconCy + iconSizePx / 2f + 1.5f * density
                        tempRect.set(cx - barW / 2f, barTop, cx + barW / 2f, barTop + barH)
                        canvas.drawRoundRect(tempRect, barH / 2f, barH / 2f, lockIndicatorPaint)
                    }
                }

                key.kind == KeyKind.BACKSPACE -> {
                    drawCenteredIcon(canvas, backspaceIcon, cx, key.rect.centerY(), iconSizePx, iconIdleColor)
                }

                key.kind == KeyKind.ENTER && enterAction == EnterAction.DEFAULT -> {
                    drawCenteredIcon(canvas, enterIcon, cx, key.rect.centerY(), iconSizePx, textPrimaryColor)
                }

                key.kind == KeyKind.LANG -> {
                    drawLangKey(canvas, key, funcSize)
                }

                key.kind == KeyKind.COMMA -> {
                    mainTextPaint.textSize = letterSize * 0.95f
                    mainTextPaint.color = textPrimaryColor
                    drawCommaWithBacktick(
                        canvas = canvas,
                        key = key,
                        swipeActive = active?.isSwipingUp == true,
                    )
                }

                else -> {
                    val label = resolveFunctionalLabel(key, active)
                    mainTextPaint.textSize = when (key.kind) {
                        KeyKind.COMMA, KeyKind.PERIOD -> letterSize * 0.95f
                        else -> funcSize
                    }
                    mainTextPaint.color = when {
                        isSpaceSlide -> toggleActiveBorderColor
                        key.kind == KeyKind.SPACE -> textSecondaryColor
                        else -> textPrimaryColor
                    }
                    val cy = key.rect.centerY() - (mainTextPaint.ascent() + mainTextPaint.descent()) / 2f
                    canvas.drawText(label, cx, cy, mainTextPaint)
                }
            }
        }
    }

    private fun drawDualLabel(
        canvas: Canvas,
        key: KeySpec,
        mainLabel: String,
        subLabel: String,
        swipeActive: Boolean,
    ) {
        val cx = key.rect.centerX()
        val subTopHeight = -subTextPaint.ascent() * 0.78f
        val subBottom = subTextPaint.descent()
        val mainCapHeight = -mainTextPaint.ascent() * 0.75f
        val pairGap = (key.rect.height() * 0.045f).coerceIn(2.0f * density, 3.5f * density)
        val totalHeight = subTopHeight + subBottom + pairGap + mainCapHeight
        val blockTop = key.rect.centerY() - totalHeight / 2f - 0.5f * density

        val subBaseline = blockTop + subTopHeight
        val mainBaseline = subBaseline + subBottom + pairGap + mainCapHeight

        subTextPaint.color = if (swipeActive) toggleActiveBorderColor else keySubLabelColor
        canvas.drawText(subLabel, cx, subBaseline, subTextPaint)
        canvas.drawText(mainLabel, cx, mainBaseline, mainTextPaint)
    }

    /**
     * Aligns ',' strictly on the same horizontal baseline as '.', while placing '`' tightly above
     * the actual ink bounds of ',' so visual spacing matches the 26-key dual-label keys across
     * all system fonts (Roboto / MiSans).
     */
    private fun drawCommaWithBacktick(
        canvas: Canvas,
        key: KeySpec,
        swipeActive: Boolean,
    ) {
        val cx = key.rect.centerX()
        val punctBaseline = key.rect.centerY() - (mainTextPaint.ascent() + mainTextPaint.descent()) / 2f

        mainTextPaint.getTextBounds(",", 0, 1, mainGlyphBounds)
        subTextPaint.getTextBounds("`", 0, 1, subGlyphBounds)

        val commaInkTop = punctBaseline + mainGlyphBounds.top
        val visualGap = (key.rect.height() * 0.19f).coerceIn(8.5f * density, 12.0f * density)
        val subBaseline = commaInkTop - visualGap - subGlyphBounds.bottom

        subTextPaint.color = if (swipeActive) toggleActiveBorderColor else keySubLabelColor
        canvas.drawText("`", cx, subBaseline, subTextPaint)
        canvas.drawText(",", cx, punctBaseline, mainTextPaint)
    }

    private fun drawCenteredIcon(
        canvas: Canvas,
        drawable: Drawable?,
        cx: Float,
        cy: Float,
        sizePx: Int,
        tintColor: Int,
    ) {
        val icon = drawable ?: return
        val half = sizePx / 2
        val left = (cx - half).toInt()
        val top = (cy - half).toInt()
        icon.setTint(tintColor)
        icon.setBounds(left, top, left + sizePx, top + sizePx)
        icon.draw(canvas)
    }

    private fun drawLangKey(canvas: Canvas, key: KeySpec, funcSize: Float) {
        val activeText = if (lang == InputLang.PINYIN) "中" else "En"
        val inactiveText = if (lang == InputLang.PINYIN) "/En" else "/中"

        langActivePaint.textSize = if (lang == InputLang.PINYIN) funcSize * 1.12f else funcSize * 1.04f
        langActivePaint.color = textPrimaryColor
        langInactivePaint.textSize = funcSize * 0.72f
        langInactivePaint.color = textSecondaryColor

        val activeWidth = langActivePaint.measureText(activeText)
        val inactiveWidth = langInactivePaint.measureText(inactiveText)
        val gap = 1f * density
        val totalWidth = activeWidth + gap + inactiveWidth

        val startX = key.rect.centerX() - totalWidth / 2f
        val baseline = key.rect.centerY() - (langActivePaint.ascent() + langActivePaint.descent()) / 2f

        canvas.drawText(activeText, startX, baseline, langActivePaint)
        canvas.drawText(inactiveText, startX + activeWidth + gap, baseline, langInactivePaint)
    }

    private fun drawPreviewBadge(canvas: Canvas, pointer: ActivePointer, textSize: Float) {
        val rect = pointer.key.rect
        val badgeW = (rect.width() * 1.28f).coerceAtLeast(38f * density)
        val badgeH = rect.height() * 0.96f
        val cx = rect.centerX().coerceIn(badgeW / 2f + 2f * density, width - badgeW / 2f - 2f * density)

        val aboveTop = rect.top - badgeH - 4f * density
        val top = if (aboveTop >= 2f * density) aboveTop else 2f * density
        tempRect.set(cx - badgeW / 2f, top, cx + badgeW / 2f, top + badgeH)

        canvas.drawRoundRect(tempRect, 10f * density, 10f * density, bubbleFillPaint)
        if (pointer.isSwipingUp) {
            canvas.drawRoundRect(tempRect, 10f * density, 10f * density, bubbleBorderPaint)
        }

        val label = when {
            pointer.key.kind == KeyKind.COMMA && pointer.isSwipingUp -> "`"
            pointer.isSwipingUp && pointer.key.swipeUp != null -> pointer.key.swipeUp
            shift != ShiftState.OFF -> pointer.key.primary.uppercase()
            else -> pointer.key.primary
        }

        bubbleTextPaint.textSize = textSize
        bubbleTextPaint.color = if (pointer.isSwipingUp) toggleActiveBorderColor else textPrimaryColor
        val cy = tempRect.centerY() - (bubbleTextPaint.ascent() + bubbleTextPaint.descent()) / 2f
        canvas.drawText(label, tempRect.centerX(), cy, bubbleTextPaint)
    }

    private fun resolveFunctionalLabel(key: KeySpec, active: ActivePointer?): String = when (key.kind) {
        KeyKind.NUMBERS -> context.getString(R.string.key_123)
        KeyKind.SYMBOL -> context.getString(R.string.key_symbol)
        KeyKind.COMMA -> ","
        KeyKind.PERIOD -> "."
        KeyKind.SPACE -> if (active?.isSpaceSliding == true) {
            "←  ●  →"
        } else if (lang == InputLang.PINYIN) {
            context.getString(R.string.key_space_zh)
        } else {
            context.getString(R.string.key_space_en)
        }
        KeyKind.ENTER -> when (enterAction) {
            EnterAction.GO -> context.getString(R.string.key_enter_go)
            EnterAction.SEARCH -> context.getString(R.string.key_enter_search)
            EnterAction.SEND -> context.getString(R.string.key_enter_send)
            EnterAction.NEXT -> context.getString(R.string.key_enter_next)
            EnterAction.DONE -> context.getString(R.string.key_enter_done)
            EnterAction.DEFAULT -> context.getString(R.string.key_enter_default)
        }
        else -> key.primary
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                val hit = findKeyAt(x, y) ?: return true

                if (hit.kind == KeyKind.LETTER && activePointers.isNotEmpty()) {
                    val toSettle = activePointers.values
                        .filter { it.key.kind == KeyKind.LETTER && !it.isSwipingUp }
                        .toList()
                    for (prev in toSettle) {
                        activePointers.remove(prev.pointerId)
                        dispatchKeyRelease(prev)
                    }
                }

                val pointer = ActivePointer(pid, hit, x, y)
                activePointers[pid] = pointer

                when (hit.kind) {
                    KeyKind.BACKSPACE -> {
                        callbacks?.onBackspace()
                        backspacePointerId = pid
                        mainHandler.removeCallbacks(backspaceRepeater)
                        mainHandler.postDelayed(backspaceRepeater, BACKSPACE_INITIAL_DELAY_MS)
                    }

                    KeyKind.SHIFT -> {
                        shiftPointerId = pid
                        shiftLongPressFired = false
                        mainHandler.removeCallbacks(shiftLongPressRunnable)
                        mainHandler.postDelayed(shiftLongPressRunnable, SHIFT_LONG_PRESS_MS)
                    }

                    KeyKind.SPACE -> {
                        spacePointerId = pid
                        mainHandler.removeCallbacks(spaceHoldRunnable)
                        mainHandler.postDelayed(spaceHoldRunnable, SPACE_HOLD_SLIDE_MS)
                    }

                    else -> Unit
                }
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                var needsRedraw = false
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val pointer = activePointers[pid] ?: continue
                    val x = event.getX(i)
                    val y = event.getY(i)

                    if (pointer.key.kind == KeyKind.SPACE) {
                        val totalDx = x - pointer.downX
                        if (!pointer.isSpaceSliding && abs(totalDx) >= spaceSlideStartPx) {
                            pointer.isSpaceSliding = true
                            mainHandler.removeCallbacks(spaceHoldRunnable)
                            // Start counting steps right from downX so the very first slide feels snappy.
                            pointer.lastSlideX = pointer.downX
                            needsRedraw = true
                        }
                        if (pointer.isSpaceSliding) {
                            val delta = x - pointer.lastSlideX
                            val steps = (delta / spaceSlideStepPx).toInt()
                            if (steps != 0) {
                                callbacks?.onSpaceSlide(steps)
                                pointer.lastSlideX += steps * spaceSlideStepPx
                                needsRedraw = true
                            }
                        }
                    } else if (pointer.key.kind == KeyKind.BACKSPACE && swipeBackspaceClearEnabled && !pointer.backspaceSwipeCleared) {
                        val dx = x - pointer.downX
                        val dy = y - pointer.downY
                        if (dx <= -backspaceSwipeClearPx && abs(dx) > abs(dy) * 1.3f) {
                            pointer.backspaceSwipeCleared = true
                            stopBackspaceRepeat()
                            callbacks?.onClearComposing()
                            needsRedraw = true
                        }
                    } else if ((pointer.key.kind == KeyKind.LETTER && pointer.key.swipeUp != null) ||
                        pointer.key.kind == KeyKind.COMMA
                    ) {
                        val dy = y - pointer.downY
                        val dx = x - pointer.downX
                        val swipingUp = dy <= -swipeUpThresholdPx && abs(dy) > abs(dx) * 1.15f
                        if (swipingUp != pointer.isSwipingUp) {
                            pointer.isSwipingUp = swipingUp
                            needsRedraw = true
                        }
                    }
                }
                if (needsRedraw) invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val pointer = activePointers.remove(pid)
                if (pid == backspacePointerId) stopBackspaceRepeat()
                if (pid == shiftPointerId) stopShiftLongPress()
                if (pid == spacePointerId) stopSpaceHold()
                if (pointer != null) {
                    dispatchKeyRelease(pointer)
                }
                invalidate()
            }

            MotionEvent.ACTION_CANCEL -> {
                stopAllTimers()
                activePointers.clear()
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        stopAllTimers()
        activePointers.clear()
        super.onDetachedFromWindow()
    }

    private fun stopAllTimers() {
        stopBackspaceRepeat()
        stopShiftLongPress()
        stopSpaceHold()
    }

    private fun stopBackspaceRepeat() {
        backspacePointerId = null
        mainHandler.removeCallbacks(backspaceRepeater)
    }

    private fun stopShiftLongPress() {
        shiftPointerId = null
        mainHandler.removeCallbacks(shiftLongPressRunnable)
    }

    private fun stopSpaceHold() {
        spacePointerId = null
        mainHandler.removeCallbacks(spaceHoldRunnable)
    }

    private fun dispatchKeyRelease(pointer: ActivePointer) {
        val cb = callbacks ?: return
        when (pointer.key.kind) {
            KeyKind.LETTER -> {
                val swipe = pointer.key.swipeUp
                if (pointer.isSwipingUp && swipe != null) {
                    cb.onSwipeUpChar(swipe)
                } else {
                    cb.onPrimaryLetter(pointer.key.primary[0])
                }
            }
            KeyKind.SHIFT -> {
                if (!shiftLongPressFired) cb.onShiftTap()
                shiftLongPressFired = false
            }
            KeyKind.BACKSPACE -> Unit
            KeyKind.NUMBERS -> cb.onOpenNumber()
            KeyKind.SYMBOL -> cb.onOpenSymbol()
            KeyKind.COMMA -> {
                if (pointer.isSwipingUp) {
                    cb.onBacktickLookup()
                } else {
                    cb.onMainPunctuation(',')
                }
            }
            KeyKind.PERIOD -> cb.onMainPunctuation('.')
            KeyKind.SPACE -> if (!pointer.isSpaceSliding) cb.onSpace()
            KeyKind.LANG -> cb.onToggleLanguage()
            KeyKind.ENTER -> cb.onEnter()
        }
    }

    private fun findKeyAt(x: Float, y: Float): KeySpec? {
        for (row in rows) {
            for (key in row) {
                if (key.rect.contains(x, y)) return key
            }
        }
        var best: KeySpec? = null
        var bestDist = Float.MAX_VALUE
        for (row in rows) {
            for (key in row) {
                val dx = when {
                    x < key.rect.left -> key.rect.left - x
                    x > key.rect.right -> x - key.rect.right
                    else -> 0f
                }
                val dy = when {
                    y < key.rect.top -> key.rect.top - y
                    y > key.rect.bottom -> y - key.rect.bottom
                    else -> 0f
                }
                val d = dx * dx + dy * dy
                if (d < bestDist) {
                    bestDist = d
                    best = key
                }
            }
        }
        return best
    }

    companion object {
        private const val BACKSPACE_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_MS = 55L
        private const val SHIFT_LONG_PRESS_MS = 380L
        private const val SPACE_HOLD_SLIDE_MS = 220L
    }
}
