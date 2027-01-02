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
 * Stores quick phrases with 10 built-in bilingual defaults (5 Simplified Chinese + 5 English)
 * using async atomic disk persistence off the main thread.
 */
class PhraseRepository(
    private val storeFile: File,
    private val ioExecutor: Executor = defaultIoExecutor,
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private var mutated = false

    private val _phrases = MutableStateFlow(DEFAULT_PHRASES)
    val phrases: StateFlow<List<String>> = _phrases.asStateFlow()

    init {
        ioExecutor.execute {
            if (!storeFile.isFile) {
                writeAtomically(DEFAULT_PHRASES)
                return@execute
            }
            val loaded = runCatching {
                json.decodeFromString<List<String>>(storeFile.readText(Charsets.UTF_8))
            }.getOrDefault(DEFAULT_PHRASES)
            synchronized(lock) {
                if (!mutated) {
                    _phrases.value = loaded
                }
            }
        }
    }

    fun add(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val updated = synchronized(lock) {
            mutated = true
            val next = listOf(clean) + _phrases.value.filterNot { it == clean }
            _phrases.value = next
            next
        }
        ioExecutor.execute { writeAtomically(updated) }
    }

    fun deleteAt(index: Int) {
        val updated = synchronized(lock) {
            mutated = true
            val current = _phrases.value
            if (index !in current.indices) return
            val next = current.toMutableList().apply { removeAt(index) }
            _phrases.value = next
            next
        }
        ioExecutor.execute { writeAtomically(updated) }
    }

    fun replaceAll(items: List<String>) {
        val clean = items.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return
        val updated = synchronized(lock) {
            mutated = true
            _phrases.value = clean
            clean
        }
        ioExecutor.execute { writeAtomically(updated) }
    }

    private fun writeAtomically(items: List<String>) {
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

    companion object {
        val DEFAULT_PHRASES: List<String> = listOf(
            "好的，收到。",
            "麻烦稍等一下，我马上处理。",
            "谢谢！",
            "我现在不太方便接电话，稍后联系你。",
            "没问题，就按这个方案推进。",
            "Sounds good, thanks!",
            "Got it, I will look into this shortly.",
            "Thanks for the update.",
            "Could you share more details?",
            "Let's discuss this later today.",
        )

        private val defaultIoExecutor: Executor by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "MinRime-PhraseIO").apply { isDaemon = true }
            }
        }
    }
}
