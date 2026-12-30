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
import kotlinx.coroutines.flow.map

private val Context.minRimeDataStore by preferencesDataStore(name = "minrime_prefs")

enum class PreeditPosition(val prefValue: String) {
    INLINE_LEFT("inline_left"),
    TOP_BAR("top_bar");

    companion object {
        fun fromPref(value: String?): PreeditPosition =
            entries.firstOrNull { it.prefValue == value } ?: INLINE_LEFT
    }
}

data class MinRimeSettings(
    val keyboardHeightDp: Int = DEFAULT_KEYBOARD_HEIGHT_DP,
    val fuzzyPinyin: FuzzyPinyinConfig = FuzzyPinyinConfig(),
    val activeSchemaId: String = "",
    val englishCandidatesEnabled: Boolean = true,
    val emojiSuggestionEnabled: Boolean = true,
    val keyCorrectionEnabled: Boolean = false,
    val contextPredictMode: ContextPredictMode = ContextPredictMode.OFF,
    val autoEncodeWordsEnabled: Boolean = false,
    val swipeBackspaceClearEnabled: Boolean = false,
    val preeditPosition: PreeditPosition = PreeditPosition.INLINE_LEFT,
    val frequentEmojis: List<String> = SymbolEmojiData.DEFAULT_FREQUENT_EMOJIS,
    val frequentSymbols: List<String> = SymbolEmojiData.DEFAULT_COMMON_SYMBOLS,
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

    val settingsFlow: Flow<MinRimeSettings> = dataStore.data.map { prefs ->
        val emojiEntries = UsageRanking.decode(prefs[KEY_EMOJI_USAGE])
        val symbolEntries = UsageRanking.decode(prefs[KEY_SYMBOL_USAGE])
        MinRimeSettings(
            keyboardHeightDp = (prefs[KEY_HEIGHT] ?: MinRimeSettings.DEFAULT_KEYBOARD_HEIGHT_DP)
                .coerceIn(MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP, MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP),
            fuzzyPinyin = FuzzyPinyinConfig(
                enabled = prefs[KEY_FUZZY_ENABLED] ?: false,
                ruleIds = prefs[KEY_FUZZY_RULES] ?: FuzzyRule.DEFAULT_RULE_IDS,
            ),
            activeSchemaId = prefs[KEY_ACTIVE_SCHEMA] ?: "",
            englishCandidatesEnabled = prefs[KEY_ENGLISH_CANDIDATES] ?: true,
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
    }
}
