package com.minrime.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.minrime.ime.core.ImeController
import com.minrime.ime.data.AppContainer
import kotlinx.coroutines.CoroutineScope

/** Placeholder replaced in Batch 4 with full dark Material 3 keyboard UI. */
@Composable
fun KeyboardRoot(
    controller: ImeController,
    container: AppContainer,
    scope: CoroutineScope,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(264.dp)
            .background(Color(0xFF121316)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "MinRime", color = Color(0xFFE6E8EC))
    }
}
