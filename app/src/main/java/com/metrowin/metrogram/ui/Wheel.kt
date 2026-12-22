package com.metrowin.metrogram.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.hypot

private val HUES = List(13) { Color.hsv(it * 30f % 360f, 1f, 1f) }

/** A round palette: the hue goes round, the strength from the middle out; [value] is how light it all is. A finger picks and may wander. */
@Composable
fun ColorWheel(picked: Color?, value: Float, modifier: Modifier = Modifier, onPick: (Color) -> Unit) {
    val pick by rememberUpdatedState(onPick)
    Canvas(
        modifier.size(200.dp).pointerInput(value) {
            fun at(o: Offset) {
                val r = size.width / 2f
                val dx = o.x - r
                val dy = o.y - r
                val hue = (Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() + 360f) % 360f
                pick(Color.hsv(hue, (hypot(dx, dy) / r).coerceIn(0f, 1f), value))
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                at(down.position)
                while (true) {
                    val change = awaitPointerEvent().changes.first()
                    if (!change.pressed) break
                    at(change.position)
                    change.consume()
                }
            }
        },
    ) {
        drawCircle(Brush.sweepGradient(HUES))
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent)))
        if (value < 1f) drawCircle(Color.Black.copy(alpha = 1f - value))
        if (picked != null) drawCircle(picked, 10.dp.toPx(), style = Stroke(3.dp.toPx()), center = center)
    }
}

/** [color] darkened until white words on it can be read. */
fun underWhite(color: Color): Color {
    var c = color
    var n = 0
    while (contrast(c, Color.White) < 2.6f && n++ < 20) c = androidx.compose.ui.graphics.lerp(c, Color.Black, 0.08f)
    return c
}
