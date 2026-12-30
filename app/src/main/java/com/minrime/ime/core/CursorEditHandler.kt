package com.minrime.ime.core

import android.view.KeyEvent

/**
 * All 15 keys of the 3x5 Cursor Control panel.
 */
enum class CursorKey {
    SELECT_ALL,
    HOME,
    UP,
    END,
    BACKSPACE,
    SELECT,
    LEFT,
    DOWN,
    RIGHT,
    DEL,
    CUT,
    COPY,
    PASTE,
    TAB,
    BACK,
}

class CursorEditHandler(private val sink: ImeActionSink) {

    /**
     * Executes a 3x5 cursor-panel action and returns the updated selection toggle state.
     */
    fun handle(key: CursorKey, currentlySelecting: Boolean): Boolean {
        val shiftMeta = if (currentlySelecting) KeyEvent.META_SHIFT_ON else 0
        return when (key) {
            CursorKey.SELECT -> !currentlySelecting

            CursorKey.LEFT -> {
                sink.sendKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT, shiftMeta)
                currentlySelecting
            }

            CursorKey.RIGHT -> {
                sink.sendKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, shiftMeta)
                currentlySelecting
            }

            CursorKey.UP -> {
                sink.sendKeyEvent(KeyEvent.KEYCODE_DPAD_UP, shiftMeta)
                currentlySelecting
            }

            CursorKey.DOWN -> {
                sink.sendKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN, shiftMeta)
                currentlySelecting
            }

            CursorKey.HOME -> {
                sink.sendKeyEvent(KeyEvent.KEYCODE_MOVE_HOME, shiftMeta)
                currentlySelecting
            }

            CursorKey.END -> {
                sink.sendKeyEvent(KeyEvent.KEYCODE_MOVE_END, shiftMeta)
                currentlySelecting
            }

            CursorKey.SELECT_ALL -> {
                sink.performContextMenuAction(android.R.id.selectAll)
                false
            }

            CursorKey.COPY -> {
                sink.performContextMenuAction(android.R.id.copy)
                false
            }

            CursorKey.CUT -> {
                sink.performContextMenuAction(android.R.id.cut)
                false
            }

            CursorKey.PASTE -> {
                sink.performContextMenuAction(android.R.id.paste)
                false
            }

            CursorKey.TAB -> {
                sink.sendKeyEvent(KeyEvent.KEYCODE_TAB)
                false
            }

            CursorKey.BACKSPACE -> {
                sink.deleteBackward()
                false
            }

            CursorKey.DEL -> {
                sink.deleteForward()
                false
            }

            CursorKey.BACK -> false
        }
    }

    /**
     * Moves cursor left (steps < 0) or right (steps > 0) for Spacebar horizontal sliding.
     */
    fun moveHorizontal(steps: Int) {
        if (steps == 0) return
        val keyCode = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        val count = kotlin.math.abs(steps)
        repeat(count) {
            sink.sendKeyEvent(keyCode)
        }
    }
}
