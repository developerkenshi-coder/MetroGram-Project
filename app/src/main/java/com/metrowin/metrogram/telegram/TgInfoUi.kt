package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.MetroTextField
import androidx.compose.runtime.saveable.rememberSaveable
import com.metrowin.metrogram.ui.panel
import com.metrowin.metrogram.ui.chip
import org.drinkless.tdlib.TdApi
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import com.metrowin.metrogram.ui.land
import com.metrowin.metrogram.ui.classic
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import com.metrowin.metrogram.ui.scrollIndicator
import androidx.compose.foundation.horizontalScroll
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.Mark
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import com.metrowin.metrogram.ui.Loading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import com.metrowin.metrogram.ui.whenText
import kotlinx.coroutines.launch

/** Chats found for a person to open: a round picture and the name, one per line. */
@Composable
internal fun RowsOf(rows: List<TgChatRow>, tag: String, onOpen: (Long) -> Unit) {
    rows.forEach { r ->
        Row(Modifier.fillMaxWidth().metroPress(onClick = { onOpen(r.id) }).padding(vertical = 6.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
            TgAvatar(r.title, 36.dp, face = r.face)
            Box(Modifier.size(10.dp))
            MetroText(r.title, size = 18.sp, maxLines = 1)
        }
    }
}

/** The question before something that cannot be taken back: the words say what happens, and "no" is the first thing the finger finds. */
@Composable
internal fun ConfirmDialog(title: String, text: String, yes: String, tag: String, onYes: () -> Unit, onNo: () -> Unit) {
    DialogFrame(onNo, title = title) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageNote(text)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(yes, Modifier.weight(1f).testTag("$tag:yes"), ButtonRole.Danger, onClick = onYes)
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("$tag:no"), onClick = onNo)
            }
        }
    }
}

/** What the notice of the store says: the wait of Telegram counts down on the screen, the other things stay until they are touched. */
@Composable
internal fun NoticeLine(store: TgStore, modifier: Modifier = Modifier) {
    val notice by store.notice.collectAsState()
    var left by remember(notice) { mutableIntStateOf(store.floodLeft()) }
    LaunchedEffect(notice) {
        while (notice is TgError.FloodWait && left > 0) { kotlinx.coroutines.delay(1000); left = store.floodLeft() }
        if (notice is TgError.FloodWait) store.clearNotice()
    }
    val e = notice
    if (e is TgError.FloodWait && e.seconds > 0) ErrorText(stringResource(R.string.tg_err_flood, duration(left.coerceAtLeast(1))), "tg:notice", modifier)
    else if (e != null) ErrorText(errorText(e).orEmpty(), "tg:notice", modifier.metroPress(onClick = store::clearNotice))
}

internal fun copy(context: Context, text: String, sensitive: Boolean = false) {
    val clip = ClipData.newPlainText("telegram", text)
    // A link of invitation lets anybody in: the system is told not to show it in the preview of the clipboard.
    if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    // Android 13 says it by itself.
    if (android.os.Build.VERSION.SDK_INT < 33) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_u_copied)
}

@Composable
internal fun presenceText(p: TgPresence): String = when (p) {
    TgPresence.Online -> stringResource(R.string.tg_g_online)
    is TgPresence.Seen -> stringResource(R.string.tg_g_seen, whenText(p.date * 1000L))
    TgPresence.Recently -> stringResource(R.string.tg_g_recently)
    TgPresence.LastWeek -> stringResource(R.string.tg_g_lastweek)
    TgPresence.LastMonth -> stringResource(R.string.tg_g_lastmonth)
    TgPresence.Unknown -> ""
}

@Composable
internal fun roleText(r: TgRole): String? = when (r) {
    TgRole.Owner -> stringResource(R.string.tg_g_role_owner)
    TgRole.Admin -> stringResource(R.string.tg_g_role_admin)
    TgRole.Restricted -> stringResource(R.string.tg_g_role_restricted)
    TgRole.Banned -> stringResource(R.string.tg_g_role_banned)
    else -> null
}

internal fun muteLabel(seconds: Int): Int = when (seconds) {
    0 -> R.string.tg_g_mute_off
    3600 -> R.string.tg_g_mute_1h
    8 * 3600 -> R.string.tg_g_mute_8h
    2 * 86_400 -> R.string.tg_g_mute_2d
    7 * 86_400 -> R.string.tg_g_mute_7d
    else -> R.string.tg_g_mute_forever
}

/** One of several choices in a row of boxes: the chosen one is filled with the accent. */
@Composable
internal fun Choice(text: String, on: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    val line = if (on) accent else if (com.metrowin.metrogram.ui.classic) ink else ink.copy(alpha = if (com.metrowin.metrogram.ui.Look.contrast) 1f else 0.2f)
    Box(
        modifier.semantics { selected = on }.metroPress(onClick = onClick).chip(on, accent, line).padding(vertical = 8.dp, horizontal = 6.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { MetroText(text, size = 14.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink, textAlign = TextAlign.Center) }
}

private enum class Ask { Clear, ClearBoth, Leave, Block, Revoke, Secret, DropRevoked, Upgrade }

/**
 * The page of information of a chat (a tap on its title): the photo, name, description, link, the number of members, the notifications, what is shared,
 * the groups in common, the invitation links, and the commands (block, clear, leave). A command shows only when the rights of the person allow it, and the ones
 * that cannot be taken back ask first. What Telegram says of a person (online, last seen) is shown as it is, never guessed.
 */
@Composable
internal fun TgInfoPage(chatId: Long, s: TgSession, onBack: () -> Unit, onMembers: () -> Unit, onOpen: (Long) -> Unit, onGone: () -> Unit, onTimeline: () -> Unit = {}, onFind: () -> Unit = {}, onRoute: (TgRoute) -> Unit = {}, topic: Long = 0) {
    var org by remember { mutableStateOf<OrgDialog?>(null) }
    val local by s.store.local.data.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val data by produceState<TgInfoData?>(null, chatId, refresh) { value = s.info.info(chatId) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    var tab by remember { mutableStateOf<TgShared?>(null) }
    var commons by remember { mutableStateOf<List<TgChatRow>?>(null) }
    var side by remember { mutableIntStateOf(0) }
    var invites by remember { mutableStateOf<List<TgInvite>?>(null) }
    var revoking by remember { mutableStateOf<String?>(null) }
    var newLink by remember { mutableStateOf(false) }
    var editLink by remember { mutableStateOf<TgInvite?>(null) }
    var whoLink by remember { mutableStateOf<String?>(null) }
    var reportOpen by remember { mutableStateOf(false) }
    var purge by remember { mutableStateOf(false) }
    var soundOpen by remember { mutableStateOf(false) }
    var privateOpen by remember { mutableStateOf(false) }
    var sharedItems by remember(chatId) { mutableStateOf<List<TgBubble>>(emptyList()) }
    var sharedNext by remember(chatId) { mutableStateOf(0L) }
    var ofTopic by rememberSaveable(chatId) { mutableStateOf(topic.takeIf { it != 0L }) }
    // A forum opened from outside its topics starts on one of them: mixed media only when "all" is chosen.
    var chose by rememberSaveable(chatId) { mutableStateOf(topic != 0L) }
    val topicRows = rememberTopics(chatId, s.store, s.store.showsTopics(chatId))
    LaunchedEffect(topicRows.isNotEmpty()) { if (!chose && topicRows.isNotEmpty()) { ofTopic = topicRows.first().id.toLong(); chose = true } }
    var query by rememberSaveable(chatId) { mutableStateOf("") }
    LaunchedEffect(tab, ofTopic, query) {
        val k = tab ?: return@LaunchedEffect
        sharedItems = emptyList(); sharedNext = 0
        if (query.isNotBlank()) kotlinx.coroutines.delay(300)
        val (items, next) = s.info.shared(chatId, k, 0, ofTopic, query.trim())
        sharedItems = items; sharedNext = next
    }
    var asked by remember { mutableStateOf<String?>(null) }
    asked?.let { url -> LinkAsk(url, onOpen = { opened -> asked = null; openLink(context, opened) }, onClose = { asked = null }) }
    val d = data
    val scroll = rememberScrollState()
    val swipe = remember { mutableStateOf<(Int) -> Unit>({}) }
    val swiping = Modifier.pointerInput(Unit) {
        var moved = 0f
        detectHorizontalDragGestures(onDragStart = { moved = 0f }, onDragEnd = { if (kotlin.math.abs(moved) > 80.dp.toPx()) swipe.value(if (moved < 0) 1 else -1) }) { _, x -> moved += x }
    }
    Column(Modifier.fillMaxSize().then(swiping).scrollIndicator(scroll).verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    androidx.compose.runtime.CompositionLocalProvider(com.metrowin.metrogram.ui.LocalButtonRows provides true) {
        NoticeLine(s.store)
        if (d == null) {
            Loading(stringResource(R.string.tg_g_loading), Modifier.testTag("tg:info:loading"))
            return@CompositionLocalProvider
        }
        var large by remember { mutableStateOf(false) }
        var muting by remember { mutableStateOf(false) }
        val wide = classic && d.face != null && LocalConfiguration.current.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
        // The big photo of a profile is asked for by no one else: without this only its blurred preview shows.
        val small = d.face?.file?.let { followed(it) }
        val big = d.large?.let { followed(it) }
        if (wide) { SeenDownload(small, 4); SeenDownload(big, 8) }
        if (wide) Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clipToBounds().metroPress(onClick = { large = true }, maxTiltDegrees = 3f).testTag("tg:info:photo")) {
            TgPicture(big?.takeIf { it.done } ?: small, d.face?.mini, Modifier.matchParentSize().graphicsLayer { translationY = scroll.value * 0.4f }, 960)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!wide) TgAvatar(d.title, 88.dp, Modifier.land("face:${d.title}").metroPress(onClick = { large = d.face != null }).testTag("tg:info:photo"), face = d.face)
            if (large) {
                // The photo shown now at once; then all the photos a person has put up, to swipe through.
                var all by remember { mutableStateOf<List<TgMedia.Photo>>(emptyList()) }
                LaunchedEffect(Unit) { if (d.userId != 0L) all = s.info.photos(d.userId) }
                val face = d.face
                val now = listOfNotNull(face?.let { TgMedia.Photo(listOfNotNull(TgPic(it.file, 160, 160), d.large?.let { big -> TgPic(big, 640, 640) }), it.mini, 640, 640) })
                TgPhotos(all.ifEmpty { now }, 0, s.store, "tg:info:large", { large = false })
            }
            Column(Modifier.padding(start = if (wide) 0.dp else 14.dp)) {
                MetroText(d.title.lowercase(), size = 34.sp, maxLines = 2, modifier = Modifier.land("title:${d.title}").testTag("tg:info:title"))
                val line = when {
                    d.presence != null -> presenceText(d.presence)
                    d.kind == TgChatKind.Channel && d.members > 0 -> pluralStringResource(R.plurals.tg_g_subscribers, d.members, d.members)
                    d.kind == TgChatKind.Group && d.members > 0 -> pluralStringResource(R.plurals.tg_g_members_n, d.members, d.members)
                    else -> ""
                }
                if (line.isNotEmpty()) MetroText(line, size = 14.sp, weight = FontWeight.Normal, color = LocalAccent.current, modifier = Modifier.testTag("tg:info:line"))
                roleText(d.rights.role)?.let { MetroText(it, size = 13.sp, weight = FontWeight.SemiBold, modifier = Modifier.testTag("tg:info:role")) }
            }
        }
        @Composable
        fun Shared() {
            // What is shared: photos and videos, files, links.
            PageNote(stringResource(R.string.tg_g_shared), Modifier.padding(top = 6.dp))
            val counts by produceState<Map<TgShared, Int>>(emptyMap(), chatId, ofTopic) { value = s.info.counts(chatId, ofTopic) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(TgShared.Media to R.string.tg_g_media, TgShared.Voice to R.string.tg_g_voice, TgShared.Files to R.string.tg_g_files, TgShared.Links to R.string.tg_g_links, TgShared.Music to R.string.tg_tp_music, TgShared.Gif to R.string.tg_tp_gif).forEach { (k, label) ->
                    Choice(stringResource(label) + counts[k]?.takeIf { it > 0 }?.let { " ($it)" }.orEmpty(), tab == k, "tg:shared:${k.name}", Modifier.weight(1f)) { tab = if (tab == k) null else k }
                }
            }
            var bySize by remember { mutableStateOf(false) }
            var wanted by remember { mutableIntStateOf(0) }
            if (tab == TgShared.Files) Choice(stringResource(R.string.tg_l15_by_size), bySize, "tg:shared:bysize", Modifier.fillMaxWidth()) { bySize = !bySize }
            if (tab != null) {
                MetroTextField(query, { query = it.take(64) }, stringResource(R.string.tg_shared_search), Modifier.fillMaxWidth().testTag("tg:shared:search"))
                if (query.isNotBlank() && sharedItems.isNotEmpty()) PageNote(stringResource(R.string.tg_shared_found, sharedItems.size), Modifier.testTag("tg:shared:found"))
                if (sharedItems.isEmpty()) EmptyNote(Mark.Photo, stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:shared:empty"))
                val list = if (bySize && tab == TgShared.Files) bySizeDesc(sharedItems, s.files::sizeOf) else sharedItems
                when (tab) {
                    // While searching the words matter: a line for each, with what was written under it.
                    TgShared.Media, TgShared.Gif -> if (query.isNotBlank()) SharedFound(list) { s.store.jumpTo(it); onBack() } else SharedMedia(list, s, chatId, onMore = { if (sharedNext != 0L) wanted++ }) { s.store.jumpTo(it); onBack() }
                    TgShared.Voice -> SharedVoices(list, chatId, s)
                    TgShared.Files, TgShared.Music -> SharedFiles(list, s)
                    else -> list.forEach { b ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag("tg:shared:item")) {
                            MetroText(lineOf(b.kind, b.text), size = 16.sp, weight = FontWeight.Normal, maxLines = 2)
                            b.link?.let { LinkCard(it, LocalMetroColors.current.foreground, LocalMetroColors.current.subtle) { t -> (t as? TgTarget.Url)?.let { u -> asked = safeUrl(u.url) } } }
                            MetroText(whenText(b.date * 1000L), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                        }
                    }
                }
                // The end of the page coming into view brings the next one.
                val end by remember { derivedStateOf { scroll.value >= scroll.maxValue - 1200 } }
                if (sharedNext != 0L && (end || wanted > 0)) LaunchedEffect(tab, ofTopic, query, sharedNext) {
                    val k = tab ?: return@LaunchedEffect
                    val (items, next) = s.info.shared(chatId, k, sharedNext, ofTopic, query.trim()); wanted = 0; sharedItems = sharedItems + items; sharedNext = next
                }
            }
        }
        // The words of a pivot: everything about the chat, or only what was shared in it, or the groups in common.
        val words = buildList {
            add(0 to R.string.tg_pf_info); add(1 to R.string.tg_g_media); add(5 to R.string.tg_g_voice); add(2 to R.string.tg_g_files); add(3 to R.string.tg_g_links); add(6 to R.string.tg_tp_music); add(7 to R.string.tg_tp_gif)
            if (d.userId != 0L && d.inCommon > 0) add(4 to R.string.tg_pf_groups)
        }
        val counts by androidx.compose.runtime.produceState(emptyMap<Int, Int>(), chatId, ofTopic) {
            value = emptyMap()
            val where = ofTopic?.let { TdApi.MessageTopicForum(it.toInt()) } ?: s.store.topicOf(chatId)
            listOf(1 to TdApi.SearchMessagesFilterPhotoAndVideo(), 5 to TdApi.SearchMessagesFilterVoiceNote(), 2 to TdApi.SearchMessagesFilterDocument(), 3 to TdApi.SearchMessagesFilterUrl()).forEach { (i, filter) ->
                (s.store.callTd(TdApi.GetChatMessageCount(chatId, where, filter, false)) as? TdApi.Count)?.count?.takeIf { it > 0 }?.let { value = value + (i to it) }
            }
        }
        fun show(i: Int) {
            side = i
            tab = when (i) { 1 -> TgShared.Media; 5 -> TgShared.Voice; 2 -> TgShared.Files; 3 -> TgShared.Links; 6 -> TgShared.Music; 7 -> TgShared.Gif; else -> null }
            if (i == 4) scope.launch { commons = s.info.inCommon(d.userId) }
        }
        if (s.store.showsTopics(chatId) || topic != 0L) TopicInfoSection(chatId, s, sharedItems, ofTopic, topic.takeIf { it != 0L }) { ofTopic = it; chose = true }
        // A swipe to the side goes to the pivot next to this one.
        val pages = words.map { it.first }
        swipe.value = { step -> pages.getOrNull(pages.indexOf(side) + step)?.let { show(it) } }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            words.forEach { (i, label) ->
                MetroText(stringResource(label).lowercase() + (counts[i]?.let { " $it" } ?: ""), Modifier.metroPress(onClick = { show(i) }).padding(vertical = 6.dp).testTag("tg:info:pivot:$i"), size = 20.sp, weight = FontWeight.Light, color = if (side == i) LocalMetroColors.current.foreground else LocalMetroColors.current.subtle, maxLines = 1)
            }
        }
        if (side == 4) {
            commons?.let { RowsOf(it, "tg:common", onOpen) }
            return@CompositionLocalProvider
        }
        if (side != 0) {
            Shared()
            return@CompositionLocalProvider
        }
        if (d.description.isNotBlank() || d.about != null || d.username != null || d.phone.isNotBlank()) InfoCard {
            if (d.description.isNotBlank()) MetroText(d.description, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.padding(vertical = 6.dp).testTag("tg:info:description"))
            d.about?.let { a ->
                if (a.description.isNotBlank()) MetroText(a.description, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:info:botabout"))
                if (a.commands.isNotEmpty()) {
                    PageNote(stringResource(R.string.tg_l24_commands))
                    a.commands.forEach { MetroText(it, size = 14.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:info:botcmd")) }
                }
                if (a.privacyUrl.isNotBlank()) MetroText(a.privacyUrl, size = 13.sp, weight = FontWeight.Normal, color = LocalAccent.current, modifier = Modifier.testTag("tg:info:botprivacy"))
            }
            d.username?.let { u ->
                MetroText("@$u", size = 16.sp, weight = FontWeight.SemiBold, modifier = Modifier.metroPress(onClick = { copy(context, "@$u") }).testTag("tg:info:username"))
                MetroButton(stringResource(R.string.tg_g_copy_link), Modifier.fillMaxWidth().testTag("tg:info:copylink"), mark = Mark.Copy) { copy(context, "https://t.me/$u") }
            }
            if (d.phone.isNotBlank()) MetroText("+" + d.phone.removePrefix("+"), size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.metroPress(onClick = { copy(context, "+" + d.phone.removePrefix("+"), sensitive = true) }).testTag("tg:info:phone"))
        }
        val person = d.kind == TgChatKind.Private && d.userId != 0L && !d.bot && d.userId != s.store.meId() && com.metrowin.metrogram.call.Calls.available
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val each = Modifier.weight(1f)
            if (person) {
                RoundAction(Mark.Phone, stringResource(R.string.tg_call_voice), "tg:info:call", each) { com.metrowin.metrogram.call.Calls.place(context, d.userId, false) }
                RoundAction(Mark.Video, stringResource(R.string.tg_call_video), "tg:info:videocall", each) { com.metrowin.metrogram.call.Calls.place(context, d.userId, true) }
            }
            RoundAction(Mark.Search, stringResource(R.string.tg_g_find), "tg:info:quickfind", each, onFind)
            RoundAction(Mark.Speaker, stringResource(if (d.muteFor > 0) R.string.tg_g_unsilence else R.string.tg_g_silence), "tg:info:quickmute", each) { muting = true }
        }
        if (d.kind != TgChatKind.Private && d.kind != TgChatKind.Secret) com.metrowin.metrogram.call.GroupCallEntry(chatId)
        if (d.protectedContent) PageNote(stringResource(R.string.tg_g_protected), Modifier.testTag("tg:info:protected"))
        if (!d.rights.member && d.kind != TgChatKind.Private && d.kind != TgChatKind.Secret) {
            MetroButton(stringResource(R.string.tg_g_join), Modifier.fillMaxWidth().testTag("tg:info:join"), ButtonRole.Primary, mark = Mark.Add) { scope.launch { if (s.info.join(chatId)) refresh++ } }
        }

        InfoCard {
            // Notifications: silence for a time (the choice is Telegram's setting of this chat).
            PageNote(stringResource(R.string.tg_g_notifications), Modifier.padding(top = 6.dp))
            if (d.muteFor in 1..365 * 86_400) PageNote(stringResource(R.string.tg_g_muted_until, whenText(System.currentTimeMillis() + d.muteFor * 1000L)), Modifier.testTag("tg:info:mutedlabel"))
            if (muting) DialogFrame({ muting = false }, title = stringResource(R.string.tg_g_notifications)) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val choices = listOf(0) + TgMute.choices
            choices.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { sec ->
                        val on = if (sec == 0) d.muteFor <= 0 else sec == TgMute.FOREVER && d.muteFor > 365 * 86_400
                        Choice(stringResource(muteLabel(sec)), on, "tg:mute:$sec", Modifier.weight(1f).fillMaxHeight()) { scope.launch { muting = false; if (s.info.mute(chatId, sec)) refresh++ } }
                    }
                    repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
              }
            }

            // The alert of a pinned message of this chat (the choice of the chat; without one, the one of its kind).
            // Not keyed on the reload: the row would go and come back, and the page under it jump.
            var pinned by remember(chatId) { mutableStateOf<Boolean?>(null) }
            LaunchedEffect(chatId) { pinned = s.notify.pinnedAlerts(chatId) }
            pinned?.let { on -> Toggle(stringResource(R.string.tg_l14_pinned), on, "tg:info:pinnedalerts", Modifier.fillMaxWidth()) { pinned = !on; scope.launch { if (s.notify.setPinnedAlerts(chatId, !on) != null) pinned = on } } }
            MetroButton(stringResource(R.string.tg_l22_sound), Modifier.fillMaxWidth().testTag("tg:info:sound"), mark = Mark.Mic) { soundOpen = true }
            if (d.kind != TgChatKind.Secret) Toggle(stringResource(R.string.tg_l23_autotr), chatId in local.autoTranslate, "tg:info:autotr", Modifier.fillMaxWidth()) { s.store.local.autoTranslate(chatId, chatId !in local.autoTranslate) }

            if (d.kind == TgChatKind.Group && voiceSupported()) {
                Toggle(stringResource(R.string.tg_walkie), chatId in local.walkie, "tg:info:walkie", Modifier.fillMaxWidth()) { s.store.local.walkie(chatId, chatId !in local.walkie) }
                PageNote(stringResource(R.string.tg_walkie_note))
            }
        }
        if (d.kind != TgChatKind.Secret) MoreInfoRows(chatId, d.kind, s, onRoute)

        InfoCard {
            // What is kept on this phone only: a private note, labels, exceptions of notification, a time to read later; and the ways through the history.
            PageNote(stringResource(R.string.tg_o_section), Modifier.padding(top = 6.dp))
            var tools by remember { mutableStateOf(false) }
            MetroButton(stringResource(R.string.tg_cp_title), Modifier.fillMaxWidth().testTag("tg:info:tools"), mark = Mark.Bookmark) { tools = true }
            if (d.kind == TgChatKind.Channel) {
                var sheet by remember { mutableStateOf(false) }
                MetroButton(stringResource(R.string.tg_ch_title), Modifier.fillMaxWidth().testTag("tg:info:channel"), mark = Mark.Bookmark) { sheet = true }
                if (sheet) ChannelDialog(chatId, d.title, s, onGo = { s.store.jumpTo(it); onBack() }) { sheet = false }
            }
            if (tools) ChatPlusDialog(chatId, d.title, d.userId.takeIf { d.kind == TgChatKind.Private && !d.bot } ?: 0L, s, onGo = { s.store.jumpTo(it); onBack() }, onClose = { tools = false })
            local.notes[chatId]?.let { MetroText(it, Modifier.testTag("tg:info:note"), size = 16.sp, weight = FontWeight.Normal, maxLines = 6) }
            local.chatLabels[chatId].orEmpty().mapNotNull { id -> local.labels.firstOrNull { it.id == id } }.takeIf { it.isNotEmpty() }?.let { ls ->
                MetroText(ls.joinToString("  ") { "#" + it.name }, Modifier.testTag("tg:info:labels"), size = 14.sp, weight = FontWeight.SemiBold, color = labelColor(ls.first().color), maxLines = 2)
            }
            OrgButtons(chatId, d.title) { org = it }
            val mediaData by s.store.box.data.collectAsState()
            val fav = chatId in mediaData.favorites
            MetroButton(stringResource(if (fav) R.string.tg_m_fav_off else R.string.tg_m_fav_on), Modifier.fillMaxWidth().testTag("tg:info:fav"), if (fav) ButtonRole.Primary else ButtonRole.Normal, mark = Mark.Bookmark) { s.store.box.favorite(chatId, !fav) }
            MetroButton(stringResource(R.string.tg_o_timeline), Modifier.fillMaxWidth().testTag("tg:info:timeline"), mark = Mark.Calendar, onClick = onTimeline)
            MetroButton(stringResource(R.string.tg_o_find), Modifier.fillMaxWidth().testTag("tg:info:find"), mark = Mark.Search, onClick = onFind)
            MetroButton(stringResource(R.string.tg_l10_export_title), Modifier.fillMaxWidth().testTag("tg:info:export"), mark = Mark.File) { onRoute(TgRoute.Export(chatId)) }
        }
        if ((d.kind == TgChatKind.Group || d.kind == TgChatKind.Channel) && d.canSeeMembers && (d.kind == TgChatKind.Group || d.rights.role == TgRole.Owner || d.rights.role == TgRole.Admin)) {
            MetroButton(stringResource(R.string.tg_g_members), Modifier.fillMaxWidth().testTag("tg:info:members"), mark = Mark.Person, onClick = onMembers)
        }

        AdminTools(d, chatId, s, onRoute, onReport = { reportOpen = true }) { refresh++ }

        Shared()
        d.risk?.let { RiskCard(it) }
        if (d.kind == TgChatKind.Channel) {
            var similar by remember(chatId) { mutableStateOf<List<TgChatRow>?>(null) }
            MetroButton(stringResource(R.string.tg_l24_similar), Modifier.fillMaxWidth().testTag("tg:info:similar"), mark = Mark.Chat) { scope.launch { similar = if (similar == null) s.info.similar(chatId) else null } }
            similar?.let { RowsOf(it, "tg:similar", onOpen) }
        }
        if (d.userId != 0L && d.inCommon > 0) {
            MetroButton(stringResource(R.string.tg_g_commons, d.inCommon), Modifier.fillMaxWidth().testTag("tg:info:commons"), mark = Mark.Chat) {
                scope.launch { commons = if (commons == null) s.info.inCommon(d.userId) else null }
            }
            commons?.forEach { r ->
                Row(Modifier.fillMaxWidth().metroPress(onClick = { onOpen(r.id) }).padding(vertical = 6.dp).testTag("tg:common"), verticalAlignment = Alignment.CenterVertically) {
                    TgAvatar(r.title, 36.dp, face = r.face)
                    Box(Modifier.size(10.dp))
                    MetroText(r.title, size = 18.sp, maxLines = 1)
                }
            }
        }

        // Links of invitation: for who may invite.
        if (d.rights.canLinks && (d.kind == TgChatKind.Group || d.kind == TgChatKind.Channel)) {
            PageNote(stringResource(R.string.tg_g_invites), Modifier.padding(top = 6.dp))
            d.inviteLink?.let { l ->
                MetroText(l, size = 14.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:invite:primary"))
                MetroButton(stringResource(R.string.tg_g_copy_link), Modifier.fillMaxWidth().testTag("tg:invite:copy"), mark = com.metrowin.metrogram.ui.Mark.Link) { copy(context, l, sensitive = true) }
            }
            MetroButton(stringResource(R.string.tg_g_invite_new), Modifier.fillMaxWidth().testTag("tg:invite:new"), mark = Mark.Add) {
                scope.launch { s.info.createInvite(chatId)?.let { copy(context, it, sensitive = true); invites = s.info.invites(chatId) } }
            }
            MetroButton(stringResource(R.string.tg_a_link_new), Modifier.fillMaxWidth().testTag("tg:invite:newlimits"), mark = com.metrowin.metrogram.ui.Mark.Clock) { newLink = true }
            MetroButton(stringResource(R.string.tg_g_invite_list), Modifier.fillMaxWidth().testTag("tg:invite:list"), mark = Mark.Link) { scope.launch { invites = s.info.invites(chatId) } }
            MetroButton(stringResource(R.string.tg_l17_drop_revoked), Modifier.fillMaxWidth().testTag("tg:invite:droprevoked"), ButtonRole.Danger, mark = com.metrowin.metrogram.ui.Mark.Trash) { ask = Ask.DropRevoked }
            var qr by remember { mutableStateOf<String?>(null) }
            qr?.let { l -> DialogFrame({ qr = null }) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { QrCode(l, Modifier.fillMaxWidth().testTag("tg:invite:qrcode")); MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth()) { qr = null } } } }
            d.inviteLink?.let { l -> MetroButton(stringResource(R.string.tg_gk_qr), Modifier.fillMaxWidth().testTag("tg:invite:qr"), mark = com.metrowin.metrogram.ui.Mark.Qr) { qr = l } }
            // How many came in by each link, as bars.
            val most = invites?.maxOfOrNull { it.members } ?: 0
            invites?.forEach { i ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("tg:invite:item")) {
                    MetroText(i.link, size = 14.sp, weight = FontWeight.Normal, maxLines = 1)
                    inviteDetail(i).takeIf { it.isNotEmpty() }?.let { MetroText(it, Modifier.testTag("tg:invite:detail"), size = 12.sp, weight = FontWeight.Normal, color = LocalAccent.current) }
                    MetroText(if (i.revoked) stringResource(R.string.tg_g_revoked) else pluralStringResource(R.plurals.tg_g_members_n, i.members, i.members), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                    if (i.members > 0) Box(Modifier.fillMaxWidth(i.members.toFloat() / most.coerceAtLeast(1)).height(6.dp).background(LocalAccent.current, com.metrowin.metrogram.ui.controlShape(radius = 3.dp)).testTag("tg:invite:bar"))
                    if (!i.revoked) MetroButton(stringResource(R.string.tg_gk_qr), Modifier.fillMaxWidth(), mark = com.metrowin.metrogram.ui.Mark.Qr) { qr = i.link }
                    if (!i.revoked) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetroButton(stringResource(R.string.tg_g_copy), Modifier.weight(1f)) { copy(context, i.link, sensitive = true) }
                        MetroButton(stringResource(R.string.tg_g_revoke), Modifier.weight(1f).testTag("tg:invite:revoke"), ButtonRole.Danger) { revoking = i.link; ask = Ask.Revoke }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!i.revoked) MetroButton(stringResource(R.string.tg_l17_link_edit), Modifier.weight(1f).testTag("tg:invite:edit")) { editLink = i }
                        if (i.members > 0) MetroButton(stringResource(R.string.tg_l17_who), Modifier.weight(1f).testTag("tg:invite:who")) { whoLink = i.link }
                    }
                }
            }
        }

        if (d.kind == TgChatKind.Secret) SecretSection(chatId, s)
        BigInfo(chatId, d.kind, d.userId, d.bot, s, onOpen)
        if (d.forum) ForumViewToggle(chatId, s)
        if (d.bot) BotAppButton(chatId, d.userId, d.title, s)
        MoreChat(s, chatId)
        // The commands that change something: each asks first.
        Box(Modifier.size(6.dp))
        // A secret chat is made with a person (not a bot, not a group): it asks first, since it stays on this phone only.
        if (d.kind == TgChatKind.Private && d.userId != 0L && !d.bot && d.userId != s.store.meId()) MetroButton(stringResource(R.string.tg_l22_private), Modifier.fillMaxWidth().testTag("tg:info:private"), mark = Mark.Lock) { privateOpen = true }
        if (d.kind == TgChatKind.Private && d.userId != 0L && !d.bot) MetroButton(stringResource(R.string.tg_sc_start), Modifier.fillMaxWidth().testTag("tg:info:secret"), mark = Mark.Lock) { ask = Ask.Secret }
        if (d.userId != 0L) MetroButton(
            stringResource(if (d.blocked) R.string.tg_g_unblock else R.string.tg_g_block), Modifier.fillMaxWidth().testTag("tg:info:block"), if (d.blocked) ButtonRole.Normal else ButtonRole.Danger, mark = Mark.Close,
        ) { if (d.blocked) scope.launch { if (s.info.block(d.userId, false)) refresh++ } else ask = Ask.Block }
        MetroButton(stringResource(R.string.tg_g_clear), Modifier.fillMaxWidth().testTag("tg:info:clear"), ButtonRole.Danger, mark = Mark.Trash) { ask = Ask.Clear }
        // In a private chat Telegram lets the history go from both phones; in a group an administrator may delete what was written in a period.
        if (d.kind == TgChatKind.Private && s.store.chatOf(chatId)?.canBeDeletedForAllUsers == true) MetroButton(stringResource(R.string.tg_l11_clear_both), Modifier.fillMaxWidth().testTag("tg:info:clearboth"), ButtonRole.Danger, mark = Mark.Trash) { ask = Ask.ClearBoth }
        if (d.kind == TgChatKind.Group && !d.supergroup && d.rights.role == TgRole.Owner) MetroButton(stringResource(R.string.tg_l17_upgrade), Modifier.fillMaxWidth().testTag("tg:info:upgrade"), mark = Mark.ArrowIn) { ask = Ask.Upgrade }
        if (d.kind == TgChatKind.Group && !d.supergroup && d.rights.canDelete) MetroButton(stringResource(R.string.tg_l11_purge), Modifier.fillMaxWidth().testTag("tg:info:purge"), ButtonRole.Danger, mark = Mark.Trash) { purge = true }
        if (d.rights.member || d.kind == TgChatKind.Private || d.kind == TgChatKind.Secret) {
            MetroButton(
                stringResource(if (d.kind == TgChatKind.Private || d.kind == TgChatKind.Secret) R.string.tg_g_delete_chat else R.string.tg_g_leave), Modifier.fillMaxWidth().testTag("tg:info:leave"), ButtonRole.Danger, mark = Mark.ArrowOut,
            ) { ask = Ask.Leave }
        }
        PageNote(stringResource(R.string.tg_unofficial), Modifier.padding(top = 12.dp, bottom = 24.dp))
    }
    }

    OrgDialogs(org, s.store.local) { org = null }
    if (reportOpen) ReportDialog(chatId, emptyList(), s) { reportOpen = false }
    if (soundOpen) SoundDialog(chatId, s) { soundOpen = false }
    if (privateOpen && d != null) ContactPrivateDialog(d.userId, s) { privateOpen = false }
    if (purge) PurgeDialog(chatId, s) { purge = false }
    if (newLink) NewLinkDialog(chatId, s, { newLink = false }) { newLink = false; scope.launch { invites = s.info.invites(chatId) } }
    editLink?.let { l -> NewLinkDialog(chatId, s, { editLink = null }, edit = l) { editLink = null; scope.launch { invites = s.info.invites(chatId) } } }
    whoLink?.let { l -> LinkMembersDialog(chatId, l, s) { whoLink = null } }
    val shownAsk = ask
    if (shownAsk != null && d != null) {
        val close = { ask = null }
        when (shownAsk) {
            Ask.Clear -> ConfirmDialog(stringResource(R.string.tg_g_clear), stringResource(R.string.tg_g_clear_text), stringResource(R.string.tg_g_clear_me), "tg:ask", { close(); scope.launch { s.info.clear(chatId, false) } }, close)
            Ask.ClearBoth -> ConfirmDialog(stringResource(R.string.tg_l11_clear_both), stringResource(R.string.tg_l11_clear_both_text), stringResource(R.string.tg_l11_clear_both), "tg:ask", { close(); scope.launch { s.info.clear(chatId, true) } }, close)
            Ask.Leave -> ConfirmDialog(
                stringResource(R.string.tg_g_leave_title), stringResource(R.string.tg_g_leave_text), stringResource(R.string.tg_g_leave_yes), "tg:ask",
                { close(); scope.launch { if (s.info.leave(chatId)) onGone() } }, close,
            )
            Ask.Block -> ConfirmDialog(stringResource(R.string.tg_g_block), stringResource(R.string.tg_g_block_text), stringResource(R.string.tg_g_block), "tg:ask", { close(); scope.launch { if (s.info.block(d.userId, true)) refresh++ } }, close)
            Ask.Secret -> ConfirmDialog(
                stringResource(R.string.tg_sc_start_title), stringResource(R.string.tg_sc_start_text), stringResource(R.string.tg_sc_start_go), "tg:ask",
                { close(); scope.launch { s.secret.start(d.userId)?.let(onOpen) } }, close,
            )
            Ask.DropRevoked -> ConfirmDialog(stringResource(R.string.tg_l17_drop_revoked), stringResource(R.string.tg_l17_drop_revoked_text), stringResource(R.string.tg_l17_drop_revoked), "tg:ask", { close(); scope.launch { s.admin.deleteRevoked(chatId) } }, close)
            Ask.Upgrade -> ConfirmDialog(stringResource(R.string.tg_l17_upgrade), stringResource(R.string.tg_l17_upgrade_text), stringResource(R.string.tg_l17_upgrade), "tg:ask", { close(); scope.launch { s.groups.upgrade(chatId)?.let(onOpen) } }, close)
            Ask.Revoke -> ConfirmDialog(
                stringResource(R.string.tg_g_revoke), stringResource(R.string.tg_g_revoke_text), stringResource(R.string.tg_g_revoke), "tg:ask",
                { val l = revoking; close(); scope.launch { if (l != null && s.info.revokeInvite(chatId, l)) invites = s.info.invites(chatId) } }, close,
            )
        }
    }
}

/** A box that keeps together what belongs together. */
@Composable
private fun InfoCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)

/** A round button with its name under it, as the ones of the bar at the bottom but larger. */
@Composable
private fun RoundAction(mark: Mark, label: String, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.metroPress(onClick = onClick).testTag(tag), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(52.dp).background(LocalAccent.current, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) { MarkIcon(mark, 24.dp, color = onAccent()) }
        MetroText(label, size = 12.sp, weight = FontWeight.Normal, maxLines = 1)
    }
}

/** An empty list: a big faint sign and what there is not. */
@Composable
internal fun EmptyNote(mark: Mark, text: String, modifier: Modifier = Modifier) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MarkIcon(mark, 72.dp, color = LocalAccent.current.copy(alpha = 0.55f))
        PageNote(text, modifier)
    }
}
