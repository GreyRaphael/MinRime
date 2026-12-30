package com.minrime.ime

import com.minrime.ime.data.ClipboardRepository
import com.minrime.ime.data.PhraseRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ClipboardAndPhraseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun clipboardMaintains50ItemsAndDeduplicates() {
        val repo = ClipboardRepository(File(tempFolder.root, "clip.json"))
        for (i in 1..60) {
            repo.record("item-$i")
        }
        assertEquals(50, repo.history.value.size)
        assertEquals("item-60", repo.history.value.first())
        assertEquals("item-11", repo.history.value.last())

        // Re-copying an older item moves it to the top without growing size.
        repo.record("item-20")
        assertEquals(50, repo.history.value.size)
        assertEquals("item-20", repo.history.value.first())
    }

    @Test
    fun phrasesStartWith10DefaultsAndSupportAddDelete() {
        val repo = PhraseRepository(File(tempFolder.root, "phrases.json"))
        assertEquals(10, repo.phrases.value.size)

        repo.add("Custom phrase test")
        assertEquals(11, repo.phrases.value.size)
        assertEquals("Custom phrase test", repo.phrases.value.first())

        repo.deleteAt(0)
        assertEquals(10, repo.phrases.value.size)
    }
}
