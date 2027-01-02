package com.minrime.ime.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.minrime.ime.rime.ContextPredictMode
import com.minrime.ime.rime.FuzzyPinyinConfig
import com.minrime.ime.rime.FuzzyRule
import com.minrime.ime.rime.RimeFeatureOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.minRimeDataStore by preferencesDataStore(name = "minrime_prefs")

enum class PreeditPosition(val prefValue: String) {
    TOP_BAR("top_bar"),
    INLINE_LEFT("inline_left");

    companion object {
        fun fromPref(value: String?): PreeditPosition =
            entries.firstOrNull { it.prefValue == value } ?: TOP_BAR
    }
}

data class GitHubSyncConfig(
    val repo: String = "",
    val encryptedToken: String = "",
    val deviceId: String = "",
    val lastSyncEpochMs: Long = 0L,
    val mergedShas: Map<String, String> = emptyMap(),
) {
    val isConfigured: Boolean
        get() = repo.isNotBlank() && encryptedToken.isNotBlank()
}

data class MinRimeSettings(
    val keyboardHeightDp: Int = DEFAULT_KEYBOARD_HEIGHT_DP,
    val fuzzyPinyin: FuzzyPinyinConfig = FuzzyPinyinConfig(),
    val activeSchemaId: String = "",
    val englishCandidatesEnabled: Boolean = false,
    val emojiSuggestionEnabled: Boolean = true,
    val keyCorrectionEnabled: Boolean = false,
    val contextPredictMode: ContextPredictMode = ContextPredictMode.OFF,
    val autoEncodeWordsEnabled: Boolean = false,
    val swipeBackspaceClearEnabled: Boolean = false,
    val preeditPosition: PreeditPosition = PreeditPosition.TOP_BAR,
    val frequentEmojis: List<String> = SymbolEmojiData.DEFAULT_FREQUENT_EMOJIS,
    val frequentSymbols: List<String> = SymbolEmojiData.DEFAULT_COMMON_SYMBOLS,
    val gitHubSync: GitHubSyncConfig = GitHubSyncConfig(),
) {
    val rimeFeatures: RimeFeatureOptions
        get() = RimeFeatureOptions(
            emojiSuggestion = emojiSuggestionEnabled,
            keyCorrection = keyCorrectionEnabled,
            contextPredictMode = contextPredictMode,
            autoEncodeWords = autoEncodeWordsEnabled,
        )

    companion object {
        const val MIN_KEYBOARD_HEIGHT_DP = 220
        const val MAX_KEYBOARD_HEIGHT_DP = 380
        const val DEFAULT_KEYBOARD_HEIGHT_DP = 280
    }
}

class PrefsRepository(context: Context) {

    private val dataStore = context.applicationContext.minRimeDataStore
    private val json = Json { ignoreUnknownKeys = true }

    val settingsFlow: Flow<MinRimeSettings> = dataStore.data.map { prefs ->
        val emojiEntries = UsageRanking.decode(prefs[KEY_EMOJI_USAGE])
        val symbolEntries = UsageRanking.decode(prefs[KEY_SYMBOL_USAGE])
        val mergedShas = prefs[KEY_GH_MERGED_SHAS]?.let { raw ->
            runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrNull()
        }.orEmpty()
        MinRimeSettings(
            keyboardHeightDp = (prefs[KEY_HEIGHT] ?: MinRimeSettings.DEFAULT_KEYBOARD_HEIGHT_DP)
                .coerceIn(MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP, MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP),
            fuzzyPinyin = FuzzyPinyinConfig(
                enabled = prefs[KEY_FUZZY_ENABLED] ?: false,
                ruleIds = prefs[KEY_FUZZY_RULES] ?: FuzzyRule.DEFAULT_RULE_IDS,
            ),
            activeSchemaId = prefs[KEY_ACTIVE_SCHEMA] ?: "",
            englishCandidatesEnabled = prefs[KEY_ENGLISH_CANDIDATES] ?: false,
            emojiSuggestionEnabled = prefs[KEY_EMOJI_SUGGESTION] ?: true,
            keyCorrectionEnabled = prefs[KEY_KEY_CORRECTION] ?: false,
            contextPredictMode = ContextPredictMode.fromPref(prefs[KEY_CONTEXT_PREDICT_MODE]),
            autoEncodeWordsEnabled = prefs[KEY_AUTO_ENCODE_WORDS] ?: false,
            swipeBackspaceClearEnabled = prefs[KEY_SWIPE_BACKSPACE_CLEAR] ?: false,
            preeditPosition = PreeditPosition.fromPref(prefs[KEY_PREEDIT_POSITION]),
            frequentEmojis = UsageRanking.rankedItems(
                entries = emojiEntries,
                defaults = SymbolEmojiData.DEFAULT_FREQUENT_EMOJIS,
                maxResult = MAX_FREQUENT_EMOJIS,
            ),
            frequentSymbols = UsageRanking.rankedItems(
                entries = symbolEntries,
                defaults = SymbolEmojiData.DEFAULT_COMMON_SYMBOLS,
                maxResult = MAX_FREQUENT_SYMBOLS,
            ),
            gitHubSync = GitHubSyncConfig(
                repo = prefs[KEY_GH_REPO] ?: "",
                encryptedToken = prefs[KEY_GH_TOKEN_ENC] ?: "",
                deviceId = prefs[KEY_GH_DEVICE_ID] ?: "",
                lastSyncEpochMs = prefs[KEY_GH_LAST_SYNC_MS] ?: 0L,
                mergedShas = mergedShas,
            ),
        )
    }

    suspend fun setKeyboardHeightDp(heightDp: Int) {
        val clamped = heightDp.coerceIn(
            MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP,
            MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP,
        )
        dataStore.edit { it[KEY_HEIGHT] = clamped }
    }

    suspend fun setFuzzyEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_FUZZY_ENABLED] = enabled }
    }

    suspend fun toggleFuzzyRule(ruleId: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_FUZZY_RULES] ?: FuzzyRule.DEFAULT_RULE_IDS
            prefs[KEY_FUZZY_RULES] = if (ruleId in current) current - ruleId else current + ruleId
        }
    }

    suspend fun setActiveSchemaId(schemaId: String) {
        dataStore.edit { it[KEY_ACTIVE_SCHEMA] = schemaId }
    }

    suspend fun setEnglishCandidatesEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ENGLISH_CANDIDATES] = enabled }
    }

    suspend fun setEmojiSuggestionEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_EMOJI_SUGGESTION] = enabled }
    }

    suspend fun setKeyCorrectionEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_KEY_CORRECTION] = enabled }
    }

    suspend fun setContextPredictMode(mode: ContextPredictMode) {
        dataStore.edit { it[KEY_CONTEXT_PREDICT_MODE] = mode.prefValue }
    }

    suspend fun setAutoEncodeWordsEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_ENCODE_WORDS] = enabled }
    }

    suspend fun setSwipeBackspaceClearEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_SWIPE_BACKSPACE_CLEAR] = enabled }
    }

    suspend fun setPreeditPosition(position: PreeditPosition) {
        dataStore.edit { it[KEY_PREEDIT_POSITION] = position.prefValue }
    }

    suspend fun recordEmojiUsage(emoji: String) {
        if (emoji.isBlank()) return
        dataStore.edit { prefs ->
            val current = UsageRanking.decode(prefs[KEY_EMOJI_USAGE])
            val updated = UsageRanking.record(current, emoji, MAX_FREQUENT_EMOJIS)
            prefs[KEY_EMOJI_USAGE] = UsageRanking.encode(updated)
        }
    }

    suspend fun recordSymbolUsage(symbol: String) {
        if (symbol.isBlank()) return
        dataStore.edit { prefs ->
            val current = UsageRanking.decode(prefs[KEY_SYMBOL_USAGE])
            val updated = UsageRanking.record(current, symbol, MAX_FREQUENT_SYMBOLS)
            prefs[KEY_SYMBOL_USAGE] = UsageRanking.encode(updated)
        }
    }

    suspend fun saveGitHubSyncConfig(
        repo: String,
        encryptedToken: String,
        deviceId: String,
    ) {
        dataStore.edit { prefs ->
            val repoChanged = prefs[KEY_GH_REPO] != repo
            prefs[KEY_GH_REPO] = repo
            prefs[KEY_GH_TOKEN_ENC] = encryptedToken
            if (deviceId.isNotBlank()) {
                prefs[KEY_GH_DEVICE_ID] = deviceId
            }
            if (repoChanged) {
                prefs.remove(KEY_GH_MERGED_SHAS)
                prefs.remove(KEY_GH_LAST_SYNC_MS)
            }
        }
    }

    suspend fun recordGitHubSyncSuccess(
        syncedAtEpochMs: Long,
        mergedShas: Map<String, String>,
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_GH_LAST_SYNC_MS] = syncedAtEpochMs
            prefs[KEY_GH_MERGED_SHAS] = json.encodeToString(mergedShas)
        }
    }

    suspend fun clearGitHubSyncConfig() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_GH_REPO)
            prefs.remove(KEY_GH_TOKEN_ENC)
            prefs.remove(KEY_GH_LAST_SYNC_MS)
            prefs.remove(KEY_GH_MERGED_SHAS)
        }
    }

    suspend fun exportBackupPrefs(phrases: List<String>): AppBackupPrefs {
        val prefs = dataStore.data.first()
        return AppBackupPrefs(
            keyboardHeightDp = (prefs[KEY_HEIGHT] ?: MinRimeSettings.DEFAULT_KEYBOARD_HEIGHT_DP)
                .coerceIn(MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP, MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP),
            fuzzyEnabled = prefs[KEY_FUZZY_ENABLED] ?: false,
            fuzzyRuleIds = (prefs[KEY_FUZZY_RULES] ?: FuzzyRule.DEFAULT_RULE_IDS).sorted(),
            englishCandidatesEnabled = prefs[KEY_ENGLISH_CANDIDATES] ?: false,
            emojiSuggestionEnabled = prefs[KEY_EMOJI_SUGGESTION] ?: true,
            keyCorrectionEnabled = prefs[KEY_KEY_CORRECTION] ?: false,
            contextPredictMode = ContextPredictMode.fromPref(prefs[KEY_CONTEXT_PREDICT_MODE]).prefValue,
            autoEncodeWordsEnabled = prefs[KEY_AUTO_ENCODE_WORDS] ?: false,
            swipeBackspaceClearEnabled = prefs[KEY_SWIPE_BACKSPACE_CLEAR] ?: false,
            preeditPosition = PreeditPosition.fromPref(prefs[KEY_PREEDIT_POSITION]).prefValue,
            emojiUsage = UsageRanking.decode(prefs[KEY_EMOJI_USAGE]),
            symbolUsage = UsageRanking.decode(prefs[KEY_SYMBOL_USAGE]),
            phrases = phrases,
        )
    }

    suspend fun importBackupPrefs(backup: AppBackupPrefs): MinRimeSettings {
        val validRuleIds = FuzzyRule.entries.map { it.id }.toSet()
        val sanitizedRules = backup.fuzzyRuleIds.filter { it in validRuleIds }.toSet()
            .ifEmpty { FuzzyRule.DEFAULT_RULE_IDS }
        val clampedHeight = backup.keyboardHeightDp.coerceIn(
            MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP,
            MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP,
        )
        val predictMode = ContextPredictMode.fromPref(backup.contextPredictMode)
        val preeditPos = PreeditPosition.fromPref(backup.preeditPosition)

        dataStore.edit { prefs ->
            prefs[KEY_HEIGHT] = clampedHeight
            prefs[KEY_FUZZY_ENABLED] = backup.fuzzyEnabled
            prefs[KEY_FUZZY_RULES] = sanitizedRules
            prefs[KEY_ENGLISH_CANDIDATES] = backup.englishCandidatesEnabled
            prefs[KEY_EMOJI_SUGGESTION] = backup.emojiSuggestionEnabled
            prefs[KEY_KEY_CORRECTION] = backup.keyCorrectionEnabled
            prefs[KEY_CONTEXT_PREDICT_MODE] = predictMode.prefValue
            prefs[KEY_AUTO_ENCODE_WORDS] = backup.autoEncodeWordsEnabled
            prefs[KEY_SWIPE_BACKSPACE_CLEAR] = backup.swipeBackspaceClearEnabled
            prefs[KEY_PREEDIT_POSITION] = preeditPos.prefValue
            if (backup.emojiUsage.isNotEmpty()) {
                prefs[KEY_EMOJI_USAGE] = UsageRanking.encode(backup.emojiUsage.take(MAX_FREQUENT_EMOJIS))
            }
            if (backup.symbolUsage.isNotEmpty()) {
                prefs[KEY_SYMBOL_USAGE] = UsageRanking.encode(backup.symbolUsage.take(MAX_FREQUENT_SYMBOLS))
            }
        }
        return settingsFlow.first()
    }

    companion object {
        private const val MAX_FREQUENT_EMOJIS = 28
        private const val MAX_FREQUENT_SYMBOLS = 32
        private val KEY_HEIGHT: Preferences.Key<Int> = intPreferencesKey("keyboard_height_dp")
        private val KEY_FUZZY_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("fuzzy_enabled")
        private val KEY_FUZZY_RULES: Preferences.Key<Set<String>> = stringSetPreferencesKey("fuzzy_rules")
        private val KEY_ACTIVE_SCHEMA: Preferences.Key<String> = stringPreferencesKey("active_schema_id")
        private val KEY_ENGLISH_CANDIDATES: Preferences.Key<Boolean> = booleanPreferencesKey("english_candidates_enabled")
        private val KEY_EMOJI_SUGGESTION: Preferences.Key<Boolean> = booleanPreferencesKey("emoji_suggestion_enabled")
        private val KEY_KEY_CORRECTION: Preferences.Key<Boolean> = booleanPreferencesKey("key_correction_enabled")
        private val KEY_CONTEXT_PREDICT_MODE: Preferences.Key<String> = stringPreferencesKey("context_predict_mode")
        private val KEY_AUTO_ENCODE_WORDS: Preferences.Key<Boolean> = booleanPreferencesKey("auto_encode_words_enabled")
        private val KEY_SWIPE_BACKSPACE_CLEAR: Preferences.Key<Boolean> = booleanPreferencesKey("swipe_backspace_clear_enabled")
        private val KEY_PREEDIT_POSITION: Preferences.Key<String> = stringPreferencesKey("preedit_position")
        private val KEY_EMOJI_USAGE: Preferences.Key<String> = stringPreferencesKey("emoji_usage_json")
        private val KEY_SYMBOL_USAGE: Preferences.Key<String> = stringPreferencesKey("symbol_usage_json")
        private val KEY_GH_REPO: Preferences.Key<String> = stringPreferencesKey("gh_sync_repo")
        private val KEY_GH_TOKEN_ENC: Preferences.Key<String> = stringPreferencesKey("gh_sync_token_enc")
        private val KEY_GH_DEVICE_ID: Preferences.Key<String> = stringPreferencesKey("gh_sync_device_id")
        private val KEY_GH_LAST_SYNC_MS: Preferences.Key<Long> = androidx.datastore.preferences.core.longPreferencesKey("gh_sync_last_ms")
        private val KEY_GH_MERGED_SHAS: Preferences.Key<String> = stringPreferencesKey("gh_sync_merged_shas_json")
    }
}
