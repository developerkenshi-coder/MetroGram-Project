package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.R
import androidx.compose.ui.res.stringResource
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.MetroButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import com.metrowin.metrogram.ui.whenText
import kotlinx.coroutines.launch

/** The photos and videos of a chat as tiles, three to a row; a touch opens the viewer. */
@Composable
internal fun SharedMedia(items: List<TgBubble>, s: TgSession, chatId: Long, onMore: () -> Unit = {}, onGo: (Long) -> Unit = {}) {
    var viewing by remember { mutableStateOf<Long?>(null) }
    var chosen by remember { mutableStateOf<Set<Long>?>(null) }
    val shown = viewables(items)
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val protect = s.store.protectedChat(chatId)
    if (!protect && shown.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroButton(stringResource(if (chosen == null) R.string.tg_u_select else R.string.tg_u_done), Modifier.testTag("tg:shared:select")) { chosen = if (chosen == null) emptySet() else null }
        chosen?.takeIf { it.isNotEmpty() }?.let { ids ->
            MetroButton(stringResource(R.string.tg_u_save_n, ids.size), Modifier.testTag("tg:shared:save"), ButtonRole.Primary) {
                val saved = shown.filter { it.id in ids }.count { b ->
                    val m = b.media
                    val file = when (m) { is TgMedia.Photo -> m.full()?.file; is TgMedia.Clip -> m.file; else -> null }
                    val path = file?.takeIf { it.done }?.path
                    path != null && TgOut.saveToGallery(context, java.io.File(path), java.io.File(path).name, if (m is TgMedia.Clip) "video/mp4" else "image/jpeg")
                }
                com.metrowin.metrogram.ui.MetroToast.show(context, res.getString(R.string.tg_u_saved_n, saved, ids.size))
                chosen = null
            }
            MetroButton(stringResource(R.string.tg_tp_download), Modifier.testTag("tg:shared:download")) {
                shown.filter { it.id in ids }.forEach { b -> s.files.fileOf(b.media)?.let { s.store.download(it.id, manual = true) } }
                chosen = null
            }
        }
    }
    if (shown.isNotEmpty()) MetroText(stringResource(R.string.tg_u_hold_go), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
    // The pictures are gathered by month, or one album a day.
    var byDay by remember { mutableStateOf(false) }
    if (shown.isNotEmpty()) Choice(stringResource(R.string.tg_cp_by_day), byDay, "tg:shared:byday", Modifier.fillMaxWidth()) { byDay = !byDay }
    val month = remember(byDay) { java.text.SimpleDateFormat(if (byDay) "d LLLL yyyy" else "LLLL yyyy", java.util.Locale.getDefault()) }
    androidx.compose.foundation.layout.BoxWithConstraints {
    val across = (maxWidth / 130.dp).toInt().coerceIn(3, 6)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        shown.sortedByDescending { it.date }.groupBy { month.format(java.util.Date(it.date * 1000L)) }.forEach { (name, group) ->
            MetroText(name, Modifier.padding(top = 8.dp, bottom = 2.dp).testTag("tg:shared:month"), size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            group.chunked(across).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    row.forEach { b ->
                        val on = chosen?.contains(b.id) == true
                        Box(Modifier.weight(1f)) {
                            MediaTile(b, Modifier.fillMaxWidth(), onLong = { onGo(b.id) }) { val c = chosen; if (c == null) viewing = b.id else chosen = if (on) c - b.id else c + b.id }
                            if (on) Box(Modifier.matchParentSize().background(LocalAccent.current.copy(alpha = 0.45f), controlShape(radius = 16.dp)), contentAlignment = Alignment.Center) { MetroText("✓", size = 28.sp, weight = FontWeight.SemiBold, color = onAccent()) }
                        }
                    }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    }
    viewing?.let { id ->
        com.metrowin.metrogram.lock.Unlocked {
            androidx.compose.ui.window.Dialog({ viewing = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                val protect = s.store.protectedChat(chatId)
                TgViewer(shown, id, s.store, onForward = {}, onClose = { viewing = null }, locked = protect, noForward = true, onNearEnd = onMore)
            }
        }
    }
}

@Composable
private fun MediaTile(b: TgBubble, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val m = b.media
    val old = when (m) { is TgMedia.Photo -> m.shown()?.file; is TgMedia.Clip -> m.thumb?.file; else -> null }
    val file = old?.let { followed(it) }
    SeenDownload(file, 4)
    Box(modifier.aspectRatio(1f).metroPress(onClick = onClick, onLongClick = onLong).testTag("tg:shared:item")) {
        TgPicture(file, m?.mini, Modifier.fillMaxSize(), 360)
        (m as? TgMedia.Clip)?.let { MetroText("▶ " + durationText(it.duration), Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 4.dp), size = 12.sp, weight = FontWeight.SemiBold, color = Color.White) }
    }
}

/** What a search among photos and videos found: the picture, what was written with it, who and when; a touch goes to the message. */
@Composable
internal fun SharedFound(items: List<TgBubble>, onGo: (Long) -> Unit) {
    items.forEach { b ->
        val m = b.media
        val file = when (m) { is TgMedia.Photo -> m.shown()?.file; is TgMedia.Clip -> m.thumb?.file; else -> null }?.let { followed(it) }
        SeenDownload(file, 4)
        SharedRow(lineOf(b.kind, b.text), listOfNotNull(b.sender, whenText(b.date * 1000L)).joinToString(" · "), { onGo(b.id) }) { TgPicture(file, m?.mini, Modifier.fillMaxSize(), 160) }
    }
}

/** A square in the accent with a sign, a row with what it is and when. */
@Composable
private fun SharedRow(title: String, under: String, onClick: () -> Unit, tile: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().metroPress(onClick = onClick).padding(vertical = 4.dp).testTag("tg:shared:item"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).background(LocalAccent.current, controlShape(radius = 16.dp)), contentAlignment = Alignment.Center) { tile() }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            MetroText(title, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
            MetroText(under, size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
        }
    }
}

/** The voice messages of a chat: a touch plays one, and then the ones of the same person that came after it. */
@Composable
internal fun SharedVoices(items: List<TgBubble>, chatId: Long, s: TgSession) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val play by TgPlayer.state.collectAsState()
    val oldestFirst = items.asReversed()
    items.forEach { b ->
        val v = b.media as? TgMedia.Voice ?: return@forEach
        val file = followed(v.file)
        val mine = play.fileId == file.id
        SharedRow(
            b.sender ?: if (b.outgoing) s.store.nameOf(s.store.meId()) else s.store.chatOf(chatId)?.title.orEmpty(),
            durationText(if (mine && play.playing) play.pos / 1000 else v.duration) + " · " + whenText(b.date * 1000L),
            {
                val path = file.path?.takeIf { file.done }
                if (mine && path != null) TgPlayer.toggle(file.id, path)
                else scope.launch {
                    val got = path ?: s.store.fetchWhole(file.id) ?: return@launch
                    val now = b.copy(media = v.copy(file = file.copy(path = got, done = true)))
                    playVoices(context, s.store, oldestFirst, chatId, now)
                }
            },
        ) { MetroText(if (mine && play.playing) "❚❚" else "▶", size = 18.sp, weight = FontWeight.SemiBold, color = onAccent()) }
    }
}

/** The files of a chat: the picture of the file when it has one, its kind when not; a touch brings it down, another opens it. */
@Composable
internal fun SharedFiles(items: List<TgBubble>, s: TgSession) {
    val context = LocalContext.current
    items.forEach { b ->
        val d = b.media as? TgMedia.Doc ?: (b.media as? TgMedia.Audio)?.let { a -> TgMedia.Doc(a.file, a.name.ifEmpty { listOf(a.performer, a.title).filter { it.isNotBlank() }.joinToString(" - ") }, "audio/*", null, null) } ?: return@forEach
        val file = followed(d.file)
        val thumb = d.thumb?.file?.let { followed(it) }
        SeenDownload(thumb, 2)
        val state = if (file.done) "" else if (file.loading) " · …" else " · ↓"
        SharedRow(
            d.name.ifEmpty { lineOf(b.kind, b.text) }, sizeText(file.size) + " · " + whenText(b.date * 1000L) + state,
            { if (file.done) openFile(context, d.copy(file = file)) else s.store.download(file.id, manual = true) },
        ) {
            if (thumb != null || d.mini != null) TgPicture(thumb, d.mini, Modifier.fillMaxSize(), 160)
            else MetroText(d.name.substringAfterLast('.', "").take(4).uppercase(), size = 14.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
        }
    }
}
