package com.minrime.ime

import com.minrime.ime.rime.DictImporter
import com.minrime.ime.rime.DictPruner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DictPrunerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun prunesUnusedSchemasDictsAndJunkDuringWanxiangLiteImport() {
        val userDir = tempFolder.newFolder("wanxiang_import")
        val zipBytes = createZip(
            mapOf(
                "default.yaml" to "schema_list:\n  - schema: wanxiang_lite\n  - schema: wanxiang_t9\n",
                "weasel.yaml" to "style:\n  color_scheme: aqua\n",
                "README.md" to "# docs",
                "custom/guide.jpg" to "binary-jpg",
                "custom/wanxiang_lite.custom.yaml" to "patch: {}\n",
                "wanxiang_lite.schema.yaml" to """
                    schema:
                      schema_id: wanxiang_lite
                      dependencies:
                        - wanxiang_english
                        - wanxiang_phrase
                    translator:
                      dictionary: wanxiang_lite
                    custom_phrase:
                      dictionary: custom_phrase
                """.trimIndent(),
                "wanxiang_lite.dict.yaml" to """
                    ---
                    name: wanxiang_lite
                    import_tables:
                      - dicts/jichu.lite
                      - dicts/cuoyin.lite
                    ...
                """.trimIndent(),
                "dicts/jichu.lite.dict.yaml" to "---\nname: jichu\n...\n你好\tni hao\t100\n",
                "dicts/cuoyin.lite.dict.yaml" to "---\nname: cuoyin\n...\n啥\tsa\t1\n",
                "wanxiang_english.schema.yaml" to """
                    schema:
                      schema_id: wanxiang_english
                    translator:
                      dictionary: wanxiang_english
                """.trimIndent(),
                "wanxiang_english.dict.yaml" to "---\nname: wanxiang_english\nimport_tables:\n  - dicts/en\n...\n",
                "dicts/en.dict.yaml" to "---\nname: en\n...\nhello\thello\t10\n",
                "wanxiang_phrase.schema.yaml" to """
                    schema:
                      schema_id: wanxiang_phrase
                    translator:
                      dictionary: custom_phrase
                """.trimIndent(),
                "custom_phrase.dict.yaml" to "---\nname: custom_phrase\n...\n测试\tcs\t5\n",
                "wanxiang_t9.schema.yaml" to """
                    schema:
                      schema_id: wanxiang_t9
                      dependencies:
                        - wanxiang_abbrev_t9
                """.trimIndent(),
                "wanxiang_abbrev_t9.schema.yaml" to """
                    schema:
                      schema_id: wanxiang_abbrev_t9
                    translator:
                      dictionary: wanxiang_abbrev_t9
                """.trimIndent(),
                "wanxiang_abbrev_t9.dict.yaml" to "---\nname: wanxiang_abbrev_t9\nimport_tables:\n  - dicts/t9_abbrev\n...\n",
                "dicts/t9_abbrev.dict.yaml" to "---\nname: t9_abbrev\n...\n啊\t2\t1\n",
                "lua/wanxiang/super_comment_preedit.lua" to """
                    local path = "dicts/cuoyin.lite.dict.yaml"
                    return path
                """.trimIndent(),
                "lua/data/others.txt" to "keep runtime data",
            ),
        )

        val result = DictImporter.importZip(ByteArrayInputStream(zipBytes), userDir)
        assertEquals("wanxiang_lite", result.schemaId)

        // Active schemas and dicts kept before deploy.
        assertTrue(File(userDir, "wanxiang_lite.schema.yaml").isFile)
        assertTrue(File(userDir, "wanxiang_english.schema.yaml").isFile)
        assertTrue(File(userDir, "wanxiang_phrase.schema.yaml").isFile)
        assertTrue(File(userDir, "wanxiang_lite.dict.yaml").isFile)
        assertTrue(File(userDir, "dicts/jichu.lite.dict.yaml").isFile)
        assertTrue(File(userDir, "dicts/en.dict.yaml").isFile)
        assertTrue(File(userDir, "custom_phrase.dict.yaml").isFile)
        assertTrue(File(userDir, "lua/data/others.txt").isFile)
        assertTrue(File(userDir, "custom/wanxiang_lite.custom.yaml").isFile)

        // Unused T9 schemas/dicts and non-runtime junk pruned before deploy.
        assertFalse(File(userDir, "wanxiang_t9.schema.yaml").exists())
        assertFalse(File(userDir, "wanxiang_abbrev_t9.schema.yaml").exists())
        assertFalse(File(userDir, "wanxiang_abbrev_t9.dict.yaml").exists())
        assertFalse(File(userDir, "dicts/t9_abbrev.dict.yaml").exists())
        assertFalse(File(userDir, "weasel.yaml").exists())
        assertFalse(File(userDir, "README.md").exists())
        assertFalse(File(userDir, "custom/guide.jpg").exists())
    }

    @Test
    fun cleansCompiledDictSourcesAfterDeployWhilePreservingCustomPhraseAndLuaDicts() {
        val userDir = tempFolder.newFolder("post_deploy")
        File(userDir, "wanxiang_lite.schema.yaml").writeText(
            """
            schema:
              schema_id: wanxiang_lite
              dependencies:
                - wanxiang_english
            translator:
              dictionary: wanxiang_lite
            """.trimIndent(),
        )
        File(userDir, "wanxiang_english.schema.yaml").writeText(
            """
            schema:
              schema_id: wanxiang_english
            translator:
              dictionary: wanxiang_english
            """.trimIndent(),
        )
        File(userDir, "wanxiang_lite.dict.yaml").writeText(
            "---\nname: wanxiang_lite\nimport_tables:\n  - dicts/jichu.lite\n  - dicts/cuoyin.lite\n...\n",
        )
        File(userDir, "dicts/jichu.lite.dict.yaml").apply {
            parentFile?.mkdirs()
            writeText("---\nname: jichu\n...\n你好\tni hao\t100\n")
        }
        File(userDir, "dicts/cuoyin.lite.dict.yaml").writeText("---\nname: cuoyin\n...\n啥\tsa\t1\n")
        File(userDir, "wanxiang_english.dict.yaml").writeText(
            "---\nname: wanxiang_english\nimport_tables:\n  - dicts/en\n...\n",
        )
        File(userDir, "dicts/en.dict.yaml").writeText("---\nname: en\n...\nhello\thello\t10\n")
        File(userDir, "custom_phrase.dict.yaml").writeText("---\nname: custom_phrase\n...\n我的\twd\t5\n")
        File(userDir, "lua/wanxiang/super_comment_preedit.lua").apply {
            parentFile?.mkdirs()
            writeText("""local p = "dicts/cuoyin.lite.dict.yaml"""")
        }

        // Simulate successful librime deployment for wanxiang_lite only; wanxiang_english lacks reverse.bin.
        val buildDir = File(userDir, "build").apply { mkdirs() }
        File(buildDir, "wanxiang_lite.table.bin").writeBytes(ByteArray(128) { 1 })
        File(buildDir, "wanxiang_lite.reverse.bin").writeBytes(ByteArray(64) { 2 })
        File(buildDir, "wanxiang_lite.prism.bin").writeBytes(ByteArray(64) { 3 })
        File(buildDir, "wanxiang_english.table.bin").writeBytes(ByteArray(64) { 4 })
        // Intentionally omit wanxiang_english.reverse.bin to verify safety guard.

        val stats = DictPruner.cleanupCompiledDictSources(userDir, "wanxiang_lite")
        assertTrue(stats.deletedFiles >= 2)

        // Compiled primary dict and its normal sub-table are cleaned automatically.
        assertFalse(File(userDir, "wanxiang_lite.dict.yaml").exists())
        assertFalse(File(userDir, "dicts/jichu.lite.dict.yaml").exists())

        // Lua-referenced dict and custom_phrase are always preserved.
        assertTrue(File(userDir, "dicts/cuoyin.lite.dict.yaml").isFile)
        assertTrue(File(userDir, "custom_phrase.dict.yaml").isFile)

        // Incomplete dictionary (missing reverse.bin) and its sub-table remain untouched.
        assertTrue(File(userDir, "wanxiang_english.dict.yaml").isFile)
        assertTrue(File(userDir, "dicts/en.dict.yaml").isFile)

        // Now complete wanxiang_english build and re-run cleanup.
        File(buildDir, "wanxiang_english.reverse.bin").writeBytes(ByteArray(32) { 5 })
        DictPruner.cleanupCompiledDictSources(userDir, "wanxiang_lite")

        assertFalse(File(userDir, "wanxiang_english.dict.yaml").exists())
        assertFalse(File(userDir, "dicts/en.dict.yaml").exists())
        assertTrue(File(userDir, "dicts/cuoyin.lite.dict.yaml").isFile)
        assertTrue(File(userDir, "custom_phrase.dict.yaml").isFile)
        assertTrue(File(userDir, "wanxiang_lite.schema.yaml").isFile)
        assertTrue(File(buildDir, "wanxiang_lite.table.bin").isFile)
    }

    @Test
    fun skipsNonRuntimeJunkAndKeepsRuntimeAssets() {
        assertTrue(DictPruner.shouldSkipZipEntry("others/helper.py"))
        assertTrue(DictPruner.shouldSkipZipEntry("rime-ice/.github/workflows/ci.yml"))
        assertTrue(DictPruner.shouldSkipZipEntry("custom/万象键位映射.jpg"))
        assertTrue(DictPruner.shouldSkipZipEntry("weasel.yaml"))
        assertTrue(DictPruner.shouldSkipZipEntry("build/stale.table.bin"))
        assertFalse(DictPruner.shouldSkipZipEntry("lua/data/others.txt"))
        assertFalse(DictPruner.shouldSkipZipEntry("cn_dicts/others.dict.yaml"))
        assertFalse(DictPruner.shouldSkipZipEntry("opencc/wanxiang/emoji.ocd2"))
        assertFalse(DictPruner.shouldSkipZipEntry("custom/wanxiang_lite.custom.yaml"))
    }

    private fun createZip(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
