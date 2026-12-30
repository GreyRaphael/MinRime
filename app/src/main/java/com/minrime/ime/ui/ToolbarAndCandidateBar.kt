package com.minrime.ime.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.core.ActivePanel
import com.minrime.ime.core.ImeUiState
import com.minrime.ime.rime.RimeCandidate

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ToolbarAndCandidateBar(
    state: ImeUiState,
    onOpenPanel: (ActivePanel) -> Unit,
    onHideKeyboard: () -> Unit,
    onSelectCandidate: (Int) -> Unit,
    onLongPressCandidate: (Int, String) -> Unit,
    onConfirmDeleteCandidate: () -> Unit,
    onDismissDeleteCandidate: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MinRimeColors.BgToolbar),
    ) {
        if (state.composing && state.preedit.isNotEmpty()) {
            Text(
                text = state.preedit,
                color = MinRimeColors.Accent,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state.pendingDelete != null -> {
                    DeleteCandidateConfirmBar(
                        word = state.pendingDelete.text,
                        onConfirm = onConfirmDeleteCandidate,
                        onDismiss = onDismissDeleteCandidate,
                    )
                }

                state.composing || state.candidates.isNotEmpty() -> {
                    CandidateStrip(
                        candidates = state.candidates,
                        expanded = state.candidatesExpanded,
                        onSelect = onSelectCandidate,
                        onLongPress = onLongPressCandidate,
                        onToggleExpand = onToggleExpand,
                    )
                }

                else -> {
                    IdleToolbar(
                        activePanel = state.panel,
                        onOpenPanel = onOpenPanel,
                        onHideKeyboard = onHideKeyboard,
                    )
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = MinRimeColors.Divider)
    }
}

@Composable
private fun IdleToolbar(
    activePanel: ActivePanel,
    onOpenPanel: (ActivePanel) -> Unit,
    onHideKeyboard: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarIconButton(
            icon = Icons.Rounded.Settings,
            contentDescription = stringResource(R.string.cd_settings),
            active = activePanel == ActivePanel.SETTINGS,
            onClick = { onOpenPanel(ActivePanel.SETTINGS) },
        )
        ToolbarIconButton(
            icon = Icons.Rounded.FormatQuote,
            contentDescription = stringResource(R.string.cd_phrases),
            active = activePanel == ActivePanel.PHRASE,
            onClick = { onOpenPanel(ActivePanel.PHRASE) },
        )
        ToolbarIconButton(
            icon = Icons.Rounded.SentimentSatisfied,
            contentDescription = stringResource(R.string.cd_emoji),
            active = activePanel == ActivePanel.EMOJI,
            onClick = { onOpenPanel(ActivePanel.EMOJI) },
        )
        ToolbarIconButton(
            icon = Icons.Rounded.OpenWith,
            contentDescription = stringResource(R.string.cd_cursor),
            active = activePanel == ActivePanel.CURSOR,
            onClick = { onOpenPanel(ActivePanel.CURSOR) },
        )
        ToolbarIconButton(
            icon = Icons.Rounded.ContentPaste,
            contentDescription = stringResource(R.string.cd_clipboard),
            active = activePanel == ActivePanel.CLIPBOARD,
            onClick = { onOpenPanel(ActivePanel.CLIPBOARD) },
        )
        ToolbarIconButton(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = stringResource(R.string.cd_hide_keyboard),
            active = false,
            onClick = onHideKeyboard,
        )
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) MinRimeColors.AccentMuted else MinRimeColors.BgToolbar)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) MinRimeColors.Accent else MinRimeColors.TextSecondary,
            modifier = Modifier.size(21.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CandidateStrip(
    candidates: List<RimeCandidate>,
    expanded: Boolean,
    onSelect: (Int) -> Unit,
    onLongPress: (Int, String) -> Unit,
    onToggleExpand: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(candidates) { index, candidate ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = { onSelect(index) },
                            onLongClick = { onLongPress(index, candidate.text) },
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = candidate.text,
                        color = if (index == 0) MinRimeColors.Accent else MinRimeColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 38.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleExpand),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = stringResource(
                    if (expanded) R.string.cd_collapse_candidates else R.string.cd_expand_candidates,
                ),
                tint = MinRimeColors.TextSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun DeleteCandidateConfirmBar(
    word: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.msg_delete_candidate, word),
            color = MinRimeColors.TextPrimary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MinRimeColors.KeyFuncSurface)
                .clickable(onClick = onDismiss)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(stringResource(R.string.action_cancel), color = MinRimeColors.TextSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MinRimeColors.DangerBg)
                .clickable(onClick = onConfirm)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(stringResource(R.string.action_delete), color = MinRimeColors.DangerText, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpandedCandidatesPanel(
    candidates: List<RimeCandidate>,
    heightDp: Int,
    onSelect: (Int) -> Unit,
    onLongPress: (Int, String) -> Unit,
    onBackspace: () -> Unit,
    onCollapse: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(6.dp),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 68.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            itemsIndexed(candidates) { index, candidate ->
                Box(
                    modifier = Modifier
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MinRimeColors.KeySurface)
                        .combinedClickable(
                            onClick = { onSelect(index) },
                            onLongClick = { onLongPress(index, candidate.text) },
                        )
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = candidate.text,
                        color = if (index == 0) MinRimeColors.Accent else MinRimeColors.TextPrimary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        Column(
            modifier = Modifier
                .width(56.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MinRimeColors.KeyFuncSurface)
                    .clickable(onClick = onBackspace),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = stringResource(R.string.cd_delete),
                    tint = MinRimeColors.TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MinRimeColors.KeyFuncSurface)
                    .clickable(onClick = onCollapse),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.cd_collapse_candidates),
                    tint = MinRimeColors.TextPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
