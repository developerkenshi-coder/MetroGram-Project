package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.whenText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private enum class Feed { Posts, Channels, Stats, Search }

/** One post of the one feed and the name of its channel. */
private data class FeedPost(val chat: Long, val name: String, val bubble: TgBubble)

/** The channels of the person together: one feed, their choice, what is read of each, a search by date. */
@Composable
internal fun TgFeedPage(s: TgSession, onOpen: (Long, Long) -> Unit, onKept: () -> Unit) {
    val store = s.store
    val local = store.local
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by local.data.collectAsState()
    val ch = data.channel
    val folders by store.folders.collectAsState()
    var page by rememberSaveable { mutableStateOf(Feed.Posts) }
    var channels by remember { mutableStateOf(emptyList<TgChatRow>()) }
    var posts by remember { mutableStateOf<List<FeedPost>?>(null) }
    var round by remember { mutableStateOf(0) }
    var leaving by remember { mutableStateOf<TgChatRow?>(null) }
    // Hidden and locked chats are not shown in any list.
    fun open(id: Long) = local.plus(id).let { !it.hidden && !it.locked }
    LaunchedEffect(round) { channels = s.info.myChannels().filter { open(it.id) } }
    LaunchedEffect(channels, ch.feed, ch.byInterest) {
        val chosen = channels.filter { ch.feed.isEmpty() || it.id in ch.feed }.take(30)
        val all = chosen.flatMap { c -> shownPosts(store.recentOf(c.id, 10), ch.pref(c.id).hide).filter { it.kind != TgKind.Service }.map { FeedPost(c.id, c.title, it) } }
        posts = if (ch.byInterest) all.sortedWith(compareByDescending<FeedPost> { ch.spent[it.chat] ?: 0 }.thenByDescending { it.bubble.date }) else all.sortedByDescending { it.bubble.date }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("tg:ch:feed"), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { MetroText(stringResource(R.string.tg_ch_feed), size = 32.sp) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(R.string.tg_ch_posts, R.string.tg_ch_channels, R.string.tg_ch_stats, R.string.tg_ch_search).forEachIndexed { i, label ->
                    Toggle(stringResource(label), page.ordinal == i, "tg:ch:tab:$i", Modifier.weight(1f)) { page = Feed.entries[i] }
                }
            }
        }
        item { MetroButton(stringResource(R.string.tg_ch_kept), Modifier.fillMaxWidth().testTag("tg:ch:kept"), onClick = onKept) }
        when (page) {
            Feed.Posts -> {
                val list = posts
                val since = System.currentTimeMillis() / 1000 - 86_400
                if (list != null) item { PageNote(stringResource(R.string.tg_ch_new, list.count { it.bubble.date >= since }), Modifier.testTag("tg:ch:newcount")) }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Toggle(stringResource(R.string.tg_ch_interest), ch.byInterest, "tg:ch:interest", Modifier.weight(1f)) { local.channels { it.copy(byInterest = !it.byInterest) } }
                        MetroButton(stringResource(R.string.tg_ch_read_all), Modifier.weight(1f).testTag("tg:ch:readall")) {
                            scope.launch {
                                channels.filter { it.unread > 0 }.forEach { c ->
                                    store.chatOf(c.id)?.lastMessage?.id?.let { store.callTd(TdApi.ViewMessages(c.id, longArrayOf(it), null, true)) }
                                }
                                round++
                            }
                        }
                    }
                }
                item {
                    MetroButton(stringResource(R.string.tg_ch_listen_feed), Modifier.fillMaxWidth().testTag("tg:ch:listenfeed")) {
                        TgSpeak.stop(); posts.orEmpty().filter { it.bubble.date >= since }.take(20).forEach { TgSpeak.add(context, it.name + ". " + it.bubble.text) }
                    }
                }
                item { MetroButton(stringResource(R.string.tg_ch_listen_stop), Modifier.fillMaxWidth()) { TgSpeak.stop() } }
                if (list == null) item { PageNote(stringResource(R.string.tg_g_loading)) }
                items(withoutCopies(list.orEmpty()) { it.bubble.text }, key = { "${it.first.chat}:${it.first.bubble.id}" }) { (p, copies) ->
                    CardRow("tg:ch:feeditem", { onOpen(p.chat, p.bubble.id) }) {
                        SmallText(p.name + " · " + whenText(p.bubble.date * 1000L) + " · " + stringResource(R.string.tg_ch_minutes, readingMinutes(p.bubble.text)), accent = true, lines = 1)
                        MetroText(postTitle(p.bubble.text).ifEmpty { lineOf(p.bubble.kind, p.bubble.text) }, size = 17.sp, weight = FontWeight.SemiBold, maxLines = 2)
                        postRest(p.bubble.text).takeIf { it.isNotEmpty() }?.let { MetroText(it, size = 14.sp, weight = FontWeight.Normal, maxLines = 3) }
                        if (copies > 0) SmallText(stringResource(R.string.tg_ch_copies, copies))
                    }
                }
            }
            Feed.Channels -> {
                // By topic: the folders of the account.
                if (folders.items.isNotEmpty()) {
                    item { PageNote(stringResource(R.string.tg_ch_folders)) }
                    items(folders.items, key = { "f${it.id}" }) { f ->
                        MetroButton(f.name, Modifier.fillMaxWidth().testTag("tg:ch:folder")) {
                            scope.launch { val ids = s.info.myChannels(TdApi.ChatListFolder(f.id)).map { it.id }.filter(::open).toSet(); local.channels { it.copy(feed = ids) }; page = Feed.Posts }
                        }
                    }
                    item { PageNote(stringResource(R.string.tg_ch_autofolder)) }
                    items(listOf(TgFolder(0, "")) + folders.items, key = { "a${it.id}" }) { f ->
                        Toggle(f.name.ifEmpty { stringResource(R.string.tg_ch_never) }, ch.autoFolder == f.id, "tg:ch:auto:${f.id}", Modifier.fillMaxWidth()) { local.channels { it.copy(autoFolder = f.id) } }
                    }
                }
                item { PageNote(stringResource(R.string.tg_ch_chosen)) }
                items(channels, key = { it.id }) { c ->
                    Toggle(c.title, c.id in ch.feed, "tg:ch:pick", Modifier.fillMaxWidth()) { local.channels { it.copy(feed = if (c.id in it.feed) it.feed - c.id else it.feed + c.id) } }
                }
            }
            Feed.Stats -> {
                val rarely = rarelyRead(ch, channels.map { it.id }, todayDay())
                if (rarely.isNotEmpty()) {
                    item { PageNote(stringResource(R.string.tg_ch_rarely)) }
                    items(channels.filter { it.id in rarely }, key = { "r${it.id}" }) { c ->
                        MetroButton(stringResource(R.string.tg_ch_leave, c.title), Modifier.fillMaxWidth().testTag("tg:ch:leave"), ButtonRole.Danger) { leaving = c }
                    }
                }
                val ranked = channels.filter { (ch.spent[it.id] ?: 0) > 0 }.sortedByDescending { ch.spent[it.id] }
                if (ranked.isEmpty()) item { PageNote(stringResource(R.string.tg_ch_nothing)) }
                items(ranked, key = { it.id }) { c -> Bar(c.title, (ch.spent[c.id] ?: 0) / 60, (ch.spent[ranked.first().id] ?: 0) / 60) }
            }
            Feed.Search -> item { FeedSearch(s, onOpen, ::open) }
        }
    }
    leaving?.let { c ->
        ConfirmDialog(c.title, stringResource(R.string.tg_ch_leave_ask), stringResource(R.string.tg_ch_leave, c.title), "tg:ch:leaveask", { leaving = null; scope.launch { s.info.leave(c.id); round++ } }, { leaving = null })
    }
}

/** Words in all the channels, between two days (Telegram searches). */
@Composable
private fun FeedSearch(s: TgSession, onOpen: (Long, Long) -> Unit, shown: (Long) -> Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<FeedPost>?>(null) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroTextField(query, { query = it.take(64) }, stringResource(R.string.tg_search), Modifier.testTag("tg:ch:q"))
        MetroTextField(from, { from = it.take(10) }, stringResource(R.string.tg_ch_from), Modifier.testTag("tg:ch:from"))
        MetroTextField(to, { to = it.take(10) }, stringResource(R.string.tg_ch_to), Modifier.testTag("tg:ch:to"))
        MetroButton(stringResource(R.string.tg_ch_search), Modifier.fillMaxWidth().testTag("tg:ch:go"), ButtonRole.Primary) {
            val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
            fun day(t: String) = runCatching { LocalDate.parse(t.trim(), format) }.getOrNull() ?: runCatching { LocalDate.parse(t.trim()) }.getOrNull()
            val min = day(from)?.let { TgDays.startOf(it).toInt() } ?: 0
            val max = day(to)?.let { TgDays.endOf(it).toInt() } ?: 0
            scope.launch {
                val r = s.store.callTd(TdApi.SearchMessages(null, query.trim(), "", 50, TdApi.SearchMessagesFilterEmpty(), TdApi.SearchMessagesChatTypeFilterChannel(), min, max)) as? TdApi.FoundMessages
                found = r?.messages?.filterNotNull().orEmpty().filter { shown(it.chatId) }.map { FeedPost(it.chatId, s.store.chatOf(it.chatId)?.title.orEmpty(), s.store.bubbleOf(it)) }
            }
        }
        if (found?.isEmpty() == true) PageNote(stringResource(R.string.tg_no_results))
        found?.forEach { p ->
            CardRow("tg:ch:found", { onOpen(p.chat, p.bubble.id) }) {
                SmallText(p.name + " · " + whenText(p.bubble.date * 1000L), accent = true, lines = 1)
                MetroText(lineOf(p.bubble.kind, p.bubble.text), size = 15.sp, weight = FontWeight.Normal, maxLines = 3)
            }
        }
    }
}

/** The saved posts: by folder, with tags, notes and the sentence underlined; all on this phone. */
@Composable
internal fun TgKeptPage(s: TgSession, onOpen: (Long, Long) -> Unit) {
    val local = s.store.local
    val data by local.data.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf("") }
    val all = searchKept(data.channel.kept, query, todayDay()).filter { local.plus(it.chatId).let { p -> !p.hidden && !p.locked } }
    val folders = all.map { it.folder }.filter { it.isNotEmpty() }.distinct()
    LazyColumn(Modifier.fillMaxSize().testTag("tg:ch:keptpage"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { MetroText(stringResource(R.string.tg_ch_kept), size = 32.sp) }
        item { MetroTextField(query, { query = it.take(64) }, stringResource(R.string.tg_search), Modifier.testTag("tg:ch:keptq")) }
        items(folders, key = { "f$it" }) { f -> Toggle(f, folder == f, "tg:ch:keptfolder", Modifier.fillMaxWidth()) { folder = if (folder == f) "" else f } }
        if (all.isEmpty()) item { PageNote(stringResource(R.string.tg_ch_nothing)) }
        items(all.filter { folder.isEmpty() || it.folder == folder }, key = { "${it.chatId}:${it.messageId}" }) { k ->
            CardRow("tg:ch:keptitem", { onOpen(k.chatId, k.messageId) }) {
                SmallText(k.title + " · " + whenText(k.date * 1000L) + listOf(k.folder, k.tags).filter { it.isNotEmpty() }.joinToString("") { " · $it" }, accent = true)
                MetroText(k.text, size = 15.sp, weight = FontWeight.Normal, maxLines = 4)
                if (k.quote.isNotEmpty()) MetroText("“${k.quote}”", size = 15.sp, weight = FontWeight.SemiBold, maxLines = 4)
                if (k.note.isNotEmpty()) SmallText(k.note, lines = 4)
                MetroButton(stringResource(R.string.tg_delete), Modifier.padding(top = 6.dp).testTag("tg:ch:unkeep"), ButtonRole.Danger) {
                    local.channels { it.copy(kept = it.kept - k) }
                }
            }
        }
    }
}
