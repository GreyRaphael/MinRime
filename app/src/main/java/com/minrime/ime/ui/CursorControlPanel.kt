package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.core.CursorKey

/**
 * 3x5 Cursor & Edit Control Panel (15 keys):
 * Row 1: Select All | Home | ↑ | End | Backspace
 * Row 2: Select     |  ←   | ↓ |  →  | Del
 * Row 3: Cut        | Copy | Paste | Tab | Back
 */
@Composable
fun CursorControlPanel(
    heightDp: Int,
    isSelecting: Boolean,
    onCursorKey: (CursorKey) -> Unit,
) {
    val gap = 6.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        // Row 1
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            PanelKeyButton(
                text = stringResource(R.string.cursor_select_all),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 12.5.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.SELECT_ALL) },
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_home),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.HOME) },
            )
            RepeatableKeyButton(
                text = "↑",
                containerColor = MinRimeColors.KeySurface,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onTrigger = { onCursorKey(CursorKey.UP) },
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_end),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.END) },
            )
            RepeatableKeyButton(
                text = stringResource(R.string.cursor_backspace),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 18.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onTrigger = { onCursorKey(CursorKey.BACKSPACE) },
            )
        }

        // Row 2
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            PanelKeyButton(
                text = stringResource(R.string.cursor_select),
                containerColor = if (isSelecting) MinRimeColors.KeyAccentSurface else MinRimeColors.KeyFuncSurface,
                textColor = if (isSelecting) MinRimeColors.Accent else MinRimeColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = if (isSelecting) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.SELECT) },
            )
            RepeatableKeyButton(
                text = "←",
                containerColor = MinRimeColors.KeySurface,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onTrigger = { onCursorKey(CursorKey.LEFT) },
            )
            RepeatableKeyButton(
                text = "↓",
                containerColor = MinRimeColors.KeySurface,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onTrigger = { onCursorKey(CursorKey.DOWN) },
            )
            RepeatableKeyButton(
                text = "→",
                containerColor = MinRimeColors.KeySurface,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onTrigger = { onCursorKey(CursorKey.RIGHT) },
            )
            RepeatableKeyButton(
                text = stringResource(R.string.cursor_del),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onTrigger = { onCursorKey(CursorKey.DEL) },
            )
        }

        // Row 3
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            PanelKeyButton(
                text = stringResource(R.string.cursor_cut),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.CUT) },
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_copy),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.COPY) },
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_paste),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.PASTE) },
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_tab),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.TAB) },
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_back),
                containerColor = MinRimeColors.KeyAccentSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = { onCursorKey(CursorKey.BACK) },
            )
        }
    }
}
