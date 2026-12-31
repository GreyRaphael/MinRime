package com.minrime.ime

import com.minrime.ime.data.PreeditPosition
import com.minrime.ime.rime.ContextPredictMode
import com.minrime.ime.rime.FuzzyPinyinConfig
import com.minrime.ime.rime.FuzzyPinyinPatchWriter
import com.minrime.ime.rime.FuzzyRule
import com.minrime.ime.rime.RimeFeatureOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FuzzyPinyinTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun generatesSpellerAlgebraWhenEnabled() {
        val yaml = FuzzyPinyinPatchWriter.buildPatchYaml(
            fuzzy = FuzzyPinyinConfig(
                enabled = true,
                ruleIds = setOf(FuzzyRule.Z_ZH.id, FuzzyRule.AN_ANG.id),
            ),
            grammarModelName = "wanxiang-lts-zh-hans",
        )
        assertTrue(yaml.contains("speller/algebra/+:"))
        assertTrue(yaml.contains("derive/^z([^h])/zh\$1/"))
        assertTrue(yaml.contains("derive/^zh/z/"))
        assertTrue(yaml.contains("derive/an([0-5]?)\$/ang\$1/"))
        assertTrue(yaml.contains("grammar/language: wanxiang-lts-zh-hans"))
    }

    @Test
    fun omitsSpellerAlgebraWhenDisabled() {
        val yaml = FuzzyPinyinPatchWriter.buildPatchYaml(
            fuzzy = FuzzyPinyinConfig(enabled = false),
        )
        assertFalse(yaml.contains("speller/algebra/+:"))
        assertTrue(yaml.contains("translator/enable_user_dict: true"))
        assertTrue(yaml.contains("translator/spelling_hints: 8"))
    }

    @Test
    fun configuresSchemaAwareCommentsForWanxiangAndRimeIce() {
        val wanxiangYaml = FuzzyPinyinPatchWriter.buildPatchYaml(
            fuzzy = FuzzyPinyinConfig(enabled = false),
            schemaId = "wanxiang_lite",
        )
        assertTrue(wanxiangYaml.contains("super_comment/candidate_length: 8"))
        assertFalse(wanxiangYaml.contains("translator/spelling_hints:"))

        val rimeIceYaml = FuzzyPinyinPatchWriter.buildPatchYaml(
            fuzzy = FuzzyPinyinConfig(enabled = false),
            schemaId = "rime_ice",
        )
        assertTrue(rimeIceYaml.contains("translator/spelling_hints: 8"))
        assertTrue(rimeIceYaml.contains("translator/keep_comments: true"))
    }

    @Test
    fun reflectsKeyCorrectionAndAutoEncodeFeatureFlags() {
        val disabledYaml = FuzzyPinyinPatchWriter.buildPatchYaml(
            fuzzy = FuzzyPinyinConfig(enabled = false),
            features = RimeFeatureOptions(keyCorrection = false, autoEncodeWords = false),
        )
        assertTrue(disabledYaml.contains("translator/enable_correction: false"))
        assertTrue(disabledYaml.contains("translator/enable_encoder: false"))
        assertTrue(disabledYaml.contains("translator/encode_commit_history: false"))

        val enabledYaml = FuzzyPinyinPatchWriter.buildPatchYaml(
            fuzzy = FuzzyPinyinConfig(enabled = false),
            features = RimeFeatureOptions(keyCorrection = true, autoEncodeWords = true),
        )
        assertTrue(enabledYaml.contains("translator/enable_correction: true"))
        assertTrue(enabledYaml.contains("translator/enable_encoder: true"))
        assertTrue(enabledYaml.contains("translator/encode_commit_history: true"))

        assertEquals(ContextPredictMode.OFF, ContextPredictMode.fromPref(null))
        assertEquals(ContextPredictMode.REORDER, ContextPredictMode.fromPref("reorder"))
        assertEquals(ContextPredictMode.POST, ContextPredictMode.fromPref("post"))

        assertEquals(PreeditPosition.TOP_BAR, PreeditPosition.fromPref(null))
        assertEquals(PreeditPosition.TOP_BAR, PreeditPosition.fromPref("top_bar"))
        assertEquals(PreeditPosition.INLINE_LEFT, PreeditPosition.fromPref("inline_left"))
    }

    @Test
    fun injectsUserPredictIntoWanxiangLiteCustomPatchWithoutDuplicatingBase() {
        val userDir = tempFolder.newFolder("rime_user")
        File(userDir, "lua/wanxiang").mkdirs()
        File(userDir, "lua/wanxiang/user_predict.lua").writeText("-- predict lua\n")

        File(userDir, "wanxiang_lite.schema.yaml").writeText(
            """
            schema:
              schema_id: wanxiang_lite
            engine:
              processors:
                - lua_processor@*wanxiang.super_processor  # comment
                - lua_processor@*wanxiang.unicode_conversion*P
                - lua_processor@*wanxiang.super_english*P
                - ascii_composer
              translators:
                - punct_translator
                - script_translator
              filters:
                - lua_filter@*wanxiang.super_lookup
                - lua_filter@*wanxiang.auto_phrase
                - lua_filter@*wanxiang.custom_phrase
                - lua_filter@*wanxiang.super_comment_preedit
                - uniquifier
            """.trimIndent(),
        )

        val changedFirst = FuzzyPinyinPatchWriter.writeSchemaPatch(
            userDir = userDir,
            schemaId = "wanxiang_lite",
            fuzzy = FuzzyPinyinConfig(enabled = false),
        )
        assertTrue(changedFirst)

        val changedSecond = FuzzyPinyinPatchWriter.writeSchemaPatch(
            userDir = userDir,
            schemaId = "wanxiang_lite",
            fuzzy = FuzzyPinyinConfig(enabled = false),
        )
        assertFalse(changedSecond)

        val liteCustom = File(userDir, "wanxiang_lite.custom.yaml").readText()
        assertTrue(liteCustom.contains("switches/@next:"))
        assertTrue(liteCustom.contains("options: [user_predict_off, user_predict_reorder, user_predict_post]"))
        assertTrue(liteCustom.contains("engine/processors/@before 2: lua_processor@*wanxiang.user_predict*P"))
        assertTrue(liteCustom.contains("engine/translators/@before 0: lua_translator@*wanxiang.user_predict*T"))
        assertTrue(liteCustom.contains("engine/filters/@before 3: lua_filter@*wanxiang.user_predict*F"))
        assertTrue(liteCustom.contains("user_predict/db_name: predict"))

        // Base wanxiang.schema.yaml already wires user_predict -> must NOT duplicate.
        File(userDir, "wanxiang.schema.yaml").writeText(
            """
            engine:
              processors:
                - lua_processor@*wanxiang.user_predict*P
              translators:
                - lua_translator@*wanxiang.user_predict*T
              filters:
                - lua_filter@*wanxiang.user_predict*F
            """.trimIndent(),
        )
        assertNull(FuzzyPinyinPatchWriter.resolveUserPredictInjection(userDir, "wanxiang"))

        // Non-Wanxiang schemas must never receive Wanxiang Lua injection.
        File(userDir, "rime_ice.schema.yaml").writeText("engine:\n  processors:\n    - ascii_composer\n")
        assertNull(FuzzyPinyinPatchWriter.resolveUserPredictInjection(userDir, "rime_ice"))

        // If user_predict.lua is absent on disk, do not inject broken component references.
        File(userDir, "lua/wanxiang/user_predict.lua").delete()
        assertNull(FuzzyPinyinPatchWriter.resolveUserPredictInjection(userDir, "wanxiang_lite"))
    }
}
