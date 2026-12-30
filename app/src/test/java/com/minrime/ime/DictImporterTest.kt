package com.minrime.ime

import com.minrime.ime.rime.DictImporter
import com.minrime.ime.rime.FuzzyPinyinConfig
import com.minrime.ime.rime.FuzzyRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DictImporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun importsWanxiangLiteZipAndPreservesExistingUserData() {
        val userDir = tempFolder.newFolder("rime_user")
        val existingUserDb = File(userDir, "wanxiang_lite.userdb/CURRENT").apply {
            parentFile?.mkdirs()
            writeText("MANIFEST-000001")
        }
        val existingPhrase = File(userDir, "custom_phrase.dict.yaml").apply {
            writeText("---\nname: custom_phrase\n...\n我的自定义词\two de zi ding yi ci\t100\n")
        }

        val zipBytes = createZip(
            mapOf(
                "rime-wanxiang-lite/default.yaml" to "schema_list:\n  - schema: wanxiang_lite\n",
                "rime-wanxiang-lite/wanxiang_lite.schema.yaml" to "schema:\n  schema_id: wanxiang_lite\n",
                "rime-wanxiang-lite/wanxiang_english.schema.yaml" to "schema:\n  schema_id: wanxiang_english\n",
                "rime-wanxiang-lite/dicts/jichu.lite.dict.yaml" to "---\nname: jichu\n...\n你好\tni hao\t100\n",
                "rime-wanxiang-lite/custom_phrase.dict.yaml" to "---\nname: custom_phrase\n...\n",
                "rime-wanxiang-lite/lua/wanxiang/core.lua" to "return {}",
            ),
        )

        val result = DictImporter.importZip(
            inputStream = ByteArrayInputStream(zipBytes),
            userDir = userDir,
            fuzzy = FuzzyPinyinConfig(enabled = true, ruleIds = setOf(FuzzyRule.Z_ZH.id)),
        )

        assertEquals("wanxiang_lite", result.schemaId)
        assertTrue(File(userDir, "wanxiang_lite.schema.yaml").isFile)
        assertTrue(File(userDir, "dicts/jichu.lite.dict.yaml").isFile)
        assertTrue(File(userDir, "lua/wanxiang/core.lua").isFile)

        // Existing user learning data and custom phrases must remain untouched.
        assertEquals("MANIFEST-000001", existingUserDb.readText())
        assertTrue(existingPhrase.readText().contains("我的自定义词"))

        val defaultCustom = File(userDir, "default.custom.yaml").readText()
        assertTrue(defaultCustom.contains("- schema: wanxiang_lite"))
        assertTrue(defaultCustom.contains("- schema: wanxiang_english"))

        val schemaCustom = File(userDir, "wanxiang_lite.custom.yaml").readText()
        assertTrue(schemaCustom.contains("derive/^z([^h])/zh\$1/"))
    }

    @Test
    fun detectsRimeIceFullPinyinOverDoublePinyin() {
        val userDir = tempFolder.newFolder("rime_ice_user")
        val zipBytes = createZip(
            mapOf(
                "double_pinyin_flypy.schema.yaml" to "schema:\n  schema_id: double_pinyin_flypy\n",
                "rime_ice.schema.yaml" to "schema:\n  schema_id: rime_ice\n",
                "melt_eng.schema.yaml" to "schema:\n  schema_id: melt_eng\n",
            ),
        )
        val result = DictImporter.importZip(ByteArrayInputStream(zipBytes), userDir)
        assertEquals("rime_ice", result.schemaId)
        val defaultCustom = File(userDir, "default.custom.yaml").readText()
        assertTrue(defaultCustom.contains("- schema: rime_ice"))
        assertTrue(defaultCustom.contains("- schema: melt_eng"))
    }

    @Test
    fun rejectsZipSlipPathTraversal() {
        val userDir = tempFolder.newFolder("zip_slip_user")
        val zipBytes = createZip(mapOf("../evil.txt" to "bad"))
        try {
            DictImporter.importZip(ByteArrayInputStream(zipBytes), userDir)
            fail("Expected SecurityException for Zip Slip entry")
        } catch (_: SecurityException) {
            // Expected
        }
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
