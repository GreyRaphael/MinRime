package com.minrime.ime.ui

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.MinRimeApplication
import com.minrime.ime.R
import com.minrime.ime.data.AppContainer
import com.minrime.ime.data.MinRimeSettings
import com.minrime.ime.rime.CustomPhraseEntry
import com.minrime.ime.rime.FuzzyRule
import com.minrime.ime.rime.RimeEngineStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    var customWord by remember { mutableStateOf("") }
    var customCode by remember { mutableStateOf("") }
    var customPhrases by remember { mutableStateOf<List<CustomPhraseEntry>>(emptyList()) }

    LaunchedEffect(Unit) {
        val prefs = container.prefs.settingsFlow.first()
        if (container.rimeEngine.status.value is RimeEngineStatus.Uninitialized) {
            container.rimeEngine.initialize(prefs.activeSchemaId, prefs.fuzzyPinyin)
        }
        customPhrases = container.rimeEngine.readCustomPhrases()
    }

    LaunchedEffect(rimeStatus) {
        if (rimeStatus is RimeEngineStatus.Ready) {
            customPhrases = container.rimeEngine.readCustomPhrases()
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
                    container.rimeEngine.importGramModel(input, fileName, settings.fuzzyPinyin)
                        .onSuccess { model ->
                            snackbarHostState.showSnackbar(context.getString(R.string.msg_import_success, model))
                        }
                        .onFailure { err ->
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.msg_import_failed, err.message ?: "error"),
                            )
                        }
                } else {
                    container.rimeEngine.importDictionaryZip(input, settings.fuzzyPinyin)
                        .onSuccess { result ->
                            container.prefs.setActiveSchemaId(result.schemaId)
                            customPhrases = container.rimeEngine.readCustomPhrases()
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

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val out = context.contentResolver.openOutputStream(uri) ?: return@launch
            out.use { stream ->
                container.rimeEngine.exportUserDictBackup(stream)
                    .onSuccess {
                        snackbarHostState.showSnackbar(context.getString(R.string.msg_backup_exported))
                    }
                    .onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Export failed")
                    }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val input = context.contentResolver.openInputStream(uri) ?: return@launch
            input.use { stream ->
                container.rimeEngine.importUserDictBackup(stream)
                    .onSuccess {
                        customPhrases = container.rimeEngine.readCustomPhrases()
                        snackbarHostState.showSnackbar(context.getString(R.string.msg_backup_imported))
                    }
                    .onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Restore failed")
                    }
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
                listState.animateScrollToItem(5)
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
                }
            }

            // 1. Dictionary & Rime Engine
            item {
                SettingsCard(title = stringResource(R.string.settings_section_dict)) {
                    val statusLabel = when (val st = rimeStatus) {
                        is RimeEngineStatus.Ready -> stringResource(R.string.settings_dict_status_ready, st.schemaName)
                        RimeEngineStatus.Deploying -> stringResource(R.string.settings_dict_importing)
                        RimeEngineStatus.NativeMissing -> stringResource(R.string.msg_native_unavailable)
                        is RimeEngineStatus.Error -> st.message
                        RimeEngineStatus.NoDictionary,
                        RimeEngineStatus.Uninitialized,
                        -> stringResource(R.string.settings_dict_status_none)
                    }
                    Text(
                        text = statusLabel,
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
                            enabled = rimeStatus !is RimeEngineStatus.Deploying,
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
                            enabled = rimeStatus !is RimeEngineStatus.Deploying,
                            modifier = Modifier.weight(0.9f),
                        ) {
                            Text(stringResource(R.string.settings_redeploy), fontSize = 12.5.sp, maxLines = 1)
                        }
                    }
                }
            }

            // 2. Keyboard Height
            item {
                SettingsCard(title = stringResource(R.string.settings_section_keyboard)) {
                    Text(
                        text = stringResource(R.string.settings_keyboard_height, settings.keyboardHeightDp),
                        color = MinRimeColors.TextPrimary,
                        fontSize = 14.sp,
                    )
                    Slider(
                        value = settings.keyboardHeightDp.toFloat(),
                        onValueChange = { value ->
                            scope.launch { container.prefs.setKeyboardHeightDp(value.roundToInt()) }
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

            // 3. Optional Fuzzy Pinyin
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

            // 4. User Dictionary & Backup
            item {
                SettingsCard(title = stringResource(R.string.settings_section_user_dict)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = customWord,
                            onValueChange = { customWord = it },
                            placeholder = { Text(stringResource(R.string.settings_custom_word_hint), fontSize = 12.sp) },
                            colors = darkTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = customCode,
                            onValueChange = { customCode = it },
                            placeholder = { Text(stringResource(R.string.settings_custom_code_hint), fontSize = 12.sp) },
                            colors = darkTextFieldColors(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val w = customWord.trim()
                                val c = customCode.trim()
                                if (w.isNotEmpty() && c.isNotEmpty()) {
                                    customWord = ""
                                    customCode = ""
                                    scope.launch {
                                        customPhrases = container.rimeEngine.addCustomPhraseAndDeploy(
                                            CustomPhraseEntry(w, c),
                                        )
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MinRimeColors.KeyAccentSurface,
                                contentColor = MinRimeColors.TextPrimary,
                            ),
                        ) {
                            Text(stringResource(R.string.action_add), fontSize = 12.sp)
                        }
                    }

                    if (customPhrases.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            customPhrases.take(15).forEach { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MinRimeColors.KeySurface)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${entry.word}  (${entry.code})",
                                        color = MinRimeColors.TextPrimary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.action_delete),
                                        tint = MinRimeColors.TextSecondary,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable {
                                                scope.launch {
                                                    customPhrases = container.rimeEngine
                                                        .deleteCustomPhraseAndDeploy(entry)
                                                }
                                            },
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { exportBackupLauncher.launch("minrime-userdict-backup.zip") },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.settings_export_user_dict),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { importBackupLauncher.launch(arrayOf("application/zip", "*/*")) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(R.string.settings_import_user_dict),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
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
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = MinRimeColors.TextSecondary,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { container.phrases.deleteAt(idx) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun darkTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = MinRimeColors.TextPrimary,
    unfocusedTextColor = MinRimeColors.TextPrimary,
    focusedPlaceholderColor = MinRimeColors.TextSecondary,
    unfocusedPlaceholderColor = MinRimeColors.TextSecondary,
    focusedBorderColor = MinRimeColors.Accent,
    unfocusedBorderColor = MinRimeColors.SwitchOffBorder,
    cursorColor = MinRimeColors.Accent,
)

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

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
}
