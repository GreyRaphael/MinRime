package com.minrime.ime.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.minrime.ime.R
import com.minrime.ime.core.EnterAction
import com.minrime.ime.core.InputLang
import com.minrime.ime.core.ShiftState
import kotlin.math.abs

/**
 * Single custom Canvas view for the dual-layer 26-key QWERTY layout.
 * Handles low-latency multi-touch typing, swipe-up half-width symbols, key preview badge,
 * backspace auto-repeat, and Spacebar horizontal cursor sliding with zero vibration.
 */
class QwertyKeyboardView(context: Context) : View(context) {

    interface Callbacks {
        fun onPrimaryLetter(letter: Char)
        fun onSwipeUpChar(text: String)
        fun onMainPunctuation(ch: Char)
        fun onShiftTap()
        fun onBackspace()
        fun onOpenNumber()
        fun onOpenSymbol()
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
    )

    var callbacks: Callbacks? = null

    private var lang: InputLang = InputLang.PINYIN
    private var shift: ShiftState = ShiftState.OFF
    private var enterAction: EnterAction = EnterAction.DEFAULT

    private val density = resources.displayMetrics.density
    private val keyRadius = 7f * density
    private val keyGapX = 3f * density
    private val keyGapY = 4.5f * density
    private val padX = 4f * density
    private val padTop = 5f * density
    private val padBottom = 6f * density
    private val swipeUpThresholdPx = 22f * density
    private val spaceSlideStartPx = 18f * density
    private val spaceSlideStepPx = 14f * density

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
        // Row 2: A-L with half-width symbol swipe-up
        listOf(
            KeySpec(KeyKind.LETTER, "a", "@"),
            KeySpec(KeyKind.LETTER, "s", "#"),
            KeySpec(KeyKind.LETTER, "d", "$"),
            KeySpec(KeyKind.LETTER, "f", "%"),
            KeySpec(KeyKind.LETTER, "g", "&"),
            KeySpec(KeyKind.LETTER, "h", "-"),
            KeySpec(KeyKind.LETTER, "j", "+"),
            KeySpec(KeyKind.LETTER, "k", "("),
            KeySpec(KeyKind.LETTER, "l", ")"),
        ),
        // Row 3: Shift, Z-M, Backspace
        listOf(
            KeySpec(KeyKind.SHIFT, "⇧", weight = 1.5f),
            KeySpec(KeyKind.LETTER, "z", "*"),
            KeySpec(KeyKind.LETTER, "x", "\""),
            KeySpec(KeyKind.LETTER, "c", "'"),
            KeySpec(KeyKind.LETTER, "v", ":"),
            KeySpec(KeyKind.LETTER, "b", ";"),
            KeySpec(KeyKind.LETTER, "n", "!"),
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

    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val keyEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF0A0B0E.toInt()
    }
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFECEEF2.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8F96A4.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val bubbleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF333946.toInt()
    }
    private val bubbleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
        color = 0xFF8AB4F8.toInt()
    }
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFECEEF2.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val tempRect = RectF()

    fun updateState(lang: InputLang, shift: ShiftState, enterAction: EnterAction) {
        if (this.lang == lang && this.shift == shift && this.enterAction == enterAction) return
        this.lang = lang
        this.shift = shift
        this.enterAction = enterAction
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
        canvas.drawColor(0xFF121316.toInt())

        val pressedKeys = activePointers.values.associateBy { it.key }
        val rowHeight = rows.firstOrNull()?.firstOrNull()?.rect?.height() ?: return

        val letterSize = (rowHeight * 0.40f).coerceIn(15f * density, 22f * density)
        val funcSize = (rowHeight * 0.27f).coerceIn(11f * density, 14.5f * density)
        val subSize = (rowHeight * 0.21f).coerceIn(9.5f * density, 12f * density)
        subTextPaint.textSize = subSize

        for (row in rows) {
            for (key in row) {
                val active = pressedKeys[key]
                drawKey(canvas, key, active, letterSize, funcSize)
            }
        }

        // Draw floating preview badges on top of keys so they are never obscured.
        for (pointer in activePointers.values) {
            if (pointer.key.kind == KeyKind.LETTER) {
                drawPreviewBadge(canvas, pointer, letterSize * 1.25f)
            }
        }
    }

    private fun drawKey(
        canvas: Canvas,
        key: KeySpec,
        active: ActivePointer?,
        letterSize: Float,
        funcSize: Float,
    ) {
        val isPressed = active != null
        val isAccentKey = key.kind == KeyKind.ENTER ||
            (key.kind == KeyKind.SHIFT && shift != ShiftState.OFF)

        keyFillPaint.color = when {
            isAccentKey && isPressed -> 0xFF395884.toInt()
            isAccentKey -> 0xFF2B4366.toInt()
            isPressed -> 0xFF393F4C.toInt()
            key.kind == KeyKind.LETTER || key.kind == KeyKind.SPACE -> 0xFF262A32.toInt()
            else -> 0xFF1E2128.toInt()
        }

        // Subtle 1dp bottom rim shadow for key separation.
        tempRect.set(key.rect.left, key.rect.top + density, key.rect.right, key.rect.bottom + density)
        canvas.drawRoundRect(tempRect, keyRadius, keyRadius, keyEdgePaint)
        canvas.drawRoundRect(key.rect, keyRadius, keyRadius, keyFillPaint)

        val cx = key.rect.centerX()

        if (key.kind == KeyKind.LETTER) {
            val swipe = key.swipeUp
            if (swipe != null) {
                subTextPaint.color = if (active?.isSwipingUp == true) 0xFF8AB4F8.toInt() else 0xFF8F96A4.toInt()
                val subBaseline = key.rect.top + key.rect.height() * 0.29f
                canvas.drawText(swipe, cx, subBaseline, subTextPaint)
            }

            mainTextPaint.textSize = letterSize
            mainTextPaint.color = 0xFFECEEF2.toInt()
            val label = if (shift != ShiftState.OFF) key.primary.uppercase() else key.primary
            val textBaseline = key.rect.top + key.rect.height() * 0.72f -
                (mainTextPaint.ascent() + mainTextPaint.descent()) * 0.15f
            canvas.drawText(label, cx, textBaseline, mainTextPaint)
        } else {
            val label = resolveFunctionalLabel(key, active)
            mainTextPaint.textSize = when (key.kind) {
                KeyKind.COMMA, KeyKind.PERIOD -> letterSize * 0.95f
                KeyKind.SHIFT, KeyKind.BACKSPACE -> letterSize * 0.90f
                else -> funcSize
            }
            mainTextPaint.color = when {
                key.kind == KeyKind.SHIFT && shift == ShiftState.CAPS_LOCK -> 0xFF8AB4F8.toInt()
                key.kind == KeyKind.SPACE && active?.isSpaceSliding == true -> 0xFF8AB4F8.toInt()
                key.kind == KeyKind.SPACE -> 0xFF8F96A4.toInt()
                else -> 0xFFECEEF2.toInt()
            }
            val cy = key.rect.centerY() - (mainTextPaint.ascent() + mainTextPaint.descent()) / 2f
            canvas.drawText(label, cx, cy, mainTextPaint)
        }
    }

    private fun drawPreviewBadge(canvas: Canvas, pointer: ActivePointer, textSize: Float) {
        val rect = pointer.key.rect
        val badgeW = (rect.width() * 1.28f).coerceAtLeast(38f * density)
        val badgeH = rect.height() * 0.96f
        val cx = rect.centerX().coerceIn(badgeW / 2f + 2f * density, width - badgeW / 2f - 2f * density)

        // Float above the key on Rows 2-3; on Row 1 keep inside view bounds to avoid clipping.
        val aboveTop = rect.top - badgeH - 4f * density
        val top = if (aboveTop >= 2f * density) aboveTop else 2f * density
        tempRect.set(cx - badgeW / 2f, top, cx + badgeW / 2f, top + badgeH)

        canvas.drawRoundRect(tempRect, 10f * density, 10f * density, bubbleFillPaint)
        if (pointer.isSwipingUp) {
            canvas.drawRoundRect(tempRect, 10f * density, 10f * density, bubbleBorderPaint)
        }

        val label = if (pointer.isSwipingUp && pointer.key.swipeUp != null) {
            pointer.key.swipeUp
        } else if (shift != ShiftState.OFF) {
            pointer.key.primary.uppercase()
        } else {
            pointer.key.primary
        }

        bubbleTextPaint.textSize = textSize
        bubbleTextPaint.color = if (pointer.isSwipingUp) 0xFF8AB4F8.toInt() else 0xFFECEEF2.toInt()
        val cy = tempRect.centerY() - (bubbleTextPaint.ascent() + bubbleTextPaint.descent()) / 2f
        canvas.drawText(label, tempRect.centerX(), cy, bubbleTextPaint)
    }

    private fun resolveFunctionalLabel(key: KeySpec, active: ActivePointer?): String = when (key.kind) {
        KeyKind.SHIFT -> when (shift) {
            ShiftState.OFF -> "⇧"
            ShiftState.ONCE -> "⬆"
            ShiftState.CAPS_LOCK -> "⇪"
        }
        KeyKind.BACKSPACE -> "⌫"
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
        KeyKind.LANG -> if (lang == InputLang.PINYIN) {
            context.getString(R.string.key_lang_zh)
        } else {
            context.getString(R.string.key_lang_en)
        }
        KeyKind.ENTER -> when (enterAction) {
            EnterAction.GO -> context.getString(R.string.key_enter_go)
            EnterAction.SEARCH -> context.getString(R.string.key_enter_search)
            EnterAction.SEND -> context.getString(R.string.key_enter_send)
            EnterAction.NEXT -> context.getString(R.string.key_enter_next)
            EnterAction.DONE -> context.getString(R.string.key_enter_done)
            EnterAction.DEFAULT -> context.getString(R.string.key_enter_default)
        }
        KeyKind.LETTER -> key.primary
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

                // Rapid two-thumb typing: settle any already-held letter key immediately on next finger down.
                if (hit.kind == KeyKind.LETTER) {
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

                if (hit.kind == KeyKind.BACKSPACE) {
                    callbacks?.onBackspace()
                    backspacePointerId = pid
                    mainHandler.removeCallbacks(backspaceRepeater)
                    mainHandler.postDelayed(backspaceRepeater, BACKSPACE_INITIAL_DELAY_MS)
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
                            pointer.lastSlideX = x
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
                    } else if (pointer.key.kind == KeyKind.LETTER && pointer.key.swipeUp != null) {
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
                if (pid == backspacePointerId) {
                    stopBackspaceRepeat()
                }
                if (pointer != null) {
                    dispatchKeyRelease(pointer)
                }
                invalidate()
            }

            MotionEvent.ACTION_CANCEL -> {
                stopBackspaceRepeat()
                activePointers.clear()
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        stopBackspaceRepeat()
        activePointers.clear()
        super.onDetachedFromWindow()
    }

    private fun stopBackspaceRepeat() {
        backspacePointerId = null
        mainHandler.removeCallbacks(backspaceRepeater)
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
            KeyKind.SHIFT -> cb.onShiftTap()
            KeyKind.BACKSPACE -> { /* Already handled on ACTION_DOWN + auto-repeat */ }
            KeyKind.NUMBERS -> cb.onOpenNumber()
            KeyKind.SYMBOL -> cb.onOpenSymbol()
            KeyKind.COMMA -> cb.onMainPunctuation(',')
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
        // Nearest key fallback for taps landing in the thin 3dp key gap.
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
    }
}
