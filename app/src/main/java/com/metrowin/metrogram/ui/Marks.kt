package com.metrowin.metrogram.ui

import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.DrawScope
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
    Smile(listOf(circle(50f, 50f, 38f), "M30 60C38 76 62 76 70 60", "M36 34V44", "M64 34V44")),
    Send(listOf("M12 16L90 50L12 84L26 50Z", "M26 50H56")),
    Clock(listOf(circle(50f, 50f, 38f), "M50 26V52L68 62")),
    Box(listOf("M18 18H82V82H18Z")),
    BoxOn(listOf("M18 18H82V82H18Z", "M30 50L44 66L72 34")),
    Check(listOf("M12 52L38 78L88 26")),
    Checks(listOf("M4 52L28 76L70 30", "M44 68L52 76L96 30")),
    Down(listOf("M20 38L50 68L80 38")),
    ArrowIn(listOf("M76 24L28 72", "M28 36V72H64")),
    ArrowOut(listOf("M24 76L72 28", "M36 28H72V64")),
    Bookmark(listOf("M28 12H72V88L50 68L28 88Z")),
    Archive(listOf("M14 18H86V34H14Z", "M20 34V84H80V34", "M38 50H62")),
    Photo(listOf("M12 20H88V80H12Z", "M12 68L36 46L56 64L68 54L88 72", circle(66f, 36f, 6f))),
    File(listOf("M24 10H60L78 28V90H24Z", "M58 10V30H78")),
    Camera(listOf("M10 30H30L38 20H62L70 30H90V80H10Z", circle(50f, 54f, 16f))),
    Round(listOf(circle(50f, 50f, 38f), circle(50f, 50f, 14f))),
    Place(listOf("M50 90C30 66 22 52 22 38A28 28 0 0 1 78 38C78 52 70 66 50 90Z", circle(50f, 38f, 10f))),
    Live(listOf(circle(50f, 50f, 8f), "M32 32C22 42 22 58 32 68", "M68 32C78 42 78 58 68 68", "M20 20C4 36 4 64 20 80", "M80 20C96 36 96 64 80 80")),
    Poll(listOf("M20 86V46H36V86Z", "M42 86V14H58V86Z", "M64 86V60H80V86Z")),
    Tasks(listOf("M12 24L20 32L34 16", "M46 26H88", "M12 54L20 62L34 46", "M46 56H88", "M46 84H88")),
    Die(listOf("M16 16H84V84H16Z", circle(34f, 34f, 4f), circle(50f, 50f, 4f), circle(66f, 66f, 4f))),
    Reply(listOf("M42 20L14 46L42 72", "M14 46H58C76 46 86 60 86 82")),
    Forward(listOf("M58 20L86 46L58 72", "M86 46H42C24 46 14 60 14 82")),
    Copy(listOf("M34 30H82V88H34Z", "M18 70V12H66")),
    Trash(listOf("M16 26H84", "M38 26V14H62V26", "M24 26L30 88H70L76 26")),
    Close(listOf("M22 22L78 78", "M78 22L22 78")),
    Search(listOf(circle(40f, 40f, 26f), "M59 59L86 86")),
    Moon(listOf("M62 12A40 40 0 1 0 88 62A32 32 0 0 1 62 12Z")),
    Pin(listOf("M36 12H64", "M42 12V42L30 56H70L58 42V12", "M50 56V88")),
    Person(listOf(circle(50f, 32f, 16f), "M20 88C20 56 80 56 80 88Z")),
    Calendar(listOf("M16 24H84V86H16Z", "M16 42H84", "M32 12V32", "M68 12V32")),
    Lock(listOf("M22 46H78V90H22Z", "M34 46V30A16 16 0 0 1 66 30V46")),
    Phone(listOf("M28 10L42 34L32 44C38 56 46 64 58 68L68 58L90 72C88 84 78 92 68 90C36 84 14 58 10 28C12 16 18 10 28 10Z")),
    HangUp(listOf("M8 58C30 34 70 34 92 58L80 70L66 62V52C56 48 44 48 34 52V62L20 70Z")),
    Mic(listOf("M38 14H62V52A12 12 0 0 1 38 52Z", "M26 46C26 76 74 76 74 46", "M50 70V90")),
    Video(listOf("M10 28H64V72H10Z", "M64 44L90 28V72L64 56")),
    Speaker(listOf("M14 36H30L52 18V82L30 64H14Z", "M66 36C74 44 74 56 66 64", "M76 24C92 40 92 60 76 76")),
    Screen(listOf("M12 20H88V66H12Z", "M38 82H62", "M50 66V82")),
    Text(listOf("M14 18H86V66H46L28 84V66H14Z", "M30 34H70", "M30 50H56")),
    Flash(listOf("M58 8L26 56H46L40 92L74 42H52Z")),
    Flip(listOf("M20 44A32 32 0 0 1 76 30", "M78 12V32H58", "M80 56A32 32 0 0 1 24 70", "M22 88V68H42")),
}

private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"

/** [mark] drawn [side] pixels wide with its middle at [center]. */
fun DrawScope.drawMark(mark: Mark, center: Offset, side: Float, color: Color) {
    val unit = side / 100f
    translate(center.x - side / 2, center.y - side / 2) {
        scale(unit, unit, pivot = Offset.Zero) { mark.paths.forEach { drawPath(PathParser().parsePathString(it).toPath(), color, style = Stroke(width = 2.dp.toPx() / unit)) } }
    }
}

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
