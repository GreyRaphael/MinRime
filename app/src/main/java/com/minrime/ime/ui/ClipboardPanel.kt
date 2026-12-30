package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minrime.ime.R
import com.minrime.ime.data.ClipboardRepository

/**
 * Clipboard History Panel holding up to the 50 most recent text items.
 */
@Composable
fun ClipboardPanel(
    heightDp: Int,
    items: List<String>,
    onSelectItem: (String) -> Unit,
    onDeleteItem: (Int) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(MinRimeColors.BgKeyboard)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.clipboard_empty),
                    color = MinRimeColors.TextSecondary,
                    fontSize = 14.sp,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                itemsIndexed(items) { index, clipText ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MinRimeColors.KeySurface)
                            .clickable { onSelectItem(clipText) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = clipText,
                            color = MinRimeColors.TextPrimary,
                            fontSize = 13.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = MinRimeColors.TextSecondary,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { onDeleteItem(index) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${stringResource(R.string.clipboard_title)} (${items.size}/${ClipboardRepository.MAX_HISTORY_SIZE})",
                color = MinRimeColors.TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )

            if (items.isNotEmpty()) {
                PanelKeyButton(
                    text = stringResource(R.string.clipboard_clear),
                    containerColor = MinRimeColors.DangerBg,
                    textColor = MinRimeColors.DangerText,
                    fontSize = 12.5.sp,
                    modifier = Modifier
                        .width(68.dp)
                        .height(36.dp),
                    onClick = onClearAll,
                )
            }

            PanelKeyButton(
                text = stringResource(R.string.cursor_back),
                containerColor = MinRimeColors.KeyFuncSurface,
                fontSize = 13.sp,
                modifier = Modifier
                    .width(80.dp)
                    .height(36.dp),
                onClick = onBack,
            )
        }
    }
}
