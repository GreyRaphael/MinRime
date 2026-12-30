package com.minrime.ime.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Maintains the most recent 50 clipboard text entries with deduplication and local persistence.
 */
class ClipboardRepository(private val storeFile: File) {

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private val _history = MutableStateFlow(loadInitial())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    fun record(text: String) {
        if (text.isBlank()) return
        val normalized = if (text.length > MAX_ENTRY_LENGTH) text.take(MAX_ENTRY_LENGTH) else text
        synchronized(lock) {
            val current = _history.value
            if (current.firstOrNull() == normalized) return
            val updated = (listOf(normalized) + current.filterNot { it == normalized })
                .take(MAX_HISTORY_SIZE)
            persistLocked(updated)
        }
    }

    fun deleteAt(index: Int) {
        synchronized(lock) {
            val current = _history.value
            if (index !in current.indices) return
            val updated = current.toMutableList().apply { removeAt(index) }
            persistLocked(updated)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            persistLocked(emptyList())
        }
    }

    private fun loadInitial(): List<String> {
        if (!storeFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(storeFile.readText(Charsets.UTF_8))
                .take(MAX_HISTORY_SIZE)
        }.getOrDefault(emptyList())
    }

    private fun persistLocked(items: List<String>) {
        _history.value = items
        runCatching {
            storeFile.parentFile?.mkdirs()
            storeFile.writeText(json.encodeToString(items), Charsets.UTF_8)
        }
    }

    companion object {
        const val MAX_HISTORY_SIZE = 50
        private const val MAX_ENTRY_LENGTH = 4096
    }
}
