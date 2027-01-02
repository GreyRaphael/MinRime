package com.minrime.ime.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.MinRimeApplication
import com.minrime.ime.R
import com.minrime.ime.data.AppBackupPrefs
import com.minrime.ime.data.AppContainer
import com.minrime.ime.data.GitHubSyncConfig
import com.minrime.ime.data.MinRimeSettings
import com.minrime.ime.data.PreeditPosition
import com.minrime.ime.rime.ContextPredictMode
import com.minrime.ime.rime.FuzzyRule
import com.minrime.ime.rime.RimeEngineStatus
import com.minrime.ime.rime.UserDictSyncManager
import com.minrime.ime.sync.DeviceSyncId
import com.minrime.ime.sync.GitHubSyncClient
import com.minrime.ime.sync.GitHubSyncErrorKind
import com.minrime.ime.sync.GitHubSyncException
import com.minrime.ime.sync.TokenCipher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

class SettingsActivity : ComponentActivity() {

    private val pendingAction = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        pendingAction.value = intent?.getStringExtra(EXTRA_ACTION)

        val container = (application as MinRimeApplication).container
        setContent {
            MinRimeTheme {
                SettingsScreen(
                    container = container,
                    initialAction = pendingAction.value,
                    onConsumeAction = { pendingAction.value = null },
                    onOpenSystemImeSettings = {
                        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    },
                    onShowInputMethodPicker = {
                        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingAction.value = intent.getStringExtra(EXTRA_ACTION)
    }

    companion object {
        const val EXTRA_ACTION = "extra_action"
        const val ACTION_IMPORT_DICT = "import_dict"
        const val ACTION_MANAGE_PHRASES = "manage_phrases"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen(
    container: AppContainer,
    initialAction: String?,
    onConsumeAction: () -> Unit,
    onOpenSystemImeSettings: () -> Unit,
    onShowInputMethodPicker: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val settings by container.prefs.settingsFlow.collectAsState(initial = MinRimeSettings())
    val rimeStatus by container.rimeEngine.status.collectAsState()
    val quickPhrases by container.phrases.phrases.collectAsState()

    var testText by remember { mutableStateOf("") }
    var newQuickPhrase by remember { mutableStateOf("") }
    var hideLauncherIcon by remember { mutableStateOf(isLauncherIconHidden(context)) }
    var syncInProgress by remember { mutableStateOf(false) }
    var gitHubSyncInProgress by remember { mutableStateOf(false) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    val anySyncBusy = syncInProgress || gitHubSyncInProgress

    val effectiveDeviceId = remember(settings.gitHubSync.isConfigured, settings.gitHubSync.deviceId) {
        if (settings.gitHubSync.isConfigured && settings.gitHubSync.deviceId.isNotBlank()) {
            settings.gitHubSync.deviceId
        } else {
            DeviceSyncId.generateForDevice(context, container.rimeEngine.userDir)
        }
    }

    LaunchedEffect(Unit) {
        val prefs = container.prefs.settingsFlow.first()
        if (container.rimeEngine.status.value is RimeEngineStatus.Uninitialized) {
            container.rimeEngine.initialize(prefs.activeSchemaId, prefs.fuzzyPinyin, prefs.rimeFeatures)
        }
    }

    val importDictLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val fileName = queryDisplayName(context, uri) ?: "dictionary.zip"
            val stream = context.contentResolver.openInputStream(uri)
            if (stream == null) {
                snackbarHostState.showSnackbar(context.getString(R.string.msg_import_failed, "Cannot open file"))
                return@launch
            }
            stream.use { input ->
                if (fileName.endsWith(".gram", ignoreCase = true)) {
                    container.rimeEngine.importGramModel(input, fileName, settings.fuzzyPinyin, settings.rimeFeatures)
                        .onSuccess { model ->
                            snackbarHostState.showSnackbar(context.getString(R.string.msg_import_success, model))
                        }
                        .onFailure { err ->
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.msg_import_failed, err.message ?: "error"),
                            )
                        }
                } else {
                    container.rimeEngine.importDictionaryZip(input, settings.fuzzyPinyin, settings.rimeFeatures)
                        .onSuccess { result ->
                            container.prefs.setActiveSchemaId(result.schemaId)
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.msg_import_success, result.schemaId),
                            )
                        }
                        .onFailure { err ->
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.msg_import_failed, err.message ?: "error"),
                            )
                        }
                }
            }
        }
    }

    val exportUserDictLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            syncInProgress = true
            try {
                val stream = context.contentResolver.openOutputStream(uri)
                if (stream == null) {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.msg_userdict_export_failed, "Cannot open file"),
                    )
                    return@launch
                }
                val backupPrefsJson = container.prefs
                    .exportBackupPrefs(container.phrases.phrases.value)
                    .encodeToJson()
                val exportResult = stream.use { out ->
                    container.rimeEngine.exportUserDictZip(out, appPrefsJson = backupPrefsJson)
                }
                exportResult
                    .onSuccess { summary ->
                        val msg = if (summary.count > 0) {
                            context.getString(R.string.msg_userdict_export_success, summary.count)
                        } else {
                            context.getString(R.string.msg_userdict_export_success_prefs_only)
                        }
                        snackbarHostState.showSnackbar(msg)
                    }
                    .onFailure { err ->
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                        snackbarHostState.showSnackbar(
                            context.getString(
                                R.string.msg_userdict_export_failed,
                                err.message ?: "error",
                            ),
                        )
                    }
            } finally {
                syncInProgress = false
            }
        }
    }

    val importUserDictLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            syncInProgress = true
            try {
                val fileName = queryDisplayName(context, uri) ?: "backup.zip"
                val stream = context.contentResolver.openInputStream(uri)
                if (stream == null) {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.msg_userdict_import_failed, "Cannot open file"),
                    )
                    return@launch
                }
                val importResult = stream.use { input ->
                    container.rimeEngine.importUserDictBackup(input, fileName, includeAppPrefs = true)
                }
                importResult
                    .onSuccess { summary ->
                        val restoredPrefs = summary.appPrefsJson?.let { AppBackupPrefs.decodeFromJson(it) }
                        if (restoredPrefs != null) {
                            val updatedSettings = container.prefs.importBackupPrefs(restoredPrefs)
                            if (restoredPrefs.phrases.isNotEmpty()) {
                                container.phrases.replaceAll(restoredPrefs.phrases)
                            }
                            container.rimeEngine.applySettingsSnapshot(
                                updatedSettings.fuzzyPinyin,
                                updatedSettings.rimeFeatures,
                            )
                        }
                        val msg = when {
                            summary.count > 0 && restoredPrefs != null ->
                                context.getString(R.string.msg_userdict_import_success_both, summary.count)
                            restoredPrefs != null ->
                                context.getString(R.string.msg_userdict_import_success_prefs_only)
                            else ->
                                context.getString(R.string.msg_userdict_import_success, summary.count)
                        }
                        snackbarHostState.showSnackbar(msg)
                    }
                    .onFailure { err ->
                        snackbarHostState.showSnackbar(
                            context.getString(
                                R.string.msg_userdict_import_failed,
                                err.message ?: "error",
                            ),
                        )
                    }
            } finally {
                syncInProgress = false
            }
        }
    }

    LaunchedEffect(initialAction) {
        when (initialAction) {
            SettingsActivity.ACTION_IMPORT_DICT -> {
                onConsumeAction()
                importDictLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }

            SettingsActivity.ACTION_MANAGE_PHRASES -> {
                onConsumeAction()
                listState.animateScrollToItem(PHRASES_SECTION_INDEX)
            }
        }
    }

    Scaffold(
        containerColor = MinRimeColors.BgKeyboard,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        color = MinRimeColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MinRimeColors.BgToolbar,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 0. Setup & Test
            item {
                SettingsCard(title = stringResource(R.string.settings_section_setup)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onOpenSystemImeSettings,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MinRimeColors.KeyAccentSurface,
                                contentColor = MinRimeColors.TextPrimary,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.settings_enable_ime), fontSize = 13.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onShowInputMethodPicker,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.settings_switch_ime), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = testText,
                        onValueChange = { testText = it },
                        placeholder = { Text(stringResource(R.string.settings_test_hint), fontSize = 13.sp) },
                        colors = darkTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        maxLines = 3,
                    )
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MinRimeColors.Divider)
                    Spacer(Modifier.height(10.dp))
                    FeatureToggleRow(
                        title = stringResource(R.string.settings_hide_app_icon),
                        description = stringResource(R.string.settings_hide_app_icon_desc),
                        checked = hideLauncherIcon,
                        onCheckedChange = { hidden ->
                            hideLauncherIcon = hidden
                            setLauncherIconHidden(context, hidden)
                        },
                    )
                }
            }

            // 1. Dictionary & Rime Engine
            item {
                SettingsCard(title = stringResource(R.string.settings_section_dict)) {
                    Text(
                        text = rimeStatusLabel(rimeStatus),
                        color = if (rimeStatus is RimeEngineStatus.Ready) MinRimeColors.Accent else MinRimeColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.settings_import_desc),
                        color = MinRimeColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                importDictLauncher.launch(
                                    arrayOf("application/zip", "application/octet-stream", "*/*"),
                                )
                            },
                            enabled = rimeStatus !is RimeEngineStatus.Deploying && !anySyncBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MinRimeColors.KeyAccentSurface,
                                contentColor = MinRimeColors.TextPrimary,
                            ),
                            modifier = Modifier.weight(1.4f),
                        ) {
                            Text(stringResource(R.string.settings_import_dict), fontSize = 13.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    container.rimeEngine.deploy()
                                    snackbarHostState.showSnackbar(context.getString(R.string.msg_deploy_done))
                                }
                            },
                            enabled = rimeStatus !is RimeEngineStatus.Deploying && !anySyncBusy,
                            modifier = Modifier.weight(0.9f),
                        ) {
                            Text(stringResource(R.string.settings_redeploy), fontSize = 12.5.sp, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MinRimeColors.Divider)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_userdict_sync_title),
                        color = MinRimeColors.TextPrimary,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_userdict_sync_desc),
                        color = MinRimeColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                exportUserDictLauncher.launch(UserDictSyncManager.defaultBackupFileName())
                            },
                            enabled = rimeStatus is RimeEngineStatus.Ready && !anySyncBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.settings_userdict_export),
                                fontSize = 12.5.sp,
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                importUserDictLauncher.launch(
                                    arrayOf("application/zip", "text/plain", "application/octet-stream", "*/*"),
                                )
                            },
                            enabled = rimeStatus is RimeEngineStatus.Ready && !anySyncBusy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.settings_userdict_import),
                                fontSize = 12.5.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MinRimeColors.Divider)
                    Spacer(Modifier.height(10.dp))
                    GitHubSyncSection(
                        config = settings.gitHubSync,
                        deviceId = effectiveDeviceId,
                        engineReady = rimeStatus is RimeEngineStatus.Ready,
                        busy = anySyncBusy,
                        syncingNow = gitHubSyncInProgress,
                        onConfigure = { showGitHubDialog = true },
                        onSyncNow = {
                            scope.launch {
                                val pat = TokenCipher.decrypt(settings.gitHubSync.encryptedToken)
                                if (pat.isNullOrBlank()) {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_gh_sync_token_reenter),
                                    )
                                    showGitHubDialog = true
                                    return@launch
                                }
                                gitHubSyncInProgress = true
                                try {
                                    container.gitHubSync.sync(
                                        repo = settings.gitHubSync.repo,
                                        token = pat,
                                        deviceId = effectiveDeviceId,
                                        previouslyMergedShas = settings.gitHubSync.mergedShas,
                                        importBackup = { input, name ->
                                            container.rimeEngine.importUserDictBackup(input, name, includeAppPrefs = false)
                                        },
                                        exportBackup = { out ->
                                            container.rimeEngine.exportUserDictZip(out, appPrefsJson = null)
                                        },
                                    ).onSuccess { outcome ->
                                        container.prefs.recordGitHubSyncSuccess(
                                            syncedAtEpochMs = outcome.syncedAtEpochMs,
                                            mergedShas = outcome.updatedMergedShas,
                                        )
                                        val msg = if (outcome.mergedRemoteFiles > 0) {
                                            context.getString(
                                                R.string.msg_gh_sync_success_merged,
                                                outcome.mergedRemoteFiles,
                                            )
                                        } else {
                                            context.getString(R.string.msg_gh_sync_success_uploaded)
                                        }
                                        snackbarHostState.showSnackbar(msg)
                                    }.onFailure { err ->
                                        snackbarHostState.showSnackbar(
                                            formatGitHubSyncError(context, err),
                                        )
                                    }
                                } finally {
                                    gitHubSyncInProgress = false
                                }
                            }
                        },
                    )
                }
            }

            // 2. Keyboard Height
            item {
                SettingsCard(title = stringResource(R.string.settings_section_keyboard)) {
                    var previewHeightDp by remember(settings.keyboardHeightDp) {
                        mutableIntStateOf(settings.keyboardHeightDp)
                    }
                    Text(
                        text = stringResource(R.string.settings_keyboard_height, previewHeightDp),
                        color = MinRimeColors.TextPrimary,
                        fontSize = 14.sp,
                    )
                    Slider(
                        value = previewHeightDp.toFloat(),
                        onValueChange = { previewHeightDp = it.roundToInt() },
                        onValueChangeFinished = {
                            if (previewHeightDp != settings.keyboardHeightDp) {
                                scope.launch { container.prefs.setKeyboardHeightDp(previewHeightDp) }
                            }
                        },
                        valueRange = MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP.toFloat()..
                            MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MinRimeColors.Accent,
                            activeTrackColor = MinRimeColors.Accent,
                            inactiveTrackColor = MinRimeColors.KeySurface,
                        ),
                    )
                }
            }

            // 3. Input Features (English Candidates, Emoji, Key Correction, Context Predict, Auto-Encode, Swipe Backspace)
            item {
                SettingsCard(title = stringResource(R.string.settings_section_features)) {
                    FeatureToggleRow(
                        title = stringResource(R.string.settings_feature_english_candidates),
                        description = stringResource(R.string.settings_feature_english_candidates_desc),
                        checked = settings.englishCandidatesEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.prefs.setEnglishCandidatesEnabled(enabled)
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    FeatureToggleRow(
                        title = stringResource(R.string.settings_feature_emoji),
                        description = stringResource(R.string.settings_feature_emoji_desc),
                        checked = settings.emojiSuggestionEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.prefs.setEmojiSuggestionEnabled(enabled)
                                container.rimeEngine.applyFeatureOptions(
                                    settings.rimeFeatures.copy(emojiSuggestion = enabled),
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    FeatureToggleRow(
                        title = stringResource(R.string.settings_feature_correction),
                        description = stringResource(R.string.settings_feature_correction_desc),
                        checked = settings.keyCorrectionEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.prefs.setKeyCorrectionEnabled(enabled)
                                container.rimeEngine.applyFeatureOptions(
                                    settings.rimeFeatures.copy(keyCorrection = enabled),
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    FeatureToggleRow(
                        title = stringResource(R.string.settings_feature_auto_encode),
                        description = stringResource(R.string.settings_feature_auto_encode_desc),
                        checked = settings.autoEncodeWordsEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.prefs.setAutoEncodeWordsEnabled(enabled)
                                container.rimeEngine.applyFeatureOptions(
                                    settings.rimeFeatures.copy(autoEncodeWords = enabled),
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    FeatureToggleRow(
                        title = stringResource(R.string.settings_feature_backspace_clear),
                        description = stringResource(R.string.settings_feature_backspace_clear_desc),
                        checked = settings.swipeBackspaceClearEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.prefs.setSwipeBackspaceClearEnabled(enabled)
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MinRimeColors.Divider)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_feature_predict),
                        color = MinRimeColors.TextPrimary,
                        fontSize = 14.sp,
                    )
                    val predictDesc = when (settings.contextPredictMode) {
                        ContextPredictMode.OFF -> stringResource(R.string.settings_feature_predict_desc_off)
                        ContextPredictMode.REORDER -> stringResource(R.string.settings_feature_predict_desc_reorder)
                        ContextPredictMode.POST -> stringResource(R.string.settings_feature_predict_desc_post)
                    }
                    Text(
                        text = predictDesc,
                        color = MinRimeColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    SegmentedOptionSelector(
                        options = listOf(
                            ContextPredictMode.OFF to stringResource(R.string.settings_feature_predict_off),
                            ContextPredictMode.REORDER to stringResource(R.string.settings_feature_predict_reorder),
                            ContextPredictMode.POST to stringResource(R.string.settings_feature_predict_post),
                        ),
                        selected = settings.contextPredictMode,
                        onSelect = { mode ->
                            if (mode != settings.contextPredictMode) {
                                scope.launch {
                                    container.prefs.setContextPredictMode(mode)
                                    container.rimeEngine.applyFeatureOptions(
                                        settings.rimeFeatures.copy(contextPredictMode = mode),
                                    )
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MinRimeColors.Divider)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_feature_preedit_position),
                        color = MinRimeColors.TextPrimary,
                        fontSize = 14.sp,
                    )
                    val preeditDesc = when (settings.preeditPosition) {
                        PreeditPosition.INLINE_LEFT -> stringResource(R.string.settings_feature_preedit_desc_inline)
                        PreeditPosition.TOP_BAR -> stringResource(R.string.settings_feature_preedit_desc_top)
                    }
                    Text(
                        text = preeditDesc,
                        color = MinRimeColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    SegmentedOptionSelector(
                        options = listOf(
                            PreeditPosition.TOP_BAR to stringResource(R.string.settings_feature_preedit_top),
                            PreeditPosition.INLINE_LEFT to stringResource(R.string.settings_feature_preedit_inline),
                        ),
                        selected = settings.preeditPosition,
                        onSelect = { pos ->
                            if (pos != settings.preeditPosition) {
                                scope.launch { container.prefs.setPreeditPosition(pos) }
                            }
                        },
                    )
                }
            }

            // 4. Optional Fuzzy Pinyin
            item {
                SettingsCard(title = stringResource(R.string.settings_section_fuzzy)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_fuzzy_enable),
                                color = MinRimeColors.TextPrimary,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = stringResource(R.string.settings_fuzzy_desc),
                                color = MinRimeColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        MinRimeSwitch(
                            checked = settings.fuzzyPinyin.enabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    container.prefs.setFuzzyEnabled(enabled)
                                    container.rimeEngine.applyFuzzyPinyin(
                                        settings.fuzzyPinyin.copy(enabled = enabled),
                                    )
                                }
                            },
                        )
                    }

                    if (settings.fuzzyPinyin.enabled) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FuzzyRule.entries.forEach { rule ->
                                val selected = rule.id in settings.fuzzyPinyin.ruleIds
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        scope.launch {
                                            container.prefs.toggleFuzzyRule(rule.id)
                                            val nextIds = if (selected) {
                                                settings.fuzzyPinyin.ruleIds - rule.id
                                            } else {
                                                settings.fuzzyPinyin.ruleIds + rule.id
                                            }
                                            container.rimeEngine.applyFuzzyPinyin(
                                                settings.fuzzyPinyin.copy(ruleIds = nextIds),
                                            )
                                        }
                                    },
                                    leadingIcon = if (selected) {
                                        {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_check),
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    label = {
                                        Text(
                                            text = rule.label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = MinRimeColors.SwitchOffBorder,
                                        selectedBorderColor = MinRimeColors.ToggleActiveBorder,
                                        borderWidth = 1.dp,
                                        selectedBorderWidth = 1.2.dp,
                                    ),
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = MinRimeColors.SwitchOffTrack,
                                        labelColor = MinRimeColors.IconIdle,
                                        selectedContainerColor = MinRimeColors.ToggleActiveBg,
                                        selectedLabelColor = Color.White,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            // 5. Manage Quick Phrases
            item {
                SettingsCard(title = stringResource(R.string.settings_manage_phrases)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newQuickPhrase,
                            onValueChange = { newQuickPhrase = it },
                            placeholder = { Text(stringResource(R.string.phrases_add_hint), fontSize = 13.sp) },
                            colors = darkTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                if (newQuickPhrase.isNotBlank()) {
                                    container.phrases.add(newQuickPhrase)
                                    newQuickPhrase = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MinRimeColors.KeyAccentSurface,
                                contentColor = MinRimeColors.TextPrimary,
                            ),
                        ) {
                            Text(stringResource(R.string.action_add), fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        quickPhrases.forEachIndexed { idx, phrase ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MinRimeColors.KeySurface)
                                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = phrase,
                                    color = MinRimeColors.TextPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(4.dp))
                                DeleteIconButton(onClick = { container.phrases.deleteAt(idx) })
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGitHubDialog) {
        GitHubSyncConfigDialog(
            initialConfig = settings.gitHubSync,
            deviceId = effectiveDeviceId,
            onDismiss = { showGitHubDialog = false },
            onSave = { normalizedRepo, plainTokenOrNull, customDeviceId ->
                scope.launch {
                    val encrypted = if (plainTokenOrNull != null) {
                        runCatching { TokenCipher.encrypt(plainTokenOrNull) }.getOrNull()
                    } else {
                        settings.gitHubSync.encryptedToken.takeIf { it.isNotBlank() }
                    }
                    if (encrypted.isNullOrBlank()) {
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.msg_gh_sync_failed, "Keystore encryption failed"),
                        )
                        return@launch
                    }
                    container.prefs.saveGitHubSyncConfig(
                        repo = normalizedRepo,
                        encryptedToken = encrypted,
                        deviceId = customDeviceId,
                    )
                    showGitHubDialog = false
                    snackbarHostState.showSnackbar(context.getString(R.string.msg_gh_sync_saved))
                }
            },
            onClear = {
                scope.launch {
                    container.prefs.clearGitHubSyncConfig()
                    showGitHubDialog = false
                    snackbarHostState.showSnackbar(context.getString(R.string.msg_gh_sync_cleared))
                }
            },
        )
    }
}

@Composable
private fun darkTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MinRimeColors.TextPrimary,
    unfocusedTextColor = MinRimeColors.TextPrimary,
    focusedLabelColor = MinRimeColors.Accent,
    unfocusedLabelColor = MinRimeColors.TextSecondary,
    focusedPlaceholderColor = MinRimeColors.TextSecondary,
    unfocusedPlaceholderColor = MinRimeColors.TextSecondary,
    focusedBorderColor = MinRimeColors.Accent,
    unfocusedBorderColor = MinRimeColors.SwitchOffBorder,
    cursorColor = MinRimeColors.Accent,
)

@Composable
private fun FeatureToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
        ) {
            Text(
                text = title,
                color = MinRimeColors.TextPrimary,
                fontSize = 14.sp,
            )
            Text(
                text = description,
                color = MinRimeColors.TextSecondary,
                fontSize = 12.sp,
            )
        }
        MinRimeSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

private const val PHRASES_SECTION_INDEX = 5

@Composable
private fun <T> SegmentedOptionSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MinRimeColors.SwitchOffTrack)
            .border(1.dp, MinRimeColors.SwitchOffBorder, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            val shape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(shape)
                    .background(if (active) MinRimeColors.ToggleActiveBg else Color.Transparent)
                    .then(
                        if (active) {
                            Modifier.border(1.dp, MinRimeColors.ToggleActiveBorder, shape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (active) Color.White else MinRimeColors.IconIdle,
                    fontSize = 12.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MinRimeColors.BgPanelCard)
            .padding(14.dp),
    ) {
        Text(
            text = title,
            color = MinRimeColors.Accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        content()
    }
}

private fun launcherAliasComponent(context: Context): ComponentName =
    ComponentName(context, "${context.packageName}.ui.LauncherAlias")

private fun isLauncherIconHidden(context: Context): Boolean =
    context.packageManager.getComponentEnabledSetting(launcherAliasComponent(context)) ==
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED

private fun setLauncherIconHidden(context: Context, hidden: Boolean) {
    val state = if (hidden) {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    } else {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }
    context.packageManager.setComponentEnabledSetting(
        launcherAliasComponent(context),
        state,
        PackageManager.DONT_KILL_APP,
    )
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}

@Composable
private fun GitHubSyncSection(
    config: GitHubSyncConfig,
    deviceId: String,
    engineReady: Boolean,
    busy: Boolean,
    syncingNow: Boolean,
    onConfigure: () -> Unit,
    onSyncNow: () -> Unit,
) {
    if (!config.isConfigured) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_gh_sync_title),
                color = MinRimeColors.TextPrimary,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.settings_gh_sync_not_configured),
                color = MinRimeColors.TextSecondary,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onConfigure,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.settings_gh_sync_configure),
                fontSize = 12.5.sp,
                maxLines = 1,
            )
        }
    } else {
        Text(
            text = stringResource(R.string.settings_gh_sync_title),
            color = MinRimeColors.TextPrimary,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${config.repo} · $deviceId",
            color = MinRimeColors.Accent,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (config.lastSyncEpochMs > 0L) {
                stringResource(R.string.settings_gh_sync_last_time, formatSyncTimestamp(config.lastSyncEpochMs))
            } else {
                stringResource(R.string.settings_gh_sync_never)
            },
            color = MinRimeColors.TextSecondary,
            fontSize = 11.5.sp,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onSyncNow,
                enabled = engineReady && !busy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MinRimeColors.KeyAccentSurface,
                    contentColor = MinRimeColors.TextPrimary,
                ),
                modifier = Modifier.weight(1.35f),
            ) {
                Text(
                    text = stringResource(
                        if (syncingNow) R.string.settings_gh_sync_syncing
                        else R.string.settings_gh_sync_now,
                    ),
                    fontSize = 13.sp,
                    maxLines = 1,
                )
            }
            OutlinedButton(
                onClick = onConfigure,
                enabled = !syncingNow,
                modifier = Modifier.weight(0.75f),
            ) {
                Text(
                    text = stringResource(R.string.settings_gh_sync_edit),
                    fontSize = 12.5.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun GitHubSyncConfigDialog(
    initialConfig: GitHubSyncConfig,
    deviceId: String,
    onDismiss: () -> Unit,
    onSave: (normalizedRepo: String, plainTokenOrNull: String?, deviceId: String) -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    var repoText by remember(initialConfig.repo) { mutableStateOf(initialConfig.repo) }
    var tokenText by remember { mutableStateOf("") }
    var deviceText by remember(deviceId) { mutableStateOf(deviceId) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val hasSavedToken = initialConfig.encryptedToken.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MinRimeColors.BgPanelCard,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = stringResource(R.string.settings_gh_dialog_title),
                color = MinRimeColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = repoText,
                    onValueChange = {
                        repoText = it
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.settings_gh_dialog_repo_label), fontSize = 12.sp) },
                    placeholder = { Text(stringResource(R.string.settings_gh_dialog_repo_hint), fontSize = 13.sp) },
                    singleLine = true,
                    colors = darkTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tokenText,
                    onValueChange = {
                        tokenText = it
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.settings_gh_dialog_token_label), fontSize = 12.sp) },
                    placeholder = {
                        Text(
                            text = stringResource(
                                if (hasSavedToken) R.string.settings_gh_dialog_token_keep
                                else R.string.settings_gh_dialog_token_hint,
                            ),
                            fontSize = 12.5.sp,
                        )
                    },
                    supportingText = {
                        Text(
                            text = stringResource(R.string.settings_gh_dialog_token_scope),
                            color = MinRimeColors.TextSecondary,
                            fontSize = 11.sp,
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = darkTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = deviceText,
                    onValueChange = {
                        deviceText = it
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.settings_gh_dialog_device_label), fontSize = 12.sp) },
                    singleLine = true,
                    colors = darkTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        color = MinRimeColors.DangerText,
                        fontSize = 12.sp,
                    )
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (initialConfig.isConfigured) {
                    TextButton(onClick = onClear) {
                        Text(
                            text = stringResource(R.string.settings_gh_dialog_clear),
                            color = MinRimeColors.DangerText,
                            fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = MinRimeColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = {
                        val normalized = GitHubSyncClient.normalizeRepo(repoText)
                        if (normalized == null) {
                            errorText = context.getString(R.string.msg_gh_sync_invalid_repo)
                            return@Button
                        }
                        val trimmedToken = tokenText.trim()
                        if (trimmedToken.isEmpty() && !hasSavedToken) {
                            errorText = context.getString(R.string.msg_gh_sync_token_required)
                            return@Button
                        }
                        val normalizedDevice = DeviceSyncId.normalizeCustomDirName(deviceText)
                        if (normalizedDevice == null) {
                            errorText = context.getString(R.string.msg_gh_sync_invalid_device)
                            return@Button
                        }
                        onSave(normalized, trimmedToken.ifEmpty { null }, normalizedDevice)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MinRimeColors.KeyAccentSurface,
                        contentColor = MinRimeColors.TextPrimary,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.action_save),
                        fontSize = 13.sp,
                    )
                }
            }
        },
    )
}

private val SYNC_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatSyncTimestamp(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(SYNC_TIME_FORMATTER)

private fun formatGitHubSyncError(context: Context, err: Throwable): String {
    val reason = when (err) {
        is GitHubSyncException -> when (err.kind) {
            GitHubSyncErrorKind.INVALID_REPO -> context.getString(R.string.msg_gh_sync_invalid_repo)
            GitHubSyncErrorKind.INVALID_TOKEN -> context.getString(R.string.msg_gh_sync_token_required)
            GitHubSyncErrorKind.UNAUTHORIZED -> context.getString(R.string.msg_gh_sync_err_401)
            GitHubSyncErrorKind.FORBIDDEN -> context.getString(R.string.msg_gh_sync_err_403)
            GitHubSyncErrorKind.REPO_NOT_FOUND -> context.getString(R.string.msg_gh_sync_err_404)
            GitHubSyncErrorKind.CONFLICT -> context.getString(R.string.msg_gh_sync_err_409)
            GitHubSyncErrorKind.NO_DATA -> context.getString(R.string.msg_gh_sync_err_no_data)
            GitHubSyncErrorKind.NETWORK -> context.getString(R.string.msg_gh_sync_err_network)
            GitHubSyncErrorKind.HTTP_ERROR -> err.message
        }
        else -> err.message ?: "error"
    }
    return context.getString(R.string.msg_gh_sync_failed, reason)
}
