package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.data.MinRimeSettings
import com.minrime.ime.rime.RimeEngineStatus
import kotlin.math.roundToInt

/**
 * In-keyboard Quick Settings Panel:
 * - Import dictionary (launches SAF picker directly via SettingsActivity)
 * - Live keyboard height adjustment slider
 * - Switch back to system input method
 * - Quick Fuzzy Pinyin toggle + Redeploy + Full Settings
 */
@Composable
fun QuickSettingsPanel(
    heightDp: Int,
    settings: MinRimeSettings,
    rimeStatus: RimeEngineStatus,
    onHeightChange: (Int) -> Unit,
    onToggleFuzzy: (Boolean) -> Unit,
    onImportDictionary: () -> Unit,
    onSwitchSystemIme: () -> Unit,
    onRedeploy: () -> Unit,
    onOpenFullSettings: () -> Unit,
    onBack: () -> Unit,
) {
    val statusText = when (rimeStatus) {
        is RimeEngineStatus.Ready -> stringResource(R.string.settings_dict_status_ready, rimeStatus.schemaName)
        RimeEngineStatus.Deploying -> stringResource(R.string.settings_dict_importing)
        RimeEngineStatus.NativeMissing -> stringResource(R.string.msg_native_unavailable)
        is RimeEngineStatus.Error -> rimeStatus.message
        RimeEngineStatus.NoDictionary,
        RimeEngineStatus.Uninitialized,
        -> stringResource(R.string.settings_dict_status_none)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Status banner
            Text(
                text = statusText,
                color = MinRimeColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Primary action row: Import Dictionary + Switch System IME
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionTile(
                    label = stringResource(R.string.settings_import_dict),
                    accent = true,
                    modifier = Modifier.weight(1f),
                    onClick = onImportDictionary,
                )
                QuickActionTile(
                    label = stringResource(R.string.settings_switch_ime),
                    accent = false,
                    modifier = Modifier.weight(1f),
                    onClick = onSwitchSystemIme,
                )
            }

            // Keyboard height slider
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MinRimeColors.BgPanelCard)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_keyboard_height, settings.keyboardHeightDp),
                    color = MinRimeColors.TextPrimary,
                    fontSize = 13.sp,
                )
                Slider(
                    value = settings.keyboardHeightDp.toFloat(),
                    onValueChange = { onHeightChange(it.roundToInt()) },
                    valueRange = MinRimeSettings.MIN_KEYBOARD_HEIGHT_DP.toFloat()..
                        MinRimeSettings.MAX_KEYBOARD_HEIGHT_DP.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = MinRimeColors.Accent,
                        activeTrackColor = MinRimeColors.Accent,
                        inactiveTrackColor = MinRimeColors.KeySurface,
                    ),
                )
            }

            // Fuzzy Pinyin quick toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MinRimeColors.BgPanelCard)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_fuzzy_enable),
                    color = MinRimeColors.TextPrimary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.fuzzyPinyin.enabled,
                    onCheckedChange = onToggleFuzzy,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MinRimeColors.BgKeyboard,
                        checkedTrackColor = MinRimeColors.Accent,
                        uncheckedTrackColor = MinRimeColors.KeySurface,
                    ),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Bottom row: Redeploy, More Settings, Back
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PanelKeyButton(
                text = stringResource(R.string.settings_redeploy),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 12.5.sp,
                modifier = Modifier.weight(1f).height(36.dp),
                onClick = onRedeploy,
            )
            PanelKeyButton(
                text = stringResource(R.string.settings_more),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 12.5.sp,
                modifier = Modifier.weight(1f).height(36.dp),
                onClick = onOpenFullSettings,
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_back),
                containerColor = MinRimeColors.KeyAccentSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(0.8f).height(36.dp),
                onClick = onBack,
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    accent: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (accent) MinRimeColors.KeyAccentSurface else MinRimeColors.KeySurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (accent) MinRimeColors.Accent else MinRimeColors.TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
