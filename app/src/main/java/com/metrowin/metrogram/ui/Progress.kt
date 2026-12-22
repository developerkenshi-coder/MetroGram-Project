package com.metrowin.metrogram.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

/**
 * The progress bar of Windows Phone when nobody knows how long it takes: five square dots that come from the left, slow down in the
 * middle and run off to the right, one after the other. With reduced motion they stand still in the middle.
 */
@Composable
fun MetroProgress(modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val canvas = modifier.fillMaxWidth().height(4.dp)
    if (LocalReduceMotion.current) {
        Canvas(canvas) { repeat(5) { drawRect(accent, Offset(size.width / 2 + (it - 2.5f) * 12.dp.toPx(), 0f), Size(4.dp.toPx(), 4.dp.toPx())) } }
        return
    }
    val t by rememberInfiniteTransition(label = "progress").animateFloat(
        0f, 1f,
        infiniteRepeatable(keyframes { durationMillis = 3200; 0f at 0 using LinearEasing; 1f at 3200 }, RepeatMode.Restart),
        label = "progress",
    )
    Canvas(canvas) {
        repeat(5) { i ->
            val p = t * 1.4f - i * 0.08f
            if (p in 0f..1f) {
                // Fast at the two ends, slow in the middle.
                val x = 0.5f + (p - 0.5f) * (p - 0.5f) * (p - 0.5f) * 3.2f + (p - 0.5f) * 0.2f
                drawRect(accent, Offset(x * size.width, 0f), Size(4.dp.toPx(), size.height))
            }
        }
    }
}

/** The words that say something is coming, with the dots of the progress over them. */
@Composable
fun Loading(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroProgress()
        PageNote(text)
    }
}
