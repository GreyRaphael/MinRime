package com.minrime.ime.core

/**
 * Abstraction over Android InputConnection and InputMethodService actions
 * so ImeController and CursorEditHandler remain pure, testable Kotlin.
 */
interface ImeActionSink {
    fun commitText(text: String)
    fun setComposingText(text: String)
    fun finishComposingText()
    fun deleteBackward()
    fun deleteForward()
    fun sendKeyEvent(keyCode: Int, metaState: Int = 0)
    fun performContextMenuAction(actionId: Int): Boolean
    fun performEnterAction(action: EnterAction)
    fun hideKeyboard()
    fun showInputMethodPicker()
    fun openSettingsActivity(action: String? = null)
}
