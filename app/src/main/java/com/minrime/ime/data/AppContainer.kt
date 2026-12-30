package com.minrime.ime.data

import android.content.Context
import com.minrime.ime.rime.RimeEngine
import java.io.File

/**
 * Simple manual dependency holder (no DI framework boilerplate).
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val prefs = PrefsRepository(appContext)
    val phrases = PhraseRepository(File(appContext.filesDir, "phrases.json"))
    val clipboard = ClipboardRepository(File(appContext.filesDir, "clipboard_history.json"))
    val rimeEngine = RimeEngine(appContext)
}
