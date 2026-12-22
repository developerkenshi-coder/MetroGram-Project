package com.metrowin.metrogram.telegram

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.metroPress
import java.io.File

private enum class EditMode { Crop, Draw, Text }

private val BRUSHES = listOf(0.006f, 0.012f, 0.028f)
private val INK = listOf(0xFFFFFFFF, 0xFF000000, 0xFFE51400, 0xFFFFD700, 0xFF60A917, 0xFF1BA1E2).map { it.toInt() }

/**
 * The editor of a picture before it is sent: turn it by quarter turns, keep a part (drag a frame), draw with the finger, put a text where you touch; undo goes back one step. [file] is the
 * JPEG that would be sent; nothing is written here: the person's choices come back as a [PhotoEdit] ([TgPhotoEdit.save] applies them).
 */
@Composable
internal fun TgPhotoEditor(file: File, onDone: (PhotoEdit) -> Unit, onCancel: () -> Unit) {
    val src = remember(file) { BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 }) ?: BitmapFactory.decodeFile(file.path) }
    if (src == null) { onCancel(); return }
    BackHandler(onBack = onCancel)
    var edit by remember { mutableStateOf(PhotoEdit()) }
    var history by remember { mutableStateOf(emptyList<PhotoEdit>()) }
    var mode by remember { mutableStateOf(EditMode.Draw) }
    var ink by remember { mutableStateOf(INK[2]) }
    var live by remember { mutableStateOf<TgStroke?>(null) }
    var brush by remember { mutableStateOf(BRUSHES[1]) }
    // The line that was just undone fades where it was.
    var gone by remember { mutableStateOf<TgStroke?>(null) }
    val fade = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(gone) { if (gone != null) { fade.snapTo(1f); fade.animateTo(0f, androidx.compose.animation.core.tween(260)); gone = null } }
    var frame by remember { mutableStateOf<TgCrop?>(null) }
    var at by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var typed by remember { mutableStateOf("") }
    fun change(n: PhotoEdit) { history = history + edit; edit = n }
    val shown = remember(src, edit.turns) { TgPhotoEdit.turn(src, edit.turns) }
    val picture = remember(shown) { shown.asImageBitmap() }

    Column(Modifier.fillMaxSize().background(Color.Black).testTag("tg:editor"), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:editor:cancel"), onClick = onCancel)
            MetroButton(stringResource(R.string.tg_m_ed_undo), Modifier.weight(1f).testTag("tg:editor:undo")) { if (history.isNotEmpty()) { gone = edit.strokes.lastOrNull()?.takeIf { it !in history.last().strokes }; edit = history.last(); history = history.dropLast(1) } }
            MetroButton(stringResource(R.string.tg_m_ed_done), Modifier.weight(1f).testTag("tg:editor:done"), ButtonRole.Primary) { onDone(edit) }
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(8.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(shown.width.toFloat() / shown.height).testTag("tg:editor:picture")) {
                Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                val crop = frame ?: edit.crop
                Canvas(
                    Modifier.fillMaxSize().pointerInput(mode, ink, brush, edit) {
                        fun frac(o: Offset) = (o.x / size.width).coerceIn(0f, 1f) to (o.y / size.height).coerceIn(0f, 1f)
                        when (mode) {
                            EditMode.Draw -> detectDragGestures(
                                onDragStart = { o -> live = TgStroke(ink, brush, listOf(frac(o))) },
                                onDrag = { c, _ -> live = live?.let { it.copy(points = it.points + frac(c.position)) } },
                                onDragEnd = { live?.let { change(edit.copy(strokes = edit.strokes + it)) }; live = null },
                                onDragCancel = { live = null },
                            )
                            EditMode.Crop -> {
                                // A corner is pulled, the inside is moved, anywhere else starts a new frame.
                                var from = 0f to 0f
                                var start = TgCrop()
                                var corner = -1
                                var moving = false
                                detectDragGestures(
                                    onDragStart = { o ->
                                        from = frac(o); start = edit.crop
                                        val near = 28.dp.toPx()
                                        val corners = listOf(start.l to start.t, start.r to start.t, start.l to start.b, start.r to start.b)
                                        corner = corners.indexOfFirst { kotlin.math.abs(it.first * size.width - o.x) < near && kotlin.math.abs(it.second * size.height - o.y) < near }
                                        moving = corner < 0 && !start.whole && from.first in start.l..start.r && from.second in start.t..start.b
                                        frame = if (corner >= 0 || moving) start else TgCrop(from.first, from.second, from.first, from.second)
                                    },
                                    onDrag = { c, _ ->
                                        val p = frac(c.position)
                                        frame = when {
                                            corner >= 0 -> {
                                                val x = if (corner % 2 == 0) start.r else start.l
                                                val y = if (corner < 2) start.b else start.t
                                                TgCrop(minOf(x, p.first), minOf(y, p.second), maxOf(x, p.first), maxOf(y, p.second))
                                            }
                                            moving -> {
                                                val dx = (p.first - from.first).coerceIn(-start.l, 1f - start.r)
                                                val dy = (p.second - from.second).coerceIn(-start.t, 1f - start.b)
                                                TgCrop(start.l + dx, start.t + dy, start.r + dx, start.b + dy)
                                            }
                                            else -> TgCrop(minOf(from.first, p.first), minOf(from.second, p.second), maxOf(from.first, p.first), maxOf(from.second, p.second))
                                        }
                                    },
                                    onDragEnd = { frame?.let { change(edit.copy(crop = it.fixed())) }; frame = null },
                                    onDragCancel = { frame = null },
                                )
                            }
                            EditMode.Text -> detectTapGestures { o -> at = frac(o); typed = "" }
                        }
                    }.testTag("tg:editor:canvas"),
                ) {
                    val short = minOf(size.width, size.height)
                    (edit.strokes + listOfNotNull(live)).forEach { s ->
                        val pts = s.points
                        if (pts.isEmpty()) return@forEach
                        val path = Path().apply { moveTo(pts[0].first * size.width, pts[0].second * size.height); pts.drop(1).forEach { lineTo(it.first * size.width, it.second * size.height) } }
                        drawPath(path, Color(s.color), style = Stroke(s.width * short, cap = StrokeCap.Round))
                        if (pts.size == 1) drawCircle(Color(s.color), s.width * short / 2, Offset(pts[0].first * size.width, pts[0].second * size.height))
                    }
                    gone?.let { g ->
                        if (g.points.size > 1) drawPath(Path().apply { moveTo(g.points[0].first * size.width, g.points[0].second * size.height); g.points.drop(1).forEach { lineTo(it.first * size.width, it.second * size.height) } }, Color(g.color), fade.value, Stroke(g.width * short, cap = StrokeCap.Round))
                    }
                    drawIntoCanvas { c ->
                        edit.labels.forEach { l ->
                            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = l.color; textSize = l.size * short; typeface = android.graphics.Typeface.DEFAULT_BOLD; textAlign = android.graphics.Paint.Align.CENTER }
                            c.nativeCanvas.drawText(l.text, l.x * size.width, l.y * size.height + paint.textSize / 3f, paint)
                        }
                    }
                    if (!crop.whole || mode == EditMode.Crop) {
                        val dim = Color.Black.copy(alpha = 0.55f)
                        val l = crop.l * size.width; val t = crop.t * size.height; val r = crop.r * size.width; val b = crop.b * size.height
                        drawRect(dim, Offset.Zero, Size(size.width, t)); drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
                        drawRect(dim, Offset(0f, t), Size(l, b - t)); drawRect(dim, Offset(r, t), Size(size.width - r, b - t))
                        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                        if (mode == EditMode.Crop) {
                            // The thirds to compose with, and the corners to pull.
                            for (k in 1..2) {
                                drawLine(Color.White.copy(alpha = 0.5f), Offset(l + (r - l) * k / 3, t), Offset(l + (r - l) * k / 3, b), 1.dp.toPx())
                                drawLine(Color.White.copy(alpha = 0.5f), Offset(l, t + (b - t) * k / 3), Offset(r, t + (b - t) * k / 3), 1.dp.toPx())
                            }
                            val h = 20.dp.toPx()
                            listOf(Offset(l, t), Offset(r - h, t), Offset(l, b - h), Offset(r - h, b - h)).forEach { drawRect(Color.White, it, Size(h, h), style = Stroke(4.dp.toPx())) }
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mode != EditMode.Crop) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                INK.forEachIndexed { i, c -> Box(Modifier.size(34.dp).background(Color(c)).border(if (ink == c) 3.dp else 1.dp, if (ink == c) LocalAccent.current else Color.Gray).metroPress(onClick = { ink = c }).testTag("tg:editor:ink:$i")) }
            }
            if (mode == EditMode.Draw) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BRUSHES.forEachIndexed { i, w ->
                    Box(Modifier.size(44.dp).border(if (brush == w) 3.dp else 1.dp, if (brush == w) LocalAccent.current else Color.Gray).metroPress(onClick = { brush = w }).testTag("tg:editor:brush:$i"), contentAlignment = Alignment.Center) {
                        Box(Modifier.size((6 + 8 * i).dp).background(Color(ink), androidx.compose.foundation.shape.CircleShape))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(EditMode.Crop to R.string.tg_m_ed_crop, EditMode.Draw to R.string.tg_m_ed_draw, EditMode.Text to R.string.tg_m_ed_text).forEach { (m, label) ->
                    MetroButton(stringResource(label), Modifier.weight(1f).testTag("tg:editor:" + m.name.lowercase()), if (mode == m) ButtonRole.Primary else ButtonRole.Normal) { mode = m }
                }
                MetroButton(stringResource(R.string.tg_m_ed_turn), Modifier.weight(1f).testTag("tg:editor:turn")) { change(edit.turnedOnce()) }
            }
            if (!edit.crop.whole) MetroButton(stringResource(R.string.tg_m_ed_whole), Modifier.fillMaxWidth().testTag("tg:editor:whole")) { change(edit.copy(crop = TgCrop())) }
        }
    }
    at?.let { (x, y) ->
        DialogFrame({ at = null }, title = stringResource(R.string.tg_m_ed_text), modifier = Modifier.testTag("tg:editor:textbox")) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroTextField(typed, { typed = it.take(60) }, stringResource(R.string.tg_m_ed_text), Modifier.testTag("tg:editor:text:field"), capital = KeyboardCapitalization.Sentences)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroButton(stringResource(R.string.tg_m_ed_add), Modifier.weight(1f).testTag("tg:editor:text:add"), ButtonRole.Primary) {
                        if (typed.isNotBlank()) change(edit.copy(labels = edit.labels + TgTextMark(typed.trim(), x, y, ink, 0.07f)))
                        at = null
                    }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:editor:text:no")) { at = null }
                }
            }
        }
    }
}
