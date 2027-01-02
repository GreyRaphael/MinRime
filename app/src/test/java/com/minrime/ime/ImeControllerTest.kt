package com.minrime.ime

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import com.minrime.ime.core.ActivePanel
import com.minrime.ime.core.CursorKey
import com.minrime.ime.core.EnterAction
import com.minrime.ime.core.ImeActionSink
import com.minrime.ime.core.ImeController
import com.minrime.ime.core.InputLang
import com.minrime.ime.core.ShiftState
import com.minrime.ime.rime.RimeBackend
import com.minrime.ime.rime.RimeCandidate
import com.minrime.ime.rime.RimeContext
import com.minrime.ime.rime.RimeKeyResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeControllerTest {

    private class FakeSink : ImeActionSink {
        val committed = mutableListOf<String>()
        val keyEvents = mutableListOf<Pair<Int, Int>>()
        val menuActions = mutableListOf<Int>()
        var backwardDeletes = 0
        var forwardDeletes = 0
        var enterActions = mutableListOf<EnterAction>()
        var hiddenCount = 0

        override fun commitText(text: String) { committed += text }
        override fun deleteBackward() { backwardDeletes++ }
        override fun deleteForward() { forwardDeletes++ }
        override fun sendKeyEvent(keyCode: Int, metaState: Int) { keyEvents += keyCode to metaState }
        override fun performContextMenuAction(actionId: Int): Boolean {
            menuActions += actionId
            return true
        }
        override fun performEnterAction(action: EnterAction) { enterActions += action }
        override fun hideKeyboard() { hiddenCount++ }
        override fun showInputMethodPicker() {}
        override fun openSettingsActivity(action: String?) {}
    }

    private class FakeRime(
        override val hasEnglishSchema: Boolean = false,
        override val englishSchemaProvidesSmartSpacing: Boolean = false,
    ) : RimeBackend {
        override var isReady: Boolean = true
        var buffer = StringBuilder()
        var cursorIndex = 0
        var useEnglishSchema = false
        var asciiDirect = false
        val deletedIndices = mutableListOf<Int>()

        override suspend fun processKey(keycode: Int, mask: Int): RimeKeyResult {
            when (keycode) {
                0xff08 -> {
                    if (cursorIndex > 0) {
                        buffer.deleteCharAt(cursorIndex - 1)
                        cursorIndex--
                    }
                }
                0xff51 -> {
                    if (cursorIndex > 0) cursorIndex--
                }
                0xff53 -> {
                    if (cursorIndex < buffer.length) cursorIndex++
                }
                else -> {
                    buffer.insert(cursorIndex, keycode.toChar())
                    cursorIndex++
                }
            }
            return RimeKeyResult(handled = true, context = currentContext())
        }

        override suspend fun selectCandidate(index: Int): RimeKeyResult {
            val chosen = if (buffer.toString() == "nihao" && index == 0) "你好" else buffer.toString()
            buffer.clear()
            cursorIndex = 0
            return RimeKeyResult(handled = true, commitText = chosen, context = RimeContext())
        }

        override suspend fun deleteCandidate(index: Int): RimeContext {
            deletedIndices += index
            return currentContext()
        }

        override suspend fun clearComposition(): RimeContext {
            buffer.clear()
            cursorIndex = 0
            return RimeContext()
        }

        override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {
            this.useEnglishSchema = useEnglishSchema
            this.asciiDirect = asciiDirect
        }

        override suspend fun flushUserData() {
            buffer.clear()
            cursorIndex = 0
        }

        private fun currentContext(): RimeContext {
            if (buffer.isEmpty()) return RimeContext()
            val text = buffer.toString()
            val cands = if (text == "nihao") {
                listOf(RimeCandidate("你好"), RimeCandidate("拟好"))
            } else {
                listOf(RimeCandidate(text))
            }
            val utf8Cursor = text.substring(0, cursorIndex).toByteArray(Charsets.UTF_8).size
            return RimeContext(composing = true, preedit = text, cursorPos = utf8Cursor, candidates = cands)
        }
    }

    @Test
    fun pinyinCompositionAndSpaceCommitsTopCandidate() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        "nihao".forEach { ctrl.onPrimaryLetter(it) }
        assertTrue(ctrl.state.value.composing)
        assertEquals("nihao", ctrl.state.value.preedit)
        assertEquals("你好", ctrl.state.value.candidates.first().text)

        ctrl.onSpace()
        assertFalse(ctrl.state.value.composing)
        assertEquals(listOf("你好"), sink.committed)
    }

    @Test
    fun swipeUpAndMainPunctuationAlwaysOutputHalfWidth() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        "nihao".forEach { ctrl.onPrimaryLetter(it) }
        ctrl.onSwipeUpChar("1")
        ctrl.onMainPunctuation(',')
        ctrl.onMainPunctuation('.')

        assertEquals(listOf("你好", "1", ",", "."), sink.committed)
    }

    @Test
    fun spaceSlideMovesCursorHorizontallyWhenNotComposing() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        ctrl.onSpaceSlide(2)
        ctrl.onSpaceSlide(-1)

        assertEquals(
            listOf(
                KeyEvent.KEYCODE_DPAD_RIGHT to 0,
                KeyEvent.KEYCODE_DPAD_RIGHT to 0,
                KeyEvent.KEYCODE_DPAD_LEFT to 0,
            ),
            sink.keyEvents,
        )
    }

    @Test
    fun cursorPanelSelectToggleAttachesShiftMeta() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        ctrl.onCursorKey(CursorKey.SELECT)
        assertTrue(ctrl.state.value.isSelecting)

        ctrl.onCursorKey(CursorKey.RIGHT)
        ctrl.onCursorKey(CursorKey.END)
        ctrl.onCursorKey(CursorKey.COPY)

        assertFalse(ctrl.state.value.isSelecting)
        assertEquals(
            listOf(
                KeyEvent.KEYCODE_DPAD_RIGHT to KeyEvent.META_SHIFT_ON,
                KeyEvent.KEYCODE_MOVE_END to KeyEvent.META_SHIFT_ON,
            ),
            sink.keyEvents,
        )
        assertEquals(listOf(android.R.id.copy), sink.menuActions)
    }

    @Test
    fun symbolLockControlsAutoReturnToQwerty() = runTest {
        val ctrl = ImeController(FakeRime(), FakeSink())
        ctrl.openPanel(ActivePanel.SYMBOL)
        assertEquals(ActivePanel.SYMBOL, ctrl.state.value.panel)

        ctrl.onSymbolSelected("—")
        assertEquals(ActivePanel.QWERTY, ctrl.state.value.panel)

        ctrl.openPanel(ActivePanel.SYMBOL)
        ctrl.toggleSymbolLock()
        ctrl.onSymbolSelected("@")
        assertEquals(ActivePanel.SYMBOL, ctrl.state.value.panel)
    }

    @Test
    fun shiftShortTapTogglesOnceAndLongPressLocksCaps() = runTest {
        val ctrl = ImeController(FakeRime(), FakeSink())

        ctrl.onShiftTap()
        assertEquals(ShiftState.ONCE, ctrl.state.value.shift)

        // Second short tap cancels ONCE back to OFF.
        ctrl.onShiftTap()
        assertEquals(ShiftState.OFF, ctrl.state.value.shift)

        // Long press locks CAPS_LOCK.
        ctrl.onShiftLongPress()
        assertEquals(ShiftState.CAPS_LOCK, ctrl.state.value.shift)

        // Short tap releases CAPS_LOCK back to OFF.
        ctrl.onShiftTap()
        assertEquals(ShiftState.OFF, ctrl.state.value.shift)
    }

    @Test
    fun editorInfoSwitchesPasswordToEnglishAndNumberTo123() = runTest {
        val ctrl = ImeController(FakeRime(), FakeSink())

        ctrl.onStartInput(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.IME_ACTION_DONE,
        )
        assertEquals(InputLang.ENGLISH, ctrl.state.value.lang)
        assertEquals(EnterAction.DONE, ctrl.state.value.enterAction)

        ctrl.onStartInput(InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_GO)
        assertEquals(ActivePanel.NUMBER, ctrl.state.value.panel)
        assertEquals(EnterAction.GO, ctrl.state.value.enterAction)
    }

    @Test
    fun clearComposingWipesActivePinyinWithoutDeletingCommittedText() = runTest {
        val sink = FakeSink()
        val ctrl = ImeController(FakeRime(), sink)

        ctrl.onPrimaryLetter('n')
        ctrl.onPrimaryLetter('i')
        assertEquals(true, ctrl.state.value.composing)

        ctrl.onClearComposing()
        assertEquals(false, ctrl.state.value.composing)
        assertEquals("", ctrl.state.value.preedit)
        assertEquals(0, sink.backwardDeletes)

        // Calling again when idle must not delete committed text.
        ctrl.onClearComposing()
        assertEquals(0, sink.backwardDeletes)
    }

    @Test
    fun predictionOnlyBarHandlesBackspaceSpacePunctuationAndSelection() = runTest {
        var isComposing = false
        var predictions = emptyList<RimeCandidate>()

        val predictRime = object : RimeBackend {
            override var isReady: Boolean = true
            override suspend fun processKey(keycode: Int, mask: Int): RimeKeyResult {
                if (keycode == 0xff08) {
                    isComposing = false
                    predictions = emptyList()
                    return RimeKeyResult(handled = true, context = RimeContext())
                }
                isComposing = true
                predictions = emptyList()
                return RimeKeyResult(
                    handled = true,
                    context = RimeContext(composing = true, preedit = "jt", candidates = listOf(RimeCandidate("今天"))),
                )
            }

            override suspend fun selectCandidate(index: Int): RimeKeyResult {
                return if (isComposing) {
                    isComposing = false
                    predictions = listOf(RimeCandidate("晚上"), RimeCandidate("天气"))
                    // Simulate Wanxiang user_predict_post injecting Segment(0,0): composing=false, candidates non-empty.
                    RimeKeyResult(
                        handled = true,
                        commitText = "今天",
                        context = RimeContext(composing = false, preedit = "", candidates = predictions),
                    )
                } else {
                    val chosen = predictions.getOrNull(index)?.text
                    predictions = emptyList()
                    RimeKeyResult(handled = chosen != null, commitText = chosen, context = RimeContext())
                }
            }

            override suspend fun deleteCandidate(index: Int): RimeContext = RimeContext()
            override suspend fun clearComposition(): RimeContext {
                isComposing = false
                predictions = emptyList()
                return RimeContext()
            }
            override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {}
            override suspend fun flushUserData() {}
        }

        val sink = FakeSink()
        val ctrl = ImeController(predictRime, sink)

        // 1. Trigger prediction bar after selecting "今天".
        ctrl.onPrimaryLetter('j')
        ctrl.onSelectCandidate(0)
        assertFalse(ctrl.state.value.composing)
        assertEquals(2, ctrl.state.value.candidates.size)

        // 2. Backspace dismisses prediction bar without deleting committed text.
        ctrl.onBackspace()
        assertTrue(ctrl.state.value.candidates.isEmpty())
        assertEquals(0, sink.backwardDeletes)

        // 3. Space dismisses prediction bar and inserts normal space.
        ctrl.onPrimaryLetter('j')
        ctrl.onSelectCandidate(0)
        assertEquals(2, ctrl.state.value.candidates.size)
        ctrl.onSpace()
        assertTrue(ctrl.state.value.candidates.isEmpty())
        assertEquals(" ", sink.committed.last())

        // 4. Punctuation clears prediction bar before committing comma.
        ctrl.onPrimaryLetter('j')
        ctrl.onSelectCandidate(0)
        ctrl.onMainPunctuation(',')
        assertTrue(ctrl.state.value.candidates.isEmpty())
        assertEquals(",", sink.committed.last())

        // 5. Tapping a prediction candidate commits it directly.
        ctrl.onPrimaryLetter('j')
        ctrl.onSelectCandidate(0)
        ctrl.onSelectCandidate(0)
        assertEquals("晚上", sink.committed.last())
        assertTrue(ctrl.state.value.candidates.isEmpty())
    }

    @Test
    fun englishCandidatesDefaultOffAndUseRimeSchemaWhenEnabledWithPasswordBypass() = runTest {
        val rime = FakeRime(hasEnglishSchema = true, englishSchemaProvidesSmartSpacing = false)
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        // Default is OFF -> switching to English uses direct ASCII even when an English schema exists.
        ctrl.onStartInput(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_NONE)
        ctrl.onToggleLanguage()
        assertEquals(InputLang.ENGLISH, ctrl.state.value.lang)
        assertFalse(rime.useEnglishSchema)
        assertTrue(rime.asciiDirect)
        ctrl.onPrimaryLetter('a')
        assertEquals(listOf("a"), sink.committed)
        assertFalse(ctrl.state.value.composing)

        // Enable English candidates -> switches into English Rime schema.
        ctrl.setEnglishCandidatesEnabled(true)
        assertTrue(rime.useEnglishSchema)
        assertFalse(rime.asciiDirect)

        ctrl.onPrimaryLetter('h')
        ctrl.onPrimaryLetter('i')
        assertTrue(ctrl.state.value.composing)
        assertEquals("hi", ctrl.state.value.preedit)

        // Space commits candidate + trailing space for non-smart-spacing schemas (melt_eng).
        ctrl.onSpace()
        assertEquals(listOf("a", "hi", " "), sink.committed)

        // Turning English candidates OFF immediately switches back to direct ASCII.
        ctrl.setEnglishCandidatesEnabled(false)
        assertFalse(rime.useEnglishSchema)
        assertTrue(rime.asciiDirect)
        ctrl.onPrimaryLetter('x')
        assertEquals("x", sink.committed.last())
        assertFalse(ctrl.state.value.composing)

        // Re-enable English candidates, then focus a password field -> must stay direct ASCII!
        ctrl.setEnglishCandidatesEnabled(true)
        ctrl.onStartInput(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.IME_ACTION_DONE,
        )
        assertFalse(rime.useEnglishSchema)
        assertTrue(rime.asciiDirect)
        ctrl.onPrimaryLetter('p')
        assertEquals("p", sink.committed.last())
        assertFalse(ctrl.state.value.composing)
    }

    @Test
    fun wanxiangSmartSpacingEnglishSchemaDoesNotDoubleAppendSpace() = runTest {
        val rime = FakeRime(hasEnglishSchema = true, englishSchemaProvidesSmartSpacing = true)
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        ctrl.setEnglishCandidatesEnabled(true)
        ctrl.onStartInput(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_NONE)
        ctrl.onToggleLanguage()
        ctrl.onPrimaryLetter('h')
        ctrl.onSpace()

        // Smart-spacing schema manages its own leading spacing, so no extra trailing " " is appended.
        assertEquals(listOf("h"), sink.committed)
    }

    @Test
    fun neverCallsSetComposingTextAndAllowsVisiblePasswordPinyinForRemoteDesktopCompat() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        // Editors like RustDesk/Flutter/terminals may send TYPE_TEXT_VARIATION_VISIBLE_PASSWORD.
        ctrl.onStartInput(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            EditorInfo.IME_ACTION_NONE,
        )
        assertEquals(InputLang.PINYIN, ctrl.state.value.lang)

        // Typing pinyin keeps preedit internal; only final selection commits via commitText().
        "nihao".forEach { ctrl.onPrimaryLetter(it) }
        assertTrue(sink.committed.isEmpty())
        assertEquals("nihao", ctrl.state.value.preedit)

        ctrl.onSelectCandidate(0)
        assertEquals(listOf("你好"), sink.committed)

        // Tapping preedit pill commits raw letters without Rime syllable spaces.
        val spacedRime = object : RimeBackend by rime {
            override suspend fun processKey(keycode: Int, mask: Int): RimeKeyResult {
                return RimeKeyResult(
                    handled = true,
                    context = RimeContext(composing = true, preedit = "gi t hu b", candidates = listOf(RimeCandidate("给"))),
                )
            }
        }
        val ctrl2 = ImeController(spacedRime, sink)
        ctrl2.onPrimaryLetter('g')
        ctrl2.onCommitRawPreedit()
        assertEquals("github", sink.committed.last())
        assertFalse(ctrl2.state.value.composing)
    }

    @Test
    fun swipeUpApostropheActsAsPinyinDelimiterWhileComposingAndQuotesWhenIdle() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        // When idle, swipe-up "'" commits literal single quote directly.
        assertTrue(ctrl.onSwipeUpChar("'"))
        assertEquals(listOf("'"), sink.committed)

        // While composing Pinyin (e.g. xi'an), swipe-up "'" feeds Rime as syllable delimiter.
        ctrl.onPrimaryLetter('x')
        ctrl.onPrimaryLetter('i')
        assertFalse(ctrl.onSwipeUpChar("'"))
        ctrl.onPrimaryLetter('a')
        ctrl.onPrimaryLetter('n')
        assertTrue(ctrl.state.value.composing)
        assertEquals("xi'an", ctrl.state.value.preedit)
        assertEquals(listOf("'"), sink.committed)
    }

    @Test
    fun swipeUpPairedParenthesesCommitsPairAndMovesCursorInside() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        "nihao".forEach { ctrl.onPrimaryLetter(it) }
        assertTrue(ctrl.onSwipeUpChar("()"))

        assertEquals(listOf("你好", "()"), sink.committed)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT to 0), sink.keyEvents)
        assertFalse(ctrl.state.value.composing)
    }

    @Test
    fun symbolPanelPairedBracketsMoveCursorInsideWhileSingleSymbolsDoNot() = runTest {
        val sink = FakeSink()
        val ctrl = ImeController(FakeRime(), sink)

        ctrl.openPanel(ActivePanel.SYMBOL)
        ctrl.onSymbolSelected("【】")
        assertEquals(listOf("【】"), sink.committed)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT to 0), sink.keyEvents)

        ctrl.openPanel(ActivePanel.SYMBOL)
        ctrl.onSymbolSelected("—")
        assertEquals(listOf("【】", "—"), sink.committed)
        assertEquals(1, sink.keyEvents.size)
    }

    @Test
    fun concurrentRapidKeystrokesSerializeShiftOnceWithoutDoubleUppercase() = runTest {
        val slowRime = object : RimeBackend {
            override val isReady: Boolean = true
            val received = mutableListOf<Char>()
            override suspend fun processKey(keycode: Int, mask: Int): RimeKeyResult {
                yield()
                received += keycode.toChar()
                return RimeKeyResult(handled = false)
            }
            override suspend fun selectCandidate(index: Int) = RimeKeyResult(handled = false)
            override suspend fun deleteCandidate(index: Int) = RimeContext()
            override suspend fun clearComposition() = RimeContext()
            override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {}
            override suspend fun flushUserData() {}
        }
        val sink = FakeSink()
        val ctrl = ImeController(slowRime, sink)

        ctrl.onShiftTap()
        val first = launch { ctrl.onPrimaryLetter('a') }
        val second = launch { ctrl.onPrimaryLetter('b') }
        first.join()
        second.join()

        assertEquals(listOf('A', 'b'), slowRime.received)
        assertEquals(listOf("A", "b"), sink.committed)
        assertEquals(ShiftState.OFF, ctrl.state.value.shift)
    }

    @Test
    fun toggleExpandCandidatesFetchesExpandedBatchOnDemand() = runTest {
        var lastFetchedLimit = 0
        val pagedRime = object : RimeBackend {
            override val isReady: Boolean = true
            override suspend fun processKey(keycode: Int, mask: Int) = RimeKeyResult(
                handled = true,
                context = RimeContext(
                    composing = true,
                    preedit = "a",
                    candidates = (1..24).map { RimeCandidate("词$it") },
                ),
            )
            override suspend fun fetchCandidates(maxCandidates: Int): RimeContext {
                lastFetchedLimit = maxCandidates
                return RimeContext(
                    composing = true,
                    preedit = "a",
                    candidates = (1..maxCandidates).map { RimeCandidate("词$it") },
                )
            }
            override suspend fun selectCandidate(index: Int) = RimeKeyResult(handled = false)
            override suspend fun deleteCandidate(index: Int) = RimeContext()
            override suspend fun clearComposition() = RimeContext()
            override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {}
            override suspend fun flushUserData() {}
        }

        val ctrl = ImeController(pagedRime, FakeSink())
        ctrl.onPrimaryLetter('a')
        assertEquals(24, ctrl.state.value.candidates.size)
        assertEquals(0, lastFetchedLimit)

        // Expanding triggers on-demand 80-candidate fetch.
        ctrl.toggleExpandCandidates()
        assertTrue(ctrl.state.value.candidatesExpanded)
        assertEquals(80, lastFetchedLimit)
        assertEquals(80, ctrl.state.value.candidates.size)

        // Collapsing does not trigger an extra Rime fetch.
        lastFetchedLimit = 0
        ctrl.toggleExpandCandidates()
        assertFalse(ctrl.state.value.candidatesExpanded)
        assertEquals(0, lastFetchedLimit)
    }

    @Test
    fun spaceSlideWhileComposingMovesRimeCursorAndEditsMidPinyin() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        // Mistype "womne" instead of "women".
        "womne".forEach { ctrl.onPrimaryLetter(it) }
        assertEquals("womne", ctrl.state.value.preedit)
        assertEquals(5, ctrl.state.value.preeditCursorPos)

        // Slide left 1 step (between 'n' and 'e'), delete 'n', slide right 1, insert 'n' -> "women".
        ctrl.onSpaceSlide(-1)
        assertEquals(4, ctrl.state.value.preeditCursorPos)
        assertTrue(sink.keyEvents.isEmpty())

        ctrl.onBackspace()
        assertEquals("wome", ctrl.state.value.preedit)
        assertEquals(3, ctrl.state.value.preeditCursorPos)

        ctrl.onSpaceSlide(1)
        assertEquals(4, ctrl.state.value.preeditCursorPos)
        ctrl.onPrimaryLetter('n')
        assertEquals("women", ctrl.state.value.preedit)
        assertEquals(5, ctrl.state.value.preeditCursorPos)
        assertTrue(sink.keyEvents.isEmpty())
    }

    @Test
    fun utf8ByteOffsetToCharIndexHandlesAsciiCjkAndEmoji() {
        assertEquals(0, ImeController.utf8ByteOffsetToCharIndex("abc", 0))
        assertEquals(2, ImeController.utf8ByteOffsetToCharIndex("abc", 2))
        assertEquals(3, ImeController.utf8ByteOffsetToCharIndex("abc", 99))
        assertEquals(0, ImeController.utf8ByteOffsetToCharIndex("abc", -3))

        // Confirmed Chinese prefix ("我们" = 6 UTF-8 bytes, 2 UTF-16 chars) + "quchifan"
        val mixed = "我们quchifan"
        assertEquals(2, ImeController.utf8ByteOffsetToCharIndex(mixed, 6))
        assertEquals(4, ImeController.utf8ByteOffsetToCharIndex(mixed, 8))
        assertEquals(mixed.length, ImeController.utf8ByteOffsetToCharIndex(mixed, mixed.toByteArray().size))

        // 4-byte emoji (2 UTF-16 chars) + "a"
        val withEmoji = "😄a"
        assertEquals(2, ImeController.utf8ByteOffsetToCharIndex(withEmoji, 4))
        assertEquals(3, ImeController.utf8ByteOffsetToCharIndex(withEmoji, 5))
    }

    @Test
    fun expandedCandidatesSupportDynamicPagingAndSingleCharPrefetch() = runTest {
        val allCandidates = (1..200).map { i ->
            if (i <= 90) RimeCandidate("词语$i") else RimeCandidate(Char(0x4E00 + (i - 90)).toString())
        }
        val fetchedLimits = mutableListOf<Int>()
        val bigRime = object : RimeBackend {
            override val isReady: Boolean = true
            override suspend fun processKey(keycode: Int, mask: Int) = RimeKeyResult(
                handled = true,
                context = RimeContext(
                    composing = true,
                    preedit = "yi",
                    candidates = allCandidates.take(24),
                ),
            )
            override suspend fun fetchCandidates(maxCandidates: Int): RimeContext {
                fetchedLimits += maxCandidates
                return RimeContext(
                    composing = true,
                    preedit = "yi",
                    candidates = allCandidates.take(maxCandidates),
                )
            }
            override suspend fun selectCandidate(index: Int) = RimeKeyResult(handled = false)
            override suspend fun deleteCandidate(index: Int) = RimeContext()
            override suspend fun clearComposition() = RimeContext()
            override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {}
            override suspend fun flushUserData() {}
        }

        val ctrl = ImeController(bigRime, FakeSink())
        ctrl.onPrimaryLetter('y')
        ctrl.toggleExpandCandidates()
        assertEquals(80, ctrl.state.value.candidates.size)
        assertTrue(ctrl.state.value.canLoadMoreCandidates)

        // Turning on single-char filter when first 80 are all multi-char prefetches 240 immediately.
        ctrl.toggleSingleCharOnly()
        assertTrue(ctrl.state.value.singleCharOnly)
        assertEquals(200, ctrl.state.value.candidates.size)
        assertFalse(ctrl.state.value.canLoadMoreCandidates)
        assertEquals(listOf(80, 240), fetchedLimits)

        // Surrogate-pair Extension-B char counts as 1 codepoint; 2-char word counts as false.
        assertTrue(ImeController.isSingleCodePoint("中"))
        assertTrue(ImeController.isSingleCodePoint("\uD840\uDC00"))
        assertFalse(ImeController.isSingleCodePoint("你好"))
        assertFalse(ImeController.isSingleCodePoint(""))

        // Collapsing resets single-char filter.
        ctrl.toggleExpandCandidates()
        assertFalse(ctrl.state.value.candidatesExpanded)
        assertFalse(ctrl.state.value.singleCharOnly)
    }

    @Test
    fun loadMoreCandidatesPagesUntilExhausted() = runTest {
        val total = 150
        val pagedRime = object : RimeBackend {
            override val isReady: Boolean = true
            override suspend fun processKey(keycode: Int, mask: Int) = RimeKeyResult(
                handled = true,
                context = RimeContext(
                    composing = true,
                    preedit = "ji",
                    candidates = (1..24).map { RimeCandidate("字$it") },
                ),
            )
            override suspend fun fetchCandidates(maxCandidates: Int): RimeContext {
                val count = minOf(maxCandidates, total)
                return RimeContext(
                    composing = true,
                    preedit = "ji",
                    candidates = (1..count).map { RimeCandidate("字$it") },
                )
            }
            override suspend fun selectCandidate(index: Int) = RimeKeyResult(handled = false)
            override suspend fun deleteCandidate(index: Int) = RimeContext()
            override suspend fun clearComposition() = RimeContext()
            override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {}
            override suspend fun flushUserData() {}
        }

        val ctrl = ImeController(pagedRime, FakeSink())
        ctrl.onPrimaryLetter('j')
        ctrl.toggleExpandCandidates()
        assertEquals(80, ctrl.state.value.candidates.size)
        assertTrue(ctrl.state.value.canLoadMoreCandidates)

        ctrl.loadMoreCandidates()
        assertEquals(150, ctrl.state.value.candidates.size)
        assertFalse(ctrl.state.value.canLoadMoreCandidates)
    }

    @Test
    fun symbolSwipeUpSendsBacktickToRimeForAuxiliaryAndReverseLookup() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        // Idle -> backtick enters reverse lookup (e.g. wanxiang `huohuohuo).
        ctrl.onSymbolSwipeUp()
        assertTrue(ctrl.state.value.composing)
        assertEquals("`", ctrl.state.value.preedit)
        assertTrue(sink.committed.isEmpty())

        // Composing pinyin -> backtick appends auxiliary lookup delimiter (e.g. yi`huo).
        ctrl.onClearComposing()
        "yi".forEach { ctrl.onPrimaryLetter(it) }
        ctrl.onSymbolSwipeUp()
        "huo".forEach { ctrl.onPrimaryLetter(it) }
        assertEquals("yi`huo", ctrl.state.value.preedit)

        // If Rime rejects backtick (unhandled, not composing), falls back to literal '`'.
        val rejectingRime = object : RimeBackend {
            override val isReady: Boolean = true
            override suspend fun processKey(keycode: Int, mask: Int) = RimeKeyResult(handled = false)
            override suspend fun selectCandidate(index: Int) = RimeKeyResult(handled = false)
            override suspend fun deleteCandidate(index: Int) = RimeContext()
            override suspend fun clearComposition() = RimeContext()
            override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {}
            override suspend fun flushUserData() {}
        }
        val fallbackSink = FakeSink()
        val fallbackCtrl = ImeController(rejectingRime, fallbackSink)
        fallbackCtrl.onSymbolSwipeUp()
        assertEquals(listOf("`"), fallbackSink.committed)
    }

    @Test
    fun specialPrefixCompositionsPassDigitsOperatorsAndDotToRime() = runTest {
        val rime = FakeRime()
        val sink = FakeSink()
        val ctrl = ImeController(rime, sink)

        // R123.5 (money conversion across wanxiang / rime-ice / rime-frost)
        ctrl.onShiftTap()
        ctrl.onPrimaryLetter('r')
        assertFalse(ctrl.onSwipeUpChar("1"))
        assertFalse(ctrl.onSwipeUpChar("2"))
        assertFalse(ctrl.onSwipeUpChar("3"))
        ctrl.onMainPunctuation('.')
        assertFalse(ctrl.onSwipeUpChar("5"))
        assertEquals("R123.5", ctrl.state.value.preedit)
        assertTrue(sink.committed.isEmpty())

        // V(1+2) (calculator with paired parentheses placing Rime cursor inside)
        ctrl.onClearComposing()
        ctrl.onShiftTap()
        ctrl.onPrimaryLetter('v')
        assertFalse(ctrl.onSwipeUpChar("()"))
        assertEquals("V()", ctrl.state.value.preedit)
        assertEquals(2, ctrl.state.value.preeditCursorPos)
        assertFalse(ctrl.onSwipeUpChar("1"))
        assertFalse(ctrl.onSwipeUpChar("+"))
        assertFalse(ctrl.onSwipeUpChar("2"))
        assertEquals("V(1+2)", ctrl.state.value.preedit)

        // cC12+34 (rime-ice calculator prefix)
        ctrl.onClearComposing()
        ctrl.onPrimaryLetter('c')
        ctrl.onShiftTap()
        ctrl.onPrimaryLetter('c')
        assertFalse(ctrl.onSwipeUpChar("1"))
        assertFalse(ctrl.onSwipeUpChar("+"))
        assertFalse(ctrl.onSwipeUpChar("2"))
        assertEquals("cC1+2", ctrl.state.value.preedit)

        // Normal lowercase pinyin still commits immediately on swipe-up digit / dot.
        ctrl.onClearComposing()
        "nihao".forEach { ctrl.onPrimaryLetter(it) }
        assertTrue(ctrl.onSwipeUpChar("1"))
        assertEquals(listOf("你好", "1"), sink.committed)
    }

    @Test
    fun rejectedSpecialPrefixSymbolFallsBackToDirectCommit() = runTest {
        val selectiveRime = object : RimeBackend {
            override val isReady: Boolean = true
            private var text = ""
            override suspend fun processKey(keycode: Int, mask: Int): RimeKeyResult {
                val ch = keycode.toChar()
                if (ch == ',') {
                    // Reject comma while keeping existing composition intact.
                    return RimeKeyResult(
                        handled = false,
                        context = RimeContext(composing = true, preedit = text, candidates = listOf(RimeCandidate("壹拾贰"))),
                    )
                }
                text += ch
                return RimeKeyResult(
                    handled = true,
                    context = RimeContext(composing = true, preedit = text, candidates = listOf(RimeCandidate("壹拾贰"))),
                )
            }
            override suspend fun selectCandidate(index: Int): RimeKeyResult {
                text = ""
                return RimeKeyResult(handled = true, commitText = "壹拾贰", context = RimeContext())
            }
            override suspend fun deleteCandidate(index: Int) = RimeContext()
            override suspend fun clearComposition(): RimeContext {
                text = ""
                return RimeContext()
            }
            override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {}
            override suspend fun flushUserData() {}
        }

        val sink = FakeSink()
        val ctrl = ImeController(selectiveRime, sink)
        ctrl.onShiftTap()
        ctrl.onPrimaryLetter('r')
        ctrl.onSwipeUpChar("1")
        ctrl.onSwipeUpChar("2")
        ctrl.onMainPunctuation(',')
        assertEquals(listOf("壹拾贰", ","), sink.committed)
        assertFalse(ctrl.state.value.composing)
    }
}
