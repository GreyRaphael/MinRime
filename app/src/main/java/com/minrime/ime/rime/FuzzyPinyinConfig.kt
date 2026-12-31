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

data class UserPredictInjection(
    val processorIndex: Int = 2,
    val filterIndex: Int = 3,
)

object FuzzyPinyinPatchWriter {

    /**
     * Writes or updates MinRime-managed <schemaId>.custom.yaml to enforce user dictionary learning,
     * feature patches, schema-aware comment hints, optional Wanxiang user_predict wiring (for
     * wanxiang_lite which bundles lua/wanxiang/user_predict.lua without mounting it in its schema),
     * optional language model, and optional fuzzy pinyin.
     *
     * @return true if the patch file was created or updated on disk.
     */
    fun writeSchemaPatch(
        userDir: File,
        schemaId: String,
        fuzzy: FuzzyPinyinConfig,
        grammarModelName: String? = null,
        features: RimeFeatureOptions = RimeFeatureOptions(),
    ): Boolean {
        if (schemaId.isBlank()) return false
        val file = File(userDir, "$schemaId.custom.yaml")
        val userPredictInjection = resolveUserPredictInjection(userDir, schemaId)
        val content = buildPatchYaml(
            fuzzy = fuzzy,
            grammarModelName = grammarModelName,
            schemaId = schemaId,
            features = features,
            userPredictInjection = userPredictInjection,
        )
        if (!file.isFile || file.readText(Charsets.UTF_8) != content) {
            file.writeText(content, Charsets.UTF_8)
            return true
        }
        return false
    }

    internal fun resolveUserPredictInjection(userDir: File, schemaId: String): UserPredictInjection? {
        if (!schemaId.startsWith("wanxiang")) return null
        if (!File(userDir, "lua/wanxiang/user_predict.lua").isFile) return null
        val schemaFile = File(userDir, "$schemaId.schema.yaml")
        if (!schemaFile.isFile) return null

        val lines = runCatching { schemaFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
        val alreadyMounted = lines.any { raw ->
            val code = raw.substringBefore('#')
            code.contains("wanxiang.user_predict")
        }
        if (alreadyMounted) return null

        val processorIndex = findEngineListItemIndex(lines, "processors", "wanxiang.super_english*P")
            ?: findEngineListItemIndex(lines, "processors", "ascii_composer")
            ?: 0
        val filterIndex = findEngineListItemIndex(lines, "filters", "wanxiang.super_comment_preedit")
            ?: 0
        return UserPredictInjection(
            processorIndex = processorIndex,
            filterIndex = filterIndex,
        )
    }

    internal fun findEngineListItemIndex(
        lines: List<String>,
        sectionName: String,
        needle: String,
    ): Int? {
        var inEngine = false
        var inSection = false
        var sectionIndent = -1
        var itemIndex = 0

        for (rawLine in lines) {
            val codeLine = rawLine.substringBefore('#')
            if (codeLine.isBlank()) continue
            val indent = codeLine.indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0)
            val trimmed = codeLine.trim()

            if (!inEngine) {
                if (indent == 0 && trimmed == "engine:") {
                    inEngine = true
                }
                continue
            }

            if (indent == 0) {
                break
            }

            if (!inSection) {
                if (trimmed == "$sectionName:") {
                    inSection = true
                    sectionIndent = indent
                    itemIndex = 0
                }
                continue
            }

            if (indent < sectionIndent || (indent == sectionIndent && !trimmed.startsWith("-"))) {
                break
            }

            if (trimmed.startsWith("-")) {
                val value = trimmed.removePrefix("-").trim()
                if (value.contains(needle)) {
                    return itemIndex
                }
                itemIndex++
            }
        }
        return null
    }

    fun buildPatchYaml(
        fuzzy: FuzzyPinyinConfig,
        grammarModelName: String? = null,
        schemaId: String = "",
        features: RimeFeatureOptions = RimeFeatureOptions(),
        userPredictInjection: UserPredictInjection? = null,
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
        if (userPredictInjection != null) {
            appendLine("  switches/@next:")
            appendLine("    options: [user_predict_off, user_predict_reorder, user_predict_post]")
            appendLine("    states: [关闭预测, 上下文调频, 弹出预测]")
            appendLine("  engine/processors/@before ${userPredictInjection.processorIndex}: lua_processor@*wanxiang.user_predict*P")
            appendLine("  engine/translators/@before 0: lua_translator@*wanxiang.user_predict*T")
            appendLine("  engine/filters/@before ${userPredictInjection.filterIndex}: lua_filter@*wanxiang.user_predict*F")
            appendLine("  super_processor/enable_predict_space: true")
            appendLine("  user_predict/db_name: predict")
            appendLine("  user_predict/max_candidates: 5")
            appendLine("  user_predict/max_predictions: 3")
            appendLine("  user_predict/enable_fallback_reorder: false")
            appendLine("  user_predict/context_timeout: 10000")
            appendLine("  user_predict/max_context_length: 8")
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
