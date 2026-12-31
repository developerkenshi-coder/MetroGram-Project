package com.metrowin.metrogram.telegram

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.location.Location
import android.location.LocationManager
import androidx.exifinterface.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.core.location.LocationManagerCompat
import androidx.core.util.Consumer
import java.io.File
import java.io.InputStream
import java.util.UUID
import org.drinkless.tdlib.TdApi

/** [Round] is a video message (a short round video, sent alone). */
enum class OutKind { Photo, Video, Doc, Round }

/** A file ready to send, already in the private cache: what it is, its size in pixels and its length in seconds when known. */
class TgOutgoing(val file: File, val kind: OutKind, val w: Int, val h: Int, val duration: Int, val spoiler: Boolean = false, val viewOnce: Boolean = false) {
    /** The same file, to go behind a spoiler (the picture is hidden until a touch). */
    fun hidden(on: Boolean) = if (on && (kind == OutKind.Photo || kind == OutKind.Video)) TgOutgoing(file, kind, w, h, duration, true, false) else this

    /** The same file, to be seen once (it destroys itself after the other person has seen it; Telegram allows it in private chats only). */
    fun once(on: Boolean) = if (on && kind != OutKind.Doc) TgOutgoing(file, kind, w, h, duration, false, true) else this

    fun content(caption: TdApi.FormattedText, above: Boolean = false): TdApi.InputMessageContent {
        val f = TdApi.InputFileLocal(file.path)
        val destruct: TdApi.MessageSelfDestructType? = if (viewOnce) TdApi.MessageSelfDestructTypeImmediately() else null
        return when (kind) {
            OutKind.Photo -> TdApi.InputMessagePhoto(TdApi.InputPhoto(f, null, null, IntArray(0), w, h), caption, above, destruct, spoiler)
            OutKind.Video -> TdApi.InputMessageVideo(TdApi.InputVideo(f, null, null, 0, IntArray(0), duration, w, h, true), caption, above, destruct, spoiler)
            // The type is not guessed again by TDLib: a file sent "as a file" stays a file.
            OutKind.Doc -> TdApi.InputMessageDocument(TdApi.InputDocument(f, null, true), caption)
            // The caption has no place in a round video; its side is the shorter one of the picture.
            OutKind.Round -> TdApi.InputMessageVideoNote(TdApi.InputVideoNote(f, null, duration, minOf(w, h).coerceAtLeast(1)), destruct)
        }
    }
}

/** A voice message just recorded: [file] is OGG with Opus, [seconds] how long it is. */
class TgVoice(val file: File, val seconds: Int)

/** The microphone, so that the screens are tried with a made-up one. */
interface VoiceRecorder {
    /** How loud the voice is now, 0 to 1. */
    fun level(): Float = 0f
    /** How long has been said so far, without the time on hold. */
    fun spokenMs(): Long = 0L
    /** False when it cannot start (an old Android, the microphone busy). */
    fun start(): Boolean

    /** The recording, or null when it was too short or is not a valid Opus voice message. */
    fun stop(): TgVoice?
    fun cancel()

    /** Holds the recording without losing what was said (a call, a thought); [resume] goes on in the same file. The made-up ones may ignore it. */
    fun pause() {}
    fun resume() {}
    val paused: Boolean get() = false
}

/**
 * Everything that makes a file leave the phone: copied from the place the user picked (TDLib cannot read a `content://` address) into a folder of the
 * private cache, one folder for each file; photos are drawn again (a redrawn photo carries no EXIF at all, so no position) or, when sent as a file, stripped of the position.
 * Nothing here logs a name, a path or a coordinate.
 */
object TgOut {
    /** What Telegram itself keeps for a photo sent as a photo: more pixels only make the upload slower. */
    const val MAX_SIDE = 1280
    /** 4000 MiB with Premium: see [TgPremium]. */
    @Volatile var MAX_BYTES = 2000L shl 20

    /** Telegram takes a video message up to a minute. */
    const val ROUND_MAX = 60
    private const val DAY_MS = 24 * 3600 * 1000L
    private val GPS = listOf(
        "GPSVersionID", "GPSLatitudeRef", "GPSLatitude", "GPSLongitudeRef", "GPSLongitude", "GPSAltitudeRef", "GPSAltitude", "GPSTimeStamp", "GPSSatellites", "GPSStatus",
        "GPSMeasureMode", "GPSDOP", "GPSSpeedRef", "GPSSpeed", "GPSTrackRef", "GPSTrack", "GPSImgDirectionRef", "GPSImgDirection", "GPSMapDatum", "GPSDestLatitudeRef",
        "GPSDestLatitude", "GPSDestLongitudeRef", "GPSDestLongitude", "GPSDestBearingRef", "GPSDestBearing", "GPSDestDistanceRef", "GPSDestDistance", "GPSProcessingMethod",
        "GPSAreaInformation", "GPSDateStamp", "GPSDifferential", "GPSHPositioningError",
    )

    /** A new place for a file called [name]: its own folder in [area] ("send", "camera", "open") of the private cache. */
    fun target(context: Context, area: String, name: String): File {
        val dir = File(File(context.cacheDir, area), UUID.randomUUID().toString()).apply { mkdirs() }
        return File(dir, safeName(name))
    }

    /** The file is not needed any more (sent, refused, cancelled): it and its folder go. */
    fun drop(file: File) {
        file.delete()
        file.parentFile?.takeIf { runCatching { UUID.fromString(it.name) }.isSuccess }?.delete()
    }

    /** What a crash or a kill left in the cache: whatever is older than [maxAge] goes (a newer one may still wait to be sent again). */
    fun sweep(context: Context, now: Long = System.currentTimeMillis(), maxAge: Long = DAY_MS, areas: List<String> = listOf("send", "camera", "open")) {
        areas.forEach { area -> File(context.cacheDir, area).listFiles()?.filter { now - it.lastModified() > maxAge }?.forEach { it.deleteRecursively() } }
        // The logs and photos of calls lie loose in the cache.
        context.cacheDir.listFiles()?.filter { it.isFile && it.name.startsWith("call-") && now - it.lastModified() > maxAge }?.forEach { it.delete() }
    }

    private fun nameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name = ""
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0).orEmpty(); size = if (c.isNull(1)) -1 else c.getLong(1) }
            }
        }
        return name.ifEmpty { uri.lastPathSegment.orEmpty() } to size
    }

    private fun copy(input: InputStream, to: File): Boolean = runCatching {
        to.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) return@runCatching false
                out.write(buf, 0, n)
            }
            true
        }
    }.getOrDefault(false)

    /** The position tags of a JPEG are taken out of the file itself. True when none is left. */
    fun stripPosition(file: File): Boolean = runCatching {
        val exif = ExifInterface(file.path)
        GPS.forEach { exif.setAttribute(it, null) }
        exif.saveAttributes()
        val after = ExifInterface(file.path)
        after.latLong == null && GPS.none { after.getAttribute(it) != null }
    }.getOrDefault(false)

    /**
     * What the user picked, ready to send; null when it cannot be read or is too big. Runs on a worker thread. A picture goes as a photo (drawn again, turned
     * upright, at most [MAX_SIDE] pixels, no EXIF) unless [asFile]; a video as a video; the rest, and anything [asFile], as a file (a JPEG with its position removed).
     */
    fun prepare(context: Context, uri: Uri, asFile: Boolean): TgOutgoing? {
        val (name, size) = nameAndSize(context, uri)
        if (size > MAX_BYTES) return null
        val mime = context.contentResolver.getType(uri)?.takeIf { it.isNotEmpty() }
            ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()).orEmpty()
        val open = { runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() }
        if (mime.startsWith("image/") && mime != "image/gif" && !asFile) {
            val out = target(context, "send", "photo.jpg")
            val dims = open()?.use { redraw(it, open, out) }
            if (dims != null) return TgOutgoing(out, OutKind.Photo, dims.first, dims.second, 0)
            drop(out)
            return null
        }
        // A picture or a video leaves without its name, its tags and its times (see [TgClean]); a document keeps the name it has, since the name is the point.
        val media = mime.startsWith("image/") || mime.startsWith("video/")
        val out = target(context, "send", if (media) TgClean.neutralName(mime, name) else name.ifEmpty { "file" })
        if (open()?.use { copy(it, out) } != true) { drop(out); return null }
        if (media && !TgClean.file(out, mime) && mime == "image/jpeg") stripPosition(out)
        if (mime.startsWith("video/") && !asFile) {
            val r = MediaMetadataRetriever()
            return try {
                r.setDataSource(out.path)
                fun n(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
                TgOutgoing(out, OutKind.Video, n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), n(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000)
            } catch (_: Exception) {
                TgOutgoing(out, OutKind.Doc, 0, 0, 0)
            } finally { runCatching { r.release() } }
        }
        return TgOutgoing(out, OutKind.Doc, 0, 0, 0)
    }

    /** The place the recorder writes a round video into ([prepareRound] then takes it). */
    fun roundTarget(context: Context): File = target(context, "camera", "round.mp4")

    /** The recorded video, ready to go as a round video (without its tags and times, see [TgClean]); null when it is empty, too long or cannot be read. The original goes. */
    fun prepareRound(context: Context, shot: File): TgOutgoing? {
        try {
            if (!shot.exists() || shot.length() == 0L || shot.length() > MAX_BYTES) return null
            val out = target(context, "send", "round.mp4")
            shot.copyTo(out, true)
            TgClean.mp4(out)
            val r = MediaMetadataRetriever()
            return try {
                r.setDataSource(out.path)
                fun n(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
                val secs = n(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000
                if (secs <= 0 || secs > ROUND_MAX) { drop(out); null }
                else TgOutgoing(out, OutKind.Round, n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), secs)
            } catch (_: Exception) { drop(out); null } finally { runCatching { r.release() } }
        } finally { drop(shot) }
    }

    /** The place for the camera app to write a photo into ([prepareCamera] then takes it, and the original goes). */
    fun cameraTarget(context: Context): File = target(context, "camera", "photo.jpg")

    fun prepareCamera(context: Context, shot: File, asFile: Boolean): TgOutgoing? {
        try {
            if (!shot.exists() || shot.length() == 0L) return null
            val out = target(context, "send", "photo.jpg")
            if (asFile) {
                shot.copyTo(out, true)
                if (!TgClean.jpegFile(out)) stripPosition(out)
                return TgOutgoing(out, OutKind.Doc, 0, 0, 0)
            }
            val dims = shot.inputStream().use { redraw(it, { shot.inputStream() }, out) }
            if (dims == null) { drop(out); return null }
            return TgOutgoing(out, OutKind.Photo, dims.first, dims.second, 0)
        } finally { drop(shot) }
    }

    /** Draws the picture of [input] again into [out] as a JPEG: upright, shrunk to [MAX_SIDE]. Returns its size, or null. [again] opens the source a second time (for the EXIF turn). */
    private fun redraw(input: InputStream, again: () -> InputStream?, out: File): Pair<Int, Int>? = runCatching {
        val bytes = input.readBytes()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return@runCatching null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@runCatching null
        val (degrees, flip) = turnOf(again())
        val scale = MAX_SIDE.toFloat() / maxOf(raw.width, raw.height)
        val m = Matrix().apply { if (scale < 1f) postScale(scale, scale); if (degrees != 0f) postRotate(degrees); if (flip) postScale(-1f, 1f) }
        val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (bmp !== raw) raw.recycle()
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.width to bmp.height
    }.getOrNull()

    private fun turnOf(stream: InputStream?): Pair<Float, Boolean> = runCatching {
        stream?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f to false
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
                else -> 0f to false
            }
        }
    }.getOrNull() ?: (0f to false)

    // ---- the file of a message, out of the cache of TDLib

    fun authority(context: Context) = context.packageName + ".files"

    /** A readable address for another app to open [src] (a file of TDLib): a copy in the private cache behind a read-only `content://` address. Never `file://`. */
    fun shareUri(context: Context, src: File, name: String): Uri? {
        sweep(context, maxAge = 3600 * 1000L, areas = listOf("open"))
        val out = target(context, "open", name.ifEmpty { src.name })
        return runCatching { src.copyTo(out, true); FileProvider.getUriForFile(context, authority(context), out) }.getOrNull()
    }

    /** The picture or video of a message into the gallery (Android 10 and later: no permission is needed to add to it), only when the user asked. */
    fun saveToGallery(context: Context, src: File, name: String, mime: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val video = mime.startsWith("video/")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName(name))
            put(MediaStore.MediaColumns.MIME_TYPE, mime.ifEmpty { if (video) "video/mp4" else "image/jpeg" })
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) "Movies" else "Pictures") + "/MetroGram")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        val ok = runCatching { resolver.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } } != null }.getOrDefault(false)
        if (ok) resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) else resolver.delete(uri, null, null)
        return ok
    }

    /**
     * A file the person downloaded into the folder "Media MetroGram" inside Downloads (Android 10 and later: no permission is needed to add to it). [name] without an extension takes the one of [src].
     * True when it was written. Before Android 10 nothing is copied (a write permission would be needed): the file stays in the private folder of the app.
     */
    fun saveToDownloads(context: Context, src: File, name: String, mime: String): Boolean {
        if (Build.VERSION.SDK_INT < 29 || !src.isFile) return false
        val shown = safeName(if (name.substringAfterLast('.', "").isEmpty() && src.extension.isNotEmpty()) name + "." + src.extension else name)
        val type = mime.ifEmpty { android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(shown.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream" }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, shown)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, DOWNLOADS_DIR)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        val ok = runCatching { resolver.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } } != null }.getOrDefault(false)
        if (ok) resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) else resolver.delete(uri, null, null)
        return ok
    }

    const val DOWNLOADS_DIR = "Download/Media MetroGram"

    /**
     * The place of the phone now; [done] gets null when it cannot be found or no permission was given. Only after a tap, never in the background.
     * Every source that is on is asked at once (GPS alone never answers indoors, and refuses an approximate permission); a place of the last two minutes counts at once.
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun place(context: Context, done: (Location?) -> Unit) {
        val lm = context.getSystemService(LocationManager::class.java)
        val providers = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (providers.isEmpty() || (last != null && System.currentTimeMillis() - last.time < 120_000)) { done(last); return }
        val cancel = android.os.CancellationSignal()
        var waiting = providers.size
        var told = false
        fun answer(at: Location?) {
            waiting--
            if (told || (at == null && waiting > 0)) return
            told = true
            cancel.cancel()
            done(at ?: last)
        }
        // A source with no place answers null: the type must say so, or Kotlin's own check crashes the app.
        providers.forEach { p ->
            runCatching { LocationManagerCompat.getCurrentLocation(lm, p, cancel, androidx.core.content.ContextCompat.getMainExecutor(context), Consumer<Location?> { answer(it) }) }.onFailure { answer(null) }
        }
    }
}

/** The real microphone: OGG with Opus, which is what Telegram wants for a voice message. The system makes it from Android 10; before that the button is not shown. */
class MediaVoiceRecorder(private val context: Context, private val clean: () -> Boolean = { false }) : VoiceRecorder {
    private var rec: MediaRecorder? = null
    private var release: () -> Unit = {}
    override fun level(): Float = runCatching { (rec?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0f)
    private var out: File? = null
    private var began = 0L
    private var stillMs = 0L
    private var stillAt = 0L

    override fun spokenMs(): Long = if (rec == null) 0L else spoken()

    override val paused: Boolean get() = stillAt != 0L

    override fun pause() {
        val r = rec ?: return
        if (stillAt == 0L && runCatching { r.pause() }.isSuccess) { stillAt = System.currentTimeMillis(); release() }
    }

    override fun resume() {
        val r = rec ?: return
        if (stillAt != 0L) release = TgPlayer.hush(context)
        if (stillAt != 0L && runCatching { r.resume() }.isSuccess) { stillMs += System.currentTimeMillis() - stillAt; stillAt = 0L }
    }

    /** What was recorded so far, without the time on hold. */
    private fun spoken(now: Long = System.currentTimeMillis()) = now - began - stillMs - if (stillAt != 0L) now - stillAt else 0L

    override fun start(): Boolean {
        if (!voiceSupported()) return false
        release = TgPlayer.hush(context)
        val file = TgOut.target(context, "send", "voice.ogg")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        return try {
            r.setAudioSource(if (clean()) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            r.setAudioSamplingRate(48000)
            r.setAudioEncodingBitRate(32000)
            r.setAudioChannels(1)
            r.setOutputFile(file.path)
            r.prepare()
            r.start()
            rec = r; out = file; began = System.currentTimeMillis(); stillMs = 0L; stillAt = 0L
            true
        } catch (_: Exception) {
            runCatching { r.release() }; TgOut.drop(file); release(); false
        }
    }

    override fun stop(): TgVoice? {
        val r = rec ?: return null
        val file = out ?: return null
        rec = null; out = null
        release()
        val ms = spoken()
        stillAt = 0L
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        val head = runCatching { file.inputStream().use { i -> ByteArray(128).let { b -> b.copyOf(maxOf(i.read(b), 0)) } } }.getOrDefault(ByteArray(0))
        if (!ok || ms < 800 || !looksLikeOpus(head)) { TgOut.drop(file); return null }
        return TgVoice(file, ((ms + 500) / 1000).toInt().coerceAtLeast(1))
    }

    override fun cancel() {
        val r = rec ?: return
        val file = out
        rec = null; out = null; stillAt = 0L
        release()
        runCatching { r.stop() }
        runCatching { r.release() }
        file?.let(TgOut::drop)
    }
}

fun voiceSupported(): Boolean = Build.VERSION.SDK_INT >= 29
