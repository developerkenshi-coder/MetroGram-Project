package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The door to the rich contents: the language of translations, the reading mode, the live locations being shared, the queue to read offline, stickers and GIFs. */
@Composable
internal fun TgRichPage(s: TgSession, onRoute: (TgRoute) -> Unit) {
    val content = s.content
    val d by content.rich.data.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    AccountPage(R.string.tg_r_title, "tg:rich") {
        MetroText(stringResource(R.string.tg_r_tr_title), modifier = Modifier.semantics { heading() }, size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
        PageNote(stringResource(R.string.tg_r_tr_note))
        MetroButton(
            if (d.translateTo.isEmpty()) stringResource(R.string.tg_r_tr_phone, TgLanguages.name(content.language())) else TgLanguages.name(d.translateTo),
            Modifier.fillMaxWidth().testTag("tg:rich:lang"),
        ) { content.rich.setTranslateTo(TgLanguages.next(d.translateTo)) }
        // Which language a message is in is told by Android, from Android 10 on.
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            PageNote(stringResource(R.string.tg_big_no_translate))
            TgLanguages.CODES.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { c -> Toggle(TgLanguages.name(c), c in d.noTranslate, "tg:rich:not:$c", Modifier.weight(1f)) { content.rich.toggleNoTranslate(c) } }
                }
            }
        }

        MetroText(stringResource(R.string.tg_r_read_title), size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.semantics { heading() }.padding(top = 8.dp))
        PageNote(stringResource(R.string.tg_r_read_note))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TgReading.SIZES.forEachIndexed { i, sp -> Toggle("A$sp", d.readSize == i, "tg:rich:size$i", Modifier.weight(1f)) { content.rich.setReading(i, d.readWidth, d.readPaged) } }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(R.string.tg_r_read_narrow, R.string.tg_r_read_mid, R.string.tg_r_read_wide).forEachIndexed { i, label -> Toggle(stringResource(label), d.readWidth == i, "tg:rich:width$i", Modifier.weight(1f)) { content.rich.setReading(d.readSize, i, d.readPaged) } }
        }
        Toggle(stringResource(if (d.readPaged) R.string.tg_r_read_paged_on else R.string.tg_r_read_paged_off), d.readPaged, "tg:rich:paged", Modifier.fillMaxWidth()) { content.rich.setReading(d.readSize, d.readWidth, !d.readPaged) }
        MetroText(stringResource(R.string.tg_r_read_sample), Modifier.testTag("tg:rich:sample"), size = TgReading.SIZES[d.readSize].sp, weight = FontWeight.Normal)

        MetroText(stringResource(R.string.tg_r_live_title), size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.semantics { heading() }.padding(top = 8.dp))
        val live = d.live.filter { it.until > System.currentTimeMillis() / 1000 }
        LaunchedEffect(live.size) { if (live.isEmpty()) TgLiveService.stop(context) }
        if (live.isEmpty()) PageNote(stringResource(R.string.tg_r_live_none), Modifier.testTag("tg:rich:livenone"))
        live.forEach { l ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MetroText(l.title.ifBlank { "#${l.chatId}" } + " · " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(l.until * 1000)), Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal, maxLines = 1)
                MetroButton(stringResource(R.string.tg_r_live_stop), Modifier.testTag("tg:rich:livestop")) { scope.launch { content.stopLive(l.chatId, l.messageId) } }
            }
        }
        if (live.size > 1) MetroButton(stringResource(R.string.tg_r_live_stop_all), Modifier.fillMaxWidth().testTag("tg:rich:livestopall"), ButtonRole.Danger) { scope.launch { content.stopAllLive() } }

        MetroButton(stringResource(R.string.tg_r_off_title), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:rich:offline")) { onRoute(TgRoute.Offline) }
        MetroButton(stringResource(R.string.tg_r_sg_title), Modifier.fillMaxWidth().testTag("tg:rich:stickers")) { onRoute(TgRoute.Stickers) }
    }
}

/** The queue of posts to read without a network: each is asked for and its pictures downloaded in advance (on Wi-Fi unless the person says otherwise); a post is read in the reading mode. */
@Composable
internal fun TgOfflinePage(s: TgSession) {
    val content = s.content
    val d by content.rich.data.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf<Pair<String, String>?>(null) }
    var missing by remember { mutableIntStateOf(0) }
    // Every half minute while the page is open (and the network is the right one): the posts that are not ready are asked for.
    LaunchedEffect(d.offlineWifi) {
        while (true) {
            if (!d.offlineWifi || TgPrefs.onWifi(context)) content.prefetch()
            delay(30_000)
        }
    }
    AccountPage(R.string.tg_r_off_title, "tg:off") {
        PageNote(stringResource(R.string.tg_r_off_note))
        Toggle(stringResource(if (d.offlineWifi) R.string.tg_r_off_wifi_on else R.string.tg_r_off_wifi_off), d.offlineWifi, "tg:off:wifi", Modifier.fillMaxWidth()) { content.rich.setOfflineWifi(!d.offlineWifi) }
        MetroButton(stringResource(R.string.tg_r_off_now), Modifier.fillMaxWidth().testTag("tg:off:now")) { scope.launch { content.prefetch() } }
        if (d.offline.isEmpty()) PageNote(stringResource(R.string.tg_r_off_empty), Modifier.testTag("tg:off:empty"))
        if (missing > 0) PageNote(stringResource(R.string.tg_r_off_missing), Modifier.testTag("tg:off:missing"))
        d.offline.forEach { r ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MetroText(
                    r.title.ifBlank { "#${r.chatId}" } + " · " + stringResource(if (r.ready) R.string.tg_r_off_ready else R.string.tg_r_off_waiting), Modifier.weight(1f).testTag("tg:off:item"),
                    size = 16.sp, weight = FontWeight.Normal, maxLines = 2,
                )
                MetroButton(stringResource(R.string.tg_r_read_open), Modifier.testTag("tg:off:read")) {
                    scope.launch {
                        val b = content.post(r.chatId, r.messageId)
                        if (b == null || b.text.isBlank()) missing++ else { missing = 0; reading = r.title to b.text }
                    }
                }
                MetroButton("×", Modifier.label(R.string.tg_a11y_remove).testTag("tg:off:drop")) { content.rich.unqueue(r.chatId, r.messageId) }
            }
        }
    }
    reading?.let { (t, txt) -> TgReader(t, txt, content.rich) { reading = null } }
}

/** The stickers and GIFs of the account: the sets installed (with a way to remove each), the last stickers used, and the GIFs kept. All of it is Telegram's, so it is the same on every device. */
@Composable
internal fun TgStickersPage(s: TgSession) {
    val content = s.content
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var trending by remember { mutableStateOf(false) }
    val sets by produceState<List<TgStickerSet>?>(null, tick) { value = content.installedSets() }
    val gifs by produceState<List<TgGif>?>(null, tick) { value = content.savedGifs() }
    if (trending) TrendingSetsDialog(s) { trending = false; tick++ }
    AccountPage(R.string.tg_r_sg_title, "tg:sg") {
        PageNote(stringResource(R.string.tg_r_sg_note))
        MetroText(stringResource(R.string.tg_r_stickers), modifier = Modifier.semantics { heading() }, size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
        if (sets?.isEmpty() == true) PageNote(stringResource(R.string.tg_r_sg_nosets), Modifier.testTag("tg:sg:nosets"))
        MetroButton(stringResource(R.string.tg_l21_trending), Modifier.fillMaxWidth().testTag("tg:sg:trending")) { trending = true }
        OwnPacks(s)
        val order = sets.orEmpty()
        order.forEachIndexed { i, set ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TgThumb(set.cover?.thumb ?: set.cover?.file, 40.dp, set.cover?.emoji.orEmpty())
                MetroText(set.title + " · " + set.count, Modifier.weight(1f).testTag("tg:sg:set"), size = 16.sp, weight = FontWeight.Normal, maxLines = 1)
                // One place up or down: Telegram keeps the order, so it is the same in the panel of every device.
                fun move(d: Int) { val j = i + d; if (j in order.indices) scope.launch { if (content.reorderSets(order.map { it.id }.toMutableList().also { l -> l.add(j, l.removeAt(i)) })) tick++ } }
                MetroButton("↑", Modifier.label(R.string.tg_a11y_up).testTag("tg:sg:up")) { move(-1) }
                MetroButton("↓", Modifier.label(R.string.tg_a11y_down).testTag("tg:sg:down")) { move(1) }
                MetroButton(stringResource(R.string.tg_r_set_remove), Modifier.testTag("tg:sg:remove")) { scope.launch { if (content.install(set.id, false)) tick++ } }
            }
        }
        MetroButton(stringResource(R.string.tg_r_sg_clear), Modifier.fillMaxWidth().testTag("tg:sg:clear")) { scope.launch { content.clearRecentStickers() } }
        MetroText(stringResource(R.string.tg_r_sg_gifs), size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.semantics { heading() }.padding(top = 8.dp))
        if (gifs?.isEmpty() == true) PageNote(stringResource(R.string.tg_r_sg_nogifs), Modifier.testTag("tg:sg:nogifs"))
        gifs.orEmpty().forEach { g ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TgThumb(g.thumb, 56.dp, "GIF")
                MetroText("GIF · ${g.duration}s", Modifier.weight(1f).testTag("tg:sg:gif"), size = 16.sp, weight = FontWeight.Normal, maxLines = 1)
                MetroButton(stringResource(R.string.tg_r_gif_drop), Modifier.testTag("tg:sg:gifdrop")) { scope.launch { if (content.removeGif(g.fileId)) tick++ } }
            }
        }
    }
}
