package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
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
import kotlin.math.ceil

/**
 * 4x5 Grouped Symbol Panel:
 * - Top bar: Common, Chinese, English, URL, Math, Email, Brackets
 * - Columns 1..4 (4x4 = 16 symbols per page)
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
    var page by remember { mutableIntStateOf(0) }

    val symbols = categories[selectedCategoryIdx].symbols
    val pageSize = 16
    val totalPages = ceil(symbols.size / pageSize.toDouble()).toInt().coerceAtLeast(1)
    val safePage = page.coerceIn(0, totalPages - 1)
    val pageItems = symbols.drop(safePage * pageSize).take(pageSize)

    val gap = 5.dp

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
                        .clickable {
                            selectedCategoryIdx = idx
                            page = 0
                        }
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

        // 4 rows x 5 columns grid
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            for (row in 0 until 4) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (col in 0 until 4) {
                        val item = pageItems.getOrNull(row * 4 + col)
                        if (item != null) {
                            PanelKeyButton(
                                text = item,
                                fontSize = if (item.length > 3) 11.5.sp else 16.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onClick = { onSelectSymbol(item) },
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }

                    // 5th column: monochrome Lock icon, Page Up, Page Down, Back
                    when (row) {
                        0 -> PanelIconKeyButton(
                            iconRes = if (locked) R.drawable.ic_lock else R.drawable.ic_lock_open,
                            contentDescription = stringResource(R.string.cd_symbol_lock),
                            containerColor = if (locked) MinRimeColors.ToggleActiveBg else MinRimeColors.KeyFuncSurface,
                            borderColor = if (locked) MinRimeColors.ToggleActiveBorder else null,
                            iconTint = if (locked) Color.White else MinRimeColors.IconIdle,
                            iconSize = 19.dp,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = onToggleLock,
                        )

                        1 -> PanelIconKeyButton(
                            iconRes = R.drawable.ic_chevron_up,
                            contentDescription = stringResource(R.string.cd_page_up),
                            containerColor = MinRimeColors.KeyFuncSurface,
                            iconTint = MinRimeColors.IconIdle,
                            iconSize = 22.dp,
                            enabled = safePage > 0,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { page = (safePage - 1).coerceAtLeast(0) },
                        )

                        2 -> PanelIconKeyButton(
                            iconRes = R.drawable.ic_chevron_down,
                            contentDescription = stringResource(R.string.cd_page_down),
                            containerColor = MinRimeColors.KeyFuncSurface,
                            iconTint = MinRimeColors.IconIdle,
                            iconSize = 22.dp,
                            enabled = safePage < totalPages - 1,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { page = (safePage + 1).coerceAtMost(totalPages - 1) },
                        )

                        else -> PanelKeyButton(
                            text = stringResource(R.string.cursor_back),
                            containerColor = MinRimeColors.KeyAccentSurface,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = onBack,
                        )
                    }
                }
            }
        }
    }
}
