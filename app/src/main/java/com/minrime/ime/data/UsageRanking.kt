package com.minrime.ime.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class UsageEntry(
    val value: String,
    val count: Int,
    val lastSeq: Long,
)

/**
 * Pure frequency + recency ranking helper for dynamic Common symbols and Frequent emojis.
 * Uses JSON serialization so arbitrary symbols (including '|', ',', '"', '\') are stored safely.
 */
object UsageRanking {

    private val json = Json { ignoreUnknownKeys = true }

    fun decode(raw: String?): List<UsageEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<UsageEntry>>(raw) }
            .getOrDefault(emptyList())
    }

    fun encode(entries: List<UsageEntry>): String = json.encodeToString(entries)

    fun record(
        current: List<UsageEntry>,
        item: String,
        maxItems: Int,
    ): List<UsageEntry> {
        if (item.isBlank()) return current
        val nextSeq = (current.maxOfOrNull { it.lastSeq } ?: 0L) + 1L
        val existing = current.firstOrNull { it.value == item }
        val updatedEntry = if (existing != null) {
            existing.copy(count = existing.count + 1, lastSeq = nextSeq)
        } else {
            UsageEntry(value = item, count = 1, lastSeq = nextSeq)
        }
        return (current.filterNot { it.value == item } + updatedEntry)
            .sortedWith(compareByDescending<UsageEntry> { it.count }.thenByDescending { it.lastSeq })
            .take(maxItems)
    }

    /**
     * Returns user's most frequently used items first, padded with starter defaults up to minSize
     * (or full defaults merged without duplicates when preserveAllDefaults is true).
     */
    fun rankedItems(
        entries: List<UsageEntry>,
        defaults: List<String>,
        maxResult: Int,
    ): List<String> {
        val userValues = entries
            .sortedWith(compareByDescending<UsageEntry> { it.count }.thenByDescending { it.lastSeq })
            .map { it.value }
        val seen = userValues.toHashSet()
        val padded = userValues + defaults.filter { it !in seen }
        return padded.take(maxResult)
    }
}
