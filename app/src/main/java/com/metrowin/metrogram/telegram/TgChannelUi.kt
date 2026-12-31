package com.metrowin.metrogram.telegram

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.speech.tts.TextToSpeech
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.currentLocale
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.rowCard
import com.metrowin.metrogram.ui.whenText
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

internal fun todayDay() = LocalDate.now().toEpochDay()

/** Posts of a channel read out loud by the phone, one after the other. */
internal object TgSpeak {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val waiting = ArrayList<String>()

    fun add(context: Context, text: String) {
        if (text.isBlank()) return
        val parts = text.chunked(3500)
        val t = tts
        if (t != null && ready) { parts.forEach { t.speak(it, TextToSpeech.QUEUE_ADD, null, it.hashCode().toString()) }; return }
        waiting += parts
        if (t == null) tts = TextToSpeech(context.applicationContext) { ok ->
            if (ok == TextToSpeech.SUCCESS) {
                ready = true
                tts?.language = Locale.getDefault()
                waiting.forEach { tts?.speak(it, TextToSpeech.QUEUE_ADD, null, it.hashCode().toString()) }
            } else tts = null
            waiting.clear()
        }
    }

    fun stop() { waiting.clear(); tts?.shutdown(); tts = null; ready = false }
}

/** The words of a post drawn on a picture and offered to other apps. */
internal fun sharePostImage(context: Context, title: String, text: String) {
    val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = 40f; color = android.graphics.Color.BLACK }
    val head = TextPaint(paint).apply { textSize = 34f; color = android.graphics.Color.GRAY; isFakeBoldText = true }
    fun laid(s: String, p: TextPaint) = StaticLayout.Builder.obtain(s, 0, s.length, p, 960).build()
    val a = laid(title, head)
    val b = laid(text.take(4000), paint)
    val bitmap = Bitmap.createBitmap(1080, a.height + b.height + 150, Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply { drawColor(android.graphics.Color.WHITE); translate(60f, 60f); a.draw(this); translate(0f, a.height + 30f); b.draw(this) }
    val file = File(context.cacheDir, "post.png")
    runCatching { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    bitmap.recycle()
    val uri = TgOut.shareUri(context, file, "post.png") ?: return
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun copyHtml(context: Context, b: TgBubble) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newHtmlText("post", b.text, htmlOf(b.text, b.spans)))
    MetroToast.show(context, R.string.tg_ch_copied)
}

/** The last [count] messages of [chatId] (or since [since]), newest first. */
internal suspend fun TgStore.recentOf(chatId: Long, count: Int, since: Int = 0): List<TgBubble> {
    val found = ArrayList<TdApi.Message>()
    var from = 0L
    for (step in 0 until 30) {
        val page = (callTd(TdApi.GetChatHistory(chatId, from, 0, minOf(100, count), false)) as? TdApi.Messages)?.messages?.filterNotNull().orEmpty()
        if (page.isEmpty()) break
        found += page.filter { it.date >= since }
        from = page.last().id
        if (found.size >= count || page.last().date < since) break
    }
    return bubblesOf(found.take(count), chatId)
}

@Composable
internal fun CardRow(tag: String, onClick: () -> Unit, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().rowCard().metroPress(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp).testTag(tag)) { content() }

@Composable
internal fun SmallText(text: String, accent: Boolean = false, lines: Int = 2) =
    MetroText(text, size = 13.sp, weight = FontWeight.Normal, color = if (accent) LocalAccent.current else LocalMetroColors.current.subtle, maxLines = lines)

/** The posts of a channel as a magazine or as bare titles, newest at the bottom like the chat. */
@Composable
internal fun ChannelPosts(c: TgConv, view: TgPostView, store: TgStore, onAd: (TgSponsored, Boolean) -> Unit, onOpen: (TgBubble) -> Unit, onLong: (TgBubble) -> Unit) {
    val state = rememberLazyListState()
    val posts = remember(c.bubbles) { c.bubbles.filter { it.kind != TgKind.Service }.asReversed() }
    val atEnd by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= state.layoutInfo.totalItemsCount - 4 } == true } }
    LaunchedEffect(atEnd, posts.size) { if (atEnd && !c.atStart) store.loadOlder() }
    // The posts on the screen (and the screen in front) are read, as in the chat view.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(posts) {
        androidx.compose.runtime.snapshotFlow { state.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long } }.collect { ids -> if (ids.isNotEmpty() && life.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) store.view(ids) }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("tg:ch:posts"), state, PaddingValues(horizontal = 16.dp, vertical = 8.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The sponsored messages of a channel, as in the chat view: every one that Telegram sends.
        items(c.sponsored, key = { "ad:${it.id}" }) { ad -> SponsoredCard(ad, store, onAd) }
        items(posts, key = { it.id }) { b ->
            Column(Modifier.fillMaxWidth().rowCard().metroPress(onClick = { onOpen(b) }, onLongClick = { onLong(b) }).padding(14.dp).testTag("tg:ch:post"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val photo = (b.media as? TgMedia.Photo)
                if (view == TgPostView.Magazine && b.media != null) {
                    val file = photo?.shown()?.file ?: (b.media as? TgMedia.Clip)?.thumb?.file
                    val mini = photo?.mini ?: (b.media as? TgMedia.Clip)?.mini
                    if (file != null || mini != null) TgPicture(file, mini, Modifier.fillMaxWidth().height(180.dp))
                }
                MetroText(postTitle(b.text).ifEmpty { lineOf(b.kind, b.text) }, size = if (view == TgPostView.Magazine) 22.sp else 16.sp, weight = FontWeight.SemiBold, maxLines = if (view == TgPostView.Magazine) 3 else 1)
                if (view == TgPostView.Magazine) postRest(b.text).takeIf { it.isNotEmpty() }?.let { MetroText(it, size = 15.sp, weight = FontWeight.Normal, maxLines = 4) }
                SmallText(whenText(b.date * 1000L) + " · " + stringResource(R.string.tg_ch_minutes, readingMinutes(b.text)) + (if (b.views > 0) " · 👁 ${b.views}" else "") + (if (b.replies > 0) " · 💬 ${b.replies}" else ""), lines = 1)
            }
        }
    }
}

/** What the conversation says above the posts of a channel: the time of today, posts changed since they were read, a name that imitates, a new name or photo. */
@Composable
internal fun ChannelBars(chatId: Long, c: TgConv, s: TgSession) {
    val store = s.store
    val data by store.local.data.collectAsState()
    val ch = data.channel
    val pref = ch.pref(chatId)
    // The seconds the channel is on the screen.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(chatId) { while (true) { kotlinx.coroutines.delay(15_000); if (life.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) store.local.channels { it.watched(chatId, 15, todayDay()) } } }
    LaunchedEffect(chatId) { if (ch.lastOpen[chatId] != todayDay()) store.local.channels { it.watched(chatId, 0, todayDay()) } }
    LaunchedEffect(pref.track, c.bubbles) {
        if (pref.track) store.local.channels { it.copy(edits = noteEdits(it.edits, c.bubbles.filter { b -> b.id > 0 }.map { b -> "$chatId:${b.id}" to b.text })) }
    }
    var renamed by remember(chatId) { mutableStateOf<String?>(null) }
    LaunchedEffect(chatId, c.title, c.face?.file?.id) {
        if (c.title.isEmpty()) return@LaunchedEffect
        // The id of a file changes between sessions: the small picture that comes with the chat does not.
        val face = c.title + "\n" + (c.face?.mini?.contentHashCode() ?: 0)
        val before = store.local.data.value.channel.faces[chatId]
        if (before != null && before != face) renamed = before.substringBefore('\n')
        store.local.channels { it.copy(faces = it.faces + (chatId to face)) }
    }
    val twin by produceState<String?>(null, chatId, c.rights.member) {
        value = if (c.rights.member) null else imitates(c.title, s.info.myChannels().filter { it.id != chatId }.map { it.title })
    }
    @Composable
    fun line(text: String, tag: String) = MetroText(text, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).testTag(tag), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 3)
    if (ch.overCap(chatId, todayDay())) line(stringResource(R.string.tg_ch_cap_over, pref.capMinutes), "tg:ch:capbar")
    if (pref.track) {
        val changed = c.bubbles.count { (ch.edits["$chatId:${it.id}"]?.size ?: 0) > 1 }
        if (changed > 0) line(stringResource(R.string.tg_ch_changed, changed), "tg:ch:editbar")
    }
    renamed?.let { line(stringResource(R.string.tg_ch_renamed, it), "tg:ch:renamed") }
    twin?.let { line(stringResource(R.string.tg_ch_imitates, it), "tg:ch:imitates") }
}

/** How the comments under a post are shown: as they are, by reactions, only of the author of the post, without the answers to other comments. */
enum class TgThreadView { All, Liked, Author, Folded }

fun threadView(bubbles: List<TgBubble>, view: TgThreadView): List<TgBubble> {
    val root = bubbles.firstOrNull() ?: return bubbles
    val rest = bubbles.drop(1)
    return listOf(root) + when (view) {
        TgThreadView.All -> rest
        // The most liked at the bottom, where the list starts.
        TgThreadView.Liked -> rest.sortedBy { b -> b.reactions.sumOf { it.count } }
        TgThreadView.Author -> rest.filter { it.senderId == root.senderId && it.sender == root.sender }
        TgThreadView.Folded -> rest.filter { it.reply == null || it.reply.id == root.id }
    }
}

@Composable
internal fun ThreadBar(view: TgThreadView, pick: (TgThreadView) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(R.string.tg_ch_t_all, R.string.tg_ch_t_liked, R.string.tg_ch_t_author, R.string.tg_ch_t_folded).forEachIndexed { i, label ->
            Toggle(stringResource(label), view.ordinal == i, "tg:ch:thread:$i", Modifier.weight(1f)) { pick(TgThreadView.entries[i]) }
        }
    }
}

private enum class PostPage { Summary, Keep, Qr, History, Reactions, Comments }

/** The rows a post of a channel adds to the menu of a message; [show] opens a dialog of [PostDialog]. */
@Composable
internal fun PostRows(b: TgBubble, c: TgConv, s: TgSession, row: @Composable (Int, String, () -> Unit) -> Unit, show: (Int) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val data by s.store.local.data.collectAsState()
    val free = !c.protectedContent
    if (b.text.isNotBlank()) {
        row(R.string.tg_ch_summary, "ch:summary") { show(PostPage.Summary.ordinal) }
        row(R.string.tg_ch_listen, "ch:listen") { onClose(); TgSpeak.stop(); TgSpeak.add(context, b.text) }
        row(R.string.tg_ch_listen_add, "ch:listenadd") { onClose(); TgSpeak.add(context, b.text) }
        row(R.string.tg_ch_listen_stop, "ch:listenstop") { onClose(); TgSpeak.stop() }
    }
    if (free) {
        row(R.string.tg_ch_keep, "ch:keep") { show(PostPage.Keep.ordinal) }
        if (b.text.isNotBlank()) {
            row(R.string.tg_ch_copy_styled, "ch:copy") { onClose(); copyHtml(context, b) }
            row(R.string.tg_ch_image, "ch:image") { onClose(); sharePostImage(context, c.title, b.text) }
        }
        row(R.string.tg_ch_qr, "ch:qr") { show(PostPage.Qr.ordinal) }
    }
    if ((data.channel.edits["${c.chatId}:${b.id}"]?.size ?: 0) > 1) row(R.string.tg_ch_history, "ch:history") { show(PostPage.History.ordinal) }
    if (b.reactions.isNotEmpty()) row(R.string.tg_ch_chart, "ch:chart") { show(PostPage.Reactions.ordinal) }
    if (b.replies > 0) row(R.string.tg_ch_first_comments, "ch:comments") { show(PostPage.Comments.ordinal) }
    if (free && c.canWrite) row(R.string.tg_ch_republish, "ch:republish") { onClose(); s.store.forward(listOf(b.id), listOf(c.chatId), true) }
}

@Composable
internal fun Bar(label: String, value: Int, max: Int) {
    Column {
        SmallText("$label  $value", lines = 1)
        Box(Modifier.fillMaxWidth(if (max == 0) 0f else (value.toFloat() / max).coerceIn(0.02f, 1f)).height(8.dp).background(LocalAccent.current))
    }
}

@Composable
internal fun PostDialog(page: Int, b: TgBubble, c: TgConv, s: TgSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val local = s.store.local
    val data by local.data.collectAsState()
    val saved = data
    val scope = rememberCoroutineScope()
    val which = PostPage.entries[page]
    val title = stringResource(listOf(R.string.tg_ch_summary, R.string.tg_ch_keep, R.string.tg_ch_qr, R.string.tg_ch_history, R.string.tg_ch_chart, R.string.tg_ch_first_comments)[page])
    DialogFrame(onClose, title = title) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (which) {
                PostPage.Summary -> MetroText(summaryOf(b.text), Modifier.testTag("tg:ch:summary"), size = 16.sp, weight = FontWeight.Normal)
                PostPage.Keep -> {
                    val old = saved.channel.kept.firstOrNull { it.chatId == c.chatId && it.messageId == b.id }
                    var folder by remember { mutableStateOf(old?.folder.orEmpty()) }
                    var tags by remember { mutableStateOf(old?.tags.orEmpty()) }
                    var note by remember { mutableStateOf(old?.note.orEmpty()) }
                    var quote by remember { mutableStateOf(old?.quote.orEmpty()) }
                    var days by remember { mutableStateOf(0) }
                    MetroTextField(folder, { folder = it.take(40) }, stringResource(R.string.tg_ch_folder), Modifier.testTag("tg:ch:keep:folder"))
                    MetroTextField(tags, { tags = it.take(100) }, stringResource(R.string.tg_ch_tags), Modifier.testTag("tg:ch:keep:tags"))
                    MetroTextField(note, { note = it.take(500) }, stringResource(R.string.tg_ch_note), Modifier.testTag("tg:ch:keep:note"))
                    MetroTextField(quote, { quote = it.take(500) }, stringResource(R.string.tg_ch_quote), Modifier.testTag("tg:ch:keep:quote"))
                    // The sentences of the post: one touch underlines it.
                    b.text.split(Regex("(?<=[.!?])\\s+|\\n+")).filter { it.isNotBlank() }.take(8).forEachIndexed { i, line ->
                        CardRow("tg:ch:keep:s:$i", { quote = line.take(500) }) { SmallText(line, accent = quote == line) }
                    }
                    PageNote(stringResource(R.string.tg_ch_expires))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 1, 7, 30).forEach { d -> Toggle(if (d == 0) stringResource(R.string.tg_ch_never) else stringResource(R.string.tg_ch_days, d), days == d, "tg:ch:keep:d:$d", Modifier.weight(1f)) { days = d } }
                    }
                    MetroButton(stringResource(R.string.tg_ch_save), Modifier.fillMaxWidth().testTag("tg:ch:keep:save"), ButtonRole.Primary) {
                        local.channels {
                            it.copy(kept = keep(it.kept, TgKeptPost(c.chatId, b.id, c.title, b.text.take(4000), b.date, folder.trim(), tags.trim(), note.trim(), quote.trim(), if (days == 0) 0 else todayDay() + days), todayDay()))
                        }
                        s.content.queuePost(c.chatId, b.id, c.title)
                        MetroToast.show(context, R.string.tg_ch_saved)
                        onClose()
                    }
                }
                PostPage.Qr -> {
                    val link by produceState<String?>("", b.id) { value = s.store.messageLink(c.chatId, b.id, false) }
                    val l = link
                    if (l == null) PageNote(stringResource(R.string.tg_ch_no_link)) else if (l.isNotEmpty()) { QrCode(l, Modifier.fillMaxWidth().testTag("tg:ch:qr")); SmallText(l) }
                }
                PostPage.History -> saved.channel.edits["${c.chatId}:${b.id}"].orEmpty().forEachIndexed { i, t ->
                    SmallText("${i + 1}"); MetroText(t, size = 15.sp, weight = FontWeight.Normal)
                }
                PostPage.Reactions -> {
                    val max = b.reactions.maxOfOrNull { it.count } ?: 0
                    b.reactions.sortedByDescending { it.count }.forEach { Bar(it.emoji, it.count, max) }
                }
                PostPage.Comments -> {
                    val list by produceState<List<TgBubble>?>(null, b.id) {
                        val m = s.store.callTd(TdApi.GetMessageThreadHistory(c.chatId, b.id, 0, 0, 20)) as? TdApi.Messages
                        val found = m?.messages?.filterNotNull().orEmpty()
                        value = if (found.isEmpty()) emptyList() else s.store.bubblesOf(found.sortedBy { it.id }.take(5), found.first().chatId)
                    }
                    list?.takeIf { it.isEmpty() }?.let { PageNote(stringResource(R.string.tg_ch_nothing)) }
                    list?.forEach { m -> SmallText(m.sender.orEmpty(), accent = true); MetroText(lineOf(m.kind, m.text), size = 15.sp, weight = FontWeight.Normal, maxLines = 4) }
                }
            }
        }
    }
}

private enum class Sheet { Menu, Numbers, Top, Polls, Mine }

/** The tools of one channel; all the choices stay on this phone. */
@Composable
internal fun ChannelDialog(chatId: Long, title: String, s: TgSession, onGo: (Long) -> Unit, onClose: () -> Unit) {
    val store = s.store
    val local = store.local
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val data by local.data.collectAsState()
    val pref = data.channel.pref(chatId)
    fun edit(f: (TgChannelPref) -> TgChannelPref) { local.editChannel(chatId, f) }
    var page by remember { mutableStateOf(Sheet.Menu) }
    var admin by remember { mutableStateOf(false) }
    val rights = remember(chatId) { store.rightsIn(chatId) }
    val canPost = rights.role == TgRole.Owner || rights.role == TgRole.Admin
    DialogFrame(onClose, title = stringResource(R.string.tg_ch_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun go(label: Int, tag: String, onClick: () -> Unit) = MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag("tg:ch:$tag"), onClick = onClick)
            @Composable
            fun flag(label: Int, on: Boolean, tag: String, onClick: () -> Unit) = Toggle(stringResource(label), on, "tg:ch:$tag", Modifier.fillMaxWidth(), onClick)
            @Composable
            fun wordsField(label: Int, list: List<String>, tag: String, save: (List<String>) -> Unit) {
                var text by remember { mutableStateOf(list.joinToString(", ")) }
                MetroTextField(text, { t -> text = t.take(300); save(t.split(',').map { it.trim() }.filter { it.isNotEmpty() }) }, stringResource(label), Modifier.testTag("tg:ch:$tag"))
            }
            when (page) {
                Sheet.Menu -> {
                    if (canPost) go(R.string.tg_ch_admin, "admin") { admin = true }
                    PageNote(stringResource(R.string.tg_ch_view))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(R.string.tg_ch_view_chat, R.string.tg_ch_view_magazine, R.string.tg_ch_view_titles).forEachIndexed { i, label ->
                            Toggle(stringResource(label), pref.view.ordinal == i, "tg:ch:view:$i", Modifier.weight(1f)) { edit { it.copy(view = TgPostView.entries[i]) } }
                        }
                    }
                    wordsField(R.string.tg_ch_hide, pref.hide, "hide") { w -> edit { it.copy(hide = w) } }
                    wordsField(R.string.tg_ch_only, pref.only, "only") { w -> edit { it.copy(only = w) } }
                    flag(R.string.tg_ch_digest, local.groupPref(chatId).digest, "digest") {
                        val on = !local.groupPref(chatId).digest
                        local.editGroup(chatId) { it.copy(digest = on) }
                        val calm = com.metrowin.metrogram.notify.CalmPrefs.load(context)
                        if (on && !calm.morning) { com.metrowin.metrogram.notify.CalmPrefs.save(context, calm.copy(morning = true)); com.metrowin.metrogram.notify.MorningAlarm.arm(context) }
                    }
                    PageNote(stringResource(R.string.tg_ch_cap))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 5, 15, 30).forEach { m -> Toggle(if (m == 0) stringResource(R.string.tg_ch_never) else "$m min", pref.capMinutes == m, "tg:ch:cap:$m", Modifier.weight(1f)) { edit { it.copy(capMinutes = m) } } }
                    }
                    flag(R.string.tg_ch_instant, pref.instant, "instant") { edit { it.copy(instant = !it.instant) } }
                    flag(R.string.tg_ch_videoqueue, pref.videoQueue, "videoqueue") { edit { it.copy(videoQueue = !it.videoQueue) } }
                    flag(R.string.tg_ch_track, pref.track, "track") { edit { it.copy(track = !it.track) } }
                    val never = TgAuto.Tap.ordinal + 1
                    flag(R.string.tg_ch_saver, local.groupPref(chatId).auto == never, "saver") { local.editGroup(chatId) { it.copy(auto = if (it.auto == never) 0 else never) } }
                    PageNote(stringResource(R.string.tg_ch_temp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 7, 30).forEach { d ->
                            MetroButton(stringResource(R.string.tg_ch_days, d), Modifier.weight(1f).testTag("tg:ch:temp:$d")) {
                                remindAt(context, store, chatId, LEAVE_PLACE, (System.currentTimeMillis() / 1000).toInt() + d * 86_400, resources.getString(R.string.tg_ch_leave_reminder, title))
                                MetroToast.show(context, R.string.tg_ch_saved)
                            }
                        }
                    }
                    go(R.string.tg_ch_numbers, "numbers") { page = Sheet.Numbers }
                    go(R.string.tg_ch_top, "top") { page = Sheet.Top }
                    go(R.string.tg_ch_polls, "polls") { page = Sheet.Polls }
                    go(R.string.tg_ch_mine, "mine") { page = Sheet.Mine }
                    PageNote(stringResource(R.string.tg_ch_files))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(7, 30, 90).forEach { d ->
                            MetroButton(stringResource(R.string.tg_ch_days, d), Modifier.weight(1f).testTag("tg:ch:files:$d")) {
                                scope.launch {
                                    var next = 0L
                                    var n = 0
                                    val since = System.currentTimeMillis() / 1000 - d * 86_400L
                                    for (i in 0 until 20) {
                                        val found = s.organize.find(chatId, "", TgFind.Document, fromMessage = next, since = since)
                                        found.bubbles.mapNotNull { (it.media as? TgMedia.Doc)?.file }.forEach { store.download(it.id, 8, manual = true); n++ }
                                        next = found.next
                                        if (next == 0L) break
                                    }
                                    MetroToast.show(context, resources.getString(R.string.tg_ch_downloading, n))
                                }
                            }
                        }
                    }
                }
                Sheet.Numbers -> {
                    val posts by produceState<List<TgBubble>?>(null, chatId) { value = store.recentOf(chatId, 100) }
                    val space by produceState<Long?>(null, chatId) { value = s.account.spaceByChat(100).value?.firstOrNull { it.chatId == chatId }?.size ?: 0L }
                    posts?.let { list ->
                        MetroText(stringResource(R.string.tg_ch_week, String.format(currentLocale(), "%.1f", perWeek(list.map { it.date }))), Modifier.testTag("tg:ch:week"), size = 18.sp)
                        topTags(list.map { it.text }).takeIf { it.isNotEmpty() }?.let { SmallText(it.joinToString("  "), lines = 4) }
                    }
                    space?.let { MetroText(stringResource(R.string.tg_ch_space, android.text.format.Formatter.formatFileSize(context, it)), Modifier.testTag("tg:ch:space"), size = 18.sp) }
                    SmallText(stringResource(R.string.tg_ch_read_time, (data.channel.spent[chatId] ?: 0) / 60))
                }
                Sheet.Top -> {
                    val month = (System.currentTimeMillis() / 1000 - 30 * 86_400).toInt()
                    val posts by produceState<List<TgBubble>?>(null, chatId) { value = store.recentOf(chatId, 200, month).filter { it.views > 0 }.sortedByDescending { it.views }.take(10) }
                    posts?.takeIf { it.isEmpty() }?.let { PageNote(stringResource(R.string.tg_ch_nothing)) }
                    val max = posts?.firstOrNull()?.views ?: 0
                    posts?.forEach { b -> CardRow("tg:ch:topitem", { onClose(); onGo(b.id) }) { Bar(postTitle(b.text).ifEmpty { lineOf(b.kind, b.text) }.take(60), b.views, max) } }
                }
                Sheet.Polls, Sheet.Mine -> {
                    val mine = page == Sheet.Mine
                    val list by produceState<List<TgBubble>?>(null, page) {
                        val linked = if (mine) s.info.info(chatId)?.linkedChat ?: 0L else chatId
                        val r = if (linked == 0L) null else store.callTd(
                            TdApi.SearchChatMessages(linked, null, "", if (mine) TdApi.MessageSenderUser(store.meId()) else null, 0, 0, 50, if (mine) TdApi.SearchMessagesFilterEmpty() else TdApi.SearchMessagesFilterPoll()),
                        ) as? TdApi.FoundChatMessages
                        value = store.bubblesOf(r?.messages?.filterNotNull().orEmpty(), linked)
                    }
                    list?.takeIf { it.isEmpty() }?.let { PageNote(stringResource(R.string.tg_ch_nothing)) }
                    list?.forEach { b ->
                        CardRow("tg:ch:found", { if (!mine) { onClose(); onGo(b.id) } }) { SmallText(whenText(b.date * 1000L)); MetroText(lineOf(b.kind, b.text), size = 15.sp, weight = FontWeight.Normal, maxLines = 3) }
                    }
                }
            }
            if (page != Sheet.Menu) go(R.string.tg_ch_back, "back") { page = Sheet.Menu }
        }
    }
    if (admin) ChannelAdminDialog(chatId, title, s, onGo = { admin = false; onClose(); onGo(it) }, onClose = { admin = false })
}

/** A place of the reminders that no message has: leave the channel. */
internal const val LEAVE_PLACE = -3L

/** Where the video on the screen is, for the frame taken from it. */
internal object TgVideoNow { @Volatile var ms = 0L }

/** The picture of the video where it is now: looked at closely with two fingers, and kept if wanted. */
@Composable
internal fun FrameButton(clip: TgMedia.Clip) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var frame by remember(clip.file.id) { mutableStateOf<Bitmap?>(null) }
    val path = clip.file.path?.takeIf { clip.file.done } ?: return
    MetroButton(stringResource(R.string.tg_ch_frame), Modifier.fillMaxWidth().testTag("tg:viewer:frameshot")) {
        val at = TgVideoNow.ms
        scope.launch {
            frame = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val r = android.media.MediaMetadataRetriever()
                    try { r.setDataSource(path); r.getFrameAtTime(at * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST) } finally { r.release() }
                }.getOrNull()
            }
            if (frame == null) MetroToast.show(context, R.string.tg_save_failed)
        }
    }
    val shot = frame ?: return
    val writer = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)!!.use { shot.compress(Bitmap.CompressFormat.JPEG, 95, it) } }.getOrDefault(false)
            MetroToast.show(context, if (ok) R.string.tg_saved else R.string.tg_save_failed)
        }
    }
    DialogFrame({ frame = null }, title = stringResource(R.string.tg_ch_frame)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var zoom by remember { mutableStateOf(1f) }
            var move by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
            val gesture = androidx.compose.foundation.gestures.rememberTransformableState { z, pan, _ -> zoom = (zoom * z).coerceIn(1f, 6f); move = if (zoom == 1f) androidx.compose.ui.geometry.Offset.Zero else move + pan * zoom }
            Box(Modifier.fillMaxWidth().heightIn(max = 420.dp).clipToBounds().transformable(gesture)) {
                androidx.compose.foundation.Image(shot.asImageBitmap(), null, Modifier.fillMaxWidth().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = move.x; translationY = move.y })
            }
            MetroButton(stringResource(R.string.tg_save), Modifier.fillMaxWidth().testTag("tg:ch:frame:save"), ButtonRole.Primary) {
                val name = "frame_${System.currentTimeMillis()}.jpg"
                if (android.os.Build.VERSION.SDK_INT >= 29) scope.launch {
                    val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val f = File(context.cacheDir, name)
                        runCatching { f.outputStream().use { shot.compress(Bitmap.CompressFormat.JPEG, 95, it) }; TgOut.saveToGallery(context, f, name, "image/jpeg") }.getOrDefault(false).also { f.delete() }
                    }
                    MetroToast.show(context, if (ok) R.string.tg_saved else R.string.tg_save_failed)
                } else writer.launch(name)
            }
        }
    }
}
