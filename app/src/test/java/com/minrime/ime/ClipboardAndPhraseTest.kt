package com.minrime.ime

import com.minrime.ime.data.ClipboardRepository
import com.minrime.ime.data.PhraseRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

class ClipboardAndPhraseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val directExecutor = Executor(Runnable::run)

    @Test
    fun clipboardMaintains50ItemsDeduplicatesAndPersistsAtomically() {
        val file = File(tempFolder.root, "clip.json")
        val repo = ClipboardRepository(file, directExecutor)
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

        assertTrue(file.isFile)
        assertFalse(File(tempFolder.root, "clip.json.tmp").exists())

        val reloaded = ClipboardRepository(file, directExecutor)
        assertEquals(50, reloaded.history.value.size)
        assertEquals("item-20", reloaded.history.value.first())
    }

    @Test
    fun phrasesStartWith10DefaultsSupportAddDeleteAndPersistAtomically() {
        val file = File(tempFolder.root, "phrases.json")
        val repo = PhraseRepository(file, directExecutor)
        assertEquals(10, repo.phrases.value.size)

        repo.add("Custom phrase test")
        assertEquals(11, repo.phrases.value.size)
        assertEquals("Custom phrase test", repo.phrases.value.first())

        assertTrue(file.isFile)
        assertFalse(File(tempFolder.root, "phrases.json.tmp").exists())

        val reloaded = PhraseRepository(file, directExecutor)
        assertEquals(11, reloaded.phrases.value.size)
        assertEquals("Custom phrase test", reloaded.phrases.value.first())

        reloaded.deleteAt(0)
        assertEquals(10, reloaded.phrases.value.size)
    }
}
