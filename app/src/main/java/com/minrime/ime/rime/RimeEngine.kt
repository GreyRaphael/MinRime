package com.minrime.ime.rime

import android.content.Context
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors

/**
 * Thread-safe, single-threaded dispatcher wrapper around librime JNI.
 * All native calls execute serially off the main thread.
 */
class RimeEngine(context: Context) : RimeBackend {

    private val appContext = context.applicationContext
    val sharedDir: File = File(appContext.filesDir, "rime/shared")
    val userDir: File = File(appContext.filesDir, "rime/user")

    private val dispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MinRime-RimeThread").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var started = false
    @Volatile
    private var sessionId: Long = 0L
    @Volatile
    private var desiredAsciiMode: Boolean = false
    @Volatile
    private var activeSchemaId: String = ""
    private var currentFuzzy: FuzzyPinyinConfig = FuzzyPinyinConfig()
    private var currentFeatures: RimeFeatureOptions = RimeFeatureOptions()

    private val _status = MutableStateFlow<RimeEngineStatus>(RimeEngineStatus.Uninitialized)
    val status: StateFlow<RimeEngineStatus> = _status.asStateFlow()

    override val isReady: Boolean
        get() = _status.value is RimeEngineStatus.Ready && sessionId != 0L

    suspend fun initialize(
        preferredSchemaId: String = "",
        fuzzy: FuzzyPinyinConfig = FuzzyPinyinConfig(),
        features: RimeFeatureOptions = RimeFeatureOptions(),
    ) {
        withContext(dispatcher) {
            currentFuzzy = fuzzy
            currentFeatures = features
            if (!RimeNative.isLibraryLoaded) {
                _status.value = RimeEngineStatus.NativeMissing
                return@withContext
            }

            sharedDir.mkdirs()
            userDir.mkdirs()

            val hasSchemas = userDir.listFiles()
                ?.any { it.isFile && it.name.endsWith(".schema.yaml") } == true
            if (!hasSchemas) {
                _status.value = RimeEngineStatus.NoDictionary
                return@withContext
            }

            _status.value = RimeEngineStatus.Deploying
            try {
                val detected = preferredSchemaId.ifBlank {
                    DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
                }
                if (detected.isNotBlank()) {
                    ensureSchemaPatchAndDefault(detected, fuzzy, features)
                }

                if (!started) {
                    val ok = RimeNative.nativeStartup(
                        sharedDir.absolutePath,
                        userDir.absolutePath,
                        "rime.minrime",
                    )
                    if (!ok) {
                        _status.value = RimeEngineStatus.Error("librime startup failed")
                        return@withContext
                    }
                    started = true
                }
                recreateSessionAndSelect(detected)
            } catch (t: Throwable) {
                _status.value = RimeEngineStatus.Error(t.message ?: "Rime init error")
            }
        }
    }

    suspend fun importDictionaryZip(
        inputStream: InputStream,
        fuzzy: FuzzyPinyinConfig,
        features: RimeFeatureOptions = currentFeatures,
    ): Result<DictImportResult> = withContext(dispatcher) {
        currentFuzzy = fuzzy
        currentFeatures = features
        if (!RimeNative.isLibraryLoaded) {
            return@withContext Result.failure(IllegalStateException("librime native library missing"))
        }
        _status.value = RimeEngineStatus.Deploying
        runCatching {
            destroyCurrentSession()
            val result = DictImporter.importZip(inputStream, userDir, fuzzy, features)
            redeployOrStartup(result.schemaId)
            result
        }.onFailure { err ->
            _status.value = RimeEngineStatus.Error(err.message ?: "Dictionary import failed")
        }
    }

    suspend fun importGramModel(
        inputStream: InputStream,
        fileName: String,
        fuzzy: FuzzyPinyinConfig,
        features: RimeFeatureOptions = currentFeatures,
    ): Result<String> = withContext(dispatcher) {
        currentFuzzy = fuzzy
        currentFeatures = features
        if (!RimeNative.isLibraryLoaded) {
            return@withContext Result.failure(IllegalStateException("librime native library missing"))
        }
        _status.value = RimeEngineStatus.Deploying
        runCatching {
            destroyCurrentSession()
            val modelName = DictImporter.importGram(inputStream, fileName, userDir)
            val targetSchema = activeSchemaId.ifBlank {
                DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
            }
            if (targetSchema.isNotBlank()) {
                FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, targetSchema, fuzzy, modelName, features)
                redeployOrStartup(targetSchema)
            }
            modelName
        }.onFailure { err ->
            _status.value = RimeEngineStatus.Error(err.message ?: "Grammar model import failed")
        }
    }

    suspend fun applyFuzzyPinyin(fuzzy: FuzzyPinyinConfig) {
        withContext(dispatcher) {
            currentFuzzy = fuzzy
            val targetSchema = activeSchemaId.ifBlank {
                DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
            }
            if (targetSchema.isBlank()) return@withContext
            val gram = findInstalledGramName()
            FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, targetSchema, fuzzy, gram, currentFeatures)
            if (started) {
                _status.value = RimeEngineStatus.Deploying
                destroyCurrentSession()
                redeployOrStartup(targetSchema)
            }
        }
    }

    suspend fun applyFeatureOptions(features: RimeFeatureOptions) {
        withContext(dispatcher) {
            val patchChanged = currentFeatures.keyCorrection != features.keyCorrection ||
                currentFeatures.autoEncodeWords != features.autoEncodeWords
            currentFeatures = features

            if (sessionId != 0L && started) {
                applySessionOptionsForSchema(sessionId, activeSchemaId)
            }

            if (patchChanged) {
                val targetSchema = activeSchemaId.ifBlank {
                    DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
                }
                if (targetSchema.isBlank()) return@withContext
                val gram = findInstalledGramName()
                FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, targetSchema, currentFuzzy, gram, features)
                if (started) {
                    _status.value = RimeEngineStatus.Deploying
                    destroyCurrentSession()
                    redeployOrStartup(targetSchema)
                }
            }
        }
    }

    suspend fun deploy() {
        withContext(dispatcher) {
            if (!RimeNative.isLibraryLoaded) return@withContext
            val targetSchema = activeSchemaId.ifBlank {
                DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
            }
            if (targetSchema.isBlank()) {
                _status.value = RimeEngineStatus.NoDictionary
                return@withContext
            }
            _status.value = RimeEngineStatus.Deploying
            destroyCurrentSession()
            redeployOrStartup(targetSchema)
        }
    }

    override suspend fun processKey(keycode: Int, mask: Int): RimeKeyResult =
        withContext(dispatcher) {
            if (!isReady) return@withContext RimeKeyResult(handled = false)
            val handled = RimeNative.nativeProcessKey(sessionId, keycode, mask)
            val commit = RimeNative.nativeGetCommit(sessionId)
            val context = readContextLocked()
            RimeKeyResult(handled = handled, commitText = commit, context = context)
        }

    override suspend fun selectCandidate(index: Int): RimeKeyResult =
        withContext(dispatcher) {
            if (!isReady) return@withContext RimeKeyResult(handled = false)
            val ok = RimeNative.nativeSelectCandidate(sessionId, index)
            val commit = RimeNative.nativeGetCommit(sessionId)
            val context = readContextLocked()
            RimeKeyResult(handled = ok, commitText = commit, context = context)
        }

    override suspend fun deleteCandidate(index: Int): RimeContext =
        withContext(dispatcher) {
            if (!isReady) return@withContext RimeContext()
            RimeNative.nativeDeleteCandidate(sessionId, index)
            readContextLocked()
        }

    override suspend fun clearComposition(): RimeContext =
        withContext(dispatcher) {
            if (!isReady) return@withContext RimeContext()
            RimeNative.nativeClearComposition(sessionId)
            readContextLocked()
        }

    override suspend fun setAsciiMode(ascii: Boolean) {
        withContext(dispatcher) {
            desiredAsciiMode = ascii
            if (isReady) {
                RimeNative.nativeSetOption(sessionId, "ascii_mode", ascii)
                // Always keep half-width punctuation on the main keyboard.
                RimeNative.nativeSetOption(sessionId, "ascii_punct", true)
            }
        }
    }

    override suspend fun flushUserData() {
        withContext(dispatcher) {
            if (isReady) {
                RimeNative.nativeClearComposition(sessionId)
            }
        }
    }

    private fun ensureSchemaPatchAndDefault(
        schemaId: String,
        fuzzy: FuzzyPinyinConfig,
        features: RimeFeatureOptions,
    ) {
        val defaultCustom = File(userDir, "default.custom.yaml")
        if (!defaultCustom.exists()) {
            DictImporter.writeDefaultCustomYaml(userDir, schemaId)
        }
        // Only writes when missing or content differs, so existing installs pick up patch updates
        // cleanly without triggering unnecessary redeploys on normal startups.
        FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, schemaId, fuzzy, findInstalledGramName(), features)
    }

    private fun findInstalledGramName(): String? =
        userDir.listFiles()
            ?.firstOrNull { it.isFile && it.name.endsWith(".gram") }
            ?.nameWithoutExtension

    private fun redeployOrStartup(schemaId: String) {
        if (!started) {
            val ok = RimeNative.nativeStartup(
                sharedDir.absolutePath,
                userDir.absolutePath,
                "rime.minrime",
            )
            if (!ok) {
                _status.value = RimeEngineStatus.Error("librime startup failed")
                return
            }
            started = true
        } else {
            RimeNative.nativeDeploy()
        }
        recreateSessionAndSelect(schemaId)
    }

    private fun recreateSessionAndSelect(preferredSchemaId: String) {
        destroyCurrentSession()
        val sid = RimeNative.nativeCreateSession()
        if (sid == 0L) {
            _status.value = RimeEngineStatus.Error("Failed to create Rime session")
            return
        }
        sessionId = sid
        if (preferredSchemaId.isNotBlank()) {
            RimeNative.nativeSelectSchema(sid, preferredSchemaId)
        }
        RimeNative.nativeSetOption(sid, "ascii_mode", desiredAsciiMode)
        RimeNative.nativeSetOption(sid, "ascii_punct", true)

        val currentId = RimeNative.nativeGetCurrentSchema(sid).orEmpty().ifBlank { preferredSchemaId }
        activeSchemaId = currentId
        applySessionOptionsForSchema(sid, currentId)
        val schemas = runCatching {
            json.decodeFromString<List<RimeSchemaInfo>>(RimeNative.nativeGetSchemaListJson())
        }.getOrDefault(emptyList())
        val schemaName = schemas.firstOrNull { it.id == currentId }?.name ?: currentId
        runCatching {
            DictPruner.cleanupCompiledDictSources(userDir, currentId)
        }
        _status.value = RimeEngineStatus.Ready(currentId, schemaName)
    }

    private fun applySessionOptionsForSchema(sid: Long, schemaId: String) {
        when {
            schemaId == "wanxiang_lite" -> {
                RimeNative.nativeSetOption(sid, "comment_off", false)
                RimeNative.nativeSetOption(sid, "toneless_hint", true)
            }
            schemaId.startsWith("wanxiang") -> {
                // Toned Wanxiang schemas (e.g. rime-wanxiang-base / pro) expose real word-level tones.
                RimeNative.nativeSetOption(sid, "comment_off", false)
                RimeNative.nativeSetOption(sid, "toneless_hint", false)
                RimeNative.nativeSetOption(sid, "tone_hint", true)
            }
        }

        // Candidate Emoji suggestions (wanxiang/rime_ice/rime_frost use "emoji", oh-my-rime uses "emoji_suggestion").
        RimeNative.nativeSetOption(sid, "emoji", currentFeatures.emojiSuggestion)
        RimeNative.nativeSetOption(sid, "emoji_suggestion", currentFeatures.emojiSuggestion)

        // Mutually exclusive Wanxiang context prediction switch group.
        when (currentFeatures.contextPredictMode) {
            ContextPredictMode.OFF -> {
                RimeNative.nativeSetOption(sid, "user_predict_reorder", false)
                RimeNative.nativeSetOption(sid, "user_predict_post", false)
                RimeNative.nativeSetOption(sid, "user_predict_off", true)
            }
            ContextPredictMode.REORDER -> {
                RimeNative.nativeSetOption(sid, "user_predict_off", false)
                RimeNative.nativeSetOption(sid, "user_predict_post", false)
                RimeNative.nativeSetOption(sid, "user_predict_reorder", true)
            }
            ContextPredictMode.POST -> {
                RimeNative.nativeSetOption(sid, "user_predict_off", false)
                RimeNative.nativeSetOption(sid, "user_predict_reorder", false)
                RimeNative.nativeSetOption(sid, "user_predict_post", true)
            }
        }
    }

    private fun destroyCurrentSession() {
        if (sessionId != 0L && started) {
            RimeNative.nativeDestroySession(sessionId)
        }
        sessionId = 0L
    }

    private fun readContextLocked(): RimeContext {
        val raw = RimeNative.nativeGetContextJson(sessionId, MAX_CANDIDATES) ?: return RimeContext()
        return runCatching { json.decodeFromString<RimeContext>(raw) }.getOrDefault(RimeContext())
    }

    companion object {
        private const val MAX_CANDIDATES = 80
    }
}
