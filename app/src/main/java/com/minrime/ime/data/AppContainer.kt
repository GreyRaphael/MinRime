package com.minrime.ime.data

import android.content.Context
import com.minrime.ime.rime.RimeEngine
import com.minrime.ime.sync.GitHubSyncClient
import java.io.File
import java.util.concurrent.Executors

/**
 * Simple manual dependency holder (no DI framework boilerplate).
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val storageExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MinRime-StorageIO").apply { isDaemon = true }
    }

    val prefs = PrefsRepository(appContext)
    val phrases = PhraseRepository(File(appContext.filesDir, "phrases.json"), storageExecutor)
    val clipboard = ClipboardRepository(File(appContext.filesDir, "clipboard_history.json"), storageExecutor)
    val rimeEngine = RimeEngine(appContext)
    val gitHubSync = GitHubSyncClient()
}
