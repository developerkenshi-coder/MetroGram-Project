package com.metrowin.metrogram.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The small signs of the bar and of the lists, drawn from path data on a 100x100 grid (the font has none of them): a thin line with
 * square ends and sharp corners, like the icons of the stock apps of Windows Phone.
 */
enum class Mark(internal val paths: List<String>) {
    Add(listOf("M50 18V82", "M18 50H82")),
    Search(listOf(circle(42f, 42f, 26f), "M62 62L88 88")),
    Moon(listOf("M62 12A40 40 0 1 0 88 62A32 32 0 0 1 62 12Z")),
    Pin(listOf("M36 14H64", "M42 14V44L30 58H70L58 44V14", "M50 58V90")),
    Person(listOf(circle(50f, 32f, 16f), "M20 88C20 56 80 56 80 88Z")),
    Calendar(listOf("M16 24H84V86H16Z", "M16 42H84", "M32 12V32", "M68 12V32")),
    Lock(listOf("M22 46H78V90H22Z", "M34 46V30A16 16 0 0 1 66 30V46")),
}

private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"

@Composable
fun MarkIcon(mark: Mark, size: Dp, modifier: Modifier = Modifier, color: Color = LocalMetroColors.current.foreground) {
    val parts = remember(mark) { mark.paths.map { PathParser().parsePathString(it).toPath() } }
    // The line keeps one width at the size of a bar button: 2 dp, never thinner than 1.5 dp.
    val line = (size * 0.085f).coerceIn(1.5.dp, 2.5.dp)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val unit = this.size.minDimension / 100f
            scale(unit, unit, pivot = Offset.Zero) {
                parts.forEach { path: Path ->
                    drawPath(path, color, style = Stroke(width = line.toPx() / unit, cap = StrokeCap.Butt, join = StrokeJoin.Miter))
                }
            }
        }
    }
}
