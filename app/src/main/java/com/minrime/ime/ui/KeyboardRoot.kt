package com.minrime.ime.ui

import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.minrime.ime.core.ActivePanel
import com.minrime.ime.core.ImeController
import com.minrime.ime.core.ImeUiState
import com.minrime.ime.data.AppContainer
import com.minrime.ime.data.MinRimeSettings
import com.minrime.ime.data.PreeditPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun KeyboardRoot(
    controller: ImeController,
    container: AppContainer,
    scope: CoroutineScope,
    bottomInsetPxFlow: StateFlow<Int>,
    onKeyboardBodyBoundsChanged: (AndroidRect) -> Unit = {},
    onPreeditTabBoundsChanged: (AndroidRect) -> Unit = {},
) {
    val uiState by controller.state.collectAsState()
    val settings by container.prefs.settingsFlow.collectAsState(initial = MinRimeSettings())
    val bottomInsetPx by bottomInsetPxFlow.collectAsState()
    val bottomInsetDp = with(LocalDensity.current) { bottomInsetPx.toDp() }
    var liveKeyboardHeightDp by remember(settings.keyboardHeightDp) {
        mutableIntStateOf(settings.keyboardHeightDp)
    }

    val showFloatingEarTab = uiState.composing &&
        uiState.preedit.isNotEmpty() &&
        uiState.pendingDelete == null &&
        settings.preeditPosition == PreeditPosition.TOP_BAR

    LaunchedEffect(showFloatingEarTab) {
        if (!showFloatingEarTab) {
            onPreeditTabBoundsChanged(AndroidRect())
        }
    }

    MinRimeTheme {
        // Outer Column stays transparent so the area to the right of the floating preedit ear-tab
        // shows the underlying app cleanly with touch pass-through.
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showFloatingEarTab) {
                FloatingPreeditEarTab(
                    preedit = uiState.preedit,
                    cursorPos = uiState.preeditCursorPos,
                    onClick = { scope.launch { controller.onCommitRawPreedit() } },
                    onBoundsChanged = onPreeditTabBoundsChanged,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MinRimeColors.BgKeyboard)
                    .onGloballyPositioned { coords ->
                        val r = coords.boundsInWindow()
                        onKeyboardBodyBoundsChanged(
                            AndroidRect(
                                r.left.roundToInt(),
                                r.top.roundToInt(),
                                r.right.roundToInt(),
                                r.bottom.roundToInt(),
                            ),
                        )
                    },
            ) {
                ToolbarAndCandidateBar(
                    state = uiState,
                    preeditPosition = settings.preeditPosition,
                    onOpenPanel = { panel -> scope.launch { controller.openPanel(panel) } },
                    onHideKeyboard = { controller.onHideKeyboard() },
                    onSelectCandidate = { idx -> scope.launch { controller.onSelectCandidate(idx) } },
                    onLongPressCandidate = { idx, text -> controller.requestDeleteCandidate(idx, text) },
                    onConfirmDeleteCandidate = { scope.launch { controller.confirmDeleteCandidate() } },
                    onDismissDeleteCandidate = { controller.dismissDeleteCandidate() },
                    onCommitRawPreedit = { scope.launch { controller.onCommitRawPreedit() } },
                    onToggleExpand = { scope.launch { controller.toggleExpandCandidates() } },
                )

            when {
                uiState.candidatesExpanded && uiState.candidates.isNotEmpty() -> {
                    ExpandedCandidatesPanel(
                        candidates = uiState.candidates,
                        heightDp = settings.keyboardHeightDp,
                        singleCharOnly = uiState.singleCharOnly,
                        canLoadMore = uiState.canLoadMoreCandidates,
                        onSelect = { idx -> scope.launch { controller.onSelectCandidate(idx) } },
                        onLongPress = { idx, text -> controller.requestDeleteCandidate(idx, text) },
                        onToggleSingleChar = { scope.launch { controller.toggleSingleCharOnly() } },
                        onLoadMore = { scope.launch { controller.loadMoreCandidates() } },
                        onBackspace = { scope.launch { controller.onBackspace() } },
                        onCollapse = { scope.launch { controller.toggleExpandCandidates() } },
                    )
                }

                uiState.panel == ActivePanel.QWERTY -> {
                    QwertyKeyboardHost(
                        heightDp = settings.keyboardHeightDp,
                        swipeBackspaceClearEnabled = settings.swipeBackspaceClearEnabled,
                        controller = controller,
                        container = container,
                        scope = scope,
                        uiState = uiState,
                    )
                }

                uiState.panel == ActivePanel.NUMBER -> {
                    NumberPanel(
                        heightDp = settings.keyboardHeightDp,
                        enterAction = uiState.enterAction,
                        onCommit = { text ->
                            controller.onDirectCommit(text)
                            if (text.none { it.isDigit() }) {
                                scope.launch { container.prefs.recordSymbolUsage(text) }
                            }
                        },
                        onBackspace = { scope.launch { controller.onBackspace() } },
                        onSpace = { scope.launch { controller.onSpace() } },
                        onEnter = { scope.launch { controller.onEnter() } },
                        onBack = { controller.backToQwerty() },
                    )
                }

                uiState.panel == ActivePanel.SYMBOL -> {
                    SymbolPanel(
                        heightDp = settings.keyboardHeightDp,
                        locked = uiState.symbolLocked,
                        commonSymbols = settings.frequentSymbols,
                        onSelectSymbol = { sym ->
                            controller.onSymbolSelected(sym)
                            scope.launch { container.prefs.recordSymbolUsage(sym) }
                        },
                        onToggleLock = { controller.toggleSymbolLock() },
                        onBack = { controller.backToQwerty() },
                    )
                }

                uiState.panel == ActivePanel.CURSOR -> {
                    CursorControlPanel(
                        heightDp = settings.keyboardHeightDp,
                        isSelecting = uiState.isSelecting,
                        onCursorKey = { key -> controller.onCursorKey(key) },
                    )
                }

                uiState.panel == ActivePanel.PHRASE -> {
                    val phrases by container.phrases.phrases.collectAsState()
                    PhrasePanel(
                        heightDp = settings.keyboardHeightDp,
                        phrases = phrases,
                        onSelectPhrase = { phrase -> controller.onDirectCommit(phrase) },
                        onDeletePhrase = { idx -> container.phrases.deleteAt(idx) },
                        onOpenAddPhrase = {
                            controller.onOpenFullSettings(SettingsActivity.ACTION_MANAGE_PHRASES)
                        },
                        onBack = { controller.backToQwerty() },
                    )
                }

                uiState.panel == ActivePanel.CLIPBOARD -> {
                    val clipboardItems by container.clipboard.history.collectAsState()
                    ClipboardPanel(
                        heightDp = settings.keyboardHeightDp,
                        items = clipboardItems,
                        onSelectItem = { text -> controller.onDirectCommit(text) },
                        onDeleteItem = { idx -> container.clipboard.deleteAt(idx) },
                        onClearAll = { container.clipboard.clearAll() },
                        onBack = { controller.backToQwerty() },
                    )
                }

                uiState.panel == ActivePanel.EMOJI -> {
                    EmojiPanel(
                        heightDp = settings.keyboardHeightDp,
                        frequentEmojis = settings.frequentEmojis,
                        onSelectEmoji = { emoji ->
                            controller.onDirectCommit(emoji)
                            scope.launch { container.prefs.recordEmojiUsage(emoji) }
                        },
                        onBackspace = { scope.launch { controller.onBackspace() } },
                        onBack = { controller.backToQwerty() },
                    )
                }

                uiState.panel == ActivePanel.SETTINGS -> {
                    val rimeStatus by container.rimeEngine.status.collectAsState()
                    QuickSettingsPanel(
                        heightDp = liveKeyboardHeightDp,
                        settings = settings,
                        rimeStatus = rimeStatus,
                        onHeightPreview = { dp -> liveKeyboardHeightDp = dp },
                        onHeightCommit = { dp ->
                            if (dp != settings.keyboardHeightDp) {
                                scope.launch { container.prefs.setKeyboardHeightDp(dp) }
                            }
                        },
                        onToggleFuzzy = { enabled ->
                            scope.launch {
                                container.prefs.setFuzzyEnabled(enabled)
                                container.rimeEngine.applyFuzzyPinyin(
                                    settings.fuzzyPinyin.copy(enabled = enabled),
                                )
                            }
                        },
                        onImportDictionary = {
                            controller.onOpenFullSettings(SettingsActivity.ACTION_IMPORT_DICT)
                        },
                        onSwitchSystemIme = { controller.onSwitchSystemIme() },
                        onRedeploy = { scope.launch { container.rimeEngine.deploy() } },
                        onOpenFullSettings = { controller.onOpenFullSettings() },
                        onBack = { controller.backToQwerty() },
                    )
                }
            }

            if (bottomInsetDp > 0.dp) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(bottomInsetDp)
                        .background(MinRimeColors.BgKeyboard),
                )
            }
            }
        }
    }
}

@Composable
private fun QwertyKeyboardHost(
    heightDp: Int,
    swipeBackspaceClearEnabled: Boolean,
    controller: ImeController,
    container: AppContainer,
    scope: CoroutineScope,
    uiState: ImeUiState,
) {
    val callbacks = remember(controller, container, scope) {
        object : QwertyKeyboardView.Callbacks {
            override fun onPrimaryLetter(letter: Char) {
                scope.launch { controller.onPrimaryLetter(letter) }
            }

            override fun onSwipeUpChar(text: String) {
                scope.launch {
                    val committedAsSymbol = controller.onSwipeUpChar(text)
                    if (committedAsSymbol && text.none { it.isDigit() }) {
                        container.prefs.recordSymbolUsage(text)
                    }
                }
            }

            override fun onMainPunctuation(ch: Char) {
                scope.launch { controller.onMainPunctuation(ch) }
            }

            override fun onShiftTap() {
                controller.onShiftTap()
            }

            override fun onShiftLongPress() {
                controller.onShiftLongPress()
            }

            override fun onBackspace() {
                scope.launch { controller.onBackspace() }
            }

            override fun onClearComposing() {
                scope.launch { controller.onClearComposing() }
            }

            override fun onOpenNumber() {
                scope.launch { controller.openPanel(ActivePanel.NUMBER) }
            }

            override fun onOpenSymbol() {
                scope.launch { controller.openPanel(ActivePanel.SYMBOL) }
            }

            override fun onBacktickLookup() {
                scope.launch { controller.onBacktickLookup() }
            }

            override fun onSpace() {
                scope.launch { controller.onSpace() }
            }

            override fun onSpaceSlide(steps: Int) {
                scope.launch { controller.onSpaceSlide(steps) }
            }

            override fun onToggleLanguage() {
                scope.launch { controller.onToggleLanguage() }
            }

            override fun onEnter() {
                scope.launch { controller.onEnter() }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            QwertyKeyboardView(ctx).apply {
                this.callbacks = callbacks
                updateState(uiState.lang, uiState.shift, uiState.enterAction, swipeBackspaceClearEnabled)
            }
        },
        update = { view ->
            view.callbacks = callbacks
            view.updateState(uiState.lang, uiState.shift, uiState.enterAction, swipeBackspaceClearEnabled)
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clipToBounds(),
    )
}
