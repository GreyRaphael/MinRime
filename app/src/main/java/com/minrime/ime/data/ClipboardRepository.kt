package com.minrime.ime.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Maintains the most recent 50 clipboard text entries with deduplication and async atomic persistence.
 */
class ClipboardRepository(
    private val storeFile: File,
    private val ioExecutor: Executor = defaultIoExecutor,
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private var mutated = false

    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    init {
        ioExecutor.execute {
            val loaded = loadFromDisk()
            synchronized(lock) {
                if (!mutated) {
                    _history.value = loaded
                }
            }
        }
    }

    fun record(text: String) {
        if (text.isBlank()) return
        val normalized = if (text.length > MAX_ENTRY_LENGTH) text.take(MAX_ENTRY_LENGTH) else text
        val updated = synchronized(lock) {
            mutated = true
            val current = _history.value
            if (current.firstOrNull() == normalized) return
            val next = (listOf(normalized) + current.filterNot { it == normalized })
                .take(MAX_HISTORY_SIZE)
            _history.value = next
            next
        }
        persistAsync(updated)
    }

    fun deleteAt(index: Int) {
        val updated = synchronized(lock) {
            mutated = true
            val current = _history.value
            if (index !in current.indices) return
            val next = current.toMutableList().apply { removeAt(index) }
            _history.value = next
            next
        }
        persistAsync(updated)
    }

    fun clearAll() {
        synchronized(lock) {
            mutated = true
            _history.value = emptyList()
        }
        persistAsync(emptyList())
    }

    private fun loadFromDisk(): List<String> {
        if (!storeFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(storeFile.readText(Charsets.UTF_8))
                .take(MAX_HISTORY_SIZE)
        }.getOrDefault(emptyList())
    }

    private fun persistAsync(items: List<String>) {
        ioExecutor.execute {
            runCatching {
                val payload = json.encodeToString(items)
                storeFile.parentFile?.mkdirs()
                val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
                tmp.writeText(payload, Charsets.UTF_8)
                if (!tmp.renameTo(storeFile)) {
                    storeFile.writeText(payload, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    companion object {
        const val MAX_HISTORY_SIZE = 50
        private const val MAX_ENTRY_LENGTH = 4096

        private val defaultIoExecutor: Executor by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "MinRime-ClipboardIO").apply { isDaemon = true }
            }
        }
    }
}
