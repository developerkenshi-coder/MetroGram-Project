package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.panel
import com.metrowin.metrogram.ui.controlShape
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val releasing = java.util.concurrent.Executors.newSingleThreadExecutor()

/** A video that runs by itself inside a page, on a texture so that it can be cut to any shape. With [onEnd] it plays once, else over and over. */
@Composable
internal fun InlineVideo(path: String, modifier: Modifier, muted: Boolean = true, loop: Boolean = true, onEnd: (() -> Unit)? = null) {
    // What moves by itself stays still while the phone saves power.
    val context = androidx.compose.ui.platform.LocalContext.current
    if (muted && remember { context.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true }) return
    val player = remember(path) { MediaPlayer() }
    val ended by rememberUpdatedState(onEnd)
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(path, owner) {
        // A player goes on decoding behind another app unless it is told to stop.
        val watch = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) runCatching { player.pause() }
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START && loop) runCatching { player.start() }
        }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    // A recording stops what is heard.
    if (!muted) DisposableEffect(player) {
        val quiet: () -> Unit = { runCatching { player.pause() } }
        TgPlayer.others.add(quiet)
        onDispose { TgPlayer.others.remove(quiet) }
    }
    val gone = remember(path) { java.util.concurrent.atomic.AtomicBoolean() }
    DisposableEffect(path) { onDispose { gone.set(true); runCatching { player.setSurface(null) }; releasing.execute { runCatching { player.release() } } } }
    AndroidView(
        factory = { context ->
            TextureView(context).apply {
                val view = this
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        runCatching {
                            player.reset()
                            player.setDataSource(path)
                            player.setSurface(Surface(texture))
                            player.isLooping = loop && onEnd == null
                            if (muted) player.setVolume(0f, 0f)
                            // The texture stretches to its box: the picture is put back in its shape, filling the box and cut where it goes beyond.
                            player.setOnVideoSizeChangedListener { _, w, h ->
                                if (w > 0 && h > 0 && view.width > 0 && view.height > 0) {
                                    val wide = w.toFloat() / h / (view.width.toFloat() / view.height)
                                    setTransform(Matrix().apply { setScale(maxOf(wide, 1f), maxOf(1f / wide, 1f), view.width / 2f, view.height / 2f) })
                                }
                            }
                            player.setOnPreparedListener { it.start() }
                            player.setOnCompletionListener { ended?.invoke() }
                            player.prepareAsync()
                        }
                    }
                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}
                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { if (!gone.get()) runCatching { player.reset() }; return true }
                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                }
            }
        },
        modifier,
    )
}

/** The song that plays, at the head of the chat: its cover when the file has one, its name, how far it is; a touch on the sign stops or goes on, the cross closes. */
@Composable
internal fun MusicBar(bubbles: List<TgBubble>) {
    val play by TgPlayer.state.collectAsState()
    val music = bubbles.firstNotNullOfOrNull { b -> (b.media as? TgMedia.Audio)?.takeIf { it.file.id == play.fileId } } ?: return
    val path = music.file.path ?: return
    val cover by produceState<android.graphics.Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val r = MediaMetadataRetriever()
                try { r.setDataSource(path); r.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = 4 }) } } finally { r.release() }
            }.getOrNull()
        }
    }
    Column(Modifier.fillMaxWidth().panel(controlShape(radius = 20.dp)).testTag("tg:musicbar")) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(LocalAccent.current, controlShape(radius = 12.dp)), contentAlignment = Alignment.Center) {
                cover?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: MetroText("♪", size = 20.sp, weight = FontWeight.SemiBold, color = onAccent())
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                MetroText(music.title.ifEmpty { music.name }, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
                if (music.performer.isNotEmpty()) MetroText(music.performer, size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
            }
            Box(Modifier.size(44.dp).metroPress(onClick = { TgPlayer.toggle(play.fileId, path) }).testTag("tg:musicbar:play"), contentAlignment = Alignment.Center) {
                MetroText(if (play.playing) "❚❚" else "▶", size = 18.sp, weight = FontWeight.SemiBold)
            }
            Box(Modifier.size(44.dp).metroPress(onClick = { TgPlayer.stop() }).testTag("tg:musicbar:close"), contentAlignment = Alignment.Center) { MarkIcon(Mark.Close, 16.dp) }
        }
        Box(Modifier.fillMaxWidth(if (play.len > 0) (play.pos.toFloat() / play.len).coerceIn(0f, 1f) else 0f).height(3.dp).background(LocalAccent.current, controlShape(radius = 12.dp)))
    }
}
