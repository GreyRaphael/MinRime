package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.minrime.ime.core.ActivePanel
import com.minrime.ime.core.ImeController
import com.minrime.ime.data.AppContainer
import com.minrime.ime.data.MinRimeSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun KeyboardRoot(
    controller: ImeController,
    container: AppContainer,
    scope: CoroutineScope,
) {
    val uiState by controller.state.collectAsState()
    val settings by container.prefs.settingsFlow.collectAsState(initial = MinRimeSettings())

    MinRimeTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MinRimeColors.BgKeyboard),
        ) {
            ToolbarAndCandidateBar(
                state = uiState,
                onOpenPanel = { panel -> scope.launch { controller.openPanel(panel) } },
                onHideKeyboard = { controller.onHideKeyboard() },
                onSelectCandidate = { idx -> scope.launch { controller.onSelectCandidate(idx) } },
                onLongPressCandidate = { idx, text -> controller.requestDeleteCandidate(idx, text) },
                onConfirmDeleteCandidate = { scope.launch { controller.confirmDeleteCandidate() } },
                onDismissDeleteCandidate = { controller.dismissDeleteCandidate() },
                onToggleExpand = { controller.toggleExpandCandidates() },
            )

            when {
                uiState.candidatesExpanded && uiState.candidates.isNotEmpty() -> {
                    ExpandedCandidatesPanel(
                        candidates = uiState.candidates,
                        heightDp = settings.keyboardHeightDp,
                        onSelect = { idx -> scope.launch { controller.onSelectCandidate(idx) } },
                        onLongPress = { idx, text -> controller.requestDeleteCandidate(idx, text) },
                        onBackspace = { scope.launch { controller.onBackspace() } },
                        onCollapse = { controller.toggleExpandCandidates() },
                    )
                }

                uiState.panel == ActivePanel.QWERTY -> {
                    QwertyKeyboardHost(
                        heightDp = settings.keyboardHeightDp,
                        controller = controller,
                        scope = scope,
                        uiState = uiState,
                    )
                }

                else -> {
                    // Panels implemented in Batches 5 and 6
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(settings.keyboardHeightDp.dp)
                            .background(MinRimeColors.BgKeyboard),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = uiState.panel.name,
                            color = MinRimeColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QwertyKeyboardHost(
    heightDp: Int,
    controller: ImeController,
    scope: CoroutineScope,
    uiState: com.minrime.ime.core.ImeUiState,
) {
    val callbacks = remember(controller, scope) {
        object : QwertyKeyboardView.Callbacks {
            override fun onPrimaryLetter(letter: Char) {
                scope.launch { controller.onPrimaryLetter(letter) }
            }

            override fun onSwipeUpChar(text: String) {
                scope.launch { controller.onSwipeUpChar(text) }
            }

            override fun onMainPunctuation(ch: Char) {
                scope.launch { controller.onMainPunctuation(ch) }
            }

            override fun onShiftTap() {
                controller.onShiftTap()
            }

            override fun onBackspace() {
                scope.launch { controller.onBackspace() }
            }

            override fun onOpenNumber() {
                scope.launch { controller.openPanel(ActivePanel.NUMBER) }
            }

            override fun onOpenSymbol() {
                scope.launch { controller.openPanel(ActivePanel.SYMBOL) }
            }

            override fun onSpace() {
                scope.launch { controller.onSpace() }
            }

            override fun onSpaceSlide(steps: Int) {
                controller.onSpaceSlide(steps)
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
                updateState(uiState.lang, uiState.shift, uiState.enterAction)
            }
        },
        update = { view ->
            view.callbacks = callbacks
            view.updateState(uiState.lang, uiState.shift, uiState.enterAction)
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp),
    )
}
