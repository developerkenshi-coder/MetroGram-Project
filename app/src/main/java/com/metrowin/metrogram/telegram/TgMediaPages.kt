package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.titled
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.chip
import com.metrowin.metrogram.ui.PageTitle
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.heightIn
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.metrowin.metrogram.ui.currentLocale

private fun TgStore.titleOf(chat: Long): String = chatOf(chat)?.title.orEmpty()

private fun sizeLabel(bytes: Long) = if (bytes <= 0) null else sizeText(bytes)

/** The door to everything about media: the rules of download, the transfers, the gallery, the space and the data counter. */
@Composable
internal fun TgMediaHubPage(onRoute: (TgRoute) -> Unit) {
    AccountPage(R.string.tg_m_title, "tg:media") {
        PageNote(stringResource(R.string.tg_m_hub_note))
        listOf(
            TgRoute.MediaRules to R.string.tg_m_rules, TgRoute.Transfers to R.string.tg_m_transfers, TgRoute.Gallery to R.string.tg_m_gallery,
            TgRoute.Space to R.string.tg_m_space, TgRoute.Data to R.string.tg_m_data,
        ).forEach { (route, label) -> MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag("tg:media:" + route.encode()), onClick = { onRoute(route) }) }
    }
}

/** A small button that shows a value and changes it at a touch. */
@Composable
private fun Chip(text: String, tag: String, on: Boolean = false, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).chip(on, LocalAccent.current, LocalMetroColors.current.subtle).semantics { selected = on }.metroPress(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 6.dp, vertical = 8.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { MetroText(text, size = 13.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else LocalMetroColors.current.foreground, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
}

@Composable
private fun netName(n: TgNet) = stringResource(when (n) { TgNet.Wifi -> R.string.tg_m_net_wifi; TgNet.Mobile -> R.string.tg_m_net_mobile; TgNet.Roaming -> R.string.tg_m_net_roaming })

/** The rules: for each network, each kind of chat and each kind of media, the biggest file that comes down without a tap; the smart download and the favorite chats. */
@Composable
internal fun TgRulesPage(s: TgSession) {
    val box = s.store.box
    val data by box.data.collectAsState()
    val off = stringResource(R.string.tg_m_off)
    // The choice of the four buttons above, read again when one is touched: the boxes without a rule of their own show what it means for them.
    var choice by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(s.store.auto()) }
    var gallery by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (gallery) AutosaveDialog(s) { gallery = false }
    AccountPage(R.string.tg_m_rules, "tg:rules") {
        // A choice above is for everything: rules touched before would silently go on downloading, so they go.
        MediaSettings { choice = it; box.update { d -> d.copy(rules = emptyMap()) } }
        PageNote(stringResource(R.string.tg_m_rules_note))
        TgNet.entries.forEach { net ->
            MetroText(if (net == s.store.net()) stringResource(R.string.tg_m_now, netName(net)) else netName(net), size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.padding(top = 8.dp))
            TgChatClass.entries.forEach { chat ->
                MetroText(
                    stringResource(when (chat) { TgChatClass.Private -> R.string.tg_m_chat_private; TgChatClass.Group -> R.string.tg_m_chat_group; TgChatClass.Channel -> R.string.tg_m_chat_channel }),
                    size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TgMediaClass.entries.forEach { cls ->
                        val v = ruleLimit(data, choice, net, chat, cls)
                        val name = stringResource(when (cls) { TgMediaClass.Photo -> R.string.tg_m_cls_photo; TgMediaClass.Voice -> R.string.tg_m_cls_voice; TgMediaClass.Video -> R.string.tg_m_cls_video; TgMediaClass.File -> R.string.tg_m_cls_file })
                        // A touch on a box that downloads by the choice above turns it off; a box with its own rule goes through the sizes; holding always turns it off.
                        val own = ruleKey(net, chat, cls) in data.rules
                        Chip("$name\n" + (sizeLabel(v) ?: off), "tg:rule:${net.ordinal}:${chat.ordinal}:${cls.ordinal}", v > 0, Modifier.weight(1f), { box.setRule(net, chat, cls, 0) }) {
                            box.setRule(net, chat, cls, if (!own && v > 0) 0 else nextStep(v))
                        }
                    }
                }
            }
        }
        MetroButton(stringResource(R.string.tg_l22_auto), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:rules:gallery")) { gallery = true }
        MetroButton(stringResource(R.string.tg_m_reset), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:rules:reset")) { box.update { it.copy(rules = emptyMap()) } }
        MetroText(stringResource(R.string.tg_m_smart), size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.semantics { heading() }.padding(top = 12.dp))
        PageNote(stringResource(R.string.tg_m_smart_note))
        MetroButton(stringResource(if (data.smart) R.string.tg_m_on else R.string.tg_m_off), Modifier.fillMaxWidth().testTag("tg:rules:smart"), if (data.smart) ButtonRole.Primary else ButtonRole.Normal) { box.setSmart(!data.smart) }
        MetroText(stringResource(R.string.tg_m_favorites), size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.semantics { heading() }.padding(top = 12.dp))
        if (data.favorites.isEmpty()) PageNote(stringResource(R.string.tg_m_favorites_none), Modifier.testTag("tg:rules:nofav"))
        data.favorites.forEach { id ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MetroText(s.store.titleOf(id).ifBlank { "#$id" }, Modifier.weight(1f), size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                MetroButton(stringResource(R.string.tg_m_fav_off), Modifier.testTag("tg:rules:unfav"), onClick = { box.favorite(id, false) })
            }
        }
    }
}

@Composable
private fun transferState(t: TgTransfer) = stringResource(
    when {
        t.state == TgTState.Waiting && t.smart -> R.string.tg_m_state_smart
        t.state == TgTState.Running -> R.string.tg_m_state_running
        t.state == TgTState.Waiting -> R.string.tg_m_state_waiting
        t.state == TgTState.Paused -> R.string.tg_m_state_paused
        t.state == TgTState.Done -> R.string.tg_m_state_done
        else -> R.string.tg_m_state_failed
    },
)

/** The line of big downloads: each can be paused, resumed, moved up or down the line, or cancelled. */
@Composable
internal fun TgTransfersPage(s: TgSession) {
    val list by s.store.transfers.collectAsState()
    LaunchedEffect(Unit) { while (true) { s.store.tick(); delay(30_000) } }
    AccountPage(R.string.tg_m_transfers, "tg:tr") {
        PageNote(stringResource(R.string.tg_m_tr_note))
        if (list.isEmpty()) PageNote(stringResource(R.string.tg_m_tr_none), Modifier.testTag("tg:tr:none"))
        list.forEach { t ->
            Column(Modifier.fillMaxWidth().testTag("tg:tr:row"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MetroText(t.name, size = 18.sp, weight = FontWeight.SemiBold, maxLines = 1)
                val frac = if (t.size > 0) (t.got.toFloat() / t.size).coerceIn(0f, 1f) else 0f
                MetroText(transferState(t) + " · " + sizeText(t.got) + " / " + sizeText(t.size) + " · " + s.store.titleOf(t.chatId), Modifier.testTag("tg:tr:state"), size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 2)
                Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).background(LocalMetroColors.current.subtle.copy(alpha = 0.3f)).aspectRatio(60f)) { Box(Modifier.fillMaxWidth(frac).fillMaxSize().background(LocalAccent.current, controlShape(radius = 4.dp))) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (t.state) {
                        TgTState.Running, TgTState.Waiting -> MetroButton(stringResource(R.string.tg_m_pause), Modifier.weight(1f).testTag("tg:tr:pause")) { s.store.pauseTransfer(t.fileId) }
                        TgTState.Paused, TgTState.Failed -> MetroButton(stringResource(R.string.tg_m_resume), Modifier.weight(1f).testTag("tg:tr:resume"), ButtonRole.Primary) { s.store.resumeTransfer(t.fileId) }
                        TgTState.Done -> Unit
                    }
                    if (t.state != TgTState.Done) {
                        MetroButton("▲", Modifier.label(R.string.tg_a11y_up).testTag("tg:tr:up")) { s.store.bumpTransfer(t.fileId, 8) }
                        MetroButton("▼", Modifier.label(R.string.tg_a11y_down).testTag("tg:tr:down")) { s.store.bumpTransfer(t.fileId, -8) }
                    }
                    MetroButton(stringResource(if (t.state == TgTState.Done) R.string.tg_m_clear else R.string.tg_m_cancel), Modifier.weight(1f).testTag("tg:tr:cancel")) { s.store.cancelDownload(t.fileId) }
                }
            }
        }
    }
}

/** The space of each chat: the chats that take most room, a star to keep one, a button to clean one, and the rule that cleans old files by itself. */
@Composable
internal fun TgSpacePage(s: TgSession) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by s.store.box.data.collectAsState()
    var reload by remember { mutableStateOf(0) }
    var ask by remember { mutableStateOf<Long?>(null) }
    val rows by produceState<TgAnswer<List<TgAccount.TgChatSpace>>?>(null, reload) { value = s.account.spaceByChat() }
    AccountPage(R.string.tg_m_space, "tg:space") {
        rows?.error?.let { e -> errorText(e)?.let { ErrorText(it, "tg:space:error") } }
        rows?.value?.let { l -> MetroText(stringResource(R.string.tg_m_sp_total, Formatter.formatShortFileSize(context, l.sumOf { it.size })), Modifier.testTag("tg:space:total"), size = 30.sp, weight = FontWeight.Light) }
        MetroButton(
            if (data.spaceDays == 0) stringResource(R.string.tg_m_sp_days_off) else pluralStringResource(R.plurals.tg_m_sp_days, data.spaceDays, data.spaceDays), Modifier.fillMaxWidth().testTag("tg:space:days"),
            if (data.spaceDays == 0) ButtonRole.Normal else ButtonRole.Primary,
        ) { s.store.box.setSpace(TgSpace.nextDays(data.spaceDays), data.keepFavorites) }
        MetroButton(
            stringResource(R.string.tg_m_sp_keep) + ": " + stringResource(if (data.keepFavorites) R.string.tg_m_on else R.string.tg_m_off), Modifier.fillMaxWidth().testTag("tg:space:keep"),
            if (data.keepFavorites) ButtonRole.Primary else ButtonRole.Normal,
        ) { s.store.box.setSpace(data.spaceDays, !data.keepFavorites) }
        MetroButton(
            if (data.spaceGb == 0) stringResource(R.string.tg_d_cap_off) else stringResource(R.string.tg_d_cap, data.spaceGb), Modifier.fillMaxWidth().testTag("tg:space:cap"),
            if (data.spaceGb == 0) ButtonRole.Normal else ButtonRole.Primary,
        ) { s.store.box.setSpaceGb(TgSpace.nextCap(data.spaceGb)) }
        PageNote(stringResource(R.string.tg_m_sp_note))
        rows?.value?.forEach { r ->
            val star = r.chatId in data.favorites
            Row(Modifier.fillMaxWidth().testTag("tg:space:row"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) {
                    MetroText(s.store.titleOf(r.chatId).ifBlank { stringResource(R.string.tg_m_sp_other) }, size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                    MetroText(Formatter.formatShortFileSize(context, r.size), size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
                    ShareBar(r.size, rows?.value?.maxOfOrNull { it.size } ?: 0L)
                }
                if (r.chatId != 0L) {
                    MetroButton(if (star) "★" else "☆", Modifier.label(R.string.tg_a11y_favorite).semantics { selected = star }.testTag("tg:space:star")) { s.store.box.favorite(r.chatId, !star) }
                    MetroButton(stringResource(R.string.tg_m_sp_clean), Modifier.testTag("tg:space:clean")) { ask = r.chatId }
                }
            }
        }
    }
    ask?.let { id ->
        DialogFrame({ ask = null }, title = stringResource(R.string.tg_m_sp_confirm_title), modifier = Modifier.testTag("tg:space:confirm")) {
            PageNote(stringResource(R.string.tg_m_sp_confirm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_m_sp_clean), Modifier.weight(1f).testTag("tg:space:confirm:yes"), ButtonRole.Danger) { ask = null; scope.launch { s.account.clearChat(id); reload++ } }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:space:confirm:no")) { ask = null }
            }
        }
    }
}

/** What each chat moved on Wi-Fi, mobile data and roaming since the counter began, biggest first. */
@Composable
internal fun TgDataPage(s: TgSession) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { s.store.flushUsage() }
    val data by s.store.box.data.collectAsState()
    val rows = data.usage.entries.sortedByDescending { it.value.total }
    AccountPage(R.string.tg_m_data, "tg:data") {
        PageNote(stringResource(R.string.tg_m_data_note))
        if (rows.isEmpty()) PageNote(stringResource(R.string.tg_m_data_none), Modifier.testTag("tg:data:none"))
        rows.forEach { (chat, u) ->
            fun b(n: TgNet) = Formatter.formatShortFileSize(context, u.down[n.ordinal] + u.up[n.ordinal])
            Column(Modifier.fillMaxWidth().testTag("tg:data:row")) {
                MetroText(s.store.titleOf(chat).ifBlank { "#$chat" }, size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                MetroText(
                    Formatter.formatShortFileSize(context, u.total) + " · " + stringResource(R.string.tg_m_data_row, b(TgNet.Wifi), b(TgNet.Mobile), b(TgNet.Roaming)), Modifier.testTag("tg:data:line"),
                    size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 2,
                )
                ShareBar(u.total, rows.first().value.total)
            }
        }
        if (rows.isNotEmpty()) MetroButton(stringResource(R.string.tg_m_data_reset), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:data:reset")) { s.store.box.clearUsage() }
    }
}

/** The gallery of every picture and video of the chats, in tiles like the Photos hub: a month at a time, newest first, three to a row. A touch opens the viewer. */
@Composable
internal fun TgGalleryPage(s: TgSession) {
    val store = s.store
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(TgGalleryKind.All) }
    var items by remember { mutableStateOf<List<TgStore.TgGalleryItem>>(emptyList()) }
    var next by remember { mutableStateOf<String?>("") }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    val tick by store.galleryTick.collectAsState()
    fun more() {
        val offset = next ?: return
        if (loading) return
        loading = true
        scope.launch {
            val p = store.gallery(kind, offset)
            failed = p == null
            if (p != null) { items = items + p.items; next = p.next.ifEmpty { null } }
            loading = false
        }
    }
    LaunchedEffect(kind) { items = emptyList(); next = ""; more() }
    val bubbles = remember(items, tick) { items.map { store.bubbleOf(it.message) } }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageTitle(stringResource(R.string.tg_m_gallery), Modifier.testTag("tg:gal:title"))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(TgGalleryKind.All to R.string.tg_m_gal_all, TgGalleryKind.Photos to R.string.tg_m_gal_photos, TgGalleryKind.Videos to R.string.tg_m_gal_videos).forEach { (k, label) ->
                    Chip(stringResource(label), "tg:gal:" + k.name, kind == k) { kind = k }
                }
            }
            if (failed) ErrorText(stringResource(R.string.tg_m_gal_failed), "tg:gal:error")
            if (items.isEmpty() && !loading && !failed) PageNote(stringResource(R.string.tg_m_gal_none), Modifier.testTag("tg:gal:none"))
        }
        val context = LocalContext.current
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().padding(top = 8.dp).testTag("tg:gal:grid"), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            var month = ""
            bubbles.forEachIndexed { i, b ->
                val m = DateUtils.formatDateTime(context, b.date * 1000L, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_SHOW_YEAR)
                if (m != month) { month = m; item(span = { GridItemSpan(maxLineSpan) }, key = "h$i") { MetroText(m.titled(), Modifier.padding(start = 24.dp, top = 12.dp, bottom = 4.dp).testTag("tg:gal:month"), size = 22.sp, color = LocalAccent.current) } }
                item(key = "t$i") { Tile(b, store) { viewing = i } }
            }
            // The end of the grid coming into view brings the next page.
            next?.let { offset -> if (!failed) item(span = { GridItemSpan(maxLineSpan) }, key = "more") {
                LaunchedEffect(offset, loading) { more() }
                Box(Modifier.fillMaxWidth().height(48.dp).testTag("tg:gal:more"))
            } }
        }
    }
    viewing?.let { start ->
        // The viewer tells its pictures apart by the number of the message, which repeats from chat to chat: here each gets a number of its own.
        val view = bubbles.mapIndexed { i, b -> b.copy(id = i + 1L) }
        TgViewer(view, start + 1L, store, onForward = {}, onClose = { viewing = null }, lockedOf = { b -> store.protectedChat(items[(b.id - 1).toInt()].chatId) }, noForward = true)
    }
    }
}

@Composable
private fun Tile(b: TgBubble, store: TgStore, onClick: () -> Unit) {
    val (file, mini) = when (val m = b.media) {
        is TgMedia.Photo -> m.shown()?.file to m.mini
        is TgMedia.Clip -> m.thumb?.file to m.mini
        else -> null to null
    }
    SeenDownload(file, 4)
    Box(Modifier.fillMaxWidth().aspectRatio(1f).metroPress(onClick = onClick).testTag("tg:gal:tile")) {
        TgPicture(file, mini, Modifier.fillMaxSize(), 360)
        (b.media as? TgMedia.Clip)?.let { MetroText("▶ " + durationText(it.duration), Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 4.dp), size = 12.sp, weight = FontWeight.SemiBold, color = Color.White) }
    }
}

/** How much [part] is next to the biggest one, as a bar that grows when the page opens. */
@Composable
private fun ShareBar(part: Long, most: Long) {
    val still = com.metrowin.metrogram.ui.LocalReduceMotion.current
    val grown = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, androidx.compose.animation.core.tween(600, easing = com.metrowin.metrogram.ui.Motion.Decelerate)) }
    if (most > 0) Box(Modifier.padding(top = 4.dp).fillMaxWidth((part.toFloat() / most).coerceIn(0.01f, 1f) * grown.value).height(6.dp).background(LocalAccent.current, controlShape(radius = 4.dp)))
}
