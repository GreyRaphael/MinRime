package com.minrime.ime

import com.minrime.ime.data.SymbolEmojiData
import com.minrime.ime.data.UsageEntry
import com.minrime.ime.data.UsageRanking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageRankingTest {

    @Test
    fun commonSymbolsRankByUserFrequencyAndPreserveSpecialChars() {
        var entries: List<UsageEntry> = emptyList()
        entries = UsageRanking.record(entries, "|", maxItems = 32)
        entries = UsageRanking.record(entries, "@gmail.com", maxItems = 32)
        entries = UsageRanking.record(entries, "|", maxItems = 32)
        entries = UsageRanking.record(entries, "「」", maxItems = 32)

        val encoded = UsageRanking.encode(entries)
        val decoded = UsageRanking.decode(encoded)
        val ranked = UsageRanking.rankedItems(decoded, SymbolEmojiData.DEFAULT_COMMON_SYMBOLS, maxResult = 32)

        // '|' was used twice -> first; '「」' more recent than '@gmail.com' -> second.
        assertEquals("|", ranked[0])
        assertEquals("「」", ranked[1])
        assertEquals("@gmail.com", ranked[2])
        assertTrue(ranked.size >= 16)
    }

    @Test
    fun bracketsCategoryIsPlacedRightAfterEnglish() {
        val ids = SymbolEmojiData.SYMBOL_CATEGORIES.map { it.id }
        val enIdx = ids.indexOf("en")
        val bracketsIdx = ids.indexOf("brackets")
        assertTrue(enIdx >= 0)
        assertEquals(enIdx + 1, bracketsIdx)
    }
}
