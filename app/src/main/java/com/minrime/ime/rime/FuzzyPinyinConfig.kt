package com.minrime.ime.rime

import java.io.File

/**
 * Optional fuzzy pinyin rules injected into <schema_id>.custom.yaml via Rime speller/algebra/+.
 * Patterns support both toneless schemas (wanxiang_lite, rime_ice, rime_frost) and toned schemas.
 */
enum class FuzzyRule(
    val id: String,
    val label: String,
    val algebraRules: List<String>,
) {
    Z_ZH(
        id = "z_zh",
        label = "z ↔ zh",
        algebraRules = listOf("derive/^z([^h])/zh\$1/", "derive/^zh/z/"),
    ),
    C_CH(
        id = "c_ch",
        label = "c ↔ ch",
        algebraRules = listOf("derive/^c([^h])/ch\$1/", "derive/^ch/c/"),
    ),
    S_SH(
        id = "s_sh",
        label = "s ↔ sh",
        algebraRules = listOf("derive/^s([^h])/sh\$1/", "derive/^sh/s/"),
    ),
    L_N(
        id = "l_n",
        label = "l ↔ n",
        algebraRules = listOf("derive/^l/n/", "derive/^n/l/"),
    ),
    F_H(
        id = "f_h",
        label = "f ↔ h",
        algebraRules = listOf("derive/^f/h/", "derive/^h/f/"),
    ),
    R_L(
        id = "r_l",
        label = "r ↔ l",
        algebraRules = listOf("derive/^r/l/", "derive/^l/r/"),
    ),
    AN_ANG(
        id = "an_ang",
        label = "an ↔ ang",
        algebraRules = listOf("derive/an([0-5]?)\$/ang\$1/", "derive/ang([0-5]?)\$/an\$1/"),
    ),
    EN_ENG(
        id = "en_eng",
        label = "en ↔ eng",
        algebraRules = listOf("derive/en([0-5]?)\$/eng\$1/", "derive/eng([0-5]?)\$/en\$1/"),
    ),
    IN_ING(
        id = "in_ing",
        label = "in ↔ ing",
        algebraRules = listOf("derive/in([0-5]?)\$/ing\$1/", "derive/ing([0-5]?)\$/in\$1/"),
    ),
    IAN_IANG(
        id = "ian_iang",
        label = "ian ↔ iang",
        algebraRules = listOf("derive/ian([0-5]?)\$/iang\$1/", "derive/iang([0-5]?)\$/ian\$1/"),
    ),
    UAN_UANG(
        id = "uan_uang",
        label = "uan ↔ uang",
        algebraRules = listOf("derive/uan([0-5]?)\$/uang\$1/", "derive/uang([0-5]?)\$/uan\$1/"),
    );

    companion object {
        val DEFAULT_RULE_IDS: Set<String> = setOf(
            Z_ZH.id, C_CH.id, S_SH.id, AN_ANG.id, EN_ENG.id, IN_ING.id,
        )

        fun fromIds(ids: Set<String>): List<FuzzyRule> =
            entries.filter { it.id in ids }
    }
}

data class FuzzyPinyinConfig(
    val enabled: Boolean = false,
    val ruleIds: Set<String> = FuzzyRule.DEFAULT_RULE_IDS,
)

enum class ContextPredictMode(val prefValue: String) {
    OFF("off"),
    REORDER("reorder"),
    POST("post");

    companion object {
        fun fromPref(value: String?): ContextPredictMode =
            entries.firstOrNull { it.prefValue == value } ?: OFF
    }
}

data class RimeFeatureOptions(
    val emojiSuggestion: Boolean = true,
    val keyCorrection: Boolean = false,
    val contextPredictMode: ContextPredictMode = ContextPredictMode.OFF,
    val autoEncodeWords: Boolean = false,
)

object FuzzyPinyinPatchWriter {

    /**
     * Writes or updates MinRime-managed <schemaId>.custom.yaml to enforce user dictionary learning,
     * feature patches, schema-aware comment hints, optional language model, and optional fuzzy pinyin.
     */
    fun writeSchemaPatch(
        userDir: File,
        schemaId: String,
        fuzzy: FuzzyPinyinConfig,
        grammarModelName: String? = null,
        features: RimeFeatureOptions = RimeFeatureOptions(),
    ) {
        if (schemaId.isBlank()) return
        val file = File(userDir, "$schemaId.custom.yaml")
        val content = buildPatchYaml(fuzzy, grammarModelName, schemaId, features)
        if (!file.isFile || file.readText(Charsets.UTF_8) != content) {
            file.writeText(content, Charsets.UTF_8)
        }
    }

    fun buildPatchYaml(
        fuzzy: FuzzyPinyinConfig,
        grammarModelName: String? = null,
        schemaId: String = "",
        features: RimeFeatureOptions = RimeFeatureOptions(),
    ): String = buildString {
        appendLine("# Auto-managed by MinRime")
        appendLine("patch:")
        appendLine("  translator/enable_user_dict: true")
        appendLine("  translator/enable_sentence: true")
        appendLine("  translator/enable_encoder: ${features.autoEncodeWords}")
        appendLine("  translator/encode_commit_history: ${features.autoEncodeWords}")
        appendLine("  translator/enable_correction: ${features.keyCorrection}")
        when {
            schemaId.startsWith("wanxiang") -> {
                // Wanxiang already enables spelling_hints + always_show_comments; raise max word
                // length so multi-char candidates (e.g. 说话) display pinyin/tone hints too.
                appendLine("  super_comment/candidate_length: 8")
            }
            schemaId == "rime_ice" || schemaId == "rime_frost" -> {
                appendLine("  translator/spelling_hints: 8")
                appendLine("  translator/keep_comments: true")
            }
            else -> {
                appendLine("  translator/spelling_hints: 8")
            }
        }
        if (!grammarModelName.isNullOrBlank()) {
            appendLine("  grammar/language: $grammarModelName")
        }
        val activeRules = if (fuzzy.enabled) FuzzyRule.fromIds(fuzzy.ruleIds) else emptyList()
        if (activeRules.isNotEmpty()) {
            appendLine("  speller/algebra/+:")
            for (rule in activeRules) {
                for (expr in rule.algebraRules) {
                    appendLine("    - '$expr'")
                }
            }
        }
    }
}
