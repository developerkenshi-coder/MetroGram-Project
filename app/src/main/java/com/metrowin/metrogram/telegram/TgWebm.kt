package com.metrowin.metrogram.telegram

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.metrowin.metrogram.ui.LocalReduceMotion
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One picture of a WebM: the VP9 bytes and, when the video has transparency, the second VP9 stream that carries it. */
class WebmFrame(val timeMs: Long, val data: ByteArray, var alpha: ByteArray? = null)

class WebmVideo(val width: Int, val height: Int, val frames: List<WebmFrame>)

/**
 * The frames of a WebM sticker. Android's own extractor drops the transparency (it is a "BlockAdditional" beside each block), so the file is read here: the master
 * elements are entered, the others skipped. One video track and no lacing, as Telegram requires of stickers. Null when nothing can be read.
 */
fun parseWebm(bytes: ByteArray): WebmVideo? {
    var at = 0
    var width = 0
    var height = 0
    var cluster = 0L
    val frames = ArrayList<WebmFrame>()
    /** A number of EBML: the leading zeros of the first byte say how long it is; an id keeps its marker. -1 for "unknown size" or past the end. */
    fun number(id: Boolean): Long {
        if (at >= bytes.size) return -1
        val first = bytes[at].toInt() and 0xFF
        val len = Integer.numberOfLeadingZeros(first) - 23
        if (len > 8 || at + len > bytes.size) { at = bytes.size; return -1 }
        var v = (if (id) first else first and (0xFF shr len)).toLong()
        var ones = v == (0xFF shr len).toLong()
        for (i in 1 until len) { val b = bytes[at + i].toInt() and 0xFF; ones = ones && b == 0xFF; v = (v shl 8) or b.toLong() }
        at += len
        return if (!id && ones) -1 else v
    }
    fun uint(n: Int): Long { var v = 0L; for (i in 0 until n) v = (v shl 8) or (bytes[at + i].toLong() and 0xFF); return v }
    while (at < bytes.size) {
        val id = number(true)
        val size = number(false)
        if (id < 0) break
        // Segment, Cluster, BlockGroup, BlockAdditions, BlockMore, Tracks, TrackEntry, Video: enter.
        if (id == 0x18538067L || id == 0x1F43B675L || id == 0xA0L || id == 0x75A1L || id == 0xA6L || id == 0x1654AE6BL || id == 0xAEL || id == 0xE0L) continue
        if (size < 0 || size > bytes.size - at) break
        val n = size.toInt()
        when (id) {
            0xB0L -> width = uint(n).toInt()
            0xBAL -> height = uint(n).toInt()
            0xE7L -> cluster = uint(n)
            0xA1L, 0xA3L -> {
                val start = at
                number(false) // track
                if (at + 3 <= start + n) {
                    val rel = ((bytes[at].toInt() shl 8) or (bytes[at + 1].toInt() and 0xFF)).toShort()
                    frames += WebmFrame(cluster + rel, bytes.copyOfRange(at + 3, start + n))
                }
                at = start
            }
            0xA5L -> frames.lastOrNull()?.alpha = bytes.copyOfRange(at, at + n)
        }
        at += n
    }
    return if (frames.isEmpty() || width !in 1..1024 || height !in 1..1024) null else WebmVideo(width, height, frames)
}

/** The decoded pictures of one sticker and how long each stays. */
private class Clip(val frames: List<ImageBitmap>, val frameMs: Long)

private const val MAX_FRAMES = 45
private val decoder = Dispatchers.Default.limitedParallelism(1)
private val clips = object : LruCache<String, Clip>(40 shl 20) {
    override fun sizeOf(key: String, value: Clip) = value.frames.sumOf { it.width * it.height * 4 }
}

/** Android's own decoder when the phone has it: a sticker is tiny, and the ones of the chip refuse small sizes or run out of instances. */
private val softwareVp9: String? by lazy {
    android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { c ->
        !c.isEncoder && (c.name.startsWith("c2.android.") || c.name.startsWith("OMX.google.")) && c.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_VP9, true) }
    }?.name
}

/** Runs one VP9 stream and hands every picture, in order, to [out]. */
private fun decode(w: Int, h: Int, packets: List<ByteArray>, out: (Int, android.media.Image) -> Unit) {
    val codec = softwareVp9?.let(MediaCodec::createByCodecName) ?: MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_VP9)
    try {
        codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_VP9, w, h), null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var fed = 0
        var got = 0
        var idle = 0
        while (got < packets.size && idle < 200) {
            if (fed <= packets.size) {
                val i = codec.dequeueInputBuffer(2_000)
                if (i >= 0) {
                    if (fed < packets.size) {
                        codec.getInputBuffer(i)!!.put(packets[fed])
                        codec.queueInputBuffer(i, 0, packets[fed].size, fed * 1000L, 0)
                    } else codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    fed++
                }
            }
            val o = codec.dequeueOutputBuffer(info, 5_000)
            if (o >= 0) {
                if (info.size > 0) codec.getOutputImage(o)?.use { out(got++, it) }
                codec.releaseOutputBuffer(o, false)
                idle = 0
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            } else idle++
        }
    } finally { runCatching { codec.stop() }; codec.release() }
}

private fun clip(path: String, side: Int): Clip? = clips.get("$path#$side") ?: runCatching {
    val f = File(path)
    if (f.length() > 4 shl 20) return null
    val video = parseWebm(f.readBytes()) ?: return null
    // Every other picture (or fewer) of a long one: the memory stays small.
    val step = (video.frames.size + MAX_FRAMES - 1) / MAX_FRAMES
    val k = minOf(1f, side.toFloat() / maxOf(video.width, video.height))
    val w = (video.width * k).toInt().coerceAtLeast(1)
    val h = (video.height * k).toInt().coerceAtLeast(1)
    val kept = video.frames.indices.filter { it % step == 0 }
    val colors = arrayOfNulls<IntArray>(kept.size)
    decode(video.width, video.height, video.frames.map { it.data }) { i, image ->
        if (i % step == 0 && i / step < colors.size) colors[i / step] = argb(image, w, h)
    }
    if (video.frames.all { it.alpha != null }) decode(video.width, video.height, video.frames.map { it.alpha!! }) { i, image ->
        if (i % step == 0) colors.getOrNull(i / step)?.let { alpha(it, image, w, h) }
    }
    val frames = colors.filterNotNull().map { Bitmap.createBitmap(it, w, h, Bitmap.Config.ARGB_8888).asImageBitmap() }
    val ms = ((video.frames.last().timeMs - video.frames.first().timeMs) / maxOf(1, video.frames.size - 1)).coerceIn(16, 200) * step
    if (frames.isEmpty()) null else Clip(frames, ms).also { clips.put("$path#$side", it) }
}.getOrNull()

/** YUV 4:2:0 (BT.601, studio range) to colours, read straight at the size wanted. */
private fun argb(image: android.media.Image, w: Int, h: Int): IntArray {
    val crop = image.cropRect
    val (yp, up, vp) = image.planes
    val yb: ByteBuffer = yp.buffer
    val ub: ByteBuffer = up.buffer
    val vb: ByteBuffer = vp.buffer
    val out = IntArray(w * h)
    for (j in 0 until h) {
        val sy = crop.top + j * crop.height() / h
        for (i in 0 until w) {
            val sx = crop.left + i * crop.width() / w
            val c = ((yb.get(sy * yp.rowStride + sx * yp.pixelStride).toInt() and 0xFF) - 16) * 298
            val d = (ub.get((sy / 2) * up.rowStride + (sx / 2) * up.pixelStride).toInt() and 0xFF) - 128
            val e = (vb.get((sy / 2) * vp.rowStride + (sx / 2) * vp.pixelStride).toInt() and 0xFF) - 128
            val r = ((c + 409 * e + 128) shr 8).coerceIn(0, 255)
            val g = ((c - 100 * d - 208 * e + 128) shr 8).coerceIn(0, 255)
            val b = ((c + 516 * d + 128) shr 8).coerceIn(0, 255)
            out[j * w + i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return out
}

/** The brightness of the second stream is how solid each point is. */
private fun alpha(into: IntArray, image: android.media.Image, w: Int, h: Int) {
    val crop = image.cropRect
    val p = image.planes[0]
    for (j in 0 until h) {
        val sy = crop.top + j * crop.height() / h
        for (i in 0 until w) {
            val y = p.buffer.get(sy * p.rowStride + (crop.left + i * crop.width() / w) * p.pixelStride).toInt() and 0xFF
            val a = ((y - 16) * 255 / 219).coerceIn(0, 255)
            into[j * w + i] = (into[j * w + i] and 0x00FFFFFF) or (a shl 24)
        }
    }
}

/** A WebM sticker playing in a loop (the first picture alone with animations off); [still] shows while it is read, or when the phone cannot decode it. */
@Composable
internal fun WebmSticker(path: String, size: Dp, still: @Composable () -> Unit) {
    val side = with(LocalDensity.current) { size.roundToPx() }.coerceAtMost(256)
    val clip by produceState(clips.get("$path#$side"), path, side) { if (value == null) value = withContext(decoder) { clip(path, side) } }
    val c = clip ?: return still()
    var at by remember(c) { mutableIntStateOf(0) }
    val off = LocalReduceMotion.current
    LaunchedEffect(c, off) { while (!off && c.frames.size > 1) { delay(c.frameMs); at = (at + 1) % c.frames.size } }
    // The frame is read while drawing: a new one redraws, nothing is composed again.
    Canvas(Modifier.size(size).testTag("tg:sticker:webm")) {
        val f = c.frames[at]
        val k = minOf(this.size.width / f.width, this.size.height / f.height)
        val dw = (f.width * k).toInt()
        val dh = (f.height * k).toInt()
        drawImage(f, dstOffset = IntOffset((this.size.width.toInt() - dw) / 2, (this.size.height.toInt() - dh) / 2), dstSize = IntSize(dw, dh))
    }
}
