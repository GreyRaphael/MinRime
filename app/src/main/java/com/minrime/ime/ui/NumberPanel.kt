package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.core.EnterAction
import com.minrime.ime.data.SymbolEmojiData

/**
 * 123 Number Panel:
 * - Left column: scrollable numeric symbols (+ - × / : @ # % ...)
 * - Center 3 columns: 1-9, ',', 0, '.'
 * - Right column: Backspace, Space, Enter, Back
 */
@Composable
fun NumberPanel(
    heightDp: Int,
    enterAction: EnterAction,
    onCommit: (String) -> Unit,
    onBackspace: () -> Unit,
    onSpace: () -> Unit,
    onEnter: () -> Unit,
    onBack: () -> Unit,
) {
    val gap = 5.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        // Left scrollable numeric symbol column aligned to the 4 center digit rows
        BoxWithConstraints(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight(),
        ) {
            val sideItemHeight = ((maxHeight - gap * 3) / 4f).coerceAtLeast(36.dp)
            LazyColumn(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                items(SymbolEmojiData.NUMBER_SIDE_SYMBOLS) { sym ->
                    PanelKeyButton(
                        text = sym,
                        containerColor = MinRimeColors.KeyFuncSurface,
                        fontSize = 17.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(sideItemHeight),
                        onClick = { onCommit(sym) },
                    )
                }
            }
        }

        // Center 3x4 digit pad (1-9 + ',', 0, '.')
        val digitRows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf(",", "0", "."),
        )
        Column(
            modifier = Modifier
                .weight(3f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            for (row in digitRows) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (item in row) {
                        val isPunct = item == "," || item == "."
                        PanelKeyButton(
                            text = item,
                            containerColor = if (isPunct) MinRimeColors.KeyFuncSurface else MinRimeColors.KeySurface,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onCommit(item) },
                        )
                    }
                }
            }
        }

        // Right column: Backspace, Space, Enter, Back
        Column(
            modifier = Modifier
                .weight(1.15f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            RepeatableKeyButton(
                iconRes = R.drawable.ic_backspace,
                contentDescription = stringResource(R.string.cd_delete),
                contentColor = MinRimeColors.IconIdle,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onTrigger = onBackspace,
            )
            PanelIconKeyButton(
                iconRes = R.drawable.ic_space_bar,
                contentDescription = stringResource(R.string.key_space_en),
                containerColor = MinRimeColors.KeyFuncSurface,
                iconTint = MinRimeColors.IconIdle,
                iconSize = 21.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onClick = onSpace,
            )
            if (enterAction == EnterAction.DEFAULT) {
                PanelIconKeyButton(
                    iconRes = R.drawable.ic_enter,
                    contentDescription = stringResource(R.string.key_enter_default),
                    containerColor = MinRimeColors.KeyAccentSurface,
                    iconTint = MinRimeColors.TextPrimary,
                    iconSize = 21.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onClick = onEnter,
                )
            } else {
                PanelKeyButton(
                    text = resolveEnterLabel(enterAction),
                    containerColor = MinRimeColors.KeyAccentSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    onClick = onEnter,
                )
            }
            PanelKeyButton(
                text = stringResource(R.string.cursor_back),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onClick = onBack,
            )
        }
    }
}

@Composable
private fun resolveEnterLabel(action: EnterAction): String = when (action) {
    EnterAction.GO -> stringResource(R.string.key_enter_go)
    EnterAction.SEARCH -> stringResource(R.string.key_enter_search)
    EnterAction.SEND -> stringResource(R.string.key_enter_send)
    EnterAction.NEXT -> stringResource(R.string.key_enter_next)
    EnterAction.DONE -> stringResource(R.string.key_enter_done)
    EnterAction.DEFAULT -> stringResource(R.string.key_enter_default)
}
