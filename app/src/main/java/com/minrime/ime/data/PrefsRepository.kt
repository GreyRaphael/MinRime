package com.minrime.ime.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.minrime.ime.rime.FuzzyPinyinConfig
import com.minrime.ime.rime.FuzzyRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.minRimeDataStore by preferencesDataStore(name = "minrime_prefs")

data class MinRimeSettings(
    val keyboardHeightDp: Int = DEFAULT_KEYBOARD_HEIGHT_DP,
    val fuzzyPinyin: FuzzyPinyinConfig = FuzzyPinyinConfig(),
    val activeSchemaId: String = "",
    val frequentEmojis: List<String> = SymbolEmojiData.DEFAULT_FREQUENT_EMOJIS,
    val frequentSymbols: List<String> = SymbolEmojiData.DEFAULT_COMMON_SYMBOLS,
) {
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
        private val KEY_EMOJI_USAGE: Preferences.Key<String> = stringPreferencesKey("emoji_usage_json")
        private val KEY_SYMBOL_USAGE: Preferences.Key<String> = stringPreferencesKey("symbol_usage_json")
    }
}
