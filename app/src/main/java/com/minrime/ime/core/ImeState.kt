package com.minrime.ime.core

import com.minrime.ime.rime.RimeCandidate

enum class ActivePanel {
    QWERTY,
    NUMBER,
    SYMBOL,
    CURSOR,
    EMOJI,
    PHRASE,
    CLIPBOARD,
    SETTINGS,
}

enum class ShiftState {
    OFF,
    ONCE,
    CAPS_LOCK,
}

enum class InputLang {
    PINYIN,
    ENGLISH,
}

enum class EnterAction {
    DEFAULT,
    GO,
    SEARCH,
    SEND,
    NEXT,
    DONE,
}

data class PendingCandidateDelete(
    val index: Int,
    val text: String,
)

data class ImeUiState(
    val panel: ActivePanel = ActivePanel.QWERTY,
    val lang: InputLang = InputLang.PINYIN,
    val shift: ShiftState = ShiftState.OFF,
    val enterAction: EnterAction = EnterAction.DEFAULT,
    val composing: Boolean = false,
    val preedit: String = "",
    val preeditCursorPos: Int = 0,
    val candidates: List<RimeCandidate> = emptyList(),
    val candidatesExpanded: Boolean = false,
    val singleCharOnly: Boolean = false,
    val canLoadMoreCandidates: Boolean = false,
    val isSelecting: Boolean = false,
    val symbolLocked: Boolean = false,
    val pendingDelete: PendingCandidateDelete? = null,
)
