package com.metrowin.metrogram.telegram

import android.os.Build
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The messages of a chat the viewer scrolls through, oldest first: every picture and video, the ones of an album one by one. */
internal fun viewables(bubbles: List<TgBubble>): List<TgBubble> =
    bubbles.flatMap { if (it.parts.isNotEmpty()) it.parts else listOf(it) }.filter { val m = it.media; m is TgMedia.Photo || (m is TgMedia.Clip) }

private const val MAX_ZOOM = 5f

/**
 * The full screen viewer: pictures and videos of the chat one after the other (swipe sideways), pinch or double tap to zoom, drag down to close, and from its
 * bar save the picture to the gallery (only when asked) or forward it. It is a layer of the conversation, so the window stays secure like the rest.
 */
@Composable
internal fun TgViewer(items: List<TgBubble>, startId: Long, store: TgStore, onForward: (TgBubble) -> Unit, onClose: () -> Unit, locked: Boolean = false, lockedOf: (TgBubble) -> Boolean = { false }, noForward: Boolean = false) {
    if (items.isEmpty()) { onClose(); return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = items.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { items.size }
    var zoomed by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var closing by remember { mutableFloatStateOf(0f) }
    BackHandler(onBack = onClose)
    val current = items.getOrNull(pager.currentPage)
    var toSave by remember { mutableStateOf<TgBubble?>(null) }
    // Before Android 10 a file cannot be added to the gallery without a permission this app does not ask for: the user picks the place instead.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val src = toSave?.let(::pathOf)
        if (uri != null && src != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { o -> File(src).inputStream().use { it.copyTo(o) } } != null }.getOrDefault(false) }
            Toast.makeText(context, if (ok) R.string.tg_saved else R.string.tg_save_failed, Toast.LENGTH_SHORT).show()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - closing / 600f).coerceIn(0.3f, 1f))).testTag("tg:viewer")) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { items.getOrNull(it)?.id ?: it }) { page ->
            ViewerPage(items[page], pager.currentPage == page, store, { z -> if (pager.currentPage == page) zoomed = z }, { chrome = !chrome }, { closing = it }, onClose)
        }
        if (chrome) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                MetroText("✕", Modifier.metroPress(onClick = onClose).padding(8.dp).testTag("tg:viewer:close"), size = 22.sp, weight = FontWeight.SemiBold, color = Color.White)
                MetroText("${pager.currentPage + 1} / ${items.size}", Modifier.weight(1f).padding(start = 8.dp).testTag("tg:viewer:count"), size = 16.sp, weight = FontWeight.Normal, color = Color.White, maxLines = 1)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                current?.text?.takeIf { it.isNotEmpty() }?.let { MetroText(it, size = 15.sp, weight = FontWeight.Normal, color = Color.White, maxLines = 4, modifier = Modifier.testTag("tg:viewer:caption")) }
                if (current != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // A chat with protected content: no saving to the gallery and no forwarding.
                    val blocked = locked || lockedOf(current)
                    val whole = !blocked && pathOf(current) != null
                    if (whole) MetroButton(stringResource(R.string.tg_save), Modifier.weight(1f).testTag("tg:viewer:save")) {
                        val src = pathOf(current)!!
                        val mime = if (current.media is TgMedia.Clip) "video/mp4" else "image/jpeg"
                        if (Build.VERSION.SDK_INT >= 29) scope.launch {
                            val ok = withContext(Dispatchers.IO) { TgOut.saveToGallery(context, File(src), nameOf(current), mime) }
                            Toast.makeText(context, if (ok) R.string.tg_saved else R.string.tg_save_failed, Toast.LENGTH_SHORT).show()
                        } else { toSave = current; picker.launch(nameOf(current)) }
                    }
                    if (!blocked && !noForward) MetroButton(stringResource(R.string.tg_forward), Modifier.weight(1f).testTag("tg:viewer:forward")) { onForward(current) }
                }
            }
        }
    }
}

private fun pathOf(b: TgBubble): String? = when (val m = b.media) {
    is TgMedia.Photo -> m.full()?.file?.takeIf { it.done }?.path ?: m.shown()?.file?.takeIf { it.done }?.path
    is TgMedia.Clip -> m.file.takeIf { it.done }?.path
    else -> null
}

private fun nameOf(b: TgBubble): String = when (val m = b.media) {
    is TgMedia.Clip -> m.name.ifEmpty { "video_${b.id}.mp4" }
    else -> "photo_${b.id}.jpg"
}

@Composable
private fun ViewerPage(b: TgBubble, active: Boolean, store: TgStore, onZoomed: (Boolean) -> Unit, onTap: () -> Unit, onDrag: (Float) -> Unit, onClose: () -> Unit) {
    when (val m = b.media) {
        is TgMedia.Photo -> PhotoPage(m, active, store, onZoomed, onTap, onDrag, onClose)
        is TgMedia.Clip -> ClipPage(m, active, store, onTap)
        else -> Unit
    }
}

@Composable
private fun PhotoPage(m: TgMedia.Photo, active: Boolean, store: TgStore, onZoomed: (Boolean) -> Unit, onTap: () -> Unit, onDrag: (Float) -> Unit, onClose: () -> Unit) {
    val full = m.full()?.file
    // The viewer was opened by a touch: the big picture comes down now, with its progress on the screen.
    LaunchedEffect(active, full?.id) { if (active && full != null && !full.done && !full.loading) store.download(full.id, 32) }
    val big = rememberFileImage(full?.path?.takeIf { full.done }, 2400)
    val small = rememberFileImage(m.shown()?.file?.let { f -> f.path?.takeIf { f.done } }, 800)
    val mini = rememberMini(m.mini)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var drag by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) { if (!active) { scale = 1f; offset = Offset.Zero; drag = 0f } }
    LaunchedEffect(scale) { onZoomed(scale > 1.01f) }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                var lastTap = 0L
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    var travelled = 0f
                    var last = first
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        travelled += abs(pan.x) + abs(pan.y)
                        last = event.changes.first()
                        if (event.changes.size >= 2 || scale > 1.01f) {
                            // Two fingers, or already zoomed: the picture follows (and does not let the pager turn the page).
                            scale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                            offset = if (scale <= 1.01f) Offset.Zero else offset + pan * scale
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (abs(pan.y) > abs(pan.x) || drag != 0f) {
                            // One finger down at normal size: the picture follows it and a long drag closes the viewer.
                            drag += pan.y
                            onDrag(abs(drag))
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed && !it.changedToUp() })
                    if (drag > 200f || drag < -200f) onClose() else { drag = 0f; onDrag(0f) }
                    // A short touch that did not move is a tap (it shows or hides the bars); two close together also zoom in or back out. Timed by the events,
                    // not by a timer, so that it behaves the same on every phone.
                    if (travelled < 16f && last.uptimeMillis - first.uptimeMillis < 300) {
                        onTap()
                        if (lastTap != 0L && last.uptimeMillis - lastTap < 300) {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                            lastTap = 0L
                        } else lastTap = last.uptimeMillis
                    }
                }
            }
            .semantics { stateDescription = "x%.1f".format(java.util.Locale.ROOT, scale) }.testTag("tg:viewer:photo"),
        contentAlignment = Alignment.Center,
    ) {
        val image = big ?: small ?: mini
        if (image != null) Image(
            image, null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y + drag }, contentScale = ContentScale.Fit,
        )
        if (full != null && !full.done) Ring(full, false, 56.dp, Color.White, { if (full.loading) store.cancelDownload(full.id) else store.download(full.id, 32) })
    }
}

@Composable
private fun ClipPage(m: TgMedia.Clip, active: Boolean, store: TgStore, onTap: () -> Unit) {
    val path = m.file.path?.takeIf { m.file.done }
    var view by remember { mutableStateOf<VideoView?>(null) }
    var frac by remember { mutableFloatStateOf(0f) }
    var paused by remember { mutableStateOf(false) }
    val loop = m.kind == ClipKind.Animation
    LaunchedEffect(view, active) {
        while (active && view != null) {
            view?.let { v -> if (v.duration > 0) frac = v.currentPosition.toFloat() / v.duration }
            delay(250)
        }
    }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }.testTag("tg:viewer:clip"), contentAlignment = Alignment.Center) {
        if (path != null && active) {
            // The video player of Android: one View, no extra library. It plays the whole file (a video not yet down is not played).
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoPath(path)
                        setOnPreparedListener { mp -> mp.isLooping = loop; if (loop) mp.setVolume(0f, 0f); start() }
                        view = this
                    }
                },
                Modifier.fillMaxSize(),
            )
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
                MetroText(if (paused) "▶" else "❚❚", Modifier.metroPress(onClick = { view?.let { v -> if (v.isPlaying) { v.pause(); paused = true } else { v.start(); paused = false } } }).padding(8.dp).testTag("tg:viewer:pause"), size = 20.sp, weight = FontWeight.SemiBold, color = Color.White)
                Box(Modifier.weight(1f).align(Alignment.CenterVertically).height(4.dp).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(4.dp).background(Color.White))
                }
            }
        } else {
            TgPicture(m.thumb?.file, m.mini, Modifier.fillMaxSize(), 1200, ContentScale.Fit)
            Ring(m.file, false, 56.dp, Color.White, { if (m.file.loading) store.cancelDownload(m.file.id) else store.download(m.file.id, 32) })
        }
    }
}
