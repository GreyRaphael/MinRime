package com.minrime.ime

import com.minrime.ime.rime.FuzzyPinyinConfig
import com.minrime.ime.rime.FuzzyPinyinPatchWriter
import com.minrime.ime.rime.FuzzyRule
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
    }
}
