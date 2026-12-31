package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.drawnOnChange
import com.metrowin.metrogram.ui.riseIn
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.Mark
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import com.metrowin.metrogram.ui.takeOff
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.webkit.MimeTypeMap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The ring of a transfer: an arrow to start the download, or the progress with a cross to stop it. [file] says which. */
@Composable
internal fun Ring(file: TgFile?, upload: Boolean, size: Dp, tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val busy = file != null && (file.loading || file.uploading || upload)
    val label = stringResource(if (busy) R.string.tg_stop else R.string.tg_download)
    Box(
        modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).metroPress(onClick = onClick).semantics { contentDescription = label }
            .testTag("tg:ring:" + (file?.id ?: 0)),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) Canvas(Modifier.size(size - 6.dp)) {
            val w = 3.dp.toPx()
            drawArc(tint.copy(alpha = 0.3f), 0f, 360f, false, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w))
            drawArc(tint, -90f, 360f * file.progress.coerceAtLeast(0.03f), false, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Butt))
        }
        val sending = busy && file.uploading && size >= 48.dp
        MetroText(if (sending) "✕\n${(file.progress * 100).toInt()}%" else if (busy) "✕" else "↓", Modifier.label(if (busy) R.string.tg_a11y_cancel_download else R.string.tg_a11y_download), size = (size.value * if (sending) 0.22f else 0.42f).sp, weight = FontWeight.SemiBold, color = tint, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Whether [m] has a file that can be saved to the phone. */
internal fun hasFile(m: TgMedia?): Boolean = m is TgMedia.Photo || m is TgMedia.Clip || m is TgMedia.Voice || m is TgMedia.Audio || m is TgMedia.Doc || m is TgMedia.Sticker

/** The file of a media for its transfer ring (the big picture for a photo: the one that is sent or fetched last). */
private fun transferOf(m: TgMedia): TgFile? = when (m) {
    is TgMedia.Photo -> m.full()?.file
    is TgMedia.Clip -> m.file
    is TgMedia.Voice -> m.file
    is TgMedia.Audio -> m.file
    is TgMedia.Doc -> m.file
    is TgMedia.Sticker -> m.file
    else -> null
}

/** Start or stop the download of [f], or open it when it is whole. */
private fun tapFile(store: TgStore?, f: TgFile?, manual: Boolean = false, open: () -> Unit) {
    when (tapOf(f)) {
        TgTap.Open -> open()
        TgTap.Cancel -> f?.let { store?.cancelDownload(it.id) }
        TgTap.Download -> f?.let { store?.download(it.id, manual = manual) }
    }
}

/**
 * What a message carries, drawn in its bubble: pictures and videos (a grid for an album), round videos, voice messages, music, files, stickers, places,
 * contacts and polls. [onView] opens the full screen viewer at a message. Nothing is downloaded here except at a tap (or as the policy of the user says, in the store).
 */
/** True inside a message that has just arrived: its pieces come in one after the other. */
internal val LocalTgArriving = androidx.compose.runtime.compositionLocalOf { false }

@Composable
internal fun MediaBlock(b: TgBubble, ink: Color, faint: Color, onView: (Long) -> Unit, onLong: () -> Unit) {
    val store = LocalTgStore.current
    val context = LocalContext.current
    val m = b.media
    if (b.parts.isNotEmpty()) {
        Column(Modifier.width(MEDIA_WIDTH).testTag("tg:album"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val lead = b.parts.size % 2
            val arriving = LocalTgArriving.current
            if (lead == 1) Box(Modifier.then(if (arriving) Modifier.riseIn() else Modifier).fillMaxWidth().height(MEDIA_WIDTH * 0.66f)) { Thumb(b.parts.first(), store, onView, onLong, Modifier.fillMaxSize()) }
            // Each row takes the shape of its pictures: a wide one gets more room than a tall one.
            b.parts.drop(lead).chunked(2).forEach { row ->
                val shapes = row.map(::shapeOf)
                Row(Modifier.fillMaxWidth().height((MEDIA_WIDTH / shapes.sum()).coerceIn(84.dp, 180.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    row.forEachIndexed { i, part -> Box(Modifier.weight(shapes[i]).then(if (arriving) Modifier.riseIn(70 * b.parts.indexOf(part)) else Modifier).fillMaxHeight()) { Thumb(part, store, onView, onLong, Modifier.fillMaxSize()) } }
                }
            }
        }
        return
    }
    when (m) {
        is TgMedia.Photo -> Thumb(b, store, onView, onLong, Modifier.clip(RoundedCornerShape(TgLook.corners.radius)).width(MEDIA_WIDTH).height(MEDIA_WIDTH * (if (m.w > 0) m.h.toFloat() / m.w else 0.75f).coerceIn(0.5f, 1.4f)))
        is TgMedia.Clip -> if (m.kind == ClipKind.Round) RoundNote(b, m, store, onView, onLong) else Thumb(b, store, onView, onLong, Modifier.clip(RoundedCornerShape(TgLook.corners.radius)).width(MEDIA_WIDTH).height(MEDIA_WIDTH * (if (m.w > 0) m.h.toFloat() / m.w else 0.56f).coerceIn(0.5f, 1.4f)))
        is TgMedia.Voice -> VoiceRow(b, m, store, ink, faint)
        is TgMedia.Audio -> AudioRow(b, m, store, ink, faint)
        is TgMedia.Doc -> DocRow(b, m, store, context, ink, faint, onLong)
        is TgMedia.Sticker -> if (b.kind == TgKind.Text) AnimatedEmojiTouch(b.id) { StickerBlock(m, store, faint) } else if (m.effect != null) PremiumSticker(m.effect) { StickerBlock(m, store, faint) } else StickerBlock(m, store, faint)
        is TgMedia.Place -> PlaceCard(m, context, ink, faint)
        is TgMedia.Card -> ContactCard(m, context, ink, faint)
        is TgMedia.Poll -> PollBlock(b, m, store, ink, faint)
        is TgMedia.Checklist -> ChecklistBlock(b, m, ink, faint)
        is TgMedia.Game -> GameCard(b, m, ink, faint)
        null -> Unit
    }
}

private val MEDIA_WIDTH = 240.dp

private fun shapeOf(b: TgBubble): Float {
    val (w, h) = when (val m = b.media) { is TgMedia.Photo -> m.w to m.h; is TgMedia.Clip -> m.w to m.h; else -> 1 to 1 }
    return if (w > 0 && h > 0) (w.toFloat() / h).coerceIn(0.6f, 1.9f) else 1f
}

/** A round video that is down plays where it is, with its sound, and grows while it does; a touch stops it. */
@Composable
private fun RoundNote(b: TgBubble, m: TgMedia.Clip, store: TgStore?, onView: (Long) -> Unit, onLong: () -> Unit) {
    var on by remember(b.id) { mutableStateOf(false) }
    val path = m.file.path?.takeIf { m.file.done && !b.oneView && b.send != TgSend.Sending }
    val side by androidx.compose.animation.core.animateDpAsState(if (on) 240.dp else 180.dp, label = "round")
    if (on && path != null) Box(Modifier.size(side).clip(CircleShape).metroPress(onClick = { on = false }, onLongClick = onLong).testTag("tg:round:playing")) {
        InlineVideo(path, Modifier.matchParentSize(), muted = false) { on = false }
    } else Thumb(b, store, { id -> if (path != null) { TgPlayer.stop(); on = true; if (!b.outgoing && b.id > 0) store?.heard(store.openChatId, b.id) } else onView(id) }, onLong, Modifier.size(side).clip(CircleShape))
}

/** A picture or a video in a box: the tiny preview, the picture when it is down, a ring to download it, and for a video its length and a play sign. */
@Composable
private fun Thumb(b: TgBubble, store: TgStore?, onView: (Long) -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier) {
    val m = b.media ?: return
    val (shown, thumb) = when (m) {
        is TgMedia.Photo -> m.shown()?.file to null
        is TgMedia.Clip -> m.thumb?.file to m
        else -> null to null
    }
    // A video is looked at when whole (or, if it streams, while it comes); a photo opens as soon as the size of the bubble is here.
    val gate = if (m is TgMedia.Clip) m.file else shown
    val sending = b.send == TgSend.Sending
    val up = transferOf(m)
    // A picture or video behind a spoiler stays covered until a touch; nothing of it shows (not even the tiny preview) and nothing comes down for it by that touch.
    var hidden by remember(b.id, b.spoiler) { mutableStateOf(b.spoiler) }
    val cover = stringResource(R.string.tg_spoiler)
    // A video that Telegram lets play while it comes down opens at once; the download starts with the touch (on the ring as well).
    val streamTap = m is TgMedia.Clip && m.kind == ClipKind.Video && !sending && !m.file.done
    val tap = {
        if (streamTap) { m.file.let { f -> if (!f.loading) store?.download(f.id, 32) }; onView(b.id) }
        else tapFile(store, if (sending) null else gate) { onView(b.id) }
    }
    // Seen once: nothing of the picture shows in the chat, only a tile; the one who sent it cannot open it again.
    if (b.oneView) {
        Box(
            modifier.background(Color(0xFF303030)).metroPress(onClick = { if (!b.outgoing) tap() }, onLongClick = onLong).testTag("tg:once"),
            contentAlignment = Alignment.Center,
        ) {
            MetroText(
                stringResource(if (b.outgoing) R.string.tg_m_once_sent else if (m is TgMedia.Clip) R.string.tg_m_once_video else R.string.tg_m_once_photo),
                size = 14.sp, weight = FontWeight.SemiBold, color = Color.White, maxLines = 2,
            )
        }
        return
    }
    Box(
        modifier.background(Color.Black.copy(alpha = 0.15f)).metroPress(onClick = { if (hidden) hidden = false else tap() }, onLongClick = onLong)
            .then(if (hidden) Modifier.semantics { contentDescription = cover } else Modifier).takeOff("media:${b.id}").testTag("tg:media"),
        contentAlignment = Alignment.Center,
    ) {
        if (hidden) {
            Box(Modifier.matchParentSize().background(Color(0xFF303030)).testTag("tg:spoiler:cover"), contentAlignment = Alignment.Center) {
                MetroText(cover, size = 14.sp, weight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
            }
            return@Box
        }
        TgPicture(shown, m.mini, Modifier.matchParentSize(), video = (m as? TgMedia.Clip)?.file?.takeIf { it.done }?.path)
        // What is already down moves by itself, without sound: nothing is fetched for this.
        val moving = (m as? TgMedia.Clip)?.takeIf { it.kind != ClipKind.Round && it.file.done && !sending && !com.metrowin.metrogram.ui.LocalReduceMotion.current }?.file?.path
        if (moving != null) InlineVideo(moving, Modifier.matchParentSize(), loop = m.kind == ClipKind.Animation)
        if (sending) Ring(up, true, 44.dp, Color.White, { store?.delete(b.id, false) })
        else if (gate != null && !gate.done) Ring(gate, false, 44.dp, Color.White, { if (streamTap) tap() else tapFile(store, gate, true) {} })
        else if (m is TgMedia.Clip && !(moving != null && m.kind == ClipKind.Animation)) MetroText("▶", size = if (m.kind == ClipKind.Round) 24.sp else 28.sp, weight = FontWeight.SemiBold, color = Color.White)
        if (thumb != null) {
            val label = when (thumb.kind) {
                ClipKind.Animation -> "GIF"
                else -> durationText(thumb.duration) + if (!thumb.file.done) " · " + fileSize(thumb, thumb.file, store) else ""
            }
            MetroText(label, Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 4.dp), size = 11.sp, weight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        }
    }
}

@Composable
private fun PlayDisc(playing: Boolean, file: TgFile, sending: Boolean, store: TgStore?, onPlay: () -> Unit, tint: Color) {
    if (sending) { Ring(file, true, 40.dp, tint, { }); return }
    if (!file.done) { Ring(file, false, 40.dp, tint, { tapFile(store, file, true) {} }); return }
    val label = stringResource(if (playing) R.string.tg_pause else R.string.tg_play)
    Box(Modifier.size(48.dp).clip(CircleShape).border(2.dp, tint, CircleShape).metroPress(onClick = onPlay).semantics { contentDescription = label }.testTag("tg:play"), contentAlignment = Alignment.Center) {
        MetroText(if (playing) "❚❚" else "▶", size = 14.sp, weight = FontWeight.SemiBold, color = tint)
    }
}

/**
 * What happens when the file [fileId] did not play (the player tells it, see [TgPlayer]): a file that is gone from the phone is fetched again and plays by itself, with no line
 * to the person (the first tap used to fail and the second one worked); only when it cannot be fetched, or the player cannot read it, a line says so.
 */
@Composable
internal fun PlayErrorNotice(fileId: Int, play: TgPlay, store: TgStore?) {
    val context = LocalContext.current
    // The work runs in the scope of the row, not of the effect: clearing the error removes the effect while the file is still being fetched.
    val scope = rememberCoroutineScope()
    // One new fetch per failure: if the file is still not there after it, the person is told (no loop of downloads).
    var retried by remember(fileId) { mutableStateOf(false) }
    val e = play.error?.takeIf { play.fileId == fileId } ?: return
    LaunchedEffect(e, fileId) {
        TgPlayer.clearError()
        val again = e == TgPlayError.Missing && !retried
        if (again) retried = true
        val tell = { why: TgPlayError -> com.metrowin.metrogram.ui.MetroToast.show(context, if (why == TgPlayError.Missing) R.string.tg_play_missing else R.string.tg_play_failed) }
        scope.launch {
            val path = if (again) store?.fetchWhole(fileId) else null
            if (path == null) { tell(e); return@launch }
            TgPlayer.toggle(fileId, path)
            // A second failure is told here: the state would equal the first one, so the screen would not see it as a new error.
            val second = TgPlayer.state.value.error
            if (second == null) retried = false else { TgPlayer.clearError(); tell(second) }
        }
    }
}

@Composable
private fun VoiceRow(b: TgBubble, m: TgMedia.Voice, store: TgStore?, ink: Color, faint: Color) {
    val content = LocalTgContent.current
    val chat = LocalTgChatId.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val play by TgPlayer.state.collectAsState()
    val mine = play.fileId == m.file.id
    PlayErrorNotice(m.file.id, play, store)
    Row(Modifier.width(MEDIA_WIDTH).testTag("tg:voice"), verticalAlignment = Alignment.CenterVertically) {
        PlayDisc(mine && play.playing, m.file, b.send == TgSend.Sending, store, { val path = m.file.path; if (mine && path != null) TgPlayer.toggle(m.file.id, path) else playVoices(context, store, store?.conv?.value?.bubbles.orEmpty(), store?.openChatId ?: 0, b) }, ink)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            // The bar: tap it to jump. It fills as the message plays.
            var width by remember { mutableStateOf(1) }
            // A long press on the bar keeps a private bookmark there (or takes away the one that is near).
            val local = store?.local
            val key = "$chat:${b.id}"
            val marks = local?.data?.collectAsState()?.value?.more?.marks?.get(key).orEmpty()
            Box(
                Modifier.fillMaxWidth().height(48.dp).onSizeChanged { width = it.width.coerceAtLeast(1) }.pointerInput(mine, key) { detectTapGestures(onLongPress = { if (b.id > 0) local?.voiceMark(key, (it.x / width * 1000).toInt()) }) { if (mine) TgPlayer.seek(it.x / width) } }.testTag("tg:voice:bar"),
                contentAlignment = Alignment.CenterStart,
            ) {
                val frac = (if (mine && play.len > 0) play.pos.toFloat() / play.len else 0f).coerceIn(0f, 1f)
                val bars = remember(m.wave) { waveBars(m.wave, 36) }
                if (bars.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(4.dp).background(faint.copy(alpha = 0.35f)))
                    Box(Modifier.fillMaxWidth(frac).height(4.dp).background(ink))
                } else androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(32.dp).testTag("tg:voice:wave")) {
                    val step = size.width / bars.size
                    bars.forEachIndexed { i, v ->
                        val h = maxOf(3.dp.toPx(), v * size.height)
                        drawRect(if ((i + 0.5f) / bars.size <= frac) ink else faint.copy(alpha = 0.45f), Offset(i * step, (size.height - h) / 2), Size(step * 0.6f, h))
                    }
                }
            }
            if (marks.isNotEmpty()) androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(4.dp).testTag("tg:voice:marks")) {
                marks.forEach { drawRect(ink, Offset(it / 1000f * (size.width - 3.dp.toPx()), 0f), Size(3.dp.toPx(), size.height)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Not listened to yet: a dot of the accent beside the time.
                if (!b.outgoing && !m.listened) Box(Modifier.padding(end = 6.dp).size(8.dp).background(LocalAccent.current, CircleShape).testTag("tg:voice:new"))
            MetroText(
                (if (b.oneView) "① " else "") + durationText(if (mine && play.playing) play.pos / 1000 else m.duration) + if (!m.file.done) " · " + sizeText(m.file.size) else "",
                size = 12.sp, weight = FontWeight.Normal, color = faint, maxLines = 1, modifier = Modifier.testTag("tg:voice:time"), tabular = true,
            )
            }
            if (m.words.isNotEmpty()) MetroText(m.words + if (m.pending) " …" else "", size = 14.sp, weight = FontWeight.Normal, color = ink, modifier = Modifier.padding(top = 2.dp).testTag("tg:voice:text"))
            if (m.failed) MetroText(stringResource(R.string.tg_l23_words_failed), size = 12.sp, weight = FontWeight.Normal, color = faint, modifier = Modifier.testTag("tg:voice:failed"))
            if (m.words.isNotEmpty() && !m.pending && !b.outgoing && content != null && b.id > 0) {
                var rated by remember(b.id) { mutableStateOf(false) }
                if (!rated) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroText("👍", Modifier.metroPress(onClick = { rated = true; scope.launch { content.rateSpeech(chat, b.id, true) } }).padding(4.dp).label(R.string.tg_a11y_good).testTag("tg:voice:good"), size = 14.sp, weight = FontWeight.Normal, color = ink)
                    MetroText("👎", Modifier.metroPress(onClick = { rated = true; scope.launch { content.rateSpeech(chat, b.id, false) } }).padding(4.dp).label(R.string.tg_a11y_bad).testTag("tg:voice:bad"), size = 14.sp, weight = FontWeight.Normal, color = ink)
                }
            }
        }
        if (mine && m.duration >= SKIP_FROM) { Skip(-SKIP_MS, ink); Skip(SKIP_MS, ink) }
        if (content != null && m.words.isEmpty() && !m.pending && b.id > 0) MetroText("Aa", Modifier.padding(start = 8.dp).metroPress(onClick = { scope.launch { content.recognize(chat, b.id) } }).padding(4.dp).label(R.string.tg_a11y_words).testTag("tg:voice:words"), size = 14.sp, weight = FontWeight.SemiBold, color = ink)
        if (mine) MetroText(
            "%.1f×".format(play.speed).replace(".0×", "×"), Modifier.padding(start = 8.dp).metroPress(onClick = TgPlayer::faster).padding(4.dp).testTag("tg:voice:speed"),
            size = 14.sp, weight = FontWeight.SemiBold, color = ink,
        )
    }
}

@Composable
private fun fileSize(media: TgMedia, f: TgFile, store: TgStore?): String {
    val over = !f.done && store != null && remember(f.id) { store.overAutoLimit(media, f.size) }
    return if (over) sizeText(f.size) + " · " + stringResource(R.string.tg_m_over_limit) else sizeText(f.size)
}

@Composable
private fun AudioRow(b: TgBubble, m: TgMedia.Audio, store: TgStore?, ink: Color, faint: Color) {
    val play by TgPlayer.state.collectAsState()
    val mine = play.fileId == m.file.id
    PlayErrorNotice(m.file.id, play, store)
    Row(Modifier.width(MEDIA_WIDTH).testTag("tg:audio"), verticalAlignment = Alignment.CenterVertically) {
        PlayDisc(mine && play.playing, m.file, b.send == TgSend.Sending, store, { m.file.path?.let { TgPlayer.toggle(m.file.id, it) } }, ink)
        if (mine && m.duration >= SKIP_FROM) Skip(-SKIP_MS, ink)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            MetroText(m.title.ifEmpty { m.name }, size = 16.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1, modifier = Modifier.testTag("tg:audio:title"))
            if (m.performer.isNotEmpty()) MetroText(m.performer, size = 13.sp, weight = FontWeight.Normal, color = faint, maxLines = 1, modifier = Modifier.testTag("tg:audio:artist"))
            MetroText(durationText(if (mine && play.playing) play.pos / 1000 else m.duration) + " · " + fileSize(m, m.file, store), size = 12.sp, weight = FontWeight.Normal, color = faint, maxLines = 1)
        }
        if (mine && m.duration >= SKIP_FROM) Skip(SKIP_MS, ink)
    }
}

/** A long file (two minutes or more) jumps by 15 seconds each way. */
private const val SKIP_FROM = 120
private const val SKIP_MS = 15_000

@Composable
private fun Skip(ms: Int, ink: Color) {
    MetroText(
        if (ms < 0) "−15" else "+15", Modifier.metroPress(onClick = { TgPlayer.skip(ms) }).padding(6.dp).testTag(if (ms < 0) "tg:audio:back" else "tg:audio:fwd"),
        size = 14.sp, weight = FontWeight.SemiBold, color = ink,
    )
}

@Composable
private fun DocRow(b: TgBubble, m: TgMedia.Doc, store: TgStore?, context: Context, ink: Color, faint: Color, onLong: () -> Unit) {
    val ext = m.name.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "FILE" }
    // A file that looks dangerous (an installer, a double ending, a type that does not fit) asks before it opens, where the page can ask (idea 73).
    val guard = LocalTgFileGuard.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val open: () -> Unit = {
        // A theme of Telegram is shown here, with a preview, not handed to another app.
        val path = m.file.path
        if (ext == "ATTH" && m.name.endsWith(".attheme", true) && path != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) { TgThemes.read(File(path)) }
            if (bytes != null) TgThemes.ask(m.name, bytes) else com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_theme_bad)
        } else if (!openFile(context, m)) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_no_app)
    }
    if (ext == "PDF") PdfFirstPage(m.file.path?.takeIf { m.file.done })
    Row(
        Modifier.width(MEDIA_WIDTH).metroPress(onClick = { tapFile(store, if (b.send == TgSend.Sending) null else m.file, true) { if (guard != null) guard(m, open) else open() } }, onLongClick = onLong).testTag("tg:doc"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Each family of files its own colour, so that a PDF and an archive are told apart at a glance.
        val family = when (ext) {
            "PDF" -> Color(0xFFA20025); "DOC", "DOCX", "ODT", "TXT", "RTF" -> Color(0xFF1B5E9E); "XLS", "XLSX", "ODS", "CSV" -> Color(0xFF2E7D32)
            "ZIP", "RAR", "7Z", "GZ", "TAR" -> Color(0xFF825A2C); "APK", "EXE", "DMG" -> Color(0xFF6A00FF); else -> Color(0xFF647687)
        }
        Box(Modifier.size(44.dp).background(family), contentAlignment = Alignment.Center) { MetroText(ext, size = 12.sp, weight = FontWeight.SemiBold, color = Color.White, maxLines = 1) }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            MetroText(m.name.ifEmpty { stringResource(R.string.tg_k_document) }, size = 16.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 2, modifier = Modifier.testTag("tg:doc:name"))
            MetroText(fileSize(m, m.file, store), size = 12.sp, weight = FontWeight.Normal, color = faint, maxLines = 2, modifier = Modifier.testTag("tg:doc:size"), tabular = true)
        }
        if (b.send == TgSend.Sending) Ring(m.file, true, 36.dp, ink, { store?.delete(b.id, false) })
        else if (!m.file.done) Ring(m.file, false, 36.dp, ink, { tapFile(store, m.file, true) {} })
    }
}

/**
 * A static sticker as a picture; a TGS one plays (Lottie) once its file is down. Until then, and for a WebM one (a video with no transparency here, so it is not played),
 * its still picture stands in (its emoji when that is not down either); a TGS one comes down at a touch, a WebM one says why it does not move.
 */
@Composable
private fun StickerBlock(m: TgMedia.Sticker, store: TgStore?, faint: Color) {
    if (m.animated) {
        val path = m.file.path?.takeIf { m.file.done }
        val json by produceState<String?>(null, path, m.tgs) { value = if (m.tgs && path != null) withContext(Dispatchers.IO) { tgsJson(path) } else null }
        json?.let { LottieSticker(it, m.emoji); return }
        val still = rememberFileImage(m.thumb?.file?.path?.takeIf { m.thumb.file.done }, 512)
        val wait: @Composable () -> Unit = {
            Box(Modifier.size(160.dp).metroPress(enabled = !m.file.done, onClick = { tapFile(store, m.file) {} }).testTag("tg:sticker:animated"), contentAlignment = Alignment.Center) {
                if (still != null) androidx.compose.foundation.Image(still, null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
                else MetroText(m.emoji.ifEmpty { "🙂" }, size = 64.sp, weight = FontWeight.Normal)
            }
        }
        if (!m.tgs && path != null) WebmSticker(path, 160.dp, wait) else wait()
        return
    }
    val image = rememberFileImage(m.file.path?.takeIf { m.file.done }, 512)
    Box(Modifier.size(160.dp).metroPress(onClick = { if (!m.file.done) tapFile(store, m.file) {} }).testTag("tg:sticker"), contentAlignment = Alignment.Center) {
        if (image != null) androidx.compose.foundation.Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        else MetroText(m.emoji.ifEmpty { "🙂" }, size = 64.sp, weight = FontWeight.Normal)
    }
}

/** The Lottie text inside a TGS file (it is a gzip of it), or null when the file cannot be read. */
internal fun tgsJson(path: String): String? = runCatching { java.util.zip.GZIPInputStream(File(path).inputStream()).bufferedReader().use { it.readText() } }.getOrNull()

/** A TGS sticker playing in a loop; its emoji stands in while the animation is read. */
@Composable
internal fun LottieSticker(json: String, emoji: String, size: androidx.compose.ui.unit.Dp = 160.dp) {
    val composition by rememberLottieComposition(LottieCompositionSpec.JsonString(json))
    Box(Modifier.size(size).testTag("tg:sticker:lottie"), contentAlignment = Alignment.Center) {
        if (composition != null) LottieAnimation(composition, Modifier.matchParentSize(), iterations = LottieConstants.IterateForever)
        else MetroText(emoji.ifEmpty { "🙂" }, size = (size.value * 0.4f).sp, weight = FontWeight.Normal)
    }
}

@Composable
private fun PlaceCard(m: TgMedia.Place, context: Context, ink: Color, faint: Color) {
    Column(Modifier.width(MEDIA_WIDTH).testTag("tg:place"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val store = LocalTgStore.current
        val path by produceState<String?>(null, m.lat, m.lon) { value = store?.mapPicture(m.lat, m.lon) }
        val map = rememberFileImage(path, 480)
        Box(Modifier.fillMaxWidth().height(if (map != null) 120.dp else 64.dp).background(faint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            if (map != null) androidx.compose.foundation.Image(map, null, Modifier.matchParentSize().testTag("tg:place:map"), contentScale = ContentScale.Crop)
            com.metrowin.metrogram.ui.MarkIcon(com.metrowin.metrogram.ui.Mark.Place, 36.dp, color = if (map != null) com.metrowin.metrogram.ui.Danger else ink)
        }
        MetroText(m.name.ifEmpty { stringResource(R.string.tg_k_location) }, size = 16.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:place:name"))
        if (m.address.isNotEmpty()) MetroText(m.address, size = 14.sp, weight = FontWeight.Normal, color = faint)
        MetroText("%.5f, %.5f".format(java.util.Locale.ROOT, m.lat, m.lon), size = 14.sp, weight = FontWeight.Normal, color = faint, modifier = Modifier.testTag("tg:place:coords"))
        if (m.live) MetroText(
            stringResource(if (m.expiresIn > 0) R.string.tg_r_live_on else R.string.tg_r_live_ended) + if (m.expiresIn > 0) " · " + stringResource(R.string.tg_r_live_left, (m.expiresIn + 59) / 60) else "",
            size = 13.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:place:live"),
        )
        MetroButton(stringResource(R.string.tg_open_map), Modifier.fillMaxWidth().testTag("tg:place:open")) {
            if (!start(context, Intent(Intent.ACTION_VIEW, geoUri(m.lat, m.lon).toUri()))) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_no_app)
        }
    }
}

@Composable
private fun ContactCard(m: TgMedia.Card, context: Context, ink: Color, faint: Color) {
    Column(Modifier.width(MEDIA_WIDTH).testTag("tg:card"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TgAvatar(m.name.ifEmpty { m.phone }, 40.dp)
            MetroText(m.name.ifEmpty { m.phone }, size = 18.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 2, modifier = Modifier.testTag("tg:card:name"))
        }
        if (m.phone.isNotEmpty()) MetroText(m.phone, size = 14.sp, weight = FontWeight.Normal, color = faint, maxLines = 1, modifier = Modifier.testTag("tg:card:phone"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (m.phone.isNotEmpty()) MetroButton(stringResource(R.string.tg_call_voice), Modifier.weight(1f).testTag("tg:card:call"), mark = com.metrowin.metrogram.ui.Mark.Phone) {
            if (!start(context, Intent(Intent.ACTION_DIAL, "tel:${android.net.Uri.encode(m.phone)}".toUri()))) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_no_app)
        }
        MetroButton(stringResource(R.string.tg_save_contact), Modifier.weight(1f).testTag("tg:card:save")) {
            // The contacts app of the phone asks the user to confirm: nothing is written from here.
            val i = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
                .putExtra(ContactsContract.Intents.Insert.NAME, m.name).putExtra(ContactsContract.Intents.Insert.PHONE, m.phone)
            if (!start(context, i)) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_no_app)
        }
        }
    }
}

/** A poll: the options to tap, and once voted (or closed) the bars of the results. A poll with several answers has a "Vote" button after the ticks. */
@Composable
private fun ChecklistBlock(b: TgBubble, m: TgMedia.Checklist, ink: Color, faint: Color) {
    val content = LocalTgContent.current
    val scope = rememberCoroutineScope()
    Column(Modifier.width(MEDIA_WIDTH).testTag("tg:check"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MetroText(m.title, size = 16.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:check:title"))
        if (m.tasks.isNotEmpty()) {
            val done by androidx.compose.animation.core.animateFloatAsState(m.tasks.count { it.done }.toFloat() / m.tasks.size, label = "tasks")
            Box(Modifier.fillMaxWidth().height(4.dp).background(faint.copy(alpha = 0.35f))) { Box(Modifier.fillMaxWidth(done).height(4.dp).background(ink)) }
        }
        m.tasks.forEach { t ->
            Row(
                Modifier.semantics(mergeDescendants = true) { selected = t.done }.fillMaxWidth().heightIn(min = 32.dp).metroPress(enabled = m.canMark && content != null && b.id > 0, onClick = { scope.launch { content?.tick(b.id, t.id, !t.done) } }).testTag("tg:check:task"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.metrowin.metrogram.ui.MarkIcon(if (t.done) com.metrowin.metrogram.ui.Mark.BoxOn else com.metrowin.metrogram.ui.Mark.Box, 16.dp, Modifier.padding(end = 8.dp).drawnOnChange(t.done), if (t.done) faint else ink)
                MetroText(t.text, size = 14.sp, weight = FontWeight.Normal, color = if (t.done) faint else ink)
            }
        }
        if (m.canAdd && content != null && b.id > 0) {
            var more by remember(b.id) { mutableStateOf("") }
            MetroTextField(more, { more = it.take(TgChecklists.MAX_TASK) }, stringResource(R.string.tg_l23_task_add), Modifier.fillMaxWidth().testTag("tg:check:addtext"), capital = KeyboardCapitalization.Sentences)
            MetroButton(stringResource(R.string.tg_l23_task_add), Modifier.fillMaxWidth().testTag("tg:check:add")) { scope.launch { content.addTask(b.id, more) }; more = "" }
        }
    }
}

@Composable
private fun GameCard(b: TgBubble, m: TgMedia.Game, ink: Color, faint: Color) {
    val content = LocalTgContent.current
    val press = LocalTgButtons.current
    Column(Modifier.width(MEDIA_WIDTH).testTag("tg:game"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        m.photo?.shown()?.let { p -> TgPicture(p.file, m.photo.mini, Modifier.fillMaxWidth().height(120.dp), 480) }
        MetroText(m.title, size = 16.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:game:title"))
        if (m.description.isNotBlank()) MetroText(m.description, size = 13.sp, weight = FontWeight.Normal, color = faint, maxLines = 3)
        if (content != null && b.id > 0) {
            MetroButton(stringResource(R.string.tg_l23_game_play), Modifier.fillMaxWidth().testTag("tg:game:play")) {
                press?.invoke(b, TgButton(m.title, TgBtnKind.Game))
            }
        }
    }
}

@Composable
private fun PollBlock(b: TgBubble, m: TgMedia.Poll, store: TgStore?, ink: Color, faint: Color) {
    var ticked by remember(b.id) { mutableStateOf(setOf<Int>()) }
    val command = LocalTgPollCommand.current
    val results = m.voted || m.closed
    Column(Modifier.width(MEDIA_WIDTH).testTag("tg:poll"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MetroText(m.question, size = 16.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:poll:q"))
        m.options.forEachIndexed { i, o ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).border(1.dp, faint.copy(alpha = 0.5f), controlShape(radius = 14.dp)).testTag("tg:poll:opt")
                    .metroPress(enabled = !m.closed, onClick = {
                        when {
                            m.voted -> Unit
                            m.multiple -> ticked = if (i in ticked) ticked - i else ticked + i
                            else -> store?.vote(b.id, intArrayOf(i))
                        }
                    }),
                contentAlignment = Alignment.CenterStart,
            ) {
                val share by androidx.compose.animation.core.animateFloatAsState(o.percent / 100f, label = "poll")
                if (results) Box(Modifier.fillMaxWidth(share).heightIn(min = 36.dp).background(ink.copy(alpha = 0.2f)))
                Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Square boxes where several may be chosen, round ones where only one.
                    val on = o.chosen || i in ticked
                    val sign = when { on && m.multiple -> Mark.BoxOn; on -> Mark.Round; o.correct && results -> Mark.Check; m.multiple -> Mark.Box; else -> Mark.Radio }
                    MarkIcon(sign, 16.dp, Modifier.padding(end = 6.dp), ink)
                    MetroText(o.text, Modifier.weight(1f).semantics { selected = on }, size = 14.sp, weight = FontWeight.Normal, color = ink)
                    if (results) MetroText("${o.percent}%", size = 13.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:poll:pct"))
                }
            }
        }
        // A vote can be taken back where the poll allows it; and anyone may add an option where the poll allows that.
        if (m.voted && m.revoting && !m.closed && b.id > 0) MetroButton(stringResource(R.string.tg_l23_revote), Modifier.fillMaxWidth().testTag("tg:poll:revote")) { store?.vote(b.id, IntArray(0)) }
        if (m.canAdd && b.id > 0) {
            var added by remember(b.id) { mutableStateOf("") }
            MetroTextField(added, { added = it.take(TgPolls.MAX_OPTION) }, stringResource(R.string.tg_l23_option_add), Modifier.fillMaxWidth().testTag("tg:poll:addtext"), capital = KeyboardCapitalization.Sentences)
            MetroButton(stringResource(R.string.tg_l23_option_add), Modifier.fillMaxWidth().testTag("tg:poll:add")) { store?.addPollOption(b.id, added); added = "" }
        }
        if (m.closeDate > 0 && !m.closed) MetroText(stringResource(R.string.tg_l23_closes, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(m.closeDate * 1000L))), size = 12.sp, weight = FontWeight.Normal, color = faint, maxLines = 1, modifier = Modifier.testTag("tg:poll:until"))
        if (m.multiple && !m.voted && !m.closed && ticked.isNotEmpty()) MetroButton(stringResource(R.string.tg_poll_vote), Modifier.fillMaxWidth().testTag("tg:poll:vote"), ButtonRole.Primary) { store?.vote(b.id, ticked.sorted().toIntArray()) }
        MetroText(
            pluralStringResource(R.plurals.tg_poll_votes, m.total, m.total) + if (m.closed) " · " + stringResource(R.string.tg_poll_closed) else if (m.anonymous) " · " + stringResource(R.string.tg_poll_anonymous) else "",
            size = 12.sp, weight = FontWeight.Normal, color = faint, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.fillMaxWidth(),
        )
        if (m.quiz) MetroText(stringResource(R.string.tg_r_poll_quiz), size = 12.sp, weight = FontWeight.SemiBold, color = faint, maxLines = 1)
        if (results && m.explanation.isNotBlank()) MetroText(m.explanation, size = 13.sp, weight = FontWeight.Normal, color = ink, modifier = Modifier.testTag("tg:poll:why"))
        // Who voted: only a poll that is not anonymous, and only when Telegram gives the list.
        if (command != null && m.canVoters && b.id > 0) MetroButton(stringResource(R.string.tg_r_poll_who), Modifier.fillMaxWidth().testTag("tg:poll:who")) { command(b, PollCmd.Who) }
        // A poll of this account can be closed (nobody votes after, and it cannot be undone: it asks first).
        if (command != null && b.outgoing && !m.closed && b.id > 0) MetroButton(stringResource(R.string.tg_r_poll_close), Modifier.fillMaxWidth().testTag("tg:poll:close")) { command(b, PollCmd.Close) }
    }
}

/** The preview of a link under the words of a message: a bar in the accent, the site, the title, a few words, and its picture. A tap asks like any link. */
@Composable
internal fun LinkCard(c: TgLinkCard, ink: Color, faint: Color, onLink: (TgTarget) -> Unit) {
    Row(Modifier.padding(top = 4.dp).metroPress(onClick = { onLink(TgTarget.Url(c.url)) }).testTag("tg:linkcard")) {
        Box(Modifier.width(3.dp).heightIn(min = 40.dp).background(LocalAccent.current))
        Column(Modifier.padding(start = 8.dp)) {
            // The real address beside the name the page gives itself.
            val host = remember(c.url) { android.net.Uri.parse(c.url).host?.removePrefix("www.").orEmpty() }
            val from = if (host.isEmpty() || c.site.equals(host, true)) c.site else if (c.site.isEmpty()) host else "${c.site} · $host"
            if (from.isNotEmpty()) MetroText(from, Modifier.testTag("tg:linkcard:from"), size = 12.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
            if (c.title.isNotEmpty()) MetroText(c.title, size = 15.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 2, modifier = Modifier.testTag("tg:linkcard:title"))
            if (c.text.isNotEmpty()) MetroText(c.text, size = 13.sp, weight = FontWeight.Normal, color = faint, maxLines = 3)
            // The picture of a preview is no media of the message, so nothing else asks for it: it comes by the rules for photos, for one's own messages too.
            val store = LocalTgStore.current
            c.photo?.let { photo -> store?.autoHere(photo)?.forEach { key(it.id) { SeenDownload(it, 2) } } }
            // Nothing to draw (downloads off and no tiny preview in the message): no empty box.
            c.photo?.shown()?.takeIf { it.file.done || it.file.loading || c.photo.mini != null }?.let { p -> TgPicture(p.file, c.photo.mini, Modifier.padding(top = 4.dp).width(MEDIA_WIDTH).height(MEDIA_WIDTH * 0.56f), 640) }
            val instant = LocalTgInstant.current
            if (c.instant && instant != null) MetroButton(stringResource(R.string.tg_d_instant), Modifier.padding(top = 4.dp).testTag("tg:d:instant")) { instant(c.url) }
        }
    }
}

private fun start(context: Context, i: Intent): Boolean = runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

private const val APK_MIME = "application/vnd.android.package-archive"

/**
 * The type to open a document with: an installer file is always the package type (senders often leave it as "octet-stream", and then the phone offers every app instead of the installer);
 * a vague or missing type falls back to the one of the extension.
 */
internal fun docMime(name: String, mime: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    if (ext == "apk") return APK_MIME
    return mime.takeIf { it.isNotEmpty() && it != "application/octet-stream" } ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: mime.ifEmpty { "*/*" }
}

/** Opens a downloaded file in the app the phone chooses: a read-only `content://` copy in the private cache, never a `file://` address and no write right. */
internal fun openFile(context: Context, m: TgMedia.Doc): Boolean {
    val path = m.file.path ?: return false
    val uri = TgOut.shareUri(context, File(path), m.name.ifEmpty { File(path).name }) ?: return false
    val type = docMime(m.name, m.mime)
    return start(context, Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/** The first page of a PDF that is on the phone, over its line. A file that cannot be read shows nothing. */
@Composable
private fun PdfFirstPage(path: String?) {
    val page by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, path) {
        value = path?.let { p ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    android.os.ParcelFileDescriptor.open(java.io.File(p), android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                        android.graphics.pdf.PdfRenderer(fd).use { pdf ->
                            pdf.openPage(0).use { first ->
                                val w = 480
                                val bitmap = android.graphics.Bitmap.createBitmap(w, (w.toLong() * first.height / first.width.coerceAtLeast(1)).toInt().coerceIn(1, 960), android.graphics.Bitmap.Config.ARGB_8888)
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                first.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bitmap.asImageBitmap()
                            }
                        }
                    }
                }.getOrNull()
            }
        }
    }
    page?.let { androidx.compose.foundation.Image(it, null, Modifier.width(MEDIA_WIDTH).height(120.dp).testTag("tg:doc:page"), contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.TopCenter) }
}
