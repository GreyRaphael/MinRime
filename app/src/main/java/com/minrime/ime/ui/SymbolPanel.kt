package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.data.SymbolEmojiData
import kotlinx.coroutines.launch

/**
 * 4x5 Grouped Symbol Panel:
 * - Top bar: Common, Chinese, English, URL, Math, Email, Brackets
 * - Columns 1..4: 4-column vertically scrollable symbol grid (4 visible rows at a time)
 * - Column 5: monochrome Lock icon, Page Up, Page Down, Back
 */
@Composable
fun SymbolPanel(
    heightDp: Int,
    locked: Boolean,
    commonSymbols: List<String>,
    onSelectSymbol: (String) -> Unit,
    onToggleLock: () -> Unit,
    onBack: () -> Unit,
) {
    val categories = remember(commonSymbols) {
        SymbolEmojiData.SYMBOL_CATEGORIES.map { cat ->
            if (cat.id == SymbolEmojiData.SYMBOL_COMMON_ID) cat.copy(symbols = commonSymbols) else cat
        }
    }
    var selectedCategoryIdx by remember { mutableIntStateOf(0) }
    val symbols = categories[selectedCategoryIdx].symbols
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(selectedCategoryIdx) {
        gridState.scrollToItem(0)
    }

    val canScrollUp by remember { derivedStateOf { gridState.canScrollBackward } }
    val canScrollDown by remember { derivedStateOf { gridState.canScrollForward } }

    val gap = 5.dp
    val pageStep = 16

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(horizontal = 6.dp, vertical = 5.dp),
    ) {
        // Category bar
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(categories) { idx, category ->
                val active = idx == selectedCategoryIdx
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (active) MinRimeColors.ToggleActiveBg else MinRimeColors.KeyFuncSurface)
                        .then(
                            if (active) Modifier.border(1.dp, MinRimeColors.ToggleActiveBorder, shape) else Modifier,
                        )
                        .clickable { selectedCategoryIdx = idx }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(category.titleRes),
                        color = if (active) Color.White else MinRimeColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        // 4 visible rows x 5 columns: scrollable 4-column grid + fixed 5th control column
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val cellHeight = ((maxHeight - gap * 3) / 4f).coerceAtLeast(36.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(),
            ) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(4),
                    modifier = Modifier
                        .weight(4f)
                        .fillMaxHeight(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items(symbols) { item ->
                        PanelKeyButton(
                            text = item,
                            fontSize = if (item.length > 3) 11.5.sp else 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(cellHeight),
                            onClick = { onSelectSymbol(item) },
                        )
                    }
                }

                Spacer(Modifier.width(gap))

                // 5th column: monochrome Lock icon, Page Up, Page Down, Back
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    PanelIconKeyButton(
                        iconRes = if (locked) R.drawable.ic_lock else R.drawable.ic_lock_open,
                        contentDescription = stringResource(R.string.cd_symbol_lock),
                        containerColor = if (locked) MinRimeColors.ToggleActiveBg else MinRimeColors.KeyFuncSurface,
                        borderColor = if (locked) MinRimeColors.ToggleActiveBorder else null,
                        iconTint = if (locked) Color.White else MinRimeColors.IconIdle,
                        iconSize = 19.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = onToggleLock,
                    )

                    PanelIconKeyButton(
                        iconRes = R.drawable.ic_chevron_up,
                        contentDescription = stringResource(R.string.cd_page_up),
                        containerColor = MinRimeColors.KeyFuncSurface,
                        iconTint = MinRimeColors.IconIdle,
                        iconSize = 22.dp,
                        enabled = canScrollUp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = {
                            scope.launch {
                                val target = (gridState.firstVisibleItemIndex - pageStep).coerceAtLeast(0)
                                gridState.animateScrollToItem(target)
                            }
                        },
                    )

                    PanelIconKeyButton(
                        iconRes = R.drawable.ic_chevron_down,
                        contentDescription = stringResource(R.string.cd_page_down),
                        containerColor = MinRimeColors.KeyFuncSurface,
                        iconTint = MinRimeColors.IconIdle,
                        iconSize = 22.dp,
                        enabled = canScrollDown,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = {
                            scope.launch {
                                val maxIdx = (symbols.size - 1).coerceAtLeast(0)
                                val target = (gridState.firstVisibleItemIndex + pageStep).coerceAtMost(maxIdx)
                                gridState.animateScrollToItem(target)
                            }
                        },
                    )

                    PanelKeyButton(
                        text = stringResource(R.string.cursor_back),
                        containerColor = MinRimeColors.KeyAccentSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = onBack,
                    )
                }
            }
        }
    }
}
