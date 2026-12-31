package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.homeward
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import com.metrowin.metrogram.ui.land
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import android.os.Build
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
import androidx.compose.runtime.collectAsState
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
    bubbles.flatMap { if (it.parts.isNotEmpty()) it.parts else listOf(it) }.filter { val m = it.media; !it.oneView && (m is TgMedia.Photo || m is TgMedia.Clip) }

private const val MAX_ZOOM = 5f

/** Set when the videos play one after the other. */
internal val LocalTgVideoEnd = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * The full screen viewer: pictures and videos of the chat one after the other (swipe sideways), pinch or double tap to zoom, drag down to close, and from its
 * bar save the picture to the gallery (only when asked) or forward it. It is a layer of the conversation, so the window stays secure like the rest.
 */
@Composable
internal fun TgViewer(items: List<TgBubble>, startId: Long, store: TgStore, onForward: (TgBubble) -> Unit, onClose: () -> Unit, locked: Boolean = false, lockedOf: (TgBubble) -> Boolean = { false }, noForward: Boolean = false, queue: Boolean = false, onSmall: ((TgBubble) -> Unit)? = null, onNearEnd: () -> Unit = {}) {
    if (items.isEmpty()) { onClose(); return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = items.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { items.size }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        val window = (context as? android.app.Activity)?.window
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val was = bars?.isAppearanceLightStatusBars == true
        bars?.isAppearanceLightStatusBars = false
        onDispose { bars?.isAppearanceLightStatusBars = was }
    }
    androidx.compose.runtime.LaunchedEffect(pager.currentPage, items.size) { if (pager.currentPage >= items.size - 3) onNearEnd() }
    var zoomed by remember { mutableStateOf(false) }
    var chrome by remember { mutableStateOf(true) }
    var closing by remember { mutableFloatStateOf(0f) }
    val current = items.getOrNull(pager.currentPage)?.let { it.copy(media = followed(it.media)) }
    val (home, leave) = homeward("media:${current?.id}", onClose)
    BackHandler(onBack = leave)
    var toSave by remember { mutableStateOf<TgBubble?>(null) }
    // Before Android 10 a file cannot be added to the gallery without a permission this app does not ask for: the user picks the place instead.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val src = toSave?.let(::pathOf)
        if (uri != null && src != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { o -> File(src).inputStream().use { it.copyTo(o) } } != null }.getOrDefault(false) }
            com.metrowin.metrogram.ui.MetroToast.show(context, if (ok) R.string.tg_saved else R.string.tg_save_failed)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - closing / 600f).coerceIn(0.3f, 1f))).testTag("tg:viewer")) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { items.getOrNull(it)?.id ?: it }) { page ->
            val opened = remember { startId }
            // The videos of a channel one after the other: at the end of one, the next one.
            val next: (() -> Unit)? = if (!queue) null else ({ (page + 1 until items.size).firstOrNull { items[it].media is TgMedia.Clip }?.let { to -> scope.launch { pager.animateScrollToPage(to) } } })
            androidx.compose.runtime.CompositionLocalProvider(LocalTgVideoEnd provides next) {
            Box(if (page == pager.currentPage) home else Modifier) { Box(if (items[page].id == opened) Modifier.fillMaxSize().land("media:$opened") else Modifier.fillMaxSize()) { ViewerPage(items[page], pager.currentPage == page, store, { z -> if (pager.currentPage == page) zoomed = z }, { chrome = !chrome }, { closing = it }, leave) } }
            }
        }
        val pip by TgPip.active.collectAsState()
        if (chrome && !pip) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                MetroText("✕", Modifier.metroPress(onClick = leave).padding(8.dp).label(R.string.tg_a11y_close).testTag("tg:viewer:close"), size = 22.sp, weight = FontWeight.SemiBold, color = Color.White)
                MetroText("${pager.currentPage + 1} / ${items.size}", Modifier.weight(1f).padding(start = 8.dp).testTag("tg:viewer:count"), size = 16.sp, weight = FontWeight.Normal, color = Color.White, maxLines = 1)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))).padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                current?.text?.takeIf { it.isNotEmpty() }?.let { MetroText(it, size = 15.sp, weight = FontWeight.Normal, color = Color.White, maxLines = 4, modifier = Modifier.testTag("tg:viewer:caption")) }
                if (items.size > 1) {
                    val strip = androidx.compose.foundation.lazy.rememberLazyListState()
                    LaunchedEffect(pager.currentPage) { strip.animateScrollToItem((pager.currentPage - 2).coerceAtLeast(0)) }
                    androidx.compose.foundation.lazy.LazyRow(Modifier.testTag("tg:viewer:strip"), state = strip, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(items.size) { i ->
                            val mini = when (val m = items[i].media) { is TgMedia.Photo -> m.mini; is TgMedia.Clip -> m.mini; else -> null }
                            val file = when (val m = items[i].media) { is TgMedia.Photo -> m.shown()?.file; is TgMedia.Clip -> m.thumb?.file; else -> null }?.let { followed(it) }
                            Box(Modifier.size(48.dp).border(2.dp, if (i == pager.currentPage) Color.White else Color.Transparent).metroPress(onClick = { scope.launch { pager.scrollToPage(i) } })) { TgPicture(file, mini, Modifier.fillMaxSize(), 96) }
                        }
                    }
                }
                if (onSmall != null && current?.media is TgMedia.Clip) MetroButton(stringResource(R.string.tg_wp2_minimize), Modifier.fillMaxWidth().testTag("tg:viewer:small")) { onSmall(current) }
                current?.let { cur -> (cur.media as? TgMedia.Clip)?.let { clip -> if (!locked && !lockedOf(cur)) FrameButton(clip) } }
                if (current != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // A chat with protected content: no saving to the gallery and no forwarding.
                    val blocked = locked || lockedOf(current)
                    val whole = if (blocked) null else pathOf(current)
                    if (whole != null) MetroButton(stringResource(R.string.tg_save), Modifier.weight(1f).testTag("tg:viewer:save")) {
                        val mime = if (current.media is TgMedia.Clip) "video/mp4" else "image/jpeg"
                        if (Build.VERSION.SDK_INT >= 29) scope.launch {
                            val ok = withContext(Dispatchers.IO) { TgOut.saveToGallery(context, File(whole), nameOf(current), mime) }
                            com.metrowin.metrogram.ui.MetroToast.show(context, if (ok) R.string.tg_saved else R.string.tg_save_failed)
                        } else { toSave = current; picker.launch(nameOf(current)) }
                    }
                    if (!blocked && !noForward) MetroButton(stringResource(R.string.tg_forward), Modifier.weight(1f).testTag("tg:viewer:forward")) { onForward(current) }
                }
            }
        }
    }
}

/** Photos of a profile on the whole screen: swiped through, pinched to look closer; [actions] are the buttons under the one shown. */
@Composable
internal fun TgPhotos(photos: List<TgMedia.Photo>, start: Int, store: TgStore, tag: String, onClose: () -> Unit, actions: @Composable (Int) -> Unit = {}) {
    if (photos.isEmpty()) return
    com.metrowin.metrogram.lock.Unlocked { androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pager = rememberPagerState(initialPage = start.coerceIn(photos.indices)) { photos.size }
        var zoomed by remember { mutableStateOf(false) }
        androidx.compose.runtime.CompositionLocalProvider(LocalTgStore provides store) {
            Box(Modifier.fillMaxSize().background(Color.Black).testTag(tag)) {
                HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { page ->
                    val p = photos[page]
                    val live = p.copy(sizes = p.sizes.map { it.copy(file = followed(it.file)) })
                    PhotoPage(live, pager.currentPage == page, store, { z -> if (pager.currentPage == page) zoomed = z }, {}, {}, onClose)
                }
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MetroText("✕", Modifier.metroPress(onClick = onClose).padding(8.dp).label(R.string.tg_a11y_close).testTag("$tag:close"), size = 22.sp, weight = FontWeight.SemiBold, color = Color.White)
                    if (photos.size > 1) MetroText("${pager.currentPage + 1} / ${photos.size}", Modifier.padding(start = 8.dp).testTag("$tag:count"), size = 16.sp, weight = FontWeight.Normal, color = Color.White, maxLines = 1)
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { actions(pager.currentPage.coerceIn(photos.indices)) }
            }
        }
    } }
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
internal fun ViewerPage(b: TgBubble, active: Boolean, store: TgStore, onZoomed: (Boolean) -> Unit, onTap: () -> Unit, onDrag: (Float) -> Unit, onClose: () -> Unit) {
    when (val m = followed(b.media)) {
        is TgMedia.Photo -> PhotoPage(m, active, store, onZoomed, onTap, onDrag, onClose)
        is TgMedia.Clip -> ClipPage(m, active, store, onTap = onTap, onDrag = onDrag, onClose = onClose)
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
    Heal(full)
    Heal(m.shown()?.file)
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
        if (full != null && !full.done) Ring(full, false, 56.dp, Color.White, { if (full.loading) store.cancelDownload(full.id) else store.download(full.id, 32, manual = true) })
    }
}
