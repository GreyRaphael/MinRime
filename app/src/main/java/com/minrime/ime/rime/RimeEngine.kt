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
import java.io.OutputStream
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
    private var desiredUseEnglishSchema: Boolean = false
    @Volatile
    private var desiredAsciiDirect: Boolean = false
    @Volatile
    private var primarySchemaId: String = ""
    @Volatile
    private var englishSchemaId: String = ""
    @Volatile
    private var currentSessionSchemaId: String = ""
    private var currentFuzzy: FuzzyPinyinConfig = FuzzyPinyinConfig()
    private var currentFeatures: RimeFeatureOptions = RimeFeatureOptions()

    private val _status = MutableStateFlow<RimeEngineStatus>(RimeEngineStatus.Uninitialized)
    val status: StateFlow<RimeEngineStatus> = _status.asStateFlow()

    override val isReady: Boolean
        get() = _status.value is RimeEngineStatus.Ready && sessionId != 0L

    override val hasEnglishSchema: Boolean
        get() = englishSchemaId.isNotBlank()

    override val englishSchemaProvidesSmartSpacing: Boolean
        get() = englishSchemaId == "wanxiang_english"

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

            val detected = preferredSchemaId.ifBlank {
                DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
            }
            val patchChanged = if (detected.isNotBlank()) {
                ensureSchemaPatchAndDefault(detected, fuzzy, features)
            } else {
                false
            }

            // Idempotent fast-path: if already running and schema patch didn't change, keep the
            // live session warm instead of tearing it down on IME service recreation.
            if (started && sessionId != 0L && _status.value is RimeEngineStatus.Ready && !patchChanged) {
                applySessionOptionsForSchema(sessionId, currentSessionSchemaId.ifBlank { primarySchemaId })
                return@withContext
            }

            _status.value = RimeEngineStatus.Deploying
            try {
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
                    if (patchChanged && detected.isNotBlank()) {
                        val builtSchema = File(userDir, "build/$detected.schema.yaml")
                        val customPatch = File(userDir, "$detected.custom.yaml")
                        if (!builtSchema.isFile || builtSchema.lastModified() < customPatch.lastModified()) {
                            RimeNative.nativeDeploy()
                        }
                    }
                } else if (patchChanged && detected.isNotBlank()) {
                    destroyCurrentSession()
                    RimeNative.nativeDeploy()
                }
                val needsCleanup = patchChanged || hasUnprunedRootDict(userDir)
                recreateSessionAndSelect(detected, runPostDeployCleanup = needsCleanup)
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
            val targetSchema = primarySchemaId.ifBlank {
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
            val targetSchema = primarySchemaId.ifBlank {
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
            val targetSchema = primarySchemaId.ifBlank {
                DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
            }
            val patchFlagsChanged = currentFeatures.keyCorrection != features.keyCorrection ||
                currentFeatures.autoEncodeWords != features.autoEncodeWords
            currentFeatures = features

            val patchFileUpdated = if (targetSchema.isNotBlank() &&
                (patchFlagsChanged || features.contextPredictMode != ContextPredictMode.OFF)
            ) {
                val gram = findInstalledGramName()
                FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, targetSchema, currentFuzzy, gram, features)
            } else {
                false
            }

            if ((patchFlagsChanged || patchFileUpdated) && targetSchema.isNotBlank() && started) {
                _status.value = RimeEngineStatus.Deploying
                destroyCurrentSession()
                redeployOrStartup(targetSchema)
                return@withContext
            }

            if (sessionId != 0L && started) {
                applySessionOptionsForSchema(sessionId, currentSessionSchemaId.ifBlank { primarySchemaId })
            }
        }
    }

    suspend fun applySettingsSnapshot(
        fuzzy: FuzzyPinyinConfig,
        features: RimeFeatureOptions,
    ) {
        withContext(dispatcher) {
            currentFuzzy = fuzzy
            currentFeatures = features
            val targetSchema = primarySchemaId.ifBlank {
                DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
            }
            if (targetSchema.isBlank()) return@withContext
            val gram = findInstalledGramName()
            val patchChanged = FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, targetSchema, fuzzy, gram, features)
            if (patchChanged && started) {
                _status.value = RimeEngineStatus.Deploying
                destroyCurrentSession()
                redeployOrStartup(targetSchema)
            } else if (sessionId != 0L && started) {
                applySessionOptionsForSchema(sessionId, currentSessionSchemaId.ifBlank { primarySchemaId })
            }
        }
    }

    suspend fun deploy() {
        withContext(dispatcher) {
            if (!RimeNative.isLibraryLoaded) return@withContext
            val targetSchema = primarySchemaId.ifBlank {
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

    /**
     * Triggers native librime user dictionary sync (`RimeSyncUserData`) and packages all
     * generated `*.userdb.txt` snapshots into a standard ZIP archive. When [appPrefsJson] is
     * provided (local backups), also bundles portable MinRime preferences (`minrime-prefs.json`).
     */
    suspend fun exportUserDictZip(
        outputStream: OutputStream,
        appPrefsJson: String? = null,
    ): Result<UserDictSyncSummary> =
        withContext(dispatcher) {
            if (!RimeNative.isLibraryLoaded || !started) {
                return@withContext Result.failure(IllegalStateException("Rime engine not ready"))
            }
            val targetSchema = primarySchemaId.ifBlank {
                DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
            }
            if (targetSchema.isBlank()) {
                return@withContext Result.failure(IllegalStateException("No active dictionary schema"))
            }
            runCatching {
                destroyCurrentSession()
                if (!RimeNative.nativeSyncUserData()) {
                    throw IllegalStateException("Rime sync_user_data failed")
                }
                val snapshots = UserDictSyncManager.findSyncedUserDictFiles(userDir)
                UserDictSyncManager.writeUserDictZip(snapshots, outputStream, appPrefsJson)
            }.also {
                recreateSessionAndSelect(targetSchema, runPostDeployCleanup = false)
            }
        }

    /**
     * Losslessly merges one or more Rime `*.userdb.txt` snapshots (from a MinRime backup ZIP,
     * desktop Rime sync ZIP, or standalone `.userdb.txt` file) into local LevelDB user dicts
     * using librime's native `UserDictManager::Restore` + `RimeSyncUserData`.
     * When [includeAppPrefs] is true (local backups), also returns any bundled `minrime-prefs.json`.
     */
    suspend fun importUserDictBackup(
        inputStream: InputStream,
        fileName: String,
        includeAppPrefs: Boolean = false,
    ): Result<UserDictSyncSummary> = withContext(dispatcher) {
        if (!RimeNative.isLibraryLoaded || !started) {
            return@withContext Result.failure(IllegalStateException("Rime engine not ready"))
        }
        val targetSchema = primarySchemaId.ifBlank {
            DictImporter.detectPrimaryFullPinyinSchema(userDir).orEmpty()
        }
        if (targetSchema.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No active dictionary schema"))
        }

        val staging = File(userDir.parentFile, "userdict_import_${System.currentTimeMillis()}")
        var touchedSession = false
        try {
            val staged = UserDictSyncManager.extractBackupToStaging(
                inputStream = inputStream,
                fileName = fileName,
                stagingDir = staging,
                allowPrefsOnly = includeAppPrefs,
            )
            val snapshots = staged.snapshots
            val mergedNames = LinkedHashSet<String>()

            if (snapshots.isNotEmpty()) {
                destroyCurrentSession()
                touchedSession = true

                // Ensure installation.yaml & deployer user_id exist before creating/merging any fresh userdb.
                if (!File(userDir, "installation.yaml").isFile) {
                    RimeNative.nativeSyncUserData()
                }

                for (snapshot in snapshots) {
                    if (RimeNative.nativeRestoreUserDict(snapshot.absolutePath)) {
                        mergedNames += UserDictSyncManager.extractDbName(snapshot)
                    }
                }
                require(mergedNames.isNotEmpty() || (includeAppPrefs && !staged.appPrefsJson.isNullOrBlank())) {
                    "Failed to merge user dictionary snapshots"
                }

                // Refresh local sync/<installation_id>/*.userdb.txt snapshots with merged entries.
                RimeNative.nativeSyncUserData()
            }

            Result.success(
                UserDictSyncSummary(
                    dictNames = mergedNames.toList(),
                    appPrefsJson = if (includeAppPrefs) staged.appPrefsJson else null,
                ),
            )
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            staging.deleteRecursively()
            if (touchedSession) {
                recreateSessionAndSelect(targetSchema, runPostDeployCleanup = false)
            }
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

    override suspend fun fetchCandidates(maxCandidates: Int): RimeContext? =
        withContext(dispatcher) {
            if (!isReady) return@withContext null
            readContextLocked(maxCandidates)
        }

    override suspend fun clearComposition(): RimeContext =
        withContext(dispatcher) {
            if (!isReady) return@withContext RimeContext()
            RimeNative.nativeClearComposition(sessionId)
            readContextLocked()
        }

    override suspend fun setInputMode(useEnglishSchema: Boolean, asciiDirect: Boolean) {
        withContext(dispatcher) {
            desiredUseEnglishSchema = useEnglishSchema
            desiredAsciiDirect = asciiDirect
            if (!isReady) return@withContext

            val targetSchema = if (useEnglishSchema && !asciiDirect && englishSchemaId.isNotBlank()) {
                englishSchemaId
            } else {
                primarySchemaId
            }
            if (targetSchema.isNotBlank() && currentSessionSchemaId != targetSchema) {
                if (RimeNative.nativeSelectSchema(sessionId, targetSchema)) {
                    currentSessionSchemaId = targetSchema
                    applySessionOptionsForSchema(sessionId, targetSchema)
                }
            }
            val effectiveAscii = asciiDirect || (useEnglishSchema && englishSchemaId.isBlank())
            RimeNative.nativeSetOption(sessionId, "ascii_mode", effectiveAscii)
            // Always keep half-width punctuation on the main keyboard.
            RimeNative.nativeSetOption(sessionId, "ascii_punct", true)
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
    ): Boolean {
        val detectedEnglish = DictImporter.detectEnglishSchema(userDir)
        DictImporter.writeDefaultCustomYaml(userDir, schemaId, detectedEnglish)
        // Only writes when missing or content differs, so existing installs pick up patch updates
        // cleanly without triggering unnecessary redeploys on normal startups.
        return FuzzyPinyinPatchWriter.writeSchemaPatch(userDir, schemaId, fuzzy, findInstalledGramName(), features)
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
        recreateSessionAndSelect(schemaId, runPostDeployCleanup = true)
    }

    private fun hasUnprunedRootDict(dir: File): Boolean =
        dir.listFiles()?.any { f ->
            f.isFile && f.name.endsWith(".dict.yaml") && f.name != "custom_phrase.dict.yaml"
        } == true

    private fun recreateSessionAndSelect(
        preferredSchemaId: String,
        runPostDeployCleanup: Boolean,
    ) {
        destroyCurrentSession()
        val sid = RimeNative.nativeCreateSession()
        if (sid == 0L) {
            _status.value = RimeEngineStatus.Error("Failed to create Rime session")
            return
        }
        sessionId = sid
        val detectedEnglish = DictImporter.detectEnglishSchema(userDir).orEmpty()
        englishSchemaId = detectedEnglish

        if (preferredSchemaId.isNotBlank()) {
            RimeNative.nativeSelectSchema(sid, preferredSchemaId)
        }
        val resolvedPrimary = RimeNative.nativeGetCurrentSchema(sid).orEmpty().ifBlank { preferredSchemaId }
        primarySchemaId = resolvedPrimary
        currentSessionSchemaId = resolvedPrimary

        val schemas = runCatching {
            json.decodeFromString<List<RimeSchemaInfo>>(RimeNative.nativeGetSchemaListJson())
        }.getOrDefault(emptyList())
        val schemaName = schemas.firstOrNull { it.id == resolvedPrimary }?.name ?: resolvedPrimary

        val startInEnglish = desiredUseEnglishSchema && !desiredAsciiDirect && detectedEnglish.isNotBlank()
        val initialSchema = if (startInEnglish) detectedEnglish else resolvedPrimary
        if (initialSchema != currentSessionSchemaId && RimeNative.nativeSelectSchema(sid, initialSchema)) {
            currentSessionSchemaId = initialSchema
        }
        applySessionOptionsForSchema(sid, currentSessionSchemaId)

        val effectiveAscii = desiredAsciiDirect || (desiredUseEnglishSchema && detectedEnglish.isBlank())
        RimeNative.nativeSetOption(sid, "ascii_mode", effectiveAscii)
        RimeNative.nativeSetOption(sid, "ascii_punct", true)

        if (runPostDeployCleanup) {
            runCatching {
                DictPruner.cleanupCompiledDictSources(userDir, resolvedPrimary)
            }
        }
        _status.value = RimeEngineStatus.Ready(resolvedPrimary, schemaName)
    }

    private fun applySessionOptionsForSchema(sid: Long, schemaId: String) {
        if (schemaId == englishSchemaId && englishSchemaId.isNotBlank()) {
            // Pure English candidates without English-to-Chinese translation comments.
            RimeNative.nativeSetOption(sid, "english_chinese", false)
            RimeNative.nativeSetOption(sid, "emoji", currentFeatures.emojiSuggestion)
            RimeNative.nativeSetOption(sid, "emoji_suggestion", currentFeatures.emojiSuggestion)
            return
        }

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

    private fun readContextLocked(maxCandidates: Int = DEFAULT_CANDIDATES): RimeContext {
        val raw = RimeNative.nativeGetContextJson(sessionId, maxCandidates) ?: return RimeContext()
        val parsed = runCatching { json.decodeFromString<RimeContext>(raw) }.getOrDefault(RimeContext())
        return formatContextComments(parsed)
    }

    companion object {
        private const val DEFAULT_CANDIDATES = 24

        internal fun formatContextComments(context: RimeContext): RimeContext {
            if (context.candidates.isEmpty()) return context
            var changed = false
            val formatted = context.candidates.map { cand ->
                val clean = if (cand.comment.isEmpty()) "" else CandidateCommentFormatter.format(cand.comment)
                if (clean != cand.comment) {
                    changed = true
                    cand.copy(comment = clean)
                } else {
                    cand
                }
            }
            return if (changed) context.copy(candidates = formatted) else context
        }
    }
}
