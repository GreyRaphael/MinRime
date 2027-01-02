package com.minrime.ime.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.data.GitHubSyncConfig
import com.minrime.ime.sync.DeviceSyncId
import com.minrime.ime.sync.GitHubSyncClient
import com.minrime.ime.sync.GitHubSyncErrorKind
import com.minrime.ime.sync.GitHubSyncException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun GitHubSyncSection(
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
internal fun GitHubSyncConfigDialog(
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

internal fun formatGitHubSyncError(context: Context, err: Throwable): String {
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
