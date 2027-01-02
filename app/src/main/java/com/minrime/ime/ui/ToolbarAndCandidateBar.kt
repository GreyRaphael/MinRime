package com.minrime.ime.ui

import android.graphics.Rect as AndroidRect
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.core.ActivePanel
import com.minrime.ime.core.ImeUiState
import com.minrime.ime.data.PreeditPosition
import com.minrime.ime.rime.RimeCandidate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt

private val CompactLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.Both,
)

private val PreeditTextStyle = TextStyle(
    fontSize = 11.sp,
    lineHeight = 13.sp,
    fontWeight = FontWeight.Medium,
    lineHeightStyle = CompactLineHeightStyle,
)

private val CandidateCommentTextStyle = TextStyle(
    fontSize = 8.5.sp,
    lineHeight = 9.5.sp,
    lineHeightStyle = CompactLineHeightStyle,
)

private val CandidateWordTextStyle = TextStyle(
    fontSize = 18.5.sp,
    lineHeight = 20.5.sp,
    lineHeightStyle = CompactLineHeightStyle,
)

private val TopBarHeight = 45.dp

/**
 * Compact fcitx5-style floating preedit ear-tab docked flush to the top-left of the toolbar.
 * Only wraps the preedit text width (capped at 220dp with auto-scroll to end); the area to its
 * right remains 100% transparent and click-through to the underlying app.
 */
@Composable
fun FloatingPreeditEarTab(
    preedit: String,
    cursorPos: Int,
    onClick: () -> Unit,
    onBoundsChanged: (AndroidRect) -> Unit,
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(preedit, cursorPos, scrollState.maxValue) {
        val target = computePreeditScrollTarget(preedit, cursorPos, scrollState.maxValue)
        scrollState.scrollTo(target)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        val earShape = RoundedCornerShape(
            topStart = 7.dp,
            topEnd = 7.dp,
            bottomStart = 0.dp,
            bottomEnd = 0.dp,
        )
        Box(
            modifier = Modifier
                .widthIn(max = 220.dp)
                .clip(earShape)
                .background(MinRimeColors.BgToolbar.copy(alpha = 0.94f))
                .clickable(onClick = onClick)
                .onGloballyPositioned { coords ->
                    val r = coords.boundsInWindow()
                    onBoundsChanged(
                        AndroidRect(
                            r.left.roundToInt(),
                            r.top.roundToInt(),
                            r.right.roundToInt(),
                            r.bottom.roundToInt(),
                        ),
                    )
                }
                .padding(start = 9.dp, end = 9.dp, top = 2.dp, bottom = 1.dp),
        ) {
            Row(
                modifier = Modifier.horizontalScroll(scrollState),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PreeditTextWithCaret(preedit = preedit, cursorPos = cursorPos)
            }
        }
    }
}

@Composable
private fun PreeditTextWithCaret(
    preedit: String,
    cursorPos: Int,
) {
    val caret = cursorPos.coerceIn(0, preedit.length)
    if (caret >= preedit.length) {
        Text(
            text = preedit,
            color = MinRimeColors.Accent,
            style = PreeditTextStyle,
            maxLines = 1,
            softWrap = false,
        )
    } else {
        val before = preedit.substring(0, caret)
        val after = preedit.substring(caret)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (before.isNotEmpty()) {
                Text(
                    text = before,
                    color = MinRimeColors.Accent,
                    style = PreeditTextStyle,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 0.5.dp)
                    .width(1.5.dp)
                    .height(11.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Color.White),
            )
            Text(
                text = after,
                color = MinRimeColors.Accent.copy(alpha = 0.72f),
                style = PreeditTextStyle,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun computePreeditScrollTarget(preedit: String, cursorPos: Int, maxScroll: Int): Int {
    if (maxScroll <= 0 || preedit.isEmpty()) return 0
    val caret = cursorPos.coerceIn(0, preedit.length)
    if (caret >= preedit.length) return maxScroll
    return ((caret.toFloat() / preedit.length) * maxScroll).roundToInt().coerceIn(0, maxScroll)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ToolbarAndCandidateBar(
    state: ImeUiState,
    preeditPosition: PreeditPosition,
    onOpenPanel: (ActivePanel) -> Unit,
    onHideKeyboard: () -> Unit,
    onSelectCandidate: (Int) -> Unit,
    onLongPressCandidate: (Int, String) -> Unit,
    onConfirmDeleteCandidate: () -> Unit,
    onDismissDeleteCandidate: () -> Unit,
    onCommitRawPreedit: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    val showPreedit = state.composing && state.preedit.isNotEmpty() && state.pendingDelete == null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MinRimeColors.BgToolbar),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(TopBarHeight),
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
                        inlinePreedit = if (showPreedit && preeditPosition == PreeditPosition.INLINE_LEFT) {
                            state.preedit
                        } else {
                            ""
                        },
                        inlineCursorPos = state.preeditCursorPos,
                        expanded = state.candidatesExpanded,
                        onCommitRawPreedit = onCommitRawPreedit,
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
            .fillMaxWidth()
            .height(TopBarHeight)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolbarIconButton(
            iconRes = R.drawable.ic_settings,
            contentDescription = stringResource(R.string.cd_settings),
            active = activePanel == ActivePanel.SETTINGS,
            onClick = { onOpenPanel(ActivePanel.SETTINGS) },
        )
        ToolbarIconButton(
            iconRes = R.drawable.ic_phrases,
            contentDescription = stringResource(R.string.cd_phrases),
            active = activePanel == ActivePanel.PHRASE,
            onClick = { onOpenPanel(ActivePanel.PHRASE) },
        )
        ToolbarIconButton(
            iconRes = R.drawable.ic_emoji,
            contentDescription = stringResource(R.string.cd_emoji),
            active = activePanel == ActivePanel.EMOJI,
            onClick = { onOpenPanel(ActivePanel.EMOJI) },
        )
        ToolbarIconButton(
            iconRes = R.drawable.ic_cursor,
            contentDescription = stringResource(R.string.cd_cursor),
            active = activePanel == ActivePanel.CURSOR,
            onClick = { onOpenPanel(ActivePanel.CURSOR) },
        )
        ToolbarIconButton(
            iconRes = R.drawable.ic_clipboard,
            contentDescription = stringResource(R.string.cd_clipboard),
            active = activePanel == ActivePanel.CLIPBOARD,
            onClick = { onOpenPanel(ActivePanel.CLIPBOARD) },
        )
        ToolbarIconButton(
            iconRes = R.drawable.ic_chevron_down,
            contentDescription = stringResource(R.string.cd_hide_keyboard),
            active = false,
            onClick = onHideKeyboard,
        )
    }
}

@Composable
private fun ToolbarIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 34.dp)
            .clip(shape)
            .background(if (active) MinRimeColors.ToggleActiveBg else MinRimeColors.ToolbarPillIdle)
            .then(
                if (active) {
                    Modifier.border(1.dp, MinRimeColors.ToggleActiveBorder, shape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (active) Color.White else MinRimeColors.IconIdle,
            modifier = Modifier.size(21.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CandidateStrip(
    candidates: List<RimeCandidate>,
    inlinePreedit: String,
    inlineCursorPos: Int,
    expanded: Boolean,
    onCommitRawPreedit: () -> Unit,
    onSelect: (Int) -> Unit,
    onLongPress: (Int, String) -> Unit,
    onToggleExpand: () -> Unit,
) {
    val anyHasComment = candidates.any { it.comment.isNotBlank() }
    val listState = rememberLazyListState()
    LaunchedEffect(candidates) {
        if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
            listState.scrollToItem(0)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (inlinePreedit.isNotEmpty()) {
            val scrollState = rememberScrollState()
            LaunchedEffect(inlinePreedit, inlineCursorPos, scrollState.maxValue) {
                val target = computePreeditScrollTarget(inlinePreedit, inlineCursorPos, scrollState.maxValue)
                scrollState.scrollTo(target)
            }
            val pillShape = RoundedCornerShape(7.dp)
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .widthIn(min = 32.dp, max = 92.dp)
                    .height(29.dp)
                    .clip(pillShape)
                    .background(MinRimeColors.ToolbarPillIdle)
                    .border(0.75.dp, MinRimeColors.Divider, pillShape)
                    .clickable(onClick = onCommitRawPreedit)
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(scrollState),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PreeditTextWithCaret(preedit = inlinePreedit, cursorPos = inlineCursorPos)
                }
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(20.dp)
                    .background(MinRimeColors.Divider),
            )
        }

        LazyRow(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(horizontal = if (inlinePreedit.isNotEmpty()) 4.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(candidates) { index, candidate ->
                val comment = candidate.comment
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = { onSelect(index) },
                            onLongClick = { onLongPress(index, candidate.text) },
                        )
                        .padding(
                            start = 9.dp,
                            end = 9.dp,
                            top = 3.dp,
                            bottom = if (anyHasComment) 6.dp else 3.dp,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if (anyHasComment) Arrangement.Bottom else Arrangement.Center,
                ) {
                    if (comment.isNotEmpty()) {
                        Text(
                            text = comment,
                            color = if (index == 0) {
                                MinRimeColors.Accent.copy(alpha = 0.78f)
                            } else {
                                MinRimeColors.TextSecondary
                            },
                            style = CandidateCommentTextStyle,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Spacer(Modifier.height(1.dp))
                    }
                    Text(
                        text = candidate.text,
                        color = if (index == 0) MinRimeColors.Accent else MinRimeColors.TextPrimary,
                        style = CandidateWordTextStyle,
                        fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(width = 42.dp, height = TopBarHeight)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleExpand),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(
                    if (expanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down,
                ),
                contentDescription = stringResource(
                    if (expanded) R.string.cd_collapse_candidates else R.string.cd_expand_candidates,
                ),
                tint = MinRimeColors.IconIdle,
                modifier = Modifier.size(20.dp),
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
            .fillMaxWidth()
            .height(TopBarHeight)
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
    singleCharOnly: Boolean,
    canLoadMore: Boolean,
    onSelect: (Int) -> Unit,
    onLongPress: (Int, String) -> Unit,
    onToggleSingleChar: () -> Unit,
    onLoadMore: () -> Unit,
    onBackspace: () -> Unit,
    onCollapse: () -> Unit,
) {
    val visibleEntries = remember(candidates, singleCharOnly) {
        if (!singleCharOnly) {
            candidates.mapIndexed { idx, cand -> idx to cand }
        } else {
            candidates.mapIndexedNotNull { idx, cand ->
                if (cand.text.isNotEmpty() && cand.text.codePointCount(0, cand.text.length) == 1) {
                    idx to cand
                } else {
                    null
                }
            }
        }
    }
    val gridState = rememberLazyGridState()
    var lastRequestedTotal by remember { mutableIntStateOf(-1) }

    LaunchedEffect(candidates.size, singleCharOnly) {
        if (candidates.size < lastRequestedTotal) {
            lastRequestedTotal = -1
        }
    }

    LaunchedEffect(gridState, candidates.size, visibleEntries.size, canLoadMore) {
        if (!canLoadMore) return@LaunchedEffect
        snapshotFlow {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            visibleEntries.size < 16 || (visibleEntries.isNotEmpty() && lastVisible >= visibleEntries.lastIndex - 8)
        }
            .distinctUntilChanged()
            .collect { nearEnd ->
                if (nearEnd && canLoadMore && lastRequestedTotal != candidates.size) {
                    lastRequestedTotal = candidates.size
                    onLoadMore()
                }
            }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(6.dp),
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = if (singleCharOnly) 56.dp else 76.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            items(
                items = visibleEntries,
                key = { (rimeIndex, _) -> rimeIndex },
            ) { (rimeIndex, candidate) ->
                val comment = candidate.comment
                Column(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MinRimeColors.KeySurface)
                        .combinedClickable(
                            onClick = { onSelect(rimeIndex) },
                            onLongClick = { onLongPress(rimeIndex, candidate.text) },
                        )
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (comment.isNotEmpty()) {
                        Text(
                            text = comment,
                            color = if (rimeIndex == 0) {
                                MinRimeColors.Accent.copy(alpha = 0.78f)
                            } else {
                                MinRimeColors.TextSecondary
                            },
                            style = CandidateCommentTextStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(1.dp))
                    }
                    Text(
                        text = candidate.text,
                        color = if (rimeIndex == 0) MinRimeColors.Accent else MinRimeColors.TextPrimary,
                        style = CandidateWordTextStyle.copy(fontSize = 17.sp, lineHeight = 19.sp),
                        fontWeight = if (rimeIndex == 0) FontWeight.SemiBold else FontWeight.Normal,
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
                    painter = painterResource(R.drawable.ic_backspace),
                    contentDescription = stringResource(R.string.cd_delete),
                    tint = MinRimeColors.IconIdle,
                    modifier = Modifier.size(20.dp),
                )
            }
            val filterShape = RoundedCornerShape(8.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(filterShape)
                    .background(if (singleCharOnly) MinRimeColors.ToggleActiveBg else MinRimeColors.KeyFuncSurface)
                    .then(
                        if (singleCharOnly) {
                            Modifier.border(1.dp, MinRimeColors.ToggleActiveBorder, filterShape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable(onClick = onToggleSingleChar),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.candidates_single_char),
                    color = if (singleCharOnly) Color.White else MinRimeColors.IconIdle,
                    fontSize = 12.5.sp,
                    fontWeight = if (singleCharOnly) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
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
                    painter = painterResource(R.drawable.ic_chevron_up),
                    contentDescription = stringResource(R.string.cd_collapse_candidates),
                    tint = MinRimeColors.IconIdle,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
