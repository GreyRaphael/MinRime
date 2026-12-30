package com.minrime.ime.ui

import androidx.compose.foundation.background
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
 * - Column 5: Lock (🔒), Page Up (▲), Page Down (▼), Back
 */
@Composable
fun SymbolPanel(
    heightDp: Int,
    locked: Boolean,
    onSelectSymbol: (String) -> Unit,
    onToggleLock: () -> Unit,
    onBack: () -> Unit,
) {
    val categories = SymbolEmojiData.SYMBOL_CATEGORIES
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
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) MinRimeColors.AccentMuted else MinRimeColors.KeyFuncSurface)
                        .clickable {
                            selectedCategoryIdx = idx
                            page = 0
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(category.titleRes),
                        color = if (active) MinRimeColors.Accent else MinRimeColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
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

                    // 5th column: 🔒, ▲, ▼, Back
                    when (row) {
                        0 -> PanelKeyButton(
                            text = if (locked) "🔒" else "🔓",
                            containerColor = if (locked) MinRimeColors.KeyAccentSurface else MinRimeColors.KeyFuncSurface,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = onToggleLock,
                        )

                        1 -> PanelKeyButton(
                            text = "▲",
                            containerColor = MinRimeColors.KeyFuncSurface,
                            enabled = safePage > 0,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { page = (safePage - 1).coerceAtLeast(0) },
                        )

                        2 -> PanelKeyButton(
                            text = "▼",
                            containerColor = MinRimeColors.KeyFuncSurface,
                            enabled = safePage < totalPages - 1,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { page = (safePage + 1).coerceAtMost(totalPages - 1) },
                        )

                        else -> PanelKeyButton(
                            text = stringResource(R.string.cursor_back),
                            containerColor = MinRimeColors.KeyFuncSurface,
                            fontSize = 13.sp,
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
