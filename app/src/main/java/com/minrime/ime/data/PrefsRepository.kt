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
    val recentEmojis: List<String> = emptyList(),
) {
    companion object {
        const val MIN_KEYBOARD_HEIGHT_DP = 220
        const val MAX_KEYBOARD_HEIGHT_DP = 360
        const val DEFAULT_KEYBOARD_HEIGHT_DP = 264
    }
}

class PrefsRepository(context: Context) {

    private val dataStore = context.applicationContext.minRimeDataStore

    val settingsFlow: Flow<MinRimeSettings> = dataStore.data.map { prefs ->
        MinRimeSettings(
            keyboardHeightDp = (prefs[KEY_HEIGHT] ?: MinRimeSettings.DEFAULT_KEYBOARD_HEIGHT_DP)
                .coerceIn(MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP, MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP),
            fuzzyPinyin = FuzzyPinyinConfig(
                enabled = prefs[KEY_FUZZY_ENABLED] ?: false,
                ruleIds = prefs[KEY_FUZZY_RULES] ?: FuzzyRule.DEFAULT_RULE_IDS,
            ),
            activeSchemaId = prefs[KEY_ACTIVE_SCHEMA] ?: "",
            recentEmojis = (prefs[KEY_RECENT_EMOJIS] ?: "")
                .split('|')
                .filter { it.isNotBlank() },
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

    suspend fun recordRecentEmoji(emoji: String) {
        if (emoji.isBlank()) return
        dataStore.edit { prefs ->
            val existing = (prefs[KEY_RECENT_EMOJIS] ?: "")
                .split('|')
                .filter { it.isNotBlank() && it != emoji }
            val updated = (listOf(emoji) + existing).take(MAX_RECENT_EMOJIS)
            prefs[KEY_RECENT_EMOJIS] = updated.joinToString("|")
        }
    }

    companion object {
        private const val MAX_RECENT_EMOJIS = 24
        private val KEY_HEIGHT: Preferences.Key<Int> = intPreferencesKey("keyboard_height_dp")
        private val KEY_FUZZY_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("fuzzy_enabled")
        private val KEY_FUZZY_RULES: Preferences.Key<Set<String>> = stringSetPreferencesKey("fuzzy_rules")
        private val KEY_ACTIVE_SCHEMA: Preferences.Key<String> = stringPreferencesKey("active_schema_id")
        private val KEY_RECENT_EMOJIS: Preferences.Key<String> = stringPreferencesKey("recent_emojis")
    }
}
