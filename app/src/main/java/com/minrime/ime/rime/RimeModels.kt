package com.minrime.ime.rime

import kotlinx.serialization.Serializable

@Serializable
data class RimeCandidate(
    val text: String,
    val comment: String = "",
)

@Serializable
data class RimeContext(
    val composing: Boolean = false,
    val preedit: String = "",
    val cursorPos: Int = 0,
    val highlighted: Int = 0,
    val candidates: List<RimeCandidate> = emptyList(),
)

@Serializable
data class RimeSchemaInfo(
    val id: String,
    val name: String,
)

data class RimeKeyResult(
    val handled: Boolean,
    val commitText: String? = null,
    val context: RimeContext = RimeContext(),
)

sealed interface RimeEngineStatus {
    data object Uninitialized : RimeEngineStatus
    data object NativeMissing : RimeEngineStatus
    data object NoDictionary : RimeEngineStatus
    data object Deploying : RimeEngineStatus
    data class Ready(val schemaId: String, val schemaName: String) : RimeEngineStatus
    data class Error(val message: String) : RimeEngineStatus
}

/**
 * Minimal abstraction over the Rime engine so ImeController can be unit tested without JNI.
 */
interface RimeBackend {
    val isReady: Boolean
    val hasEnglishSchema: Boolean get() = false
    val englishSchemaProvidesSmartSpacing: Boolean get() = false
    suspend fun processKey(keycode: Int, mask: Int = 0): RimeKeyResult
    suspend fun selectCandidate(index: Int): RimeKeyResult
    suspend fun deleteCandidate(index: Int): RimeContext
    suspend fun fetchCandidates(maxCandidates: Int): RimeContext? = null
    suspend fun clearComposition(): RimeContext
    suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean)
    suspend fun flushUserData()
}
