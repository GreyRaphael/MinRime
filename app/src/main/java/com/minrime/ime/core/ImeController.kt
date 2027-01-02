package com.minrime.ime.core

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.minrime.ime.rime.RimeBackend
import com.minrime.ime.rime.RimeContext
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pure Kotlin IME state machine driving 26-key Full Pinyin + English,
 * swipe-up half-width symbols, Space cursor sliding, candidate operations, and all 7 panels.
 */
class ImeController(
    private val rime: RimeBackend,
    private val sink: ImeActionSink,
) {
    private val cursorHandler = CursorEditHandler(sink)
    // Serializes all async Rime/state mutations so rapid keystrokes never interleave stale state.
    private val actionMutex = Mutex()

    private val _state = MutableStateFlow(ImeUiState())
    val state: StateFlow<ImeUiState> = _state.asStateFlow()

    private var preferredLang: InputLang = InputLang.PINYIN
    private var englishCandidatesEnabled: Boolean = false
    private var forceDirectEnglish: Boolean = false

    suspend fun setEnglishCandidatesEnabled(enabled: Boolean) = actionMutex.withLock {
        if (englishCandidatesEnabled == enabled) return@withLock
        englishCandidatesEnabled = enabled
        if (!enabled && _state.value.lang == InputLang.ENGLISH) {
            commitRawPreeditIfComposing()
        }
        syncRimeInputMode()
    }

    suspend fun onStartInput(inputType: Int, imeOptions: Int) = actionMutex.withLock {
        val enterAction = resolveEnterAction(imeOptions)
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION

        val forceNumber = inputClass == InputType.TYPE_CLASS_NUMBER ||
            inputClass == InputType.TYPE_CLASS_PHONE ||
            inputClass == InputType.TYPE_CLASS_DATETIME

        // Align with fcitx5-android: do NOT treat TYPE_TEXT_VARIATION_VISIBLE_PASSWORD as password,
        // because Flutter / terminal / remote-desktop editors commonly misuse it as NoSpellCheck.
        val forceEnglish = inputClass == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_URI
            )

        forceDirectEnglish = forceEnglish
        val targetLang = if (forceEnglish) InputLang.ENGLISH else preferredLang
        val targetPanel = if (forceNumber) ActivePanel.NUMBER else ActivePanel.QWERTY

        rime.clearComposition()

        _state.value = ImeUiState(
            panel = targetPanel,
            lang = targetLang,
            shift = ShiftState.OFF,
            enterAction = enterAction,
        )
        syncRimeInputMode()
    }

    suspend fun onFinishInput() = actionMutex.withLock {
        rime.clearComposition()
        _state.update {
            it.copy(
                composing = false,
                preedit = "",
                preeditCursorPos = 0,
                candidates = emptyList(),
                candidatesExpanded = false,
                singleCharOnly = false,
                canLoadMoreCandidates = false,
                isSelecting = false,
                pendingDelete = null,
            )
        }
    }

    suspend fun onPrimaryLetter(letter: Char) = actionMutex.withLock {
        val current = _state.value
        val uppercase = current.shift != ShiftState.OFF
        val charToSend = if (uppercase) letter.uppercaseChar() else letter.lowercaseChar()

        val useRime = rime.isReady &&
            current.shift != ShiftState.CAPS_LOCK &&
            (current.lang == InputLang.PINYIN || shouldUseRimeEnglish())

        if (useRime) {
            val result = rime.processKey(charToSend.code)
            applyRimeResult(result.commitText, result.context)
            if (!result.handled && result.commitText.isNullOrEmpty() && !result.context.composing) {
                sink.commitText(charToSend.toString())
            }
        } else {
            dismissPredictionIfActive()
            sink.commitText(charToSend.toString())
        }

        if (current.shift == ShiftState.ONCE) {
            _state.update { it.copy(shift = ShiftState.OFF) }
        }
    }

    /**
     * Swipe-up sub-characters on the 26-key layout are always half-width symbols/digits.
     * - "'" while composing Pinyin acts as Rime's syllable delimiter (e.g. xi'an -> 西安).
     * - Digits/operators while composing special prefixes (R money, U Unicode, V/cC calculator,
     *   N lunar, ` reverse lookup) are offered to librime first; if Rime does not consume them,
     *   falls back to committing composition + direct text.
     * - "()" commits paired parentheses and places the cursor inside (|).
     *
     * @return true if committed directly as a symbol/digit (false when consumed by Rime).
     */
    suspend fun onSwipeUpChar(text: String): Boolean = actionMutex.withLock {
        val current = _state.value
        if (current.composing && current.lang == InputLang.PINYIN && rime.isReady) {
            if (text == "'" || (isSpecialPrefixComposition(current.preedit) && text.length == 1 && text[0] in SPECIAL_PREFIX_PASSTHROUGH_CHARS)) {
                val result = rime.processKey(text[0].code)
                if (result.handled || !result.commitText.isNullOrEmpty()) {
                    applyRimeResult(result.commitText, result.context)
                    return@withLock false
                }
            } else if (text == "()" && isSpecialPrefixComposition(current.preedit)) {
                val openRes = rime.processKey('('.code)
                if (openRes.handled || !openRes.commitText.isNullOrEmpty()) {
                    applyRimeResult(openRes.commitText, openRes.context)
                    if (openRes.context.composing) {
                        val closeRes = rime.processKey(')'.code)
                        applyRimeResult(closeRes.commitText, closeRes.context)
                        if (closeRes.handled && closeRes.context.composing) {
                            val leftRes = rime.processKey(X11_KEY_LEFT)
                            applyRimeResult(leftRes.commitText, leftRes.context)
                        }
                    }
                    return@withLock false
                }
            }
        }
        commitComposingBeforeDirectText()
        sink.commitText(text)
        if (text in PAIRED_BRACKET_SYMBOLS) {
            cursorHandler.moveHorizontal(-1)
        }
        true
    }

    /**
     * Bottom-row ',' and '.' default to half-width in both Chinese and English modes.
     * In special-prefix compositions (e.g. R1234.56 money / V1.5+2 calculator), offered to Rime first.
     */
    suspend fun onMainPunctuation(ch: Char) = actionMutex.withLock {
        val current = _state.value
        if (current.composing &&
            current.lang == InputLang.PINYIN &&
            rime.isReady &&
            ch in SPECIAL_PREFIX_PASSTHROUGH_CHARS &&
            isSpecialPrefixComposition(current.preedit)
        ) {
            val result = rime.processKey(ch.code)
            if (result.handled || !result.commitText.isNullOrEmpty()) {
                applyRimeResult(result.commitText, result.context)
                return@withLock
            }
        }
        commitComposingBeforeDirectText()
        sink.commitText(ch.toString())
    }

    /**
     * Swiping up on the comma (",") key sends backtick ('`'):
     * - In Pinyin mode: feeds librime for universal auxiliary code filtering / reverse lookup
     *   (falling back to literal '`' if Rime does not consume it).
     * - In English mode: commits any active English composition and outputs literal '`'.
     */
    suspend fun onBacktickLookup() = actionMutex.withLock {
        val current = _state.value
        if (current.lang == InputLang.PINYIN && rime.isReady) {
            val result = rime.processKey('`'.code)
            applyRimeResult(result.commitText, result.context)
            if (!result.handled && result.commitText.isNullOrEmpty() && !result.context.composing) {
                sink.commitText("`")
            }
        } else {
            commitComposingBeforeDirectText()
            sink.commitText("`")
        }
    }

    suspend fun onSpace() = actionMutex.withLock {
        val current = _state.value
        val englishRime = shouldUseRimeEnglish()
        if (current.composing && current.candidates.isNotEmpty()) {
            val result = rime.selectCandidate(0)
            applyRimeResult(result.commitText, result.context)
            if (englishRime &&
                !rime.englishSchemaProvidesSmartSpacing &&
                !result.commitText.isNullOrEmpty() &&
                !result.commitText.endsWith(" ")
            ) {
                sink.commitText(" ")
            }
        } else if (current.composing) {
            val raw = if (current.lang == InputLang.PINYIN) {
                current.preedit.replace(" ", "")
            } else {
                current.preedit
            }
            val ctx = rime.clearComposition()
            if (raw.isNotEmpty()) {
                sink.commitText(if (englishRime) "$raw " else raw)
            }
            applyContext(ctx)
        } else {
            dismissPredictionIfActive()
            sink.commitText(" ")
        }
    }

    suspend fun onSpaceSlide(steps: Int) = actionMutex.withLock {
        if (steps == 0) return@withLock
        if (_state.value.composing) {
            if (!rime.isReady) return@withLock
            val keycode = if (steps > 0) X11_KEY_RIGHT else X11_KEY_LEFT
            repeat(abs(steps)) {
                val result = rime.processKey(keycode)
                applyRimeResult(result.commitText, result.context)
                if (!result.context.composing) return@repeat
            }
            refreshExpandedCandidatesIfNeeded()
        } else {
            dismissPredictionIfActive()
            cursorHandler.moveHorizontal(steps)
        }
    }

    suspend fun onBackspace() = actionMutex.withLock {
        val current = _state.value
        when {
            current.composing -> {
                val result = rime.processKey(X11_KEY_BACKSPACE)
                applyRimeResult(result.commitText, result.context)
                refreshExpandedCandidatesIfNeeded()
            }
            current.hasPredictionOnly() -> {
                val result = rime.processKey(X11_KEY_BACKSPACE)
                applyRimeResult(result.commitText, result.context)
                dismissPredictionIfActive()
            }
            else -> sink.deleteBackward()
        }
    }

    suspend fun onClearComposing() = actionMutex.withLock {
        if (_state.value.composing || _state.value.candidates.isNotEmpty()) {
            val ctx = rime.clearComposition()
            applyContext(ctx)
        }
    }

    suspend fun onEnter() = actionMutex.withLock {
        val current = _state.value
        if (current.composing) {
            commitRawPreeditIfComposing()
        } else {
            dismissPredictionIfActive()
            sink.performEnterAction(current.enterAction)
        }
    }

    suspend fun onCommitRawPreedit() = actionMutex.withLock {
        commitRawPreeditIfComposing()
    }

    fun onShiftTap() {
        _state.update { current ->
            val next = when (current.shift) {
                ShiftState.OFF -> ShiftState.ONCE
                ShiftState.ONCE, ShiftState.CAPS_LOCK -> ShiftState.OFF
            }
            current.copy(shift = next)
        }
    }

    fun onShiftLongPress() {
        _state.update { current ->
            val next = if (current.shift == ShiftState.CAPS_LOCK) {
                ShiftState.OFF
            } else {
                ShiftState.CAPS_LOCK
            }
            current.copy(shift = next)
        }
    }

    suspend fun onToggleLanguage() = actionMutex.withLock {
        commitRawPreeditIfComposing()
        val nextLang = if (_state.value.lang == InputLang.PINYIN) {
            InputLang.ENGLISH
        } else {
            InputLang.PINYIN
        }
        preferredLang = nextLang
        _state.update {
            it.copy(
                lang = nextLang,
                shift = ShiftState.OFF,
                candidatesExpanded = false,
                singleCharOnly = false,
                canLoadMoreCandidates = false,
            )
        }
        syncRimeInputMode()
    }

    suspend fun onSelectCandidate(index: Int) = actionMutex.withLock {
        val englishRime = shouldUseRimeEnglish()
        val result = rime.selectCandidate(index)
        applyRimeResult(result.commitText, result.context)
        refreshExpandedCandidatesIfNeeded()
        if (englishRime &&
            !rime.englishSchemaProvidesSmartSpacing &&
            !result.commitText.isNullOrEmpty() &&
            !result.commitText.endsWith(" ")
        ) {
            sink.commitText(" ")
        }
    }

    fun requestDeleteCandidate(index: Int, text: String) {
        _state.update { it.copy(pendingDelete = PendingCandidateDelete(index, text)) }
    }

    fun dismissDeleteCandidate() {
        _state.update { it.copy(pendingDelete = null) }
    }

    suspend fun confirmDeleteCandidate() = actionMutex.withLock {
        val pending = _state.value.pendingDelete ?: return@withLock
        _state.update { it.copy(pendingDelete = null) }
        val ctx = rime.deleteCandidate(pending.index)
        applyContext(ctx)
        refreshExpandedCandidatesIfNeeded()
    }

    suspend fun toggleExpandCandidates() = actionMutex.withLock {
        val nextExpanded = !_state.value.candidatesExpanded
        _state.update {
            it.copy(
                candidatesExpanded = nextExpanded,
                singleCharOnly = false,
                canLoadMoreCandidates = false,
            )
        }
        if (nextExpanded && _state.value.candidates.isNotEmpty()) {
            fetchExpandedBatchLocked(EXPANDED_CANDIDATES)
        }
    }

    suspend fun loadMoreCandidates() = actionMutex.withLock {
        val current = _state.value
        if (!current.candidatesExpanded || !current.canLoadMoreCandidates) return@withLock
        val nextLimit = (current.candidates.size + EXPANDED_CANDIDATES)
            .coerceAtMost(MAX_EXPANDED_CANDIDATES)
        if (nextLimit <= current.candidates.size) {
            _state.update { it.copy(canLoadMoreCandidates = false) }
            return@withLock
        }
        fetchExpandedBatchLocked(nextLimit)
    }

    suspend fun toggleSingleCharOnly() = actionMutex.withLock {
        val current = _state.value
        if (!current.candidatesExpanded) return@withLock
        val nextSingle = !current.singleCharOnly
        _state.update { it.copy(singleCharOnly = nextSingle) }
        if (nextSingle && current.canLoadMoreCandidates) {
            val existingSingles = current.candidates.count { isSingleCodePoint(it.text) }
            if (existingSingles < SINGLE_CHAR_MIN_VISIBLE && current.candidates.size < SINGLE_CHAR_PREFETCH) {
                fetchExpandedBatchLocked(SINGLE_CHAR_PREFETCH)
            }
        }
    }

    suspend fun openPanel(panel: ActivePanel) = actionMutex.withLock {
        if (panel != ActivePanel.QWERTY && (_state.value.composing || _state.value.candidates.isNotEmpty())) {
            commitComposingBeforeDirectText()
        }
        _state.update { current ->
            val target = if (current.panel == panel && panel != ActivePanel.QWERTY) {
                ActivePanel.QWERTY
            } else {
                panel
            }
            current.copy(
                panel = target,
                candidatesExpanded = false,
                singleCharOnly = false,
                canLoadMoreCandidates = false,
                isSelecting = false,
                pendingDelete = null,
            )
        }
    }

    fun backToQwerty() {
        _state.update {
            it.copy(
                panel = ActivePanel.QWERTY,
                candidatesExpanded = false,
                singleCharOnly = false,
                canLoadMoreCandidates = false,
                isSelecting = false,
                pendingDelete = null,
            )
        }
    }

    fun toggleSymbolLock() {
        _state.update { it.copy(symbolLocked = !it.symbolLocked) }
    }

    fun onSymbolSelected(symbol: String) {
        sink.commitText(symbol)
        if (symbol in PAIRED_BRACKET_SYMBOLS) {
            cursorHandler.moveHorizontal(-1)
        }
        if (!_state.value.symbolLocked) {
            backToQwerty()
        }
    }

    fun onDirectCommit(text: String) {
        if (text.isNotEmpty()) {
            sink.commitText(text)
        }
    }

    fun onCursorKey(key: CursorKey) {
        if (key == CursorKey.BACK) {
            backToQwerty()
            return
        }
        val nextSelecting = cursorHandler.handle(key, _state.value.isSelecting)
        _state.update { it.copy(isSelecting = nextSelecting) }
    }

    fun onHideKeyboard() {
        sink.hideKeyboard()
    }

    fun onSwitchSystemIme() {
        sink.showInputMethodPicker()
    }

    fun onOpenFullSettings(action: String? = null) {
        sink.openSettingsActivity(action)
    }

    private fun shouldUseRimeEnglish(): Boolean =
        _state.value.lang == InputLang.ENGLISH &&
            englishCandidatesEnabled &&
            !forceDirectEnglish &&
            rime.isReady &&
            rime.hasEnglishSchema

    private suspend fun syncRimeInputMode() {
        val useEnglishSchema = shouldUseRimeEnglish()
        val asciiDirect = _state.value.lang == InputLang.ENGLISH && !useEnglishSchema
        rime.setInputMode(useEnglishSchema = useEnglishSchema, asciiDirect = asciiDirect)
    }

    private fun ImeUiState.hasPredictionOnly(): Boolean = !composing && candidates.isNotEmpty()

    private suspend fun dismissPredictionIfActive() {
        if (_state.value.hasPredictionOnly()) {
            val ctx = rime.clearComposition()
            applyContext(ctx)
        }
    }

    private suspend fun commitComposingBeforeDirectText() {
        val current = _state.value
        if (!current.composing) {
            dismissPredictionIfActive()
            return
        }
        if (current.candidates.isNotEmpty()) {
            val res = rime.selectCandidate(0)
            applyRimeResult(res.commitText, res.context)
            if (_state.value.composing) {
                val left = _state.value.preedit
                val ctx = rime.clearComposition()
                if (left.isNotEmpty()) sink.commitText(left)
                applyContext(ctx)
            }
            dismissPredictionIfActive()
        } else {
            commitRawPreeditIfComposing()
        }
    }

    private suspend fun commitRawPreeditIfComposing() {
        val current = _state.value
        if (!current.composing) {
            dismissPredictionIfActive()
            return
        }
        val raw = if (current.lang == InputLang.PINYIN) {
            current.preedit.replace(" ", "")
        } else {
            current.preedit
        }
        val ctx = rime.clearComposition()
        if (raw.isNotEmpty()) sink.commitText(raw)
        applyContext(ctx)
    }

    private fun applyRimeResult(commitText: String?, context: RimeContext) {
        if (!commitText.isNullOrEmpty()) {
            sink.commitText(commitText)
        }
        applyContext(context)
    }

    private suspend fun refreshExpandedCandidatesIfNeeded() {
        val current = _state.value
        if (current.candidatesExpanded && current.candidates.isNotEmpty()) {
            val targetLimit = if (current.singleCharOnly) SINGLE_CHAR_PREFETCH else EXPANDED_CANDIDATES
            fetchExpandedBatchLocked(targetLimit)
        }
    }

    private suspend fun fetchExpandedBatchLocked(limit: Int) {
        val fetched = rime.fetchCandidates(limit) ?: return
        applyContext(fetched)
        val hasMore = fetched.candidates.size >= limit && limit < MAX_EXPANDED_CANDIDATES
        _state.update {
            it.copy(canLoadMoreCandidates = it.candidatesExpanded && hasMore)
        }
    }

    private fun applyContext(context: RimeContext) {
        // Align with fcitx5-rime Android (PreeditMode::No): keep preedit inside MinRime's UI and
        // only commit finalized text via commitText(). This guarantees compatibility with RustDesk,
        // Flutter, SSH terminals, VNC, and games without any package blacklist.
        val cursorCharIndex = utf8ByteOffsetToCharIndex(context.preedit, context.cursorPos)
        val active = context.composing || context.candidates.isNotEmpty()
        _state.update {
            it.copy(
                composing = context.composing,
                preedit = context.preedit,
                preeditCursorPos = cursorCharIndex,
                candidates = context.candidates,
                candidatesExpanded = if (active) it.candidatesExpanded else false,
                singleCharOnly = if (active && it.candidatesExpanded) it.singleCharOnly else false,
                canLoadMoreCandidates = if (active && it.candidatesExpanded) it.canLoadMoreCandidates else false,
            )
        }
    }

    private fun resolveEnterAction(imeOptions: Int): EnterAction {
        if ((imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
            return EnterAction.DEFAULT
        }
        return when (imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> EnterAction.GO
            EditorInfo.IME_ACTION_SEARCH -> EnterAction.SEARCH
            EditorInfo.IME_ACTION_SEND -> EnterAction.SEND
            EditorInfo.IME_ACTION_NEXT -> EnterAction.NEXT
            EditorInfo.IME_ACTION_DONE -> EnterAction.DONE
            else -> EnterAction.DEFAULT
        }
    }

    companion object {
        private const val X11_KEY_BACKSPACE = 0xff08
        private const val X11_KEY_LEFT = 0xff51
        private const val X11_KEY_RIGHT = 0xff53
        private const val EXPANDED_CANDIDATES = 80
        private const val SINGLE_CHAR_PREFETCH = 240
        private const val SINGLE_CHAR_MIN_VISIBLE = 24
        private const val MAX_EXPANDED_CANDIDATES = 400
        private val PAIRED_BRACKET_SYMBOLS = setOf(
            "()", "（）", "[]", "【】", "{}", "《》", "<>", "「」",
            "『』", "\"\"", "“”", "''", "‘’", "〔〕", "〈〉", "〖〗",
        )
        private val SPECIAL_PREFIX_PASSTHROUGH_CHARS = setOf(
            '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
            '.', ',', '+', '-', '/', '*', '(', ')', '%', '^', ':',
        )

        internal fun isSpecialPrefixComposition(preedit: String): Boolean {
            val trimmed = preedit.trimStart()
            if (trimmed.isEmpty()) return false
            val first = trimmed[0]
            return first in 'A'..'Z' || first == '`' || trimmed.startsWith("cC")
        }

        internal fun isSingleCodePoint(text: String): Boolean =
            text.isNotEmpty() && text.codePointCount(0, text.length) == 1

        /**
         * Converts librime's UTF-8 byte offset (`composition.cursor_pos`) into a safe UTF-16
         * char index inside [text] so mid-string preedit carets align accurately with CJK/emoji.
         */
        internal fun utf8ByteOffsetToCharIndex(text: String, byteOffset: Int): Int {
            if (byteOffset <= 0 || text.isEmpty()) return 0
            var bytes = 0
            var index = 0
            while (index < text.length && bytes < byteOffset) {
                val cp = text.codePointAt(index)
                bytes += when {
                    cp <= 0x7F -> 1
                    cp <= 0x7FF -> 2
                    cp <= 0xFFFF -> 3
                    else -> 4
                }
                index += Character.charCount(cp)
            }
            return index.coerceIn(0, text.length)
        }
    }
}
