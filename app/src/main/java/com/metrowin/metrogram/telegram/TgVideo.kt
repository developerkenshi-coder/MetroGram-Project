package com.metrowin.metrogram.telegram

import kotlin.math.abs
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import android.app.Activity
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.delay

/**
 * The thread of the video player. A call into [MediaPlayer] can wait for a read that is waiting for the download (see [TgStreamSource]): on the thread of the screen
 * that froze the app. The player is made, told and listened to only here.
 */
private val videoThread by lazy { Handler(HandlerThread("tg-video").apply { start() }.looper) }

/**
 * The page of a video in the viewer. It plays the file with the player of Android on a surface of its own: the whole file when it is down, or, for a video that Telegram marks as streaming,
 * the part that is down while the rest still comes (a read waits for its bytes, see [TgStreamSource]). From the bar: pause, a touch on the line to go to a place, the speed (1, 1.5, 2, slow),
 * the small window (picture-in-picture). Where the video was left is kept (only in the middle of it) and taken up the next time. The download starts at a touch, never by itself.
 */
@Composable
internal fun ClipPage(m: TgMedia.Clip, active: Boolean, store: TgStore, /** The small window over a chat: the picture alone. */ bare: Boolean = false, onTap: () -> Unit, onDrag: (Float) -> Unit = {}, onClose: (() -> Unit)? = null) {
    // A long swipe up or down closes the video, as it does a picture; the small window has nothing to close this way.
    var away by remember { mutableFloatStateOf(0f) }
    val close by rememberUpdatedState(onClose)
    val dragged by rememberUpdatedState(onDrag)
    val context = LocalContext.current
    val file by rememberUpdatedState(m.file)
    val loop = m.kind == ClipKind.Animation
    // Any video plays while it comes: one that keeps its index at the end is read from there by a jump of the download (see [TgStreamSource]).
    // Once open it stays open: after a jump nothing is counted from the start any more, and a read that waits asks for what it needs.
    val opened = remember(m.file.id) { booleanArrayOf(false) }
    val ready = file.path != null && (opened[0] || file.done || file.prefix >= STREAM_MIN || (m.kind != ClipKind.Animation && file.loading))
    var surface by remember { mutableStateOf<Surface?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var paused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        // A recording stops the sound of this video.
        val quiet: () -> Unit = { player?.let { p -> if (runCatching { p.isPlaying && !p.isLooping }.getOrDefault(false)) { p.pause(); paused = true } } }
        TgPlayer.others.add(quiet)
        onDispose { TgPlayer.others.remove(quiet) }
    }
    var speed by remember { mutableFloatStateOf(1f) }
    var pos by remember { mutableIntStateOf(0) }
    var len by remember { mutableIntStateOf(0) }
    val pip by TgPip.active.collectAsState()
    var scrub by remember { mutableStateOf<Float?>(null) }

    val pipLabel = stringResource(R.string.tg_m_pip)

    fun applySpeed(p: MediaPlayer) { runCatching { p.playbackParams = PlaybackParams().setSpeed(speed) } }

    DisposableEffect(ready && active, surface) {
        val sf = surface
        val path = file.path
        if (!ready || !active || sf == null || path == null) return@DisposableEffect onDispose {}
        opened[0] = true
        val stream = if (file.done) null else TgStreamSource(path, file.size, { file.prefix }, { file.done }, prefixAt = { o -> store.downloadedFrom(file.id, o) }, fetchFrom = { o -> store.downloadFrom(file.id, o) })
        val startAt = if (loop) 0 else store.box.position(m.file.id)
        var made: MediaPlayer? = null
        videoThread.post {
            val mp = MediaPlayer()
            try {
                if (stream == null) mp.setDataSource(path) else mp.setDataSource(stream)
                mp.setSurface(sf)
                mp.isLooping = loop
                if (loop) mp.setVolume(0f, 0f)
                mp.setOnPreparedListener { p -> runCatching { len = p.duration; if (startAt > 0 && startAt < p.duration) p.seekTo(startAt); p.start(); applySpeed(p); paused = false } }
                mp.setOnErrorListener { _, _, _ -> true }
                mp.prepareAsync()
                made = mp
                player = mp
            } catch (_: Exception) { runCatching { mp.release() } }
        }
        onDispose {
            TgPip.playing = false
            // A read that waits for bytes is let go first, so that the thread of the player comes free.
            stream?.close()
            videoThread.post {
                val mp = made ?: return@post
                if (!loop) store.box.setPosition(m.file.id, runCatching { mp.currentPosition }.getOrDefault(0), runCatching { mp.duration }.getOrDefault(0))
                runCatching { mp.release() }
                if (player === mp) player = null
            }
        }
    }
    val ended by androidx.compose.runtime.rememberUpdatedState(LocalTgVideoEnd.current)
    LaunchedEffect(player, active) { if (active && !bare && !loop) player?.let { p -> videoThread.post { runCatching { p.setOnCompletionListener { _ -> android.os.Handler(android.os.Looper.getMainLooper()).post { ended?.invoke() } } } } } }
    LaunchedEffect(active, pos) { if (active) TgVideoNow.ms = pos.toLong() }
    LaunchedEffect(player, active) {
        var sinceSave = 0
        while (active && player != null) {
            player?.let { p ->
                videoThread.post { runCatching { pos = p.currentPosition; len = p.duration; TgPip.playing = p.isPlaying; if (p.isPlaying && TgPip.ratio.numerator != m.w && m.w > 0) TgPip.ratio = TgPip.shape(m.w, m.h) } }
            }
            if (!loop && ++sinceSave >= 20) { sinceSave = 0; store.box.setPosition(m.file.id, pos, len) }
            delay(250)
        }
    }
    val swipe = if (onClose == null) Modifier else Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = { if (abs(away) > 200f) close?.invoke() else { away = 0f; dragged(0f) } },
            onDragCancel = { away = 0f; dragged(0f) },
        ) { change, dy -> change.consume(); away += dy; dragged(abs(away)) }
    }.graphicsLayer { translationY = away }
    Box(Modifier.fillMaxSize().pointerInput(player, bare) {
        detectTapGestures(onTap = { onTap() }, onDoubleTap = if (bare || loop) null else { o ->
            // The half that is touched twice says which way: ten seconds back or on.
            val step = if (o.x < size.width / 2) -10_000 else 10_000
            player?.let { p -> videoThread.post { runCatching { p.seekTo((p.currentPosition + step).coerceIn(0, p.duration)) } } }
        })
    }.then(swipe).testTag("tg:viewer:clip"), contentAlignment = Alignment.Center) {
        if (ready && active) {
            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) { surface = h.surface }
                            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                            override fun surfaceDestroyed(h: SurfaceHolder) { surface = null }
                        })
                    }
                },
                Modifier.fillMaxWidth().aspectRatio(if (m.w > 0 && m.h > 0) m.w.toFloat() / m.h else 16f / 9f).testTag("tg:viewer:surface"),
            )
            val path = file.path
            scrub?.let { at -> if (file.done && path != null && len > 0) FrameAt(path, (len * at).toLong(), Modifier.align(Alignment.BottomCenter).padding(bottom = 170.dp)) }
            if (!pip && !bare) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp).fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                MetroText(
                    if (paused) "▶" else "❚❚",
                    Modifier.metroPress(onClick = { player?.let { p -> videoThread.post { runCatching { if (p.isPlaying) { p.pause(); paused = true } else { p.start(); applySpeed(p); paused = false } } } } }).padding(8.dp).testTag("tg:viewer:pause"),
                    size = 20.sp, weight = FontWeight.SemiBold, color = Color.White,
                )
                Box(
                    Modifier.weight(1f).height(28.dp).pointerInput(len) { detectTapGestures { o -> player?.takeIf { len > 0 }?.let { p -> val to = (len * (o.x / size.width)).toInt(); videoThread.post { runCatching { p.seekTo(to) } } } } }
                        .pointerInput(len) {
                            detectHorizontalDragGestures(
                                onDragEnd = { scrub?.let { at -> player?.takeIf { len > 0 }?.let { p -> val to = (len * at).toInt(); videoThread.post { runCatching { p.seekTo(to) } } } }; scrub = null },
                                onDragCancel = { scrub = null },
                            ) { change, _ -> change.consume(); scrub = (change.position.x / size.width).coerceIn(0f, 1f) }
                        }.testTag("tg:viewer:seek"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.3f)))
                    Box(Modifier.fillMaxWidth(if (len > 0) (pos.toFloat() / len).coerceIn(0f, 1f) else 0f).height(4.dp).background(Color.White))
                }
                if (!loop) MetroText(
                    speedText(speed), Modifier.padding(start = 8.dp).border(1.dp, Color.White).metroPress(onClick = { speed = nextVideoSpeed(speed); player?.let { p -> videoThread.post { runCatching { if (p.isPlaying) applySpeed(p) } } } }).padding(horizontal = 8.dp, vertical = 4.dp).testTag("tg:viewer:speed"),
                    size = 14.sp, weight = FontWeight.SemiBold, color = Color.White,
                )
                MetroText(
                    "▣", Modifier.padding(start = 8.dp).semantics { contentDescription = pipLabel }.border(1.dp, Color.White).metroPress(onClick = { (context as? Activity)?.let { TgPip.ratio = TgPip.shape(m.w, m.h); TgPip.enter(it) } }).padding(horizontal = 8.dp, vertical = 4.dp).testTag("tg:viewer:pip"),
                    size = 14.sp, weight = FontWeight.SemiBold, color = Color.White,
                )
            }
        } else {
            TgPicture(m.thumb?.file, m.mini, Modifier.fillMaxSize(), 1200, androidx.compose.ui.layout.ContentScale.Fit)
            Ring(file, false, 56.dp, Color.White, { if (file.loading) store.cancelDownload(file.id) else store.download(file.id, 32, manual = true) })
            if (file.loading) MetroText(stringResource(R.string.tg_m_buffering), Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp).testTag("tg:viewer:buffering"), size = 14.sp, weight = FontWeight.SemiBold, color = Color.White)
        }
    }
}

internal fun speedText(speed: Float) = (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×"

/** The frame of the video at [ms], small, with its time: where the finger would take it. */
@Composable
private fun FrameAt(path: String, ms: Long, modifier: Modifier) {
    // One frame every half second is enough to look for a place, and keeps the work low.
    val frame by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, path, ms / 500) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(path)
                    r.getFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { b -> android.graphics.Bitmap.createScaledBitmap(b, 240, (240 * b.height / b.width).coerceAtLeast(1), true) }
                } finally { r.release() }
            }.getOrNull()
        } ?: value
    }
    Column(modifier.testTag("tg:viewer:frame"), horizontalAlignment = Alignment.CenterHorizontally) {
        frame?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.width(160.dp).border(2.dp, Color.White)) }
        MetroText(durationText((ms / 1000).toInt()), size = 14.sp, weight = FontWeight.SemiBold, color = Color.White)
    }
}
