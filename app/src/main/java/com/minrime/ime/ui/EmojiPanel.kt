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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.minrime.ime.data.EmojiCategory
import com.minrime.ime.data.SymbolEmojiData

/**
 * Grouped Emoji Panel using native Android 16 system Emoji rendering.
 */
@Composable
fun EmojiPanel(
    heightDp: Int,
    frequentEmojis: List<String>,
    onSelectEmoji: (String) -> Unit,
    onBackspace: () -> Unit,
    onBack: () -> Unit,
) {
    val allCategories = remember(frequentEmojis) {
        buildList {
            add(EmojiCategory("frequent", R.string.emoji_cat_recent, frequentEmojis))
            addAll(SymbolEmojiData.EMOJI_CATEGORIES)
        }
    }

    var selectedCategoryId by remember { mutableStateOf("frequent") }
    val activeCategory = allCategories.firstOrNull { it.id == selectedCategoryId } ?: allCategories.first()
    val emojis = activeCategory.emojis
    val gridState = rememberLazyGridState()

    LaunchedEffect(selectedCategoryId) {
        gridState.scrollToItem(0)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(horizontal = 6.dp, vertical = 5.dp),
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(7),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(emojis) { emoji ->
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectEmoji(emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = emoji, fontSize = 23.sp)
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(allCategories) { _, cat ->
                    val active = cat.id == activeCategory.id
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (active) MinRimeColors.ToggleActiveBg else MinRimeColors.KeyFuncSurface)
                            .then(
                                if (active) Modifier.border(1.dp, MinRimeColors.ToggleActiveBorder, shape) else Modifier,
                            )
                            .clickable { selectedCategoryId = cat.id }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(cat.titleRes),
                            color = if (active) Color.White else MinRimeColors.TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }

            RepeatableKeyButton(
                iconRes = R.drawable.ic_backspace,
                contentDescription = stringResource(R.string.cd_delete),
                contentColor = MinRimeColors.IconIdle,
                modifier = Modifier
                    .width(46.dp)
                    .height(34.dp),
                onTrigger = onBackspace,
            )
            PanelKeyButton(
                text = stringResource(R.string.cursor_back),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 12.5.sp,
                modifier = Modifier
                    .width(58.dp)
                    .height(34.dp),
                onClick = onBack,
            )
        }
    }
}
