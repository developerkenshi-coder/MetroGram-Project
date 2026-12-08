package com.metrowin.metrogram.telegram

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

/** Pictures decoded from files, kept in a small cache so that a list does not decode the same one again at each scroll (24 MB at most). */
internal object TgBitmaps {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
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

    fun bytes(data: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap()
}

/** The picture in [path] (null while it is read, or when there is none). */
@Composable
internal fun rememberFileImage(path: String?, max: Int): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, path, max) {
        value = if (path == null) null else withContext(Dispatchers.IO) { TgBitmaps.file(path, max) }
    }
    return image
}

/** The tiny blurred preview that comes inside the message. */
@Composable
internal fun rememberMini(data: ByteArray?): ImageBitmap? = remember(data) { data?.let { runCatching { TgBitmaps.bytes(it) }.getOrNull() } }

/** A picture that is the tiny preview first and the file when it is down, filling its box. */
@Composable
internal fun TgPicture(file: TgFile?, mini: ByteArray?, modifier: Modifier = Modifier, max: Int = 640, scale: ContentScale = ContentScale.Crop, tag: String? = null) {
    val blur = rememberMini(mini)
    val image = rememberFileImage(file?.path?.takeIf { file.done }, max)
    Box(modifier) {
        (image ?: blur)?.let { Image(it, null, Modifier.matchParentSize(), contentScale = scale, alignment = Alignment.Center) }
    }
}

/** The face of a chat or a person: the photo in a circle (the tiny preview first), or the initials in the accent while there is none. A photo not yet down is asked for. */
@Composable
internal fun TgAvatar(title: String, size: Dp, modifier: Modifier = Modifier, face: TgFace? = null) {
    val store = LocalTgStore.current
    LaunchedEffect(face?.file?.id, face?.file?.done) { if (face != null && !face.file.done && !face.file.loading) store?.download(face.file.id, 1) }
    val image = rememberFileImage(face?.file?.path?.takeIf { face.file.done }, 160) ?: rememberMini(face?.mini)
    Box(modifier.size(size).clip(CircleShape).background(LocalAccent.current), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else MetroText(initials(title), size = (size.value * 0.42f).sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
    }
}
