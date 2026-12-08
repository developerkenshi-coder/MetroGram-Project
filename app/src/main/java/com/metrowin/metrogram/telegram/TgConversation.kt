package com.metrowin.metrogram.telegram

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.AppBar
import com.metrowin.metrogram.ui.AppBarItem
import com.metrowin.metrogram.ui.AppTitleLine
import com.metrowin.metrogram.ui.BubbleShape
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroFont
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.dayOf
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One chat: the bubbles (the newest at the bottom, older pages when the top is reached), the box to write in, and what is done to a message with a long press.
 * The text in the box is kept by Telegram as the draft of the chat, not here; messages are read (told to Telegram) only when they are on the screen and this screen is in front.
 */
@Composable
internal fun TgConversationPage(chatId: Long, store: TgStore, offline: Boolean, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conv by store.conv.collectAsState()
    val c = conv?.takeIf { it.chatId == chatId }
    val notice by store.notice.collectAsState()
    var text by remember(chatId) { mutableStateOf("") }
    var replyTo by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var editing by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var actions by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var deleting by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var forwarding by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var link by remember(chatId) { mutableStateOf<String?>(null) }
    var searching by remember(chatId) { mutableStateOf(false) }
    var query by remember(chatId) { mutableStateOf("") }
    var restored by remember(chatId) { mutableStateOf(false) }
    var viewing by remember(chatId) { mutableStateOf<Long?>(null) }
    var recording by remember(chatId) { mutableStateOf(false) }
    var cancelling by remember(chatId) { mutableStateOf(false) }
    val recorder = LocalVoiceRecorder.current ?: remember { MediaVoiceRecorder(context) }
    val attach = rememberAttach(store, { replyTo?.id ?: 0L })

    DisposableEffect(chatId) {
        store.open(chatId)
        onDispose { store.close() }
    }
    // The draft kept by Telegram comes into the box once, when the chat is opened.
    LaunchedEffect(c?.chatId) { if (c != null && !restored) { restored = true; if (text.isEmpty()) text = c.draft } }
    val draft by rememberUpdatedState(text)
    val inEdit by rememberUpdatedState(editing)
    val inReply by rememberUpdatedState(replyTo)
    // The text left in the box goes to Telegram as the draft when the screen goes away or the app leaves the front (an edit is not a draft).
    fun keep() { if (restored && inEdit == null) store.saveDraft(chatId, draft, inReply?.id ?: 0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keep() }
    DisposableEffect(chatId) { onDispose { keep() } }
    BackHandler(enabled = searching || replyTo != null || editing != null) {
        when {
            searching -> { searching = false; query = "" }
            editing != null -> { editing = null; text = "" }
            else -> replyTo = null
        }
    }

    val results by produceState(emptyList<TgBubble>(), query, searching) {
        value = emptyList()
        if (searching && query.isNotBlank()) { delay(300); value = store.searchInChat(query) }
    }
    val tapLink: (TgTarget) -> Unit = { target ->
        when (target) {
            is TgTarget.Url -> link = safeUrl(target.url)
            is TgTarget.Mention -> scope.launch { store.publicChat(target.name)?.let(onOpen) }
            is TgTarget.Hashtag -> { searching = true; query = target.tag }
            is TgTarget.User -> scope.launch { store.privateChat(target.id)?.let(onOpen) }
        }
    }

    // The dialogs sit over the page in a box of their own: in the frame (a column) they would be put under it.
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        ThreadTitle(c?.title.orEmpty(), c?.typing?.let { if (it.isBlank()) stringResource(R.string.tg_typing) else stringResource(R.string.tg_typing_names, it) }, c?.face)
        ConnectionLine(offline, false, Modifier.padding(horizontal = 24.dp))
        notice?.let { ErrorText(errorText(it).orEmpty(), "tg:notice", Modifier.padding(horizontal = 24.dp).metroPress(onClick = store::clearNotice)) }
        if (searching) MetroTextField(query, { query = it }, stringResource(R.string.tg_search_in), Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("tg:insearch"))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (searching && query.isNotBlank()) {
                if (results.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.padding(horizontal = 24.dp).testTag("tg:noresults"))
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("tg:results"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(results, key = { _, b -> b.id }) { _, b -> Bubble(b, tapLink, null) {} }
                }
            } else if (c != null) {
                Bubbles(c, store, tapLink, onLong = { actions = it }, onView = { viewing = it })
            }
        }
        if (c != null && !c.canWrite) PageNote(stringResource(R.string.tg_cannot_write), Modifier.padding(horizontal = 24.dp, vertical = 8.dp).testTag("tg:readonly"))
        else if (c != null) {
            replyTo?.let { r -> Context((r.sender ?: r.reply?.who)?.let { stringResource(R.string.tg_replying, it) } ?: stringResource(R.string.tg_reply), lineOf(r.kind, r.text), "tg:replybar") { replyTo = null } }
            editing?.let { e -> Context(stringResource(R.string.tg_editing), lineOf(e.kind, e.text), "tg:editbar") { editing = null; text = "" } }
            val send = {
                val body = text.trim()
                if (body.isNotEmpty()) {
                    val e = editing
                    if (e != null) store.edit(e.id, body) else store.send(body, replyTo?.id ?: 0)
                    text = ""; editing = null; replyTo = null
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                if (editing == null && !recording) MetroText(
                    "+", Modifier.padding(end = 8.dp).size(44.dp).border(2.dp, LocalAccent.current).metroPress(onClick = attach.open).wrapContentSize().testTag("tg:attach"),
                    size = 28.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, textAlign = TextAlign.Center,
                )
                if (recording) RecordingBar(cancelling, Modifier.weight(1f))
                else Box(Modifier.weight(1f).heightIn(max = 140.dp)) {
                    MetroTextField(text, { text = it.take(TgStore.MAX_TEXT); if (it.isNotEmpty() && editing == null) store.typing() }, stringResource(R.string.tg_msg_hint), Modifier.testTag("tg:field"), singleLine = false)
                }
                // Hold to record (Android 10 and later: the system makes OGG with Opus only from there); the box says how to cancel.
                if (editing == null && text.isBlank() && voiceSupported()) MicButton(recorder, { store.sendVoice(it.file, it.seconds) }, { on, cancel -> recording = on; cancelling = cancel }, Modifier.padding(start = 8.dp))
                if (!recording) MetroButton(stringResource(R.string.tg_send), Modifier.padding(start = 8.dp).testTag("tg:send"), onClick = send)
            }
        }
        AppBar(listOf(AppBarItem(Mark.Search, stringResource(R.string.tg_search_in)) { searching = !searching; if (!searching) query = "" }))
    }

    viewing?.let { id -> TgViewer(viewables(c?.bubbles.orEmpty()), id, store, onForward = { forwarding = it }, onClose = { viewing = null }) }
    attach.dialogs()
    actions?.let { b ->
        MessageActions(
            b, canReply = c?.canWrite == true,
            onReply = { actions = null; editing = null; replyTo = b },
            onCopy = { actions = null; context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("telegram", b.text)) },
            onForward = { actions = null; forwarding = b },
            onRetry = { actions = null; store.retry(b.id) },
            onEdit = { actions = null; replyTo = null; editing = b; text = b.text },
            onDelete = { actions = null; deleting = b },
            onClose = { actions = null },
        )
    }
    deleting?.let { b -> DeleteDialog(b, store, onDone = { deleting = null }) }
    forwarding?.let { b ->
        ForwardDialog(store, onPick = { to -> forwarding = null; store.forward(b.id, to) }, onClose = { forwarding = null })
    }
    link?.let { url ->
        DialogFrame({ link = null }, title = stringResource(R.string.tg_link_title)) {
            // The whole address, as it will open: the text that was tapped may say something else.
            MetroText(url, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.padding(bottom = 12.dp).testTag("tg:link:url"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_link_open), Modifier.weight(1f).testTag("tg:link:ok"), ButtonRole.Primary) {
                    link = null
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:link:no")) { link = null }
            }
        }
    }
    }
}

/** The page of a chat: the name of the app small, the chat large and lowercase, and under it who is writing. */
@Composable
private fun ThreadTitle(title: String, typing: String?, face: TgFace?) {
    Row(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TgAvatar(title, 44.dp, face = face)
        Box(Modifier.width(12.dp))
        Column {
            AppTitleLine()
            MetroText(title.lowercase(Locale.getDefault()), size = 36.sp, maxLines = 1, modifier = Modifier.testTag("tg:title"))
            typing?.let { MetroText(it, size = 13.sp, weight = FontWeight.Normal, color = LocalAccent.current, maxLines = 1, modifier = Modifier.testTag("tg:typing")) }
        }
    }
}

@Composable
private fun Context(title: String, body: String, tag: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).heightIn(min = 32.dp).background(LocalAccent.current))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            MetroText(title, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText(body, size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
        }
        MetroText("✕", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.metroPress(onClick = onClose).padding(8.dp).testTag("$tag:close"))
    }
}

/** The bubbles, newest at the bottom; the top asks for the older page. A new message brings the list down if it was at the bottom; else a button says how many came. */
@Composable
private fun Bubbles(c: TgConv, store: TgStore, onLink: (TgTarget) -> Unit, onLong: (TgBubble) -> Unit, onView: (Long) -> Unit) {
    val listState = rememberLazyListState()
    val desc = remember(c.bubbles) { c.bubbles.asReversed() }
    val newest = c.bubbles.lastOrNull()
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 } }
    var seen by remember { mutableLongStateOf(0L) }
    LaunchedEffect(atBottom, newest?.id) { if (atBottom) seen = newest?.id ?: 0 }
    // At (or one message above) the bottom a new message stays in sight; an own message always does.
    LaunchedEffect(newest?.id) { if (newest != null && (newest.outgoing || listState.firstVisibleItemIndex <= 1)) listState.scrollToItem(0) }
    // What is on the screen is read, but only while this screen is in front.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var front by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { front = true }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { front = false }
    LaunchedEffect(front) {
        if (front) snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long } }.collect { store.view(it) }
    }
    val scope = rememberCoroutineScope()
    val fresh = if (atBottom) 0 else newSince(c.bubbles, seen)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("tg:bubbles"), state = listState, reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            itemsIndexed(desc, key = { _, b -> b.id }) { i, b ->
                val older = desc.getOrNull(i + 1)
                Column(Modifier.padding(top = if (older?.outgoing != b.outgoing) 6.dp else 0.dp)) {
                    if (dayChanged(older?.date, b.date)) DayHeader(b.date * 1000L)
                    Bubble(b, onLink, onLong, onView)
                }
            }
            if (!c.atStart) item(key = "more") { LaunchedEffect(c.bubbles.size) { store.loadOlder() } }
        }
        if (!atBottom) {
            // The jump to the last message, with the number of the ones that came while the person was reading above.
            MetroButton(
                if (fresh > 0) stringResource(R.string.tg_new_messages, fresh) else stringResource(R.string.tg_jump),
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 8.dp).testTag("tg:jump"),
            ) { scope.launch { listState.animateScrollToItem(0) } }
        }
    }
}

@Composable
private fun DayHeader(millis: Long) {
    val context = LocalContext.current
    val today = dayOf(System.currentTimeMillis())
    val text = when (dayOf(millis)) {
        today -> stringResource(R.string.live_today)
        today.minusDays(1) -> stringResource(R.string.messages_yesterday)
        else -> DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
    }
    MetroText(text, size = 12.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("tg:day"))
}

/** One message: who wrote it in a group, what it forwards and answers, its words with their styles, and under them the time, "edited" and how far it went. */
@Composable
private fun Bubble(b: TgBubble, onLink: (TgTarget) -> Unit, onLong: ((TgBubble) -> Unit)?, onView: (Long) -> Unit) {
    val context = LocalContext.current
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val failed = b.send == TgSend.Failed
    val fill = if (failed) Danger else if (b.outgoing) accent else colors.surface
    val ink = if (failed) Color.White else if (b.outgoing) onAccent() else colors.foreground
    val faint = if (failed) Color.White.copy(alpha = 0.85f) else if (b.outgoing) onAccent().copy(alpha = 0.75f) else colors.subtle
    val shape: Shape = BubbleShape(b.outgoing)
    val tail = BubbleShape.TAIL
    val width = (LocalConfiguration.current.screenWidthDp * 0.8f).coerceIn(240f, 520f).dp
    val time = DateFormat.getTimeFormat(context).format(Date(b.date * 1000L))
    val state = when (b.send) {
        TgSend.Sending -> stringResource(R.string.tg_sending)
        TgSend.Failed -> stringResource(R.string.tg_not_sent)
        TgSend.Sent -> "$time ✓"
        TgSend.Read -> "$time ✓✓"
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (b.outgoing) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = width).background(fill, shape).testTag("tg:bubble")
                .then(if (onLong != null) Modifier.metroPress(onClick = { onLong(b) }, onLongClick = { onLong(b) }) else Modifier)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + tail),
        ) {
            b.sender?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1) }
            b.forwardedFrom?.let { MetroText(stringResource(R.string.tg_forwarded, it), size = 12.sp, weight = FontWeight.Normal, color = faint, maxLines = 1, modifier = Modifier.testTag("tg:forwarded")) }
            b.reply?.let { r ->
                Row(Modifier.padding(vertical = 3.dp).testTag("tg:quote")) {
                    Box(Modifier.width(3.dp).heightIn(min = 28.dp).background(faint))
                    Column(Modifier.padding(start = 6.dp)) {
                        r.who?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1) }
                        MetroText(lineOf(r.kind, r.text), size = 13.sp, weight = FontWeight.Normal, color = faint, maxLines = 2)
                    }
                }
            }
            if (b.media != null || b.parts.isNotEmpty()) MediaBlock(b, ink, faint, onView) { onLong?.invoke(b) }
            else if (b.kind != TgKind.Text) MetroText(kindLabel(b.kind), size = 14.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
            if (b.text.isNotEmpty()) RichText(b.text, b.spans, ink, faint, onLink)
            b.link?.let { LinkCard(it, ink, faint, onLink) }
            MetroText(
                (if (b.edited) stringResource(R.string.tg_edited) + " · " else "") + state, size = 11.sp, weight = FontWeight.Normal, color = faint,
                modifier = Modifier.testTag("tg:state"),
            )
        }
    }
}

/** The words of a message with their entities: bold, italic, code and the rest, and links (addresses, names, hashtags) that can be tapped. */
@Composable
private fun RichText(text: String, spans: List<TgSpan>, color: Color, faint: Color, onLink: (TgTarget) -> Unit) {
    val link = rememberUpdatedState(onLink)
    val annotated = remember(text, spans, color) {
        buildAnnotatedString {
            append(text)
            spans.forEach { s ->
                when (s.style) {
                    TgStyle.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
                    TgStyle.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                    TgStyle.Underline -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s.start, s.end)
                    TgStyle.Strike -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s.start, s.end)
                    TgStyle.Code, TgStyle.Pre -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = faint.copy(alpha = 0.25f)), s.start, s.end)
                    TgStyle.Spoiler -> addStyle(SpanStyle(background = faint.copy(alpha = 0.35f)), s.start, s.end)
                    TgStyle.Link -> s.target?.let { t ->
                        addLink(LinkAnnotation.Clickable("tg", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold))) { link.value(t) }, s.start, s.end)
                    }
                }
            }
        }
    }
    BasicText(annotated, Modifier.testTag("tg:text"), style = TextStyle(color = color, fontSize = 18.sp, fontWeight = FontWeight.Normal, fontFamily = MetroFont))
}

@Composable
private fun MessageActions(
    b: TgBubble, canReply: Boolean, onReply: () -> Unit, onCopy: () -> Unit, onForward: () -> Unit, onRetry: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onClose: () -> Unit,
) {
    DialogFrame(onClose) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (b.send == TgSend.Failed) MetroButton(stringResource(R.string.tg_retry), Modifier.fillMaxWidth().testTag("tg:act:retry"), ButtonRole.Primary, onClick = onRetry)
            if (b.send != TgSend.Sending) {
                if (canReply) MetroButton(stringResource(R.string.tg_reply), Modifier.fillMaxWidth().testTag("tg:act:reply"), onClick = onReply)
                if (b.text.isNotEmpty()) MetroButton(stringResource(R.string.tg_copy), Modifier.fillMaxWidth().testTag("tg:act:copy"), onClick = onCopy)
                MetroButton(stringResource(R.string.tg_forward), Modifier.fillMaxWidth().testTag("tg:act:forward"), onClick = onForward)
                if (b.outgoing && b.kind == TgKind.Text && canReply) MetroButton(stringResource(R.string.tg_edit), Modifier.fillMaxWidth().testTag("tg:act:edit"), onClick = onEdit)
            }
            MetroButton(stringResource(R.string.tg_delete), Modifier.fillMaxWidth().testTag("tg:act:delete"), ButtonRole.Danger, onClick = onDelete)
        }
    }
}

/** The question before a message goes: for me, and for everybody where Telegram allows it (it knows the time limits). */
@Composable
private fun DeleteDialog(b: TgBubble, store: TgStore, onDone: () -> Unit) {
    val forAll by produceState(false, b.id) { value = store.properties(b.id)?.canBeDeletedForAllUsers == true }
    DialogFrame(onDone, title = stringResource(R.string.tg_delete_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_delete_me), Modifier.fillMaxWidth().testTag("tg:del:me"), ButtonRole.Danger) { store.delete(b.id, false); onDone() }
            if (forAll) MetroButton(stringResource(R.string.tg_delete_all), Modifier.fillMaxWidth().testTag("tg:del:all"), ButtonRole.Danger) { store.delete(b.id, true); onDone() }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:del:no"), onClick = onDone)
        }
    }
}

/** The chats of the list to send a message to. */
@Composable
private fun ForwardDialog(store: TgStore, onPick: (Long) -> Unit, onClose: () -> Unit) {
    val rows by store.main.collectAsState()
    DialogFrame(onClose, title = stringResource(R.string.tg_forward_title)) {
        LazyColumn(Modifier.heightIn(max = 360.dp).testTag("tg:fwd")) {
            itemsIndexed(rows, key = { _, r -> r.id }) { _, r ->
                Row(Modifier.fillMaxWidth().metroPress(onClick = { onPick(r.id) }).padding(vertical = 8.dp).testTag("tg:fwd:chat"), verticalAlignment = Alignment.CenterVertically) {
                    TgAvatar(r.title, 36.dp, face = r.face)
                    Box(Modifier.size(10.dp))
                    MetroText(r.title, size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                }
            }
        }
    }
}
