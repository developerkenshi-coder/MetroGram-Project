package com.metrowin.metrogram.telegram

import androidx.compose.runtime.LaunchedEffect
import com.metrowin.metrogram.ui.ThemeStyle
import com.metrowin.metrogram.ui.LocalStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import com.metrowin.metrogram.ui.MetroAccents
import androidx.core.graphics.scale
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The store of the open account, for the pieces that start a download by themselves (a photo of a chat that comes into view). Null where there is none. */
internal val LocalTgStore = compositionLocalOf<TgStore?> { null }

/** Pictures decoded from files, kept in a small cache so that a list does not decode the same one again at each scroll (an eighth of the memory of the app, 24 to 64 MB). */
internal object TgBitmaps {
    private val cache = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).coerceIn(24L shl 20, 64L shl 20).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** The first [max] pixels of the long side are enough: a bigger file is read at a smaller sample size. */
    fun file(path: String, max: Int): ImageBitmap? {
        val key = "$path#$max"
        cache.get(key)?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap() ?: return null
        cache.put(key, bmp)
        return bmp
    }

    fun cached(key: String): ImageBitmap? = cache.get(key)
    /** The phone is short of memory: everything here can be read again from the files. */
    fun clear() = cache.evictAll()
    fun keep(key: String, b: ImageBitmap) { cache.put(key, b) }

    fun bytes(data: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap()
}

/** A few pictures are decoded at once: a fast scroll must not take every core from the drawing. */
internal val decoding = Dispatchers.IO.limitedParallelism(3)

/** The first picture of a video file (a GIF of Telegram is a short video): for the one whose own thumbnail is missing or cannot be read. Null when the file says nothing. */
internal fun videoFrame(path: String, max: Int): ImageBitmap? {
    val key = "$path#frame$max"
    TgBitmaps.cached(key)?.let { return it }
    val r = android.media.MediaMetadataRetriever()
    return try {
        r.setDataSource(path)
        val raw = r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val k = max.toFloat() / maxOf(raw.width, raw.height)
        val bmp = (if (k < 1f) raw.scale((raw.width * k).toInt().coerceAtLeast(1), (raw.height * k).toInt().coerceAtLeast(1)) else raw).asImageBitmap()
        TgBitmaps.keep(key, bmp)
        bmp
    } catch (_: Exception) { null } finally { runCatching { r.release() } }
}

/** The picture in [path] (null while it is read, or when there is none). */
@Composable
internal fun rememberFileImage(path: String?, max: Int): ImageBitmap? {
    // What is already in the cache is there from the first frame.
    val image by produceState(path?.let { TgBitmaps.cached("$it#$max") }, path, max) {
        value = if (path == null) null else withContext(decoding) { TgBitmaps.file(path, max) }
    }
    return image
}

/** The tiny blurred preview that comes inside the message. */
@Composable
internal fun rememberMini(data: ByteArray?): ImageBitmap? = remember(data) {
    data?.let { d ->
        val key = "mini#${d.size}#${d.contentHashCode()}"
        TgBitmaps.cached(key) ?: runCatching { TgBitmaps.bytes(d) }.getOrNull()?.also { TgBitmaps.keep(key, it) }
    }
}

/** A picture that is the tiny preview first and the file when it is down, filling its box. */
@Composable
internal fun TgPicture(file: TgFile?, mini: ByteArray?, modifier: Modifier = Modifier, max: Int = 640, scale: ContentScale = ContentScale.Crop, tag: String? = null, video: String? = null) {
    val blur = rememberMini(mini)
    val image = rememberFileImage(file?.path?.takeIf { file.done }, max)
    Heal(file)
    // The video itself gives the picture when its thumbnail is not there or is of a kind that cannot be drawn (a GIF is sometimes only a short video).
    val frame by produceState<ImageBitmap?>(null, video, image == null) { value = if (video != null && image == null) withContext(decoding) { videoFrame(video, max) } else null }
    Box(modifier) {
        val sharp = image ?: frame
        val shown by androidx.compose.animation.core.animateFloatAsState(if (sharp != null) 1f else 0f, label = "sharp")
        blur?.takeIf { shown < 1f }?.let { Image(it, null, Modifier.matchParentSize(), contentScale = scale, alignment = Alignment.Center) }
        sharp?.let { Image(it, null, Modifier.matchParentSize(), contentScale = scale, alignment = Alignment.Center, alpha = if (blur == null) 1f else shown) }
    }
}

/** [file] as it is now: an older copy of a face or of a photo of a profile is brought up to date when the store says one moved. */
@Composable
internal fun followed(file: TgFile): TgFile {
    val store = LocalTgStore.current
    if (file.done || store == null) return file
    androidx.compose.runtime.SideEffect { store.follow(file.id) }
    val tick by store.faceTick.collectAsState()
    return remember(file, tick) { store.fileNow(file.id) ?: file }
}

/** The files of a photo or a video as they are now: a gallery keeps the messages as they were when it loaded them. */
@Composable
internal fun followed(m: TgMedia?): TgMedia? = when (m) {
    is TgMedia.Photo -> m.copy(sizes = m.sizes.map { it.copy(file = followed(it.file)) })
    is TgMedia.Clip -> m.copy(file = followed(m.file), thumb = m.thumb?.let { it.copy(file = followed(it.file)) })
    else -> m
}

/** A picture that should be on the phone and is not there is fetched again: without this it stays blurred for good. */
@Composable
internal fun Heal(file: TgFile?) {
    val store = LocalTgStore.current ?: return
    val path = file?.takeIf { it.done }?.path ?: return
    LaunchedEffect(file.id, path) { if (!withContext(Dispatchers.IO) { java.io.File(path).exists() }) store.heal(file.id) }
}

/** Brings [file] while this is on the screen, and stops it when it leaves (only if nothing else asked for it). */
@Composable
internal fun SeenDownload(file: TgFile?, priority: Int) {
    val store = LocalTgStore.current
    if (store == null || file == null || file.done) return
    DisposableEffect(store, file.id) {
        val mine = store.seen(file.id, priority)
        onDispose { if (mine) store.unseen(file.id) }
    }
}

/** The face of a chat or a person: the photo in a circle (the tiny preview first), or the initials in the accent while there is none. A photo not yet down is asked for. */
@Composable
internal fun TgAvatar(title: String, size: Dp, modifier: Modifier = Modifier, face: TgFace? = null) {
    val store = LocalTgStore.current
    // Many pages keep the face as it was when they were made (contacts, members, profiles): the file is looked up again here when it moves.
    val file = face?.file?.let { followed(it) }
    SeenDownload(file, 1)
    val image = rememberFileImage(file?.path?.takeIf { file.done }, 160) ?: rememberMini(face?.mini)
    // Without a photo each one has a colour of Metro of their own, the same every time.
    val colour = MetroAccents[Math.floorMod(title.hashCode(), MetroAccents.size)]
    Box(modifier.size(size).clip(avatarShape()).background(colour), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else MetroText(initials(title), size = (size.value * 0.42f).sp, weight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
    }
}

/** The shape chosen for the faces; where it is the usual round one, Droid makes it its own squircle. */
@Composable
internal fun avatarShape() = if (LocalStyle.current == ThemeStyle.Droid && TgLook.avatar == 50) RoundedCornerShape(50, 20, 50, 20) else RoundedCornerShape(TgLook.avatar)
