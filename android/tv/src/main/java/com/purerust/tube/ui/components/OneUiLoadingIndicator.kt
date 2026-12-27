package com.purerust.tube.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun OneUiLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    CircularProgressIndicator(
        color = Color(0xFFFF0000),
        strokeWidth = 3.dp,
        modifier = modifier.size(size)
    )
}
