package com.minrime.ime.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Stores quick phrases with 10 built-in bilingual defaults (5 Simplified Chinese + 5 English).
 */
class PhraseRepository(private val storeFile: File) {

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private val _phrases = MutableStateFlow(loadInitial())
    val phrases: StateFlow<List<String>> = _phrases.asStateFlow()

    fun add(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        synchronized(lock) {
            val updated = listOf(clean) + _phrases.value.filterNot { it == clean }
            persistLocked(updated)
        }
    }

    fun deleteAt(index: Int) {
        synchronized(lock) {
            val current = _phrases.value
            if (index !in current.indices) return
            val updated = current.toMutableList().apply { removeAt(index) }
            persistLocked(updated)
        }
    }

    fun resetDefaults() {
        synchronized(lock) {
            persistLocked(DEFAULT_PHRASES)
        }
    }

    private fun loadInitial(): List<String> {
        if (!storeFile.isFile) {
            runCatching {
                storeFile.parentFile?.mkdirs()
                storeFile.writeText(json.encodeToString(DEFAULT_PHRASES), Charsets.UTF_8)
            }
            return DEFAULT_PHRASES
        }
        return runCatching {
            json.decodeFromString<List<String>>(storeFile.readText(Charsets.UTF_8))
        }.getOrDefault(DEFAULT_PHRASES)
    }

    private fun persistLocked(items: List<String>) {
        _phrases.value = items
        runCatching {
            storeFile.parentFile?.mkdirs()
            storeFile.writeText(json.encodeToString(items), Charsets.UTF_8)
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
    }
}
