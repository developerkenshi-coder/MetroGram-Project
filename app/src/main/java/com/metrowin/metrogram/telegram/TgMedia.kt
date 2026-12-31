package com.metrowin.metrogram.telegram

import androidx.compose.runtime.Immutable
import java.util.Locale
import org.drinkless.tdlib.TdApi

/** A file of TDLib as the screens need it: where it is on this phone when it is whole, how far a download or an upload went. Nothing of its path is ever logged. */
@Immutable
data class TgFile(
    val id: Int, val size: Long, val path: String?, val done: Boolean, val loading: Boolean, val got: Long, val uploading: Boolean, val sent: Long,
    /** How many bytes from the start of the file are down in one piece: what a video can play while it still downloads. */
    val prefix: Long = 0,
) {
    /** 0..1 of the download, or of the upload while one runs; 0 when the size is not known. */
    val progress: Float get() {
        val total = size.takeIf { it > 0 } ?: return 0f
        return ((if (uploading) sent else got).toFloat() / total).coerceIn(0f, 1f)
    }
}

fun fileOf(f: TdApi.File?): TgFile? {
    f ?: return null
    val local = f.local
    val path = local?.path?.takeIf { it.isNotEmpty() }
    // A file this phone made (an outgoing one) is whole on disk with nothing to download.
    return TgFile(
        f.id, maxOf(f.size, f.expectedSize), path, local?.isDownloadingCompleted == true && path != null, local?.isDownloadingActive == true,
        local?.downloadedSize ?: 0, f.remote?.isUploadingActive == true, f.remote?.uploadedSize ?: 0, local?.takeIf { it.downloadOffset == 0L }?.downloadedPrefixSize ?: 0,
    )
}

/** One size of a picture: [file] at [w] by [h] pixels. */
data class TgPic(val file: TgFile, val w: Int, val h: Int)

enum class ClipKind { Video, Animation, Round }

/** What a message carries besides words. [mini] is the tiny JPEG that comes inside the message itself (the blurred preview, always at hand). */
sealed interface TgMedia {
    val mini: ByteArray? get() = null

    data class Photo(val sizes: List<TgPic>, override val mini: ByteArray?, val w: Int, val h: Int) : TgMedia
    data class Clip(val kind: ClipKind, val file: TgFile, val thumb: TgPic?, override val mini: ByteArray?, val duration: Int, val w: Int, val h: Int, val name: String, val streams: Boolean = false) : TgMedia
    /** [listened] is false for a voice message of someone else that was not played yet. */
    /** [words] is what Telegram heard in the voice message (the part so far while [pending]); [failed] when it could not. */
    data class Voice(val file: TgFile, val duration: Int, val listened: Boolean = true, val words: String = "", val pending: Boolean = false, val failed: Boolean = false, /** The loudness of the recording, five bits a sample, as Telegram sends it. */ val wave: ByteArray? = null) : TgMedia
    data class Audio(val file: TgFile, val duration: Int, val title: String, val performer: String, val name: String) : TgMedia
    data class Doc(val file: TgFile, val name: String, val mime: String, val thumb: TgPic?, override val mini: ByteArray?) : TgMedia
    data class Sticker(val file: TgFile, val thumb: TgPic?, val emoji: String, val animated: Boolean, val w: Int, val h: Int, /** A TGS sticker (Lottie, compressed): the one kind of moving sticker this app plays. */ val tgs: Boolean = false, /** The animation of a Premium sticker, played on a touch. */ val effect: TgFile? = null) : TgMedia
    /** [live] when it is a live location; [expiresIn] is the seconds it still has to go (0 when it ended). */
    data class Place(val lat: Double, val lon: Double, val live: Boolean = false, val expiresIn: Int = 0, /** A venue: its name and address. */ val name: String = "", val address: String = "") : TgMedia
    data class Card(val name: String, val phone: String, val userId: Long) : TgMedia
    /** A game of a bot: [short] is the name Telegram asks for to play it. */
    data class Game(val title: String, val description: String, val short: String, val photo: Photo?) : TgMedia

    data class Checklist(val title: String, val tasks: List<TgTask>, val canMark: Boolean, val canAdd: Boolean) : TgMedia

    data class Poll(val question: String, val options: List<TgPollOption>, val total: Int, val closed: Boolean, val anonymous: Boolean, val multiple: Boolean, val voted: Boolean, val quiz: Boolean, val canVoters: Boolean = false, val explanation: String = "", val revoting: Boolean = false, val canAdd: Boolean = false, val closeDate: Int = 0) : TgMedia
}

/** A list of tasks in a chat: each can be ticked by who may ([canMark]); [canAdd] lets the person put one more. */
data class TgTask(val id: Int, val text: String, val done: Boolean)

data class TgPollOption(val text: String, val votes: Int, val percent: Int, val chosen: Boolean, val correct: Boolean)

/** The preview of a link that came with a message (`WebPage` of the old API): the site, the title, a few words and maybe a picture. */
data class TgLinkCard(val url: String, val site: String, val title: String, val text: String, val photo: TgMedia.Photo?, val instant: Boolean = false)

private fun pic(t: TdApi.Thumbnail?, f: (TdApi.File?) -> TgFile?): TgPic? = t?.let { x -> f(x.file)?.let { TgPic(it, x.width, x.height) } }

internal fun photoOf(p: TdApi.Photo?, f: (TdApi.File?) -> TgFile?): TgMedia.Photo? {
    p ?: return null
    val sizes = p.sizes.orEmpty().mapNotNull { s -> f(s.photo)?.let { TgPic(it, s.width, s.height) } }.sortedBy { maxOf(it.w, it.h) }
    val big = sizes.lastOrNull()
    return if (sizes.isEmpty() && p.minithumbnail == null) null else TgMedia.Photo(sizes, p.minithumbnail?.data, big?.w ?: p.minithumbnail?.width ?: 0, big?.h ?: p.minithumbnail?.height ?: 0)
}

/** The media of a message, or null for a message of words only. [f] gives the latest state of a file (the one TDLib told in its updates). */
fun mediaOf(c: TdApi.MessageContent?, f: (TdApi.File?) -> TgFile?): TgMedia? = when (c) {
    is TdApi.MessagePhoto -> photoOf(c.photo, f)
    is TdApi.MessageRichMessage -> richMedia(richBlocks(c))?.let { mediaOf(it, f) }
    is TdApi.MessageVideo -> c.video?.let { v -> f(v.video)?.let { TgMedia.Clip(ClipKind.Video, it, photoOf(c.cover, f)?.sizes?.minByOrNull { kotlin.math.abs(it.w - 800) } ?: pic(v.thumbnail, f), v.minithumbnail?.data, v.duration, v.width, v.height, v.fileName.orEmpty(), v.supportsStreaming) } }
    is TdApi.MessageAnimation -> c.animation?.let { a -> f(a.animation)?.let { TgMedia.Clip(ClipKind.Animation, it, pic(a.thumbnail, f), a.minithumbnail?.data, a.duration, a.width, a.height, a.fileName.orEmpty()) } }
    is TdApi.MessageVideoNote -> c.videoNote?.let { v -> f(v.video)?.let { TgMedia.Clip(ClipKind.Round, it, pic(v.thumbnail, f), v.minithumbnail?.data, v.duration, v.length, v.length, "") } }
    is TdApi.MessageVoiceNote -> c.voiceNote?.let { v -> f(v.voice)?.let { TgMedia.Voice(it, v.duration, c.isListened, speechWords(v.speechRecognitionResult), v.speechRecognitionResult is TdApi.SpeechRecognitionResultPending, v.speechRecognitionResult is TdApi.SpeechRecognitionResultError, v.waveform) } }
    is TdApi.MessageAudio -> c.audio?.let { a -> f(a.audio)?.let { TgMedia.Audio(it, a.duration, a.title.orEmpty(), a.performer.orEmpty(), a.fileName.orEmpty()) } }
    is TdApi.MessageDocument -> c.document?.let { d -> f(d.document)?.let { TgMedia.Doc(it, d.fileName.orEmpty(), d.mimeType.orEmpty(), pic(d.thumbnail, f), d.minithumbnail?.data) } }
    is TdApi.MessageSticker -> c.sticker?.let { s ->
        f(s.sticker)?.let { TgMedia.Sticker(it, pic(s.thumbnail, f), s.emoji.orEmpty(), s.format !is TdApi.StickerFormatWebp, s.width, s.height, s.format is TdApi.StickerFormatTgs, (s.fullType as? TdApi.StickerFullTypeRegular)?.premiumAnimation?.let(f)) }
    }
    // A lone emoji that Telegram animates is a TGS sticker that the person's words stand for.
    is TdApi.MessageAnimatedEmoji -> c.animatedEmoji?.sticker?.takeIf { it.format !is TdApi.StickerFormatWebp }?.let { s -> f(s.sticker)?.let { TgMedia.Sticker(it, pic(s.thumbnail, f), c.emoji.orEmpty(), true, s.width, s.height, s.format is TdApi.StickerFormatTgs) } }
    is TdApi.MessageLocation -> c.location?.let { TgMedia.Place(it.latitude, it.longitude) }
    is TdApi.MessageVenue -> c.venue?.let { v -> v.location?.let { TgMedia.Place(it.latitude, it.longitude, name = v.title.orEmpty(), address = v.address.orEmpty()) } }
    is TdApi.MessageLiveLocation -> c.location?.location?.let { TgMedia.Place(it.latitude, it.longitude, true, c.expiresIn) }
    is TdApi.MessageContact -> c.contact?.let { TgMedia.Card(listOf(it.firstName, it.lastName).filter { n -> !n.isNullOrBlank() }.joinToString(" "), it.phoneNumber.orEmpty(), it.userId) }
    is TdApi.MessageGame -> c.game?.let { g -> TgMedia.Game(g.title.orEmpty(), g.description.orEmpty(), g.shortName.orEmpty(), photoOf(g.photo, f)) }
    is TdApi.MessageChecklist -> c.list?.let { l -> TgMedia.Checklist(l.title?.text.orEmpty(), l.tasks.orEmpty().filterNotNull().map { TgTask(it.id, it.text?.text.orEmpty(), it.completionDate > 0) }, l.canMarkTasksAsDone, l.canAddTasks) }
    is TdApi.MessagePoll -> c.poll?.let { p ->
        val quiz = p.type as? TdApi.PollTypeQuiz
        val options = p.options.orEmpty().mapIndexed { i, o -> TgPollOption(o.text?.text.orEmpty(), o.voterCount, o.votePercentage, o.isChosen, quiz?.correctOptionIds?.contains(i) == true) }
        TgMedia.Poll(p.question?.text.orEmpty(), options, p.totalVoterCount, p.isClosed, p.isAnonymous, p.allowsMultipleAnswers, options.any { it.chosen }, quiz != null, p.canGetVoters && !p.isAnonymous, quiz?.explanation?.text.orEmpty(), p.allowsRevoting && quiz == null, c.canAddOption && !p.isClosed, p.closeDate)
    }
    else -> null
}

private fun speechWords(r: TdApi.SpeechRecognitionResult?): String = when (r) { is TdApi.SpeechRecognitionResultText -> r.text; is TdApi.SpeechRecognitionResultPending -> r.partialText; else -> "" }.orEmpty()

/** True for a picture or video that Telegram marks to be seen once (it self-destructs after the view). */
fun oneViewOf(c: TdApi.MessageContent?): Boolean = (c as? TdApi.MessagePhoto)?.isSecret == true || (c as? TdApi.MessageVideo)?.isSecret == true || (c as? TdApi.MessageVideoNote)?.isSecret == true

/** The preview of a link of a text message, or null when there is none. */
fun linkOf(c: TdApi.MessageContent?, f: (TdApi.File?) -> TgFile?): TgLinkCard? {
    val p = (c as? TdApi.MessageText)?.linkPreview ?: return null
    val card = TgLinkCard(p.url.orEmpty(), p.siteName.orEmpty(), p.title.orEmpty(), p.description?.text.orEmpty(), pictureOf(p.type, f), p.instantViewVersion > 0)
    return if (card.title.isEmpty() && card.text.isEmpty() && card.site.isEmpty() && card.photo == null) null else card
}

/** The picture that stands for a preview, whatever the link is: a page, a video (its cover), an album (the first), a file, a chat or a person. */
private fun pictureOf(type: TdApi.LinkPreviewType?, f: (TdApi.File?) -> TgFile?): TgMedia.Photo? {
    fun thumb(t: TdApi.Thumbnail?, mini: TdApi.Minithumbnail?) = pic(t, f)?.let { TgMedia.Photo(listOf(it), mini?.data, it.w, it.h) }
    fun video(v: TdApi.Video?, cover: TdApi.Photo?) = photoOf(cover, f) ?: thumb(v?.thumbnail, v?.minithumbnail)
    fun face(c: TdApi.ChatPhoto?): TgMedia.Photo? {
        val sizes = c?.sizes.orEmpty().mapNotNull { s -> f(s.photo)?.let { TgPic(it, s.width, s.height) } }.sortedBy { it.w }
        return if (sizes.isEmpty()) null else TgMedia.Photo(sizes, c?.minithumbnail?.data, sizes.last().w, sizes.last().h)
    }
    return when (type) {
        is TdApi.LinkPreviewTypePhoto -> photoOf(type.photo, f)
        is TdApi.LinkPreviewTypeArticle -> photoOf(type.photo, f)
        is TdApi.LinkPreviewTypeApp -> photoOf(type.photo, f)
        is TdApi.LinkPreviewTypeWebApp -> photoOf(type.photo, f)
        is TdApi.LinkPreviewTypeVideo -> video(type.video, type.cover)
        is TdApi.LinkPreviewTypeEmbeddedVideoPlayer -> photoOf(type.thumbnail, f) ?: video(type.video, null)
        is TdApi.LinkPreviewTypeEmbeddedAudioPlayer -> photoOf(type.thumbnail, f)
        is TdApi.LinkPreviewTypeEmbeddedAnimationPlayer -> photoOf(type.thumbnail, f)
        is TdApi.LinkPreviewTypeAnimation -> thumb(type.animation?.thumbnail, type.animation?.minithumbnail)
        is TdApi.LinkPreviewTypeDocument -> thumb(type.document?.thumbnail, type.document?.minithumbnail)
        is TdApi.LinkPreviewTypeAlbum -> when (val first = type.media?.firstOrNull()) {
            is TdApi.LinkPreviewAlbumMediaPhoto -> photoOf(first.photo, f)
            is TdApi.LinkPreviewAlbumMediaVideo -> video(first.video, null)
            else -> null
        }
        is TdApi.LinkPreviewTypeChat -> face(type.photo)
        is TdApi.LinkPreviewTypeUser -> face(type.photo)
        else -> null
    }
}

// ---- pure helpers

/** "1.5 MB", "230 KB", "12 B": 1024 steps, one decimal under 10. */
fun sizeText(bytes: Long, locale: Locale = Locale.ROOT): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = bytes / 1024.0
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return (if (v < 10) String.format(locale, "%.1f", v) else String.format(locale, "%.0f", v)) + " " + units[i]
}

/** "0:07", "1:05", "1:02:03". */
fun durationText(seconds: Int): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = s % 3600 / 60
    val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, r) else "%d:%02d".format(Locale.ROOT, m, r)
}

/** The size of [sizes] (ascending) to show in a bubble: the first at least [want] pixels on its long side, else the biggest. */
fun pickPic(sizes: List<TgPic>, want: Int): TgPic? = sizes.firstOrNull { maxOf(it.w, it.h) >= want } ?: sizes.lastOrNull()

/** The picture the full screen viewer wants: the biggest. */
fun TgMedia.Photo.full(): TgPic? = sizes.lastOrNull()

/** The picture of a bubble: about 800 pixels on its long side (the "x" size of Telegram): sharp across a bubble, still far lighter than the original. */
fun TgMedia.Photo.shown(): TgPic? {
    val want = pickPic(sizes, 800)
    if (want == null || want.file.done) return want
    // A picture that is already on the phone (one just sent: only the sizes made here are) is drawn at once, whatever its size, and is not "to download".
    val here = sizes.filter { it.file.done }
    return here.firstOrNull { maxOf(it.w, it.h) >= 800 } ?: here.lastOrNull() ?: want
}

/** What a tap on a file does: start the download, stop it, or open it. */
enum class TgTap { Download, Cancel, Open }

fun tapOf(f: TgFile?): TgTap = when {
    f == null -> TgTap.Download
    f.done -> TgTap.Open
    f.loading || f.uploading -> TgTap.Cancel
    else -> TgTap.Download
}

/** What the user lets the app download without a tap. The default is [Tap]: the tiny blurred preview comes inside the message, the file only when it is touched. */
enum class TgAuto { Tap, Wifi, Always, /** Pictures and stickers by themselves, on any network: the default. Kept last: the choice is stored as a number. */ Photos }

/** Biggest size fetched without a tap, by kind of media, when the person turned the download on (the rules of the page of the media say otherwise, kind by kind). */
fun autoLimit(m: TgMedia): Long = when (m) {
    is TgMedia.Photo -> 10L shl 20
    is TgMedia.Sticker -> 5L shl 20
    is TgMedia.Voice -> 10L shl 20
    is TgMedia.Clip -> if (m.kind == ClipKind.Animation) 10L shl 20 else 30L shl 20
    is TgMedia.Audio -> 10L shl 20
    is TgMedia.Doc -> 3L shl 20
    else -> 0
}

/** The policy applied: true when [m] may come down without a tap. */
fun autoDownload(policy: TgAuto, onWifi: Boolean, m: TgMedia, size: Long): Boolean {
    val limit = autoLimit(m)
    if (limit == 0L || (size > limit && size > 0)) return false
    return when (policy) {
        TgAuto.Tap -> false
        TgAuto.Photos -> m is TgMedia.Photo || m is TgMedia.Sticker
        TgAuto.Wifi -> onWifi
        TgAuto.Always -> true
    }
}

/** The files of [m] the policy fetches: [autoFilesFor] with the biggest size of the policy (a photo: the size shown in the bubble, never the big one). */
fun autoFiles(m: TgMedia, policy: TgAuto, onWifi: Boolean): List<TgFile> = autoFilesFor(m, if (autoDownload(policy, onWifi, m, 0)) autoLimit(m) else 0)


/** A file name that is safe to make in the private cache: no folders, no control characters, not too long, never empty. */
fun safeName(raw: String): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\').filter { !it.isISOControl() }.trim().trimStart('.')
    val name = base.ifEmpty { "file" }
    return if (name.length <= 100) name else name.take(80) + "." + name.substringAfterLast('.', "").take(10).ifEmpty { "bin" }
}

/** True when [head] (the first bytes of a file) is an Ogg stream that holds Opus: what a voice message of Telegram must be. */
fun looksLikeOpus(head: ByteArray): Boolean {
    if (head.size < 36 || String(head, 0, 4, Charsets.ISO_8859_1) != "OggS") return false
    return String(head, Charsets.ISO_8859_1).contains("OpusHead")
}

/** The address of a place for the map apps: coordinates only, nothing else leaves the phone. */
fun geoUri(lat: Double, lon: Double): String = "geo:%.6f,%.6f?q=%.6f,%.6f".format(Locale.ROOT, lat, lon, lat, lon)

/** Pictures and videos sent together are shown as one: [bubbles] oldest first; a run of messages with the same album becomes the first of them with [TgBubble.parts] set. */
fun groupAlbums(bubbles: List<TgBubble>): List<TgBubble> {
    val out = ArrayList<TgBubble>()
    var i = 0
    while (i < bubbles.size) {
        val b = bubbles[i]
        var j = i + 1
        if (b.albumId != 0L) while (j < bubbles.size && bubbles[j].albumId == b.albumId && bubbles[j].outgoing == b.outgoing) j++
        if (j - i > 1) {
            val run = bubbles.subList(i, j)
            val caption = run.firstOrNull { it.text.isNotEmpty() }
            out += run.last().copy(parts = run, text = caption?.text.orEmpty(), spans = caption?.spans.orEmpty())
        } else out += b
        i = j
    }
    return out
}

/** [bars] heights from 0 to 1 out of a waveform of Telegram (samples of 5 bits, packed with no gaps): the loudest sample of each stretch. */
internal fun waveBars(wave: ByteArray?, bars: Int): List<Float> {
    val samples = (wave?.size ?: 0) * 8 / 5
    if (samples == 0) return emptyList()
    fun sample(i: Int): Int {
        val bit = i * 5
        val two = (wave!![bit / 8].toInt() and 0xff) or (if (bit / 8 + 1 < wave.size) (wave[bit / 8 + 1].toInt() and 0xff) shl 8 else 0)
        return (two shr (bit % 8)) and 31
    }
    return List(bars) { n -> (n * samples / bars until maxOf((n + 1) * samples / bars, n * samples / bars + 1)).maxOf { sample(it.coerceAtMost(samples - 1)) } / 31f }
}
