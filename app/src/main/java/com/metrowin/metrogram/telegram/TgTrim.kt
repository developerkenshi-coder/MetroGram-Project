package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * Copies the part of [from] between [startMs] and [endMs] into [to] without encoding it again, so it takes a moment and loses nothing.
 * The cut at the start goes back to the key frame before it. False when the file cannot be read or written.
 */
internal fun trimVideo(context: android.content.Context, from: Uri, to: File, startMs: Long, endMs: Long): Boolean = runCatching {
    val source = MediaExtractor()
    val out = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        source.setDataSource(context, from, null)
        val tracks = HashMap<Int, Int>()
        var room = 1 shl 20
        for (i in 0 until source.trackCount) {
            val f = source.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
            if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
            if (f.containsKey(MediaFormat.KEY_ROTATION)) out.setOrientationHint(f.getInteger(MediaFormat.KEY_ROTATION))
            if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) room = maxOf(room, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            tracks[i] = out.addTrack(f)
            source.selectTrack(i)
        }
        out.start()
        source.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val zero = source.sampleTime.coerceAtLeast(0)
        val buffer = ByteBuffer.allocate(room)
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = source.readSampleData(buffer, 0)
            val time = source.sampleTime
            if (size < 0 || time > endMs * 1000) break
            val track = tracks[source.sampleTrackIndex]
            if (track != null && time >= zero) {
                info.set(0, size, time - zero, if (source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                out.writeSampleData(track, buffer, info)
            }
            source.advance()
        }
        out.stop()
    } finally {
        source.release()
        out.release()
    }
    true
}.getOrElse { to.delete(); false }

/** The frames of the video in a row and two handles: what is between them is kept. */
@Composable
internal fun TrimDialog(uri: Uri, onDone: (File?) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var from by remember { mutableStateOf(0f) }
    var to by remember { mutableStateOf(1f) }
    var working by remember { mutableStateOf(false) }
    val video by produceState(0L to emptyList<Bitmap>(), uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, uri)
                    val length = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    length to (0 until FRAMES).mapNotNull { i ->
                        r.getFrameAtTime(length * 1000 * i / FRAMES, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { b -> Bitmap.createScaledBitmap(b, 96, (96 * b.height / b.width).coerceAtLeast(1), true) }
                    }
                } finally { r.release() }
            }.getOrDefault(0L to emptyList())
        }
    }
    val length = video.first
    DialogFrame(onClose, title = stringResource(R.string.tg_trim)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp).testTag("tg:trim:strip")) {
                val wide = maxWidth
                Row(Modifier.fillMaxWidth().fillMaxHeight()) { video.second.forEach { Image(it.asImageBitmap(), null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop) } }
                Box(Modifier.width(wide * from).fillMaxHeight().background(Color.Black.copy(alpha = 0.65f)))
                Box(Modifier.align(Alignment.CenterEnd).width(wide * (1f - to)).fillMaxHeight().background(Color.Black.copy(alpha = 0.65f)))
                val start by rememberUpdatedState(from)
                val end by rememberUpdatedState(to)
                listOf(true, false).forEach { first ->
                    Box(
                        Modifier.offset(x = (wide - 24.dp) * (if (first) from else to)).width(24.dp).fillMaxHeight().background(LocalAccent.current, controlShape(radius = 8.dp))
                            .pointerInput(wide) {
                                detectHorizontalDragGestures { change, d ->
                                    change.consume()
                                    val moved = d / (wide - 24.dp).toPx()
                                    if (first) from = (start + moved).coerceIn(0f, end - 0.05f) else to = (end + moved).coerceIn(start + 0.05f, 1f)
                                }
                            }.testTag(if (first) "tg:trim:from" else "tg:trim:to"),
                    )
                }
            }
            MetroText(durationText((length * from / 1000).toInt()) + " – " + durationText((length * to / 1000).toInt()), size = 16.sp, weight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(android.R.string.ok), Modifier.weight(1f).testTag("tg:trim:ok"), ButtonRole.Primary, enabled = length > 0 && !working) {
                    working = true
                    scope.launch {
                        val cut = TgOut.target(context, "camera", "cut.mp4")
                        val done = withContext(Dispatchers.IO) { trimVideo(context, uri, cut, (length * from).toLong(), (length * to).toLong()) }
                        if (!done) TgOut.drop(cut)
                        onDone(cut.takeIf { done })
                    }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:trim:no"), onClick = onClose)
            }
        }
    }
}

private const val FRAMES = 8
