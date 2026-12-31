package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.NotifyIds
import com.metrowin.metrogram.ui.AppBar
import com.metrowin.metrogram.ui.AppBarItem
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import com.metrowin.metrogram.ui.scrollIndicator
import com.metrowin.metrogram.ui.whenText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ROW_GAP = 8.dp

/** A small line of words to choose from. */
@Composable
internal fun Words(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) { content() }
}

@Composable
private fun Act(label: Int, tag: String, role: ButtonRole = ButtonRole.Normal, onClick: () -> Unit) =
    MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag(tag), role, onClick = onClick)

/** The topics of a forum: a tap chooses one and the conversation shows only its messages (and sends to it). The title opens the information of the group. */
@Composable
internal fun TgTopicsPage(chatId: Long, s: TgSession, onPick: (Long) -> Unit, onInfo: () -> Unit, onOpenTopic: (Long, Long) -> Unit = { _, t -> onPick(t) }) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val local by s.store.local.data.collectAsState()
    val view = local.topicView
    var pages by remember(chatId) { mutableStateOf<List<TgTopicRow>?>(null) }
    var cursor by remember(chatId) { mutableStateOf<org.drinkless.tdlib.TdApi.ForumTopics?>(null) }
    var emojis by remember(chatId) { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var reload by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<TgTopicRow?>(null) }
    var naming by remember { mutableStateOf(false) }
    var filter by rememberSaveable(chatId) { mutableIntStateOf(0) }
    var searching by rememberSaveable(chatId) { mutableStateOf(false) }
    var query by rememberSaveable(chatId) { mutableStateOf("") }
    var chosen by remember(chatId) { mutableStateOf<Set<Int>?>(null) }
    var archivedOpen by rememberSaveable(chatId) { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<List<TgTopicRow>?>(null) }
    val title = s.store.chatOf(chatId)?.title.orEmpty()
    val manage = s.store.rightsIn(chatId).canTopics
    val canNew = s.organize.canCreateTopic(chatId)
    // The topics are asked again when the forum says something changed (a message came, a topic was read).
    val tick by s.store.topicsTick.collectAsState()
    LaunchedEffect(chatId, reload, tick, query) {
        val (rows, next) = s.store.topicsPage(chatId, query.trim(), null)
        // Pages already brought below the first stay: a change in the forum must not take them away.
        val kept = if (query.isBlank()) pages.orEmpty().drop(100).filter { old -> rows.none { it.id == old.id } } else emptyList()
        pages = rows + kept
        if (kept.isEmpty()) cursor = next
        if (query.isBlank()) s.store.countTopics(chatId, rows)
    }
    LaunchedEffect(pages) {
        val missing = pages.orEmpty().map { it.iconId }.filter { it != 0L && it !in emojis }.distinct()
        if (missing.isNotEmpty()) emojis = emojis + s.store.topicEmojis(missing)
    }
    fun pref(t: TgTopicRow) = local.topics[topicKey(chatId, t.id.toLong())] ?: TgTopicPref()
    val all = sortedTopics(pages.orEmpty(), view.sort)
    val shown = all.filter { filter == 0 || (filter == 1 && it.unread > 0) || (filter == 2 && it.mentions > 0) || (filter == 3 && (it.custom || pref(it).let { p -> p.sound != 0 || p.vibration != 0 || p.vip || p.keywords.isNotEmpty() })) }
    val (away, here) = shown.partition { pref(it).hidden }
    val (closed, open) = here.partition { it.closed && !it.pinned }
    fun act(block: suspend () -> Unit) { scope.launch { block(); reload++ } }
    val pull = remember {
        object : NestedScrollConnection {
            var drawn = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (source == NestedScrollSource.UserInput && available.y > 0) drawn += available.y; return Offset.Zero }
            override suspend fun onPreFling(available: Velocity): Velocity { if (drawn > 220f) reload++; drawn = 0f; return Velocity.Zero }
        }
    }

    @Composable
    fun Line(t: TgTopicRow) {
        val selected = chosen?.contains(t.id) == true
        TopicLine(
            chatId, t, s, emojis[t.iconId], pref(t), query, selected,
            onClick = { val c = chosen; if (c == null) onPick(t.id.toLong()) else chosen = if (selected) c - t.id else c + t.id },
            onLong = { if (chosen == null) menu = t },
            onRead = { act { s.store.readTopics(chatId, listOf(t)) } },
            onMute = { act { s.store.topicNotify(chatId, t.id, if (t.muted) 0 else TgMute.FOREVER) } },
            onMove = { up -> act { s.organize.movePinned(chatId, pages.orEmpty(), t.id, up) } },
            draggable = t.pinned && manage && chosen == null && view.sort == 0,
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().metroPress(onClick = onInfo).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp).testTag("tg:topics:titlebar")) {
                MetroText(title.lowercase(), size = 36.sp, maxLines = 1, modifier = Modifier.testTag("tg:topics:title"))
                MetroText(stringResource(R.string.tg_g_topics), size = 14.sp, weight = FontWeight.Normal, color = LocalAccent.current)
            }
            NoticeLine(s.store, Modifier.padding(horizontal = 24.dp))
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                if (searching) MetroTextField(query, { query = it.take(64) }, stringResource(R.string.tg_tp_search), Modifier.fillMaxWidth().testTag("tg:topics:search"))
                Words {
                    listOf(R.string.tg_tp_all, R.string.tg_tp_unread, R.string.tg_tp_mentions, R.string.tg_tp_custom).forEachIndexed { i, label -> Toggle(stringResource(label), filter == i, "tg:topics:filter:$i") { filter = i } }
                    Toggle(stringResource(listOf(R.string.tg_tp_by_activity, R.string.tg_tp_by_name, R.string.tg_tp_by_unread)[view.sort.coerceIn(0, 2)]), false, "tg:topics:sort") { s.store.local.topicView { it.copy(sort = (it.sort + 1) % 3) } }
                    Toggle(stringResource(R.string.tg_tp_tiles), view.tiles, "tg:topics:tiles") { s.store.local.topicView { it.copy(tiles = !it.tiles) } }
                    Toggle(stringResource(R.string.tg_tp_badge_topics), view.badgeByTopics, "tg:topics:badge") { s.store.local.topicView { it.copy(badgeByTopics = !it.badgeByTopics) }; reload++ }
                    if (s.extra.viewsAsTopics(chatId)) Toggle(stringResource(R.string.tg_tp_one_chat), false, "tg:topics:onechat") { scope.launch { if (s.extra.setViewAsTopics(chatId, false) == null) com.metrowin.metrogram.notify.TgOpen.go(chatId, 0) } }
                    if (s.store.rightsIn(chatId).role.let { it == TgRole.Admin || it == TgRole.Owner }) {
                        var members by remember(chatId, reload) { mutableStateOf(s.store.chatOf(chatId)?.permissions?.canCreateTopics == true) }
                        Toggle(stringResource(R.string.tg_tp_members_create), members, "tg:topics:perm") { scope.launch { if (s.store.setMembersCreateTopics(chatId, !members)) members = !members } }
                    }
                }
            }
            val state = rememberLazyListState()
            LazyColumn(Modifier.weight(1f).nestedScroll(pull).padding(horizontal = 24.dp).scrollIndicator(state).testTag("tg:topics"), state = state) {
                if (pages == null) items(6) { Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(44.dp).background(LocalMetroColors.current.subtle.copy(alpha = 0.15f)).testTag("tg:topics:skeleton")) }
                else if (shown.isEmpty()) item {
                    PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:topics:empty"))
                    if (canNew && all.isEmpty()) Act(R.string.tg_tp_first, "tg:topics:first") { naming = true }
                }
                if (view.tiles) items(open.chunked(3), key = { "r" + it.first().id }) { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { t -> TopicTile(t.name, t.color, emojis[t.iconId], t.unread, Modifier.weight(1f).testTag("tg:topic"), { menu = t }) { onPick(t.id.toLong()) } }
                        repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                    }
                } else {
                    val pins = open.count { it.pinned }
                    items(open.take(pins), key = { it.id }) { Line(it) }
                    if (pins > 0 && pins < open.size) item(key = "sep") { Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(2.dp).background(LocalAccent.current.copy(alpha = 0.4f), controlShape(radius = 8.dp))) }
                    items(open.drop(pins), key = { it.id }) { Line(it) }
                }
                if (closed.isNotEmpty()) {
                    item(key = "closed") { Toggle(stringResource(R.string.tg_tp_closed_n, closed.size), !view.closedFolded, "tg:topics:closed", Modifier.fillMaxWidth().padding(vertical = 4.dp)) { s.store.local.topicView { it.copy(closedFolded = !it.closedFolded) } } }
                    if (!view.closedFolded) items(closed, key = { it.id }) { Line(it) }
                }
                if (away.isNotEmpty()) {
                    item(key = "away") { Toggle(stringResource(R.string.tg_tp_archived_n, away.size), archivedOpen, "tg:topics:archived", Modifier.fillMaxWidth().padding(vertical = 4.dp)) { archivedOpen = !archivedOpen } }
                    if (archivedOpen) items(away, key = { it.id }) { Line(it) }
                }
                // The end of the list coming into view brings the next page.
                cursor?.let { at -> item(key = "more") { LaunchedEffect(at) { val (rows, next) = s.store.topicsPage(chatId, query.trim(), at); pages = pages.orEmpty() + rows.filter { r -> pages.orEmpty().none { it.id == r.id } }; cursor = next }; Box(Modifier.height(32.dp)) } }
            }
            val c = chosen
            if (c != null) {
                val picked = all.filter { it.id in c }
                Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
                    Words {
                        Toggle(stringResource(R.string.tg_tp_done_n, c.size), true, "tg:topics:sel:done") { chosen = null }
                        Toggle(stringResource(R.string.tg_tp_read), false, "tg:topics:sel:read") { chosen = null; act { s.store.readTopics(chatId, picked) } }
                        Toggle(stringResource(R.string.tg_o_topic_mute), false, "tg:topics:sel:mute") { chosen = null; act { picked.forEach { s.store.topicNotify(chatId, it.id, TgMute.FOREVER) } } }
                        Toggle(stringResource(R.string.tg_tp_archive), false, "tg:topics:sel:archive") { picked.forEach { t -> s.store.local.editTopic(chatId, t.id.toLong()) { p -> p.copy(hidden = !p.hidden) } }; chosen = null }
                        if (manage) {
                            Toggle(stringResource(R.string.tg_o_topic_close), false, "tg:topics:sel:close") { chosen = null; act { picked.filter { !it.closed }.forEach { s.organize.closeTopic(chatId, it.id, true) } } }
                            Toggle(stringResource(R.string.tg_o_topic_reopen), false, "tg:topics:sel:open") { chosen = null; act { picked.filter { it.closed }.forEach { s.organize.closeTopic(chatId, it.id, false) } } }
                            Toggle(stringResource(R.string.tg_l17_topic_delete), false, "tg:topics:sel:delete") { deleting = picked.filter { !it.general } }
                        }
                    }
                }
            } else AppBar(
                listOfNotNull(
                    if (canNew) AppBarItem(Mark.Add, stringResource(R.string.tg_o_topic_new)) { naming = true } else null,
                    AppBarItem(Mark.Search, stringResource(R.string.tg_tp_search)) { searching = !searching; if (!searching) query = "" },
                    AppBarItem(Mark.Checks, stringResource(R.string.tg_tp_read_all)) { act { s.store.readTopics(chatId, pages.orEmpty()) } },
                    AppBarItem(Mark.Heart, stringResource(R.string.tg_tp_favorites)) { favorites = true },
                ),
            )
        }
        menu?.let { t ->
            DialogFrame({ menu = null }, title = t.name) {
                Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                    Act(R.string.tg_tp_select, "tg:topic:select") { menu = null; chosen = setOf(t.id) }
                    TopicActions(chatId, t, pages.orEmpty(), s, onDone = { menu = null; reload++ })
                }
            }
        }
    }
    if (naming) TopicName(chatId, 0, "", s, onClose = { naming = false }) { reload++ }
    if (favorites) FavoriteTopics(s, onClose = { favorites = false }, onOpen = { c, t -> favorites = false; onOpenTopic(c, t) })
    deleting?.let { list ->
        ConfirmDialog(
            stringResource(R.string.tg_l17_topic_delete), res.getString(R.string.tg_tp_delete_n, list.size), stringResource(R.string.tg_l17_topic_delete), "tg:ask",
            { deleting = null; chosen = null; act { list.forEach { s.organize.deleteTopic(chatId, it.id) } } }, { deleting = null },
        )
    }
}

/** The square of a topic: its colour, its emoji or first letter. */
@Composable
internal fun TopicSquare(name: String, color: Int, emoji: String?, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val fill = if (color != 0) Color(0xFF000000.toInt() or color) else MetroAccents[Math.floorMod(name.hashCode(), MetroAccents.size)]
    Box(modifier.size(size).background(fill), contentAlignment = Alignment.Center) {
        MetroText(emoji?.takeIf { it.isNotEmpty() } ?: name.take(1).uppercase(), size = (size.value * 0.45f).sp, weight = FontWeight.SemiBold, color = Color.Black, maxLines = 1)
    }
}

@Composable
private fun TopicTile(name: String, color: Int, emoji: String?, unread: Int, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val fill = if (color != 0) Color(0xFF000000.toInt() or color) else MetroAccents[Math.floorMod(name.hashCode(), MetroAccents.size)]
    Box(modifier.aspectRatio(1f).background(fill).metroPress(onClick = onClick, onLongClick = onLong).padding(8.dp)) {
        MetroText(emoji.orEmpty(), size = 28.sp, color = Color.Black, maxLines = 1)
        if (unread > 0) MetroText("$unread", Modifier.align(Alignment.TopEnd), size = 22.sp, color = Color.Black, maxLines = 1)
        MetroText(name, Modifier.align(Alignment.BottomStart), size = 14.sp, weight = FontWeight.SemiBold, color = Color.Black, maxLines = 2)
    }
}

/** One topic of the list. A swipe to the right marks it read, to the left silences it or lets it sound; a pinned one is moved by its handle. */
@Composable
private fun TopicLine(
    chatId: Long, t: TgTopicRow, s: TgSession, emoji: String?, pref: TgTopicPref, query: String, selected: Boolean,
    onClick: () -> Unit, onLong: () -> Unit, onRead: () -> Unit, onMute: () -> Unit, onMove: (Boolean) -> Unit, draggable: Boolean,
) {
    var drag by remember(t.id) { mutableFloatStateOf(0f) }
    var lift by remember(t.id) { mutableFloatStateOf(0f) }
    val read by rememberUpdatedState(onRead)
    val mute by rememberUpdatedState(onMute)
    val move by rememberUpdatedState(onMove)
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val tick by s.store.topicsTick.collectAsState()
    val typing = remember(tick, t.id) { s.store.topicTyping(chatId, t.id.toLong()) }
    Row(
        Modifier.fillMaxWidth().offset { IntOffset(drag.roundToInt(), lift.roundToInt()) }
            .pointerInput(t.id) {
                detectHorizontalDragGestures(
                    onDragEnd = { if (drag > 72.dp.toPx()) read() else if (drag < -72.dp.toPx()) mute(); drag = 0f },
                    onDragCancel = { drag = 0f },
                ) { change, x -> change.consume(); drag = (drag + x).coerceIn(-120.dp.toPx(), 120.dp.toPx()) }
            }
            .background(if (selected) accent.copy(alpha = 0.3f) else Color.Transparent)
            .metroPress(onClick = onClick, onLongClick = onLong).padding(vertical = 8.dp).testTag("tg:topic"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TopicSquare(t.name, t.color, emoji, 44.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            MetroText(t.name, size = 20.sp, weight = if (t.unread > 0) FontWeight.SemiBold else FontWeight.Light, maxLines = 1, highlight = query.trim())
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.outgoing && t.draft.isEmpty() && !typing) MarkIcon(if (t.read) Mark.Checks else Mark.Check, 12.dp, Modifier.padding(end = 4.dp).testTag("tg:topic:ticks"), accent)
                t.mini?.takeIf { t.draft.isEmpty() && !typing }?.let { rememberMini(it) }?.let { Image(it, null, Modifier.padding(end = 4.dp).size(18.dp)) }
                val preview = t.preview?.let { lineOf(it.kind, it.text) }.orEmpty()
                val line = when {
                    typing -> stringResource(R.string.tg_tp_typing)
                    t.draft.isNotEmpty() -> stringResource(R.string.tg_tp_draft, t.draft)
                    t.sender != null -> "${t.sender}: $preview"
                    else -> preview
                }
                MetroText(line, size = 14.sp, weight = FontWeight.Normal, color = if (typing) accent else if (t.draft.isNotEmpty()) Color(0xFFE51400) else colors.subtle, maxLines = 1)
            }
            if (pref.labels.isNotEmpty()) MetroText(pref.labels.joinToString(" · "), size = 12.sp, weight = FontWeight.SemiBold, color = accent, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 6.dp)) {
            if (t.date > 0) MetroText(whenText(t.date * 1000L), size = 11.sp, weight = FontWeight.Normal, color = colors.subtle, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (pref.favorite) MarkIcon(Mark.Heart, 14.dp, Modifier, accent)
                if (t.muted) MarkIcon(Mark.Moon, 14.dp, Modifier.testTag("tg:topic:muted"), colors.subtle)
                else if (t.custom) MarkIcon(Mark.Speaker, 14.dp, Modifier, colors.subtle)
                if (t.closed) MarkIcon(Mark.Lock, 14.dp, Modifier, colors.subtle)
                if (t.mentions > 0) MetroText("@${t.mentions}", size = 13.sp, weight = FontWeight.SemiBold, color = accent, maxLines = 1)
                if (t.reactions > 0) MetroText("♥${t.reactions}", size = 13.sp, weight = FontWeight.SemiBold, color = accent, maxLines = 1)
                if (t.unread > 0) Badge(t.unread, t.muted)
            }
        }
        if (draggable) Box(
            Modifier.size(40.dp).pointerInput(t.id) {
                detectDragGestures(
                    onDragEnd = { if (kotlin.math.abs(lift) > 30.dp.toPx()) move(lift < 0); lift = 0f }, onDragCancel = { lift = 0f },
                ) { change, by -> change.consume(); lift += by.y }
            }.testTag("tg:topic:handle"),
            contentAlignment = Alignment.Center,
        ) { MetroText("≡", size = 24.sp, color = colors.subtle) }
    }
}

/** Everything that can be done to one topic: the long touch of the list and the command of the open topic show the same. */
@Composable
internal fun TopicActions(chatId: Long, t: TgTopicRow, all: List<TgTopicRow>, s: TgSession, onDone: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    val manage = s.store.rightsIn(chatId).canTopics
    val local by s.store.local.data.collectAsState()
    val pref = local.topics[topicKey(chatId, t.id.toLong())] ?: TgTopicPref()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Int?>(null) }
    var writing by remember { mutableStateOf<Int?>(null) }
    var later by remember { mutableStateOf(false) }
    val forum = s.store.chatOf(chatId)?.title.orEmpty()
    fun edit(f: (TgTopicPref) -> TgTopicPref) { s.store.local.editTopic(chatId, t.id.toLong()) { f(it).copy(name = t.name, forum = forum, color = t.color) } }
    fun act(block: suspend () -> Unit) { scope.launch { block(); onDone() } }
    if (t.unread > 0 || t.mentions > 0 || t.reactions > 0) Act(R.string.tg_tp_read, "tg:topic:read") { act { s.store.readTopics(chatId, listOf(t)) } }
    Act(if (t.muted) R.string.tg_g_mute_off else R.string.tg_o_topic_mute, "tg:topic:mute") { act { s.store.topicNotify(chatId, t.id, if (t.muted) 0 else TgMute.FOREVER) } }
    Words {
        listOf(R.string.tg_tp_1h to 3600, R.string.tg_tp_8h to 8 * 3600, R.string.tg_tp_2d to 2 * 86400).forEach { (label, secs) -> Toggle(stringResource(label), false, "tg:topic:mute:$secs") { act { s.store.topicNotify(chatId, t.id, secs) } } }
        Toggle(stringResource(R.string.tg_tp_only_mentions), t.mentionsOnly, "tg:topic:mentions") { act { s.store.topicNotify(chatId, t.id, TgMute.FOREVER, mentionsOnly = !t.mentionsOnly) } }
        if (t.custom) Toggle(stringResource(R.string.tg_tp_reset), false, "tg:topic:reset") { act { s.store.topicNotify(chatId, t.id, null) } }
    }
    val three = listOf(R.string.tg_tp_as_group, R.string.tg_l7_on, R.string.tg_l7_off)
    Words {
        Toggle(stringResource(R.string.tg_tp_sound) + ": " + stringResource(three[pref.sound]), pref.sound != 0, "tg:topic:sound") { edit { it.copy(sound = (it.sound + 1) % 3) } }
        Toggle(stringResource(R.string.tg_tp_vibration) + ": " + stringResource(three[pref.vibration]), pref.vibration != 0, "tg:topic:vibration") { edit { it.copy(vibration = (it.vibration + 1) % 3) } }
        Toggle(stringResource(R.string.tg_tp_vip), pref.vip, "tg:topic:vip") { edit { it.copy(vip = !it.vip) } }
        Toggle(stringResource(R.string.tg_tp_silent), pref.silent, "tg:topic:silent") { edit { it.copy(silent = !it.silent) } }
    }
    Words {
        Toggle(stringResource(R.string.tg_tp_favorite), pref.favorite, "tg:topic:favorite") { edit { it.copy(favorite = !it.favorite) } }
        Toggle(stringResource(R.string.tg_tp_archive), pref.hidden, "tg:topic:archive") { edit { it.copy(hidden = !it.hidden) } }
        Toggle(stringResource(R.string.tg_tp_note), pref.note.isNotEmpty(), "tg:topic:note") { writing = 0 }
        Toggle(stringResource(R.string.tg_tp_labels), pref.labels.isNotEmpty(), "tg:topic:labels") { writing = 1 }
        Toggle(stringResource(R.string.tg_tp_keywords), pref.keywords.isNotEmpty(), "tg:topic:keywords") { writing = 2 }
        Toggle(stringResource(R.string.tg_tp_remind), later, "tg:topic:remind") { later = !later }
    }
    if (pref.note.isNotEmpty()) PageNote(pref.note)
    if (later) Words {
        listOf(R.string.tg_tp_1h to 3600L, R.string.tg_tp_8h to 8 * 3600L, R.string.tg_tp_2d to 2 * 86400L).forEach { (label, secs) ->
            Toggle(stringResource(label), false, "tg:topic:remind:$secs") { com.metrowin.metrogram.notify.TgReminders.schedule(context, s.store.local.readLater(chatId, t.lastId, System.currentTimeMillis() + secs * 1000, "$forum › ${t.name}")); later = false; MetroToast.show(context, R.string.tg_saved) }
        }
    }
    Words {
        Toggle(stringResource(R.string.tg_tp_copy_link), false, "tg:topic:link") { scope.launch { s.store.topicLink(chatId, t.id)?.let { copy(context, it); MetroToast.show(context, R.string.tg_saved) } } }
        Toggle(stringResource(R.string.tg_tp_share), false, "tg:topic:share") { scope.launch { s.store.topicLink(chatId, t.id)?.let { shareText(context, it) } } }
        Toggle(stringResource(R.string.tg_tp_shortcut), false, "tg:topic:shortcut") { pinTopicShortcut(context, chatId, t.id.toLong(), t.name, t.color) }
    }
    if (manage) {
        Act(R.string.tg_o_topic_rename, "tg:topic:rename") { renaming = true }
        Act(if (t.closed) R.string.tg_o_topic_reopen else R.string.tg_o_topic_close, "tg:topic:close") { act { s.organize.closeTopic(chatId, t.id, !t.closed) } }
        Act(if (t.pinned) R.string.tg_l17_unpin else R.string.tg_l17_pin, "tg:topic:pin") { act { s.organize.pinTopic(chatId, t.id, !t.pinned) } }
        if (t.pinned) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            MetroButton(stringResource(R.string.tg_l17_up), Modifier.weight(1f).testTag("tg:topic:up")) { act { s.organize.movePinned(chatId, all, t.id, true) } }
            MetroButton(stringResource(R.string.tg_l17_down), Modifier.weight(1f).testTag("tg:topic:down")) { act { s.organize.movePinned(chatId, all, t.id, false) } }
        }
        if (t.general) Act(if (t.hidden) R.string.tg_l25_general_show else R.string.tg_l25_general_hide, "tg:topic:hide") { act { s.organize.hideGeneral(chatId, !t.hidden) } }
        else Act(R.string.tg_l17_topic_delete, "tg:topic:delete", ButtonRole.Danger) { scope.launch { deleting = s.store.topicCount(chatId, t.id) } }
    }
    if (renaming) TopicName(chatId, t.id, t.name, s, onClose = { renaming = false }, onDone = onDone)
    deleting?.let { n ->
        ConfirmDialog(stringResource(R.string.tg_l17_topic_delete), res.getString(R.string.tg_l17_topic_delete_text, t.name) + "\n" + res.getString(R.string.tg_tp_messages_n, n), stringResource(R.string.tg_l17_topic_delete), "tg:ask",
            { deleting = null; act { if (s.organize.deleteTopic(chatId, t.id)) s.store.local.editTopic(chatId, t.id.toLong()) { TgTopicPref() } } }, { deleting = null })
    }
    writing?.let { what ->
        var words by remember { mutableStateOf(when (what) { 0 -> pref.note; 1 -> pref.labels.joinToString(", "); else -> pref.keywords.joinToString(", ") }) }
        DialogFrame({ writing = null }, title = stringResource(listOf(R.string.tg_tp_note, R.string.tg_tp_labels, R.string.tg_tp_keywords)[what])) {
            Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
                MetroTextField(words, { words = it.take(1000) }, "", Modifier.fillMaxWidth().testTag("tg:topic:words"), singleLine = what != 0, capital = KeyboardCapitalization.Sentences)
                if (what != 0) PageNote(stringResource(R.string.tg_tp_commas))
                Act(R.string.tg_o_save, "tg:topic:words:save", ButtonRole.Primary) {
                    val list = words.split(',').map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(20)
                    edit { when (what) { 0 -> it.copy(note = words.trim()); 1 -> it.copy(labels = list); else -> it.copy(keywords = list) } }
                    writing = null
                }
            }
        }
    }
}

/** The name, colour and icon of a topic being made (id 0) or changed. */
@Composable
internal fun TopicName(chatId: Long, id: Int, start: String, s: TgSession, onClose: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(start) }
    var color by remember { mutableIntStateOf(TgOrganize.TOPIC_COLOR) }
    var icon by remember { mutableStateOf<Long?>(null) }
    var icons by remember { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
    var first by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { icons = s.store.defaultTopicIcons() }
    DialogFrame(onClose, title = stringResource(if (id == 0) R.string.tg_o_topic_new else R.string.tg_o_topic_rename)) {
        Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            MetroTextField(name, { name = it.take(128) }, stringResource(R.string.tg_o_topic_name), Modifier.testTag("tg:topic:name"), capital = KeyboardCapitalization.Words)
            // The colour is for a new topic only (Telegram does not change it afterwards).
            if (id == 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TgOrganize.TOPIC_COLORS.forEach { c -> Box(Modifier.weight(1f).height(36.dp).background(Color(0xFF000000.toInt() or c)).border(if (c == color) 3.dp else 0.dp, LocalMetroColors.current.foreground).metroPress(onClick = { color = c }).testTag("tg:topic:color:${c.toString(16)}")) }
            }
            if (icons.isNotEmpty()) Words {
                icons.forEach { (e, glyph) -> Box(Modifier.size(44.dp).border(if (icon == e) 3.dp else 0.dp, LocalMetroColors.current.foreground).metroPress(onClick = { icon = if (icon == e) null else e }).testTag("tg:topic:icon"), contentAlignment = Alignment.Center) { MetroText(glyph, size = 24.sp) } }
            }
            if (id == 0) MetroTextField(first, { first = it.take(4000) }, stringResource(R.string.tg_tp_first_message), Modifier.testTag("tg:topic:firstmessage"), singleLine = false, capital = KeyboardCapitalization.Sentences)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_o_save), Modifier.weight(1f).testTag("tg:topic:save"), ButtonRole.Primary) {
                    onClose()
                    scope.launch { if (s.store.saveTopic(chatId, id, name, color, icon, first)) onDone() }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:topic:no"), onClick = onClose)
            }
        }
    }
}

/** The favorite topics of every forum, as tiles. */
@Composable
internal fun FavoriteTopics(s: TgSession, onClose: () -> Unit, onOpen: (Long, Long) -> Unit) {
    val local by s.store.local.data.collectAsState()
    val list = local.topics.entries.filter { it.value.favorite }.mapNotNull { (k, v) -> topicOfKey(k)?.let { it to v } }.sortedBy { it.second.forum + it.second.name }
    DialogFrame(onClose, title = stringResource(R.string.tg_tp_favorites)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (list.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing))
            list.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { (at, p) -> TopicTile(p.name + "\n" + p.forum, p.color, null, 0, Modifier.weight(1f).testTag("tg:fav:topic"), {}) { onOpen(at.first, at.second) } }
                    repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            val recent = local.topics.entries.filter { it.value.lastVisit > 0 && it.value.name.isNotBlank() }.sortedByDescending { it.value.lastVisit }.take(9).mapNotNull { (k, v) -> topicOfKey(k)?.let { it to v } }
            if (recent.isNotEmpty()) PageNote(stringResource(R.string.tg_gk_recent), Modifier.padding(top = 8.dp))
            recent.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { (at, p) -> TopicTile(p.name + "\n" + p.forum, p.color, null, 0, Modifier.weight(1f).testTag("tg:recent:topic"), {}) { onOpen(at.first, at.second) } }
                    repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** An icon on the home screen of the phone that opens this topic. */
internal fun pinTopicShortcut(context: Context, chatId: Long, topic: Long, name: String, color: Int) {
    val size = 108
    val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(bitmap).apply {
        drawColor(0xFF000000.toInt() or (if (color != 0) color else TgOrganize.TOPIC_COLOR))
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f; textAlign = android.graphics.Paint.Align.CENTER; this.color = android.graphics.Color.BLACK }
        drawText(name.take(1).uppercase(), size / 2f, size / 2f + 17f, paint)
    }
    val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(context, "topic:$chatId:$topic").setShortLabel(name.take(24))
        .setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(bitmap))
        .setIntent(Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).putExtra(NotifyIds.EXTRA_CHAT, chatId).putExtra(NotifyIds.EXTRA_TOPIC, topic)).build()
    androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(context, info, null)
}

/** The topics of a forum as they are now, for what stands around an open one. */
@Composable
internal fun rememberTopics(chatId: Long, store: TgStore, on: Boolean): List<TgTopicRow> {
    val tick by store.topicsTick.collectAsState()
    var rows by remember(chatId) { mutableStateOf<List<TgTopicRow>>(emptyList()) }
    LaunchedEffect(chatId, on, tick) { if (on) rows = sortedTopics(store.topics(chatId), store.local.data.value.topicView.sort) }
    return rows
}

/** The topic before or after [current] in the list, or null at an end. */
fun nextTopic(rows: List<TgTopicRow>, current: Long, step: Int): Long? {
    val i = rows.indexOfFirst { it.id.toLong() == current }
    return if (i < 0) null else rows.getOrNull(i + step)?.id?.toLong()
}

/** The first other topic with something unread, after [current] and then from the top. */
fun nextUnreadTopic(rows: List<TgTopicRow>, current: Long): Long? {
    val i = rows.indexOfFirst { it.id.toLong() == current }
    return (rows.drop(i + 1) + rows.take(i.coerceAtLeast(0))).firstOrNull { it.unread > 0 && it.id.toLong() != current }?.id?.toLong()
}

/** Under the title of an open topic: its closed state, the other topics, the next one with unread, everything about this one. */
@Composable
internal fun TopicBar(chatId: Long, topic: Long, rows: List<TgTopicRow>, s: TgSession, since: Long, bubbles: List<TgBubble>, onReport: () -> Unit) {
    val scope = rememberCoroutineScope()
    var panel by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val here = rows.firstOrNull { it.id.toLong() == topic } ?: return
    val next = nextUnreadTopic(rows, topic)
    val local by s.store.local.data.collectAsState()
    val pref = local.topics[topicKey(chatId, topic)] ?: TgTopicPref()
    fun go(to: Long) { com.metrowin.metrogram.notify.TgOpen.go(chatId, to) }
    Column(Modifier.padding(horizontal = 24.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (here.closed) {
            MetroText(stringResource(R.string.tg_tp_closed_here), Modifier.testTag("tg:topic:closedbar"), size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            if (s.store.rightsIn(chatId).canTopics) Toggle(stringResource(R.string.tg_o_topic_reopen), false, "tg:topic:reopenbar") { scope.launch { s.organize.closeTopic(chatId, here.id, false) } }
        }
        Words {
            Toggle(stringResource(R.string.tg_g_topics), false, "tg:topic:panel") { panel = true }
            if (next != null) Toggle(stringResource(R.string.tg_tp_next_unread), false, "tg:topic:next") { go(next) }
            Toggle(stringResource(R.string.tg_tp_menu), false, "tg:topic:menu") { menu = true }
        }
    }
    if (panel) DialogFrame({ panel = false }, title = stringResource(R.string.tg_g_topics)) {
        Column(Modifier.testTag("tg:topic:side")) {
            rows.forEach { t ->
                Row(Modifier.fillMaxWidth().metroPress(onClick = { panel = false; go(t.id.toLong()) }).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TopicSquare(t.name, t.color, null, 32.dp)
                    MetroText(t.name, Modifier.weight(1f).padding(start = 10.dp), size = 18.sp, weight = if (t.id.toLong() == topic) FontWeight.SemiBold else FontWeight.Light, maxLines = 1)
                    if (t.unread > 0) Badge(t.unread, t.muted)
                }
            }
        }
    }
    if (menu) DialogFrame({ menu = false }, title = here.name) {
        Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            TopicSummary(bubbles, since)
            fun edit(f: (TgTopicPref) -> TgTopicPref) { s.store.local.editTopic(chatId, topic) { f(it).copy(name = here.name, color = here.color) } }
            MetroText(stringResource(R.string.tg_tp_accent), size = 13.sp, weight = FontWeight.SemiBold)
            Words {
                Toggle(stringResource(R.string.tg_tp_as_group), pref.accent == 0, "tg:topic:accent:0") { edit { it.copy(accent = 0) } }
                MetroAccents.forEachIndexed { i, c -> Box(Modifier.size(40.dp).background(c).border(if (pref.accent == i + 1) 3.dp else 0.dp, LocalMetroColors.current.foreground).metroPress(onClick = { edit { it.copy(accent = i + 1) } }).testTag("tg:topic:accent:${i + 1}")) }
            }
            MetroText(stringResource(R.string.tg_tp_background), size = 13.sp, weight = FontWeight.SemiBold)
            Words {
                listOf(R.string.tg_tp_as_group to "", R.string.tg_tp_bg_accent to "a", R.string.tg_tp_bg_plain to "t").forEach { (label, code) -> Toggle(stringResource(label), pref.bg == code, "tg:topic:bg:$code") { edit { it.copy(bg = code) } } }
            }
            Words {
                MetroAccents.forEachIndexed { i, c -> Box(Modifier.size(40.dp).background(c.copy(alpha = 0.5f)).border(if (pref.bg == "s$i") 3.dp else 0.dp, LocalMetroColors.current.foreground).metroPress(onClick = { edit { it.copy(bg = "s$i") } })) }
            }
            Act(R.string.tg_tp_report, "tg:topic:report") { menu = false; onReport() }
            TopicActions(chatId, here, rows, s, onDone = { menu = false })
        }
    }
}

/** Who wrote since the last visit, counted on the messages loaded. */
@Composable
private fun TopicSummary(bubbles: List<TgBubble>, since: Long) {
    if (since == 0L) return
    val fresh = bubbles.filter { !it.outgoing && it.date * 1000L > since }
    if (fresh.isEmpty()) return
    val who = fresh.groupingBy { it.sender.orEmpty() }.eachCount().entries.sortedByDescending { it.value }.take(5).joinToString(", ") { if (it.key.isEmpty()) "${it.value}" else "${it.key} (${it.value})" }
    PageNote(stringResource(R.string.tg_tp_since, fresh.size, who), Modifier.testTag("tg:topic:summary"))
}

/** Which topic of a forum chosen as a destination: the last one used there unless another is touched. */
@Composable
internal fun TopicPick(chatId: Long, store: TgStore, chosen: Long?, onPick: (Long) -> Unit) {
    if (!store.showsTopics(chatId)) return
    var rows by remember(chatId) { mutableStateOf<List<TgTopicRow>>(emptyList()) }
    LaunchedEffect(chatId) {
        rows = store.topics(chatId).filter { !it.closed }
        if (chosen == null) store.local.data.value.topicView.lastUsed[chatId]?.takeIf { last -> rows.any { it.id.toLong() == last } }?.let(onPick)
    }
    Column {
        MetroText(store.chatOf(chatId)?.title.orEmpty(), size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
        Words { rows.forEach { t -> Toggle(t.name, chosen == t.id.toLong(), "tg:pick:topic:${t.id}") { onPick(t.id.toLong()) } } }
    }
}

/** On the page of information of a forum or of one of its topics: the topic's numbers, note and link; for a whole forum, which topic the media are of. */
@Composable
internal fun TopicInfoSection(chatId: Long, s: TgSession, loaded: List<TgBubble>, chosen: Long?, from: Long? = null, onChoose: (Long?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val open = from ?: (s.store.topicOf(chatId) as? org.drinkless.tdlib.TdApi.MessageTopicForum)?.forumTopicId?.toLong()
    val rows = rememberTopics(chatId, s.store, true)
    if (rows.isEmpty()) return
    if (open == null) {
        Words {
            Toggle(stringResource(R.string.tg_tp_all), chosen == null, "tg:info:topic:all") { onChoose(null) }
            rows.forEach { t -> Toggle(t.name, chosen == t.id.toLong(), "tg:info:topic:${t.id}") { onChoose(t.id.toLong()) } }
        }
        rows.firstOrNull { it.id.toLong() == chosen }?.let { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TopicSquare(t.name, t.color, null, 40.dp)
                MetroText(t.name, Modifier.padding(start = 10.dp).testTag("tg:info:topic"), size = 24.sp, maxLines = 2)
            }
        }
        return
    }
    val t = rows.firstOrNull { it.id.toLong() == open } ?: return
    val local by s.store.local.data.collectAsState()
    val note = local.topics[topicKey(chatId, open)]?.note.orEmpty()
    var total by remember(open) { mutableStateOf<Int?>(null) }
    LaunchedEffect(open) { total = s.store.topicCount(chatId, t.id) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TopicSquare(t.name, t.color, null, 40.dp)
            MetroText(t.name, Modifier.padding(start = 10.dp).testTag("tg:info:topic"), size = 24.sp, maxLines = 2)
        }
        total?.let { PageNote(stringResource(R.string.tg_tp_messages_n, it)) }
        val people = loaded.mapNotNull { it.sender }.distinct().size
        if (people > 0) PageNote(stringResource(R.string.tg_tp_people_n, people))
        val bytes = loaded.sumOf { b -> s.files.fileOf(b.media)?.takeIf { it.done }?.size ?: 0L }
        if (bytes > 0) PageNote(stringResource(R.string.tg_tp_space, android.text.format.Formatter.formatShortFileSize(context, bytes)))
        if (note.isNotEmpty()) PageNote(note)
        Words {
            Toggle(stringResource(R.string.tg_tp_copy_link), false, "tg:info:topic:link") { scope.launch { s.store.topicLink(chatId, t.id)?.let { copy(context, it); MetroToast.show(context, R.string.tg_saved) } } }
            Toggle(stringResource(R.string.tg_tp_share), false, "tg:info:topic:share") { scope.launch { s.store.topicLink(chatId, t.id)?.let { shareText(context, it) } } }
        }
    }
}

/** The accent chosen for the open topic, over the one of its chat. */
@Composable
internal fun TopicAccent(chatId: Long, topic: TgTopic?, s: TgSession, content: @Composable () -> Unit) {
    val local by s.store.local.data.collectAsState()
    val own = (topic as? TgTopic.Forum)?.let { local.topics[topicKey(chatId, it.id)]?.accent } ?: 0
    if (own == 0) content() else androidx.compose.runtime.CompositionLocalProvider(LocalAccent provides MetroAccents[(own - 1).coerceIn(MetroAccents.indices)], content = content)
}
