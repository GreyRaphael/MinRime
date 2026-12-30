package com.minrime.ime

import com.minrime.ime.data.PreeditPosition
import com.minrime.ime.rime.ContextPredictMode
import com.minrime.ime.rime.FuzzyPinyinConfig
import com.minrime.ime.rime.FuzzyPinyinPatchWriter
import com.minrime.ime.rime.FuzzyRule
import com.minrime.ime.rime.RimeFeatureOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyPinyinTest {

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
}
