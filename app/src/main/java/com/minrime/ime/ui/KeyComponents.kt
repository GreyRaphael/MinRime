package com.minrime.ime.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.rime.RimeEngineStatus
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PanelKeyButton(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MinRimeColors.KeySurface,
    borderColor: Color? = null,
    textColor: Color = MinRimeColors.TextPrimary,
    fontSize: TextUnit = 15.sp,
    fontWeight: FontWeight = FontWeight.Normal,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .then(if (borderColor != null) Modifier.border(1.2.dp, borderColor, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) textColor else MinRimeColors.TextSecondary.copy(alpha = 0.38f),
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PanelIconKeyButton(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerColor: Color = MinRimeColors.KeyFuncSurface,
    borderColor: Color? = null,
    iconTint: Color = MinRimeColors.IconIdle,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .then(if (borderColor != null) Modifier.border(1.2.dp, borderColor, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (enabled) iconTint else MinRimeColors.TextSecondary.copy(alpha = 0.32f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Repeats action smoothly while held (used for Backspace, Del, and Arrow keys).
 */
@Composable
fun RepeatableKeyButton(
    text: String? = null,
    @DrawableRes iconRes: Int? = null,
    iconRotation: Float = 0f,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    containerColor: Color = MinRimeColors.KeyFuncSurface,
    pressedColor: Color = MinRimeColors.KeySurfacePressed,
    contentColor: Color = MinRimeColors.TextPrimary,
    fontSize: TextUnit = 16.sp,
    fontWeight: FontWeight = FontWeight.Medium,
    onTrigger: () -> Unit,
) {
    val currentTrigger by rememberUpdatedState(onTrigger)
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) pressedColor else containerColor)
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        pressed = true
                        currentTrigger()
                        val repeatJob = launch {
                            delay(360L)
                            while (true) {
                                currentTrigger()
                                delay(60L)
                            }
                        }
                        waitForUpOrCancellation()
                        repeatJob.cancel()
                        pressed = false
                    }
                }
            }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier
                    .size(20.dp)
                    .then(if (iconRotation != 0f) Modifier.rotate(iconRotation) else Modifier),
            )
        } else if (text != null) {
            Text(
                text = text,
                color = contentColor,
                fontSize = fontSize,
                fontWeight = fontWeight,
                maxLines = 1,
            )
        }
    }
}

/**
 * High-contrast dark-mode Switch with unmistakable ON vs OFF states.
 */
@Composable
fun MinRimeSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = MinRimeColors.ToggleActiveBg,
            checkedBorderColor = MinRimeColors.ToggleActiveBorder,
            uncheckedThumbColor = MinRimeColors.SwitchOffThumb,
            uncheckedTrackColor = MinRimeColors.SwitchOffTrack,
            uncheckedBorderColor = MinRimeColors.SwitchOffBorder,
        ),
    )
}

@Composable
fun DeleteIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_close),
            contentDescription = stringResource(R.string.action_delete),
            tint = MinRimeColors.TextSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun rimeStatusLabel(status: RimeEngineStatus): String = when (status) {
    is RimeEngineStatus.Ready -> stringResource(R.string.settings_dict_status_ready, status.schemaName)
    RimeEngineStatus.Deploying -> stringResource(R.string.settings_dict_importing)
    RimeEngineStatus.NativeMissing -> stringResource(R.string.msg_native_unavailable)
    is RimeEngineStatus.Error -> status.message
    RimeEngineStatus.NoDictionary,
    RimeEngineStatus.Uninitialized,
    -> stringResource(R.string.settings_dict_status_none)
}
