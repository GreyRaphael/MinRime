package com.minrime.ime.data

import com.minrime.ime.rime.ContextPredictMode
import com.minrime.ime.rime.FuzzyRule
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Portable local backup payload bundled as `minrime-prefs.json` inside local backup ZIPs.
 * Intentionally excludes device-bound credentials (GitHub PAT / Keystore ciphertext),
 * ephemeral clipboard history, and activeSchemaId.
 */
@Serializable
data class AppBackupPrefs(
    val version: Int = CURRENT_VERSION,
    val keyboardHeightDp: Int = MinRimeSettings.DEFAULT_KEYBOARD_HEIGHT_DP,
    val fuzzyEnabled: Boolean = false,
    val fuzzyRuleIds: List<String> = FuzzyRule.DEFAULT_RULE_IDS.sorted(),
    val englishCandidatesEnabled: Boolean = false,
    val emojiSuggestionEnabled: Boolean = true,
    val keyCorrectionEnabled: Boolean = false,
    val contextPredictMode: String = ContextPredictMode.OFF.prefValue,
    val autoEncodeWordsEnabled: Boolean = false,
    val swipeBackspaceClearEnabled: Boolean = false,
    val preeditPosition: String = PreeditPosition.TOP_BAR.prefValue,
    val emojiUsage: List<UsageEntry> = emptyList(),
    val symbolUsage: List<UsageEntry> = emptyList(),
    val phrases: List<String> = emptyList(),
) {
    fun encodeToJson(): String = json.encodeToString(this)

    companion object {
        const val CURRENT_VERSION = 1

        private val json = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

        fun decodeFromJson(raw: String): AppBackupPrefs? =
            runCatching { json.decodeFromString<AppBackupPrefs>(raw) }.getOrNull()
    }
}
