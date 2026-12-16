package com.metrowin.metrogram.telegram

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.Context
import android.widget.Toast
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.metrowin.metrogram.R
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.graphics.toArgb
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.AppBar
import com.metrowin.metrogram.ui.AppBarItem
import com.metrowin.metrogram.ui.AppTitleLine
import com.metrowin.metrogram.ui.BubbleShape
import com.metrowin.metrogram.lock.ScreenGuard
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroFont
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextBox
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.dayOf
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * One chat, or one topic of a forum, or the thread of the answers to a message: the bubbles (the newest at the bottom, older pages when the top is reached), the
 * box to write in, and what is done to a message with a long press. The text in the box is kept by Telegram as the draft of the chat, not here; messages are read
 * (told to Telegram) only when they are on the screen and this screen is in front. What the person may do is asked of the rights of the chat before a command is shown.
 */
@Composable
internal fun TgConversationPage(
    chatId: Long, topic: TgTopic?, s: TgSession, offline: Boolean, onBack: () -> Unit, onOpen: (Long) -> Unit, onInfo: () -> Unit, onThread: (Long, TgTopic.Thread) -> Unit,
    onTimeline: () -> Unit = {},
) {
    val store = s.store
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conv by store.conv.collectAsState()
    val c = conv?.takeIf { it.chatId == chatId }
    // The box keeps its selection with its text: the buttons over it style what is selected.
    var box by remember(chatId) { mutableStateOf(TextFieldValue("")) }
    val text = box.text
    fun put(t: String) { box = TextFieldValue(t, TextRange(t.length)) }
    var replyTo by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var quote by remember(chatId) { mutableStateOf<TgQuote?>(null) }
    var external by remember(chatId) { mutableStateOf<TgExternal?>(null) }
    var editing by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var actions by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var deleting by remember(chatId) { mutableStateOf<List<Long>?>(null) }
    var forwarding by remember(chatId) { mutableStateOf<List<Long>?>(null) }
    var quoting by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var selected by remember(chatId) { mutableStateOf<List<Long>?>(null) }
    var link by remember(chatId) { mutableStateOf<String?>(null) }
    // L8: a file that looks dangerous waits for a yes; a message with private data, too (ideas 73 and 77).
    var fileAsk by remember(chatId) { mutableStateOf<Pair<TgMedia.Doc, () -> Unit>?>(null) }
    var sensitiveAsk by remember(chatId) { mutableStateOf<Pair<String, Set<TgSensitive>>?>(null) }
    var tme by remember(chatId) { mutableStateOf<Pair<TgTme, String>?>(null) }
    var searching by remember(chatId) { mutableStateOf(false) }
    var query by remember(chatId) { mutableStateOf("") }
    var restored by remember(chatId) { mutableStateOf(false) }
    var viewing by remember(chatId) { mutableStateOf<Long?>(null) }
    var onceAsk by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var onceOpen by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var recording by remember(chatId) { mutableStateOf(false) }
    var locked by remember(chatId) { mutableStateOf(false) }
    val drafts by store.voiceDrafts.collectAsState()
    val voiceDraft = drafts[chatId]
    var cancelling by remember(chatId) { mutableStateOf(false) }
    var silent by remember(chatId) { mutableStateOf(false) }
    var sendAsOpen by remember(chatId) { mutableStateOf(false) }
    var reporting by remember(chatId) { mutableStateOf<Long?>(null) }
    var options by remember(chatId) { mutableStateOf(false) }
    var scheduling by remember(chatId) { mutableStateOf(false) }
    var scheduledList by remember(chatId) { mutableStateOf(false) }
    var templates by remember(chatId) { mutableStateOf(false) }
    var linkOpt by remember(chatId) { mutableStateOf(TgLinkOpt.Normal) }
    var list by remember(chatId) { mutableStateOf<Int?>(null) }
    var listTick by remember(chatId) { mutableIntStateOf(0) }
    var confirmUnpinAll by remember(chatId) { mutableStateOf(false) }
    var org by remember(chatId) { mutableStateOf<OrgDialog?>(null) }
    var adDialog by remember(chatId) { mutableStateOf<Pair<TgSponsored, Boolean>?>(null) }
    val content = s.content
    var panel by remember(chatId) { mutableStateOf(false) }
    var reader by remember(chatId) { mutableStateOf<Pair<String, String>?>(null) }
    val translations = remember(chatId) { mutableStateMapOf<Long, String>() }
    // A chat set to translate by itself: each incoming message with words is asked once, the last few first; a failure is not asked again.
    val localData by store.local.data.collectAsState()
    val autoTr = chatId in localData.autoTranslate && c?.kind != TgChatKind.Secret
    val tried = remember(chatId) { mutableSetOf<Long>() }
    LaunchedEffect(autoTr, c?.bubbles?.size) {
        if (!autoTr || content == null) return@LaunchedEffect
        c?.bubbles.orEmpty().takeLast(30).filter { !it.outgoing && it.id > 0 && it.text.isNotBlank() && it.id !in tried && it.id !in translations }.forEach { b ->
            tried += b.id
            content.translate(chatId, b.id)?.let { translations[b.id] = it }
        }
    }
    // A site asks to log the person in: the message, the button and what the site is.
    var loginAsk by remember(chatId) { mutableStateOf<Triple<Long, Long, TgLoginAsk>?>(null) }
    var webAsk by remember(chatId) { mutableStateOf<Triple<String, Long, String>?>(null) }
    var webLaunch by remember(chatId) { mutableLongStateOf(0L) }
    var botAnswer by remember(chatId) { mutableStateOf<TgCallbackAnswer?>(null) }
    var commands by remember(chatId) { mutableStateOf(false) }
    var kbHidden by remember(chatId) { mutableStateOf(false) }
    // A button of the keyboard of a bot asks for people or a chat: the button and the message that holds the keyboard.
    var askBtn by remember(chatId) { mutableStateOf<Pair<TgAsk, Long>?>(null) }
    var pollCmd by remember(chatId) { mutableStateOf<Pair<TgBubble, PollCmd>?>(null) }
    // The small tools of the conversation (who reacted, who saw, a phone or card number, a tag, the link of a moment, cleaning a group).
    var reactorsOf by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var seenOf by remember(chatId) { mutableStateOf<Long?>(null) }
    var forwardsOf by remember(chatId) { mutableStateOf<Long?>(null) }
    var phoneAsk by remember(chatId) { mutableStateOf<String?>(null) }
    var dateAsk by remember(chatId) { mutableStateOf<Int?>(null) }
    var cardAsk by remember(chatId) { mutableStateOf<String?>(null) }
    var tagAsk by remember(chatId) { mutableStateOf<String?>(null) }
    var linkAtOf by remember(chatId) { mutableStateOf<Long?>(null) }
    var delBy by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    val webApp = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { webLaunch.takeIf { it != 0L }?.let { id -> webLaunch = 0L; scope.launch { content.closeWebApp(id) } } }
    val recorder = LocalVoiceRecorder.current ?: remember { MediaVoiceRecorder(context) }
    // "Voice" of a favorite: the chat opens with the recording already going (kept open, like a slide up), if the microphone is allowed; otherwise it is only the chat, and the hold on the microphone asks.
    LaunchedEffect(chatId) {
        if (com.metrowin.metrogram.notify.TgOpen.voice.value == chatId) {
            com.metrowin.metrogram.notify.TgOpen.voice.value = 0
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED && recorder.start()) { locked = true; recording = true }
        }
    }
    val attach = rememberAttach(store, { replyTo?.id ?: 0L }, { c?.kind == TgChatKind.Private }, { c?.kind })

    DisposableEffect(chatId, topic) {
        store.open(chatId, topic)
        onDispose { store.close() }
    }
    // The draft kept by Telegram comes into the box once, when the chat is opened; an answer left from another chat waits for this one.
    LaunchedEffect(c?.chatId) { if (c != null && !restored) { restored = true; if (text.isEmpty()) put(c.draft); store.takeExternal(chatId)?.let { external = it } } }
    val draft by rememberUpdatedState(text)
    val inEdit by rememberUpdatedState(editing)
    val inReply by rememberUpdatedState(replyTo)
    // The text left in the box goes to Telegram as the draft when the screen goes away or the app leaves the front (an edit is not a draft).
    fun keep() { if (restored && inEdit == null) store.saveDraft(chatId, draft, inReply?.id ?: 0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keep() }
    DisposableEffect(chatId) { onDispose { keep() } }
    BackHandler(enabled = searching || replyTo != null || editing != null || selected != null || external != null) {
        when {
            selected != null -> selected = null
            searching -> { searching = false; query = "" }
            editing != null -> { editing = null; put("") }
            external != null -> external = null
            else -> { replyTo = null; quote = null }
        }
    }

    val results by produceState(emptyList<TgBubble>(), query, searching) {
        value = emptyList()
        if (searching && query.isNotBlank()) { delay(300); value = store.searchInChat(query) }
    }
    val tapLink: (TgTarget) -> Unit = { target ->
        when (target) {
            is TgTarget.Url -> { val t = tmeOf(target.url); if (t != null) tme = t to target.url else link = safeUrl(target.url) }
            is TgTarget.Mention -> scope.launch { store.publicChat(target.name)?.let(onOpen) }
            is TgTarget.Hashtag -> tagAsk = target.tag
            is TgTarget.Phone -> phoneAsk = target.number
            is TgTarget.Card -> cardAsk = target.number
            is TgTarget.Time -> Unit
            is TgTarget.When -> dateAsk = target.at
            is TgTarget.Chat -> onOpen(target.id)
            is TgTarget.User -> scope.launch { store.privateChat(target.id)?.let(onOpen) }
        }
    }
    val botButton: (TgBubble, TgButton) -> Unit = { b, btn ->
        when (btn.kind) {
            TgBtnKind.Callback -> scope.launch {
                content.callback(b.id, btn.payload)?.let { a ->
                    if (a.url.isNotBlank()) tapLink(TgTarget.Url(a.url)) else if (a.alert) botAnswer = a else if (a.text.isNotBlank()) Toast.makeText(context, a.text, Toast.LENGTH_LONG).show()
                }
            }
            TgBtnKind.Url -> tapLink(TgTarget.Url(btn.payload))
            // "Log in with Telegram": the site is named by Telegram, and nothing opens before the person says yes.
            TgBtnKind.Login -> scope.launch {
                val id = btn.payload.toLongOrNull() ?: return@launch
                val r = s.account.loginInfo(chatId, b.id, id)
                r.value?.second?.let { tapLink(TgTarget.Url(it)) }
                r.value?.first?.let { loginAsk = Triple(b.id, id, it) }
                r.error?.let(store::setNotice)
            }
            TgBtnKind.WebApp -> webAsk = Triple(b.sender ?: c?.title.orEmpty(), b.senderId.takeIf { it != 0L } ?: c?.botId ?: 0L, btn.payload)
            else -> Unit
        }
    }
    val protectedContent = c?.protectedContent == true
    val openThread: (TgBubble) -> Unit = { b -> scope.launch { store.thread(chatId, b.id)?.let { (chat, t) -> onThread(chat, t) } } }
    // What is typed at the caret asks for suggestions (names, tags, commands, emoji).
    val trigger = if (editing == null && box.selection.collapsed) TgComplete.trigger(box.text, box.selection.start) else null
    val suggestions by produceState(emptyList<TgSuggest>(), trigger) {
        value = emptyList()
        if (trigger != null) { if (trigger.kind != TgTrigger.Kind.Emoji) delay(150); value = store.suggest(trigger) }
    }
    // `@bot words` asks the bot for results (only after the space, so that a plain mention asks nothing).
    val inlineAsk = if (editing == null) TgInline.parse(text) else null
    val inlineList by produceState<TgInlineList?>(null, inlineAsk) {
        value = null
        if (inlineAsk != null) { delay(500); value = content.inlineResults(inlineAsk.first, inlineAsk.second) }
    }
    // The small sound and buzz of the chat (both off unless chosen in the look settings).
    val view = androidx.compose.ui.platform.LocalView.current
    val cue: (Boolean) -> Unit = { out ->
        if (TgLook.chatSounds) context.getSystemService(android.media.AudioManager::class.java)?.playSoundEffect(if (out) android.media.AudioManager.FX_KEYPRESS_RETURN else android.media.AudioManager.FX_KEYPRESS_STANDARD)
        if (TgLook.touchBuzz && out) view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
    }
    val lastIn = c?.bubbles?.lastOrNull()?.takeIf { !it.outgoing && it.id > 0 }?.id ?: 0L
    var seenIn by remember(chatId) { mutableLongStateOf(-1L) }
    LaunchedEffect(lastIn) { if (seenIn >= 0 && lastIn > seenIn) cue(false); if (c != null) seenIn = lastIn }
    val doSend = { body: String ->
        cue(true)
        val e = editing
        if (e != null) store.edit(e.id, body) else store.send(body, replyTo?.id ?: 0, silent, quote, 0, linkOpt, external)
        put(""); editing = null; replyTo = null; quote = null; external = null; linkOpt = TgLinkOpt.Normal
    }
    val sendNow = {
        val body = text.trim()
        // A picture or a file may lose its words: an empty caption is a way to edit it.
        if (body.isNotEmpty() || editing?.let { store.canReplace(it.id) } == true) {
            // An IBAN, a card number or a password in a message to a group or a channel: the person is asked first (idea 77).
            val kinds = if (TgSafe.sensitive && (c?.kind == TgChatKind.Group || c?.kind == TgChatKind.Channel)) TgSensitiveData.find(body) else emptySet()
            if (kinds.isNotEmpty()) sensitiveAsk = body to kinds else doSend(body)
        }
    }
    // The keys of a physical keyboard (idea 91): send, search in the chat.
    TgKeyHandler(TgShortcut.Send) { if (editing != null || c?.canWrite == true) sendNow() }
    TgKeyHandler(TgShortcut.Search) { searching = !searching; if (!searching) query = "" }
    // Ctrl and the up arrow: the last text this account sent goes back into the box to be changed.
    TgKeyHandler(TgShortcut.EditLast) {
        if (editing == null) c?.bubbles?.lastOrNull { it.outgoing && it.kind == TgKind.Text && it.id > 0 && (it.send == TgSend.Sent || it.send == TgSend.Read) }?.let { b -> replyTo = null; quote = null; editing = b; put(TgMarks.toMarks(b.text, b.spans)) }
    }
    // A shake of the phone asks whether to throw the draft away (idea 90; only with a draft in the box and only if the person turned it on).
    var shaken by remember(chatId) { mutableStateOf(false) }
    TgShakeEffect(TgLook.shake && editing == null && text.isNotBlank()) { shaken = true }
    val selecting = selected != null
    // A double tap on a message reacts to it with the first reaction Telegram offers, or takes back the reaction that is already mine (idea 90).
    val doubleReact: ((TgBubble) -> Unit)? = if (TgLook.doubleTap && !selecting) { b ->
        if (b.send == TgSend.Sent || b.send == TgSend.Read) scope.launch {
            val mine = b.reactions.firstOrNull { it.mine }
            if (mine != null) store.react(b.id, mine.emoji, true) else store.availableReactions(b.id).let { all -> store.defaultReaction?.takeIf { it in all } ?: all.firstOrNull() }?.let { store.react(b.id, it, false) }
        }
    } else null
    val toggle: (Long) -> Unit = { id -> selected = selected?.let { if (id in it) it - id else it + id } }
    // A long press while choosing takes every message from the last one chosen to this one.
    val range: (Long) -> Unit = { id ->
        val ids = c?.bubbles.orEmpty().flatMap { it.parts.ifEmpty { listOf(it) } }.map { it.id }
        val from = ids.indexOf(selected?.lastOrNull() ?: id).let { if (it < 0) ids.indexOf(id) else it }
        val to = ids.indexOf(id)
        selected = selected?.let { cur -> if (from < 0 || to < 0) cur + id else (cur + ids.subList(minOf(from, to), maxOf(from, to) + 1).filter { it > 0 }).distinct() }
    }

    // What a screen reader offers on a message besides its text: answer, forward, delete (the menu of the message stays behind a double tap).
    val sayReply = stringResource(R.string.tg_reply)
    val sayForward = stringResource(R.string.tg_forward)
    val sayDelete = stringResource(R.string.tg_delete)
    val a11y: (TgBubble) -> List<androidx.compose.ui.semantics.CustomAccessibilityAction> = { b ->
        if (selecting || b.id <= 0) emptyList() else buildList {
            if (c?.canWrite == true) add(androidx.compose.ui.semantics.CustomAccessibilityAction(sayReply) { editing = null; quote = null; replyTo = b; true })
            if (!protectedContent) add(androidx.compose.ui.semantics.CustomAccessibilityAction(sayForward) { forwarding = listOf(b.id); true })
            add(androidx.compose.ui.semantics.CustomAccessibilityAction(sayDelete) { deleting = listOf(b.id); true })
        }
    }
    // The dialogs sit over the page in a box of their own: in the frame (a column) they would be put under it.
    val fileGuard: (TgMedia.Doc, () -> Unit) -> Unit = { m, open -> if (TgSafe.fileWarn && TgFileCheck.check(m.name, m.mime).isNotEmpty()) fileAsk = m to open else open() }
    // The messages uncovered by the privacy screen are covered again when the chat is left.
    DisposableEffect(chatId) { onDispose { TgCover.hideAll() } }
    CompositionLocalProvider(
        LocalTgA11y provides a11y, LocalTgRange provides (if (selecting) range else null), LocalTgButtons provides botButton, LocalTgTranslations provides translations, LocalTgPollCommand provides { b, cmd -> pollCmd = b to cmd }, LocalTgChatId provides chatId, LocalTgFileGuard provides fileGuard,
        LocalTgTimeTap provides { id, sec ->
            // A time in the words opens the video of that message (or of the one it answers) at that moment.
            val all = c?.bubbles.orEmpty().flatMap { it.parts.ifEmpty { listOf(it) } }
            val own = all.firstOrNull { it.id == id }
            val target = listOfNotNull(own, own?.reply?.id?.let { rid -> all.firstOrNull { it.id == rid } }).firstOrNull { it.media is TgMedia.Clip }
            (target?.media as? TgMedia.Clip)?.let { clip -> store.box.setPosition(clip.file.id, sec * 1000, clip.duration * 1000); viewing = target.id }
        },
    ) {
    Box(Modifier.fillMaxSize().acceptDrops(c?.canWrite == true) { d -> if (d.uris.isNotEmpty()) attach.drop(d.uris) else if (d.text.isNotEmpty()) put(box.text + d.text) }) {
    Column(Modifier.fillMaxSize()) {
        ThreadTitle(c?.title.orEmpty(), c?.kind == TgChatKind.Secret, c?.typing?.let { if (it.isBlank()) stringResource(R.string.tg_typing) else stringResource(R.string.tg_typing_names, it) }, c?.face, onInfo)
        ConnectionLine(offline, false, Modifier.padding(horizontal = 24.dp))
        NoticeLine(store, Modifier.padding(horizontal = 24.dp))
        if (c != null && c.kind == TgChatKind.Secret) SecretBanner(c, s)
        c?.pinned?.let { p -> PinnedBar(p, Modifier.metroPress(onClick = { list = LIST_PINNED }).testTag("tg:pinbar")) }
        if (c?.hasScheduled == true) MetroText(
            "⏰ " + stringResource(R.string.tg_c_scheduled), Modifier.padding(horizontal = 24.dp, vertical = 4.dp).metroPress(onClick = { scheduledList = true }).testTag("tg:scheduledbar"),
            size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1,
        )
        if (searching) MetroTextField(query, { query = it }, stringResource(R.string.tg_search_in), Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("tg:insearch"))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (searching && query.isNotBlank()) {
                if (results.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.padding(horizontal = 24.dp).testTag("tg:noresults"))
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("tg:results"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(results, key = { _, b -> b.id }) { _, b -> Bubble(b, tapLink, null, {}, { _, _ -> }, {}) }
                }
            } else if (c != null) {
                // A chat with a bot where nobody wrote yet: what the bot says, and Start.
                if (c.botId != 0L && c.bubbles.isEmpty() && c.atStart && !c.loading) BotIntro(c.botId, chatId, s)
                Bubbles(
                    c, store, tapLink, onLong = { if (selecting) toggle(it.id) else actions = it }, onView = { id -> if (selecting) toggle(id) else c.bubbles.firstOrNull { it.id == id }?.takeIf { it.oneView }?.let { onceAsk = it } ?: run { viewing = id } },
                    onReact = { b, r -> store.react(b.id, r.emoji, r.mine, r.custom) }, onThread = openThread, onAd = { a, w -> adDialog = a to w }, marked = selected.orEmpty(),
                    bg = rememberBackground(chatId, store.local), onDouble = doubleReact,
                )
                Row(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (c.mentions > 0) MetroButton("@ ${c.mentions}", Modifier.testTag("tg:mentions")) { list = LIST_MENTIONS }
                    if (c.reactions > 0) MetroButton("♥ ${c.reactions}", Modifier.testTag("tg:reactionsbtn")) { list = LIST_REACTIONS }
                }
            }
        }
        if (selecting) {
            SelectionBar(
                selected.orEmpty().size, c, protectedContent,
                onForward = { forwarding = selected.orEmpty().sorted() },
                onCopy = {
                    val ids = selected.orEmpty().toSet()
                    val joined = c?.bubbles.orEmpty().flatMap { it.parts.ifEmpty { listOf(it) } }.filter { it.id in ids && it.text.isNotEmpty() }.joinToString("\n") { it.text }
                    TgClip.copy(context, joined)
                    selected = null
                },
                onSave = { val ids = selected.orEmpty().sorted(); selected = null; scope.launch { if (store.saveToSaved(ids)) Toast.makeText(context, R.string.tg_c_saved_done, Toast.LENGTH_SHORT).show() } },
                onDelete = { deleting = selected.orEmpty().sorted() },
                onCancel = { selected = null },
            )
        } else if (c != null && c.kind == TgChatKind.Channel && !c.rights.member) {
            MetroButton(stringResource(R.string.tg_g_join), Modifier.fillMaxWidth().padding(16.dp).testTag("tg:joinchannel"), ButtonRole.Primary) { scope.launch { s.info.join(chatId) } }
        } else if (c != null && !c.canWrite) PageNote(stringResource(R.string.tg_cannot_write), Modifier.padding(horizontal = 24.dp, vertical = 8.dp).testTag("tg:readonly"))
        else if (c != null) {
            external?.let { x -> Context(stringResource(R.string.tg_c_reply_private, x.who ?: ""), lineOf(x.kind, x.text), "tg:extbar") { external = null } }
            replyTo?.let { r -> Context((r.sender ?: r.reply?.who)?.let { stringResource(R.string.tg_replying, it) } ?: stringResource(R.string.tg_reply), quote?.text ?: lineOf(r.kind, r.text), "tg:replybar", r.media ?: r.parts.firstOrNull()?.media) { replyTo = null; quote = null } }
            editing?.let { e -> Context(stringResource(R.string.tg_editing), lineOf(e.kind, e.text), "tg:editbar") { editing = null; put("") } }
            if (c.botId != 0L || c.keyboard != null) {
                val menu by produceState<Pair<String, String>?>(null, c.botId) { value = if (c.botId != 0L) content.menuApp(c.botId) else null }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (c.botId != 0L) Toggle("/", false, "tg:bot:commands") { commands = true }
                    menu?.let { (name, url) -> Toggle("▣ " + name.ifBlank { stringResource(R.string.tg_r_app_menu) }, false, "tg:bot:menu") { webAsk = Triple(c.title, c.botId, url) } }
                    if (c.keyboard != null && kbHidden) Toggle("⌨", false, "tg:bot:keyboard") { kbHidden = false }
                }
            }
            c.keyboard?.takeIf { !kbHidden }?.let { kb -> BotKeyboard(kb, onText = { t -> store.send(t) }, onHide = { kbHidden = true }, onAsk = { b -> b.ask?.let { askBtn = it to kb.source } }) }
            inlineList?.let { l -> InlineResults(l) { h -> store.sendInline(l.queryId, h.id, 0); put("") } }
            // Alone in the box, an emoji brings the stickers Telegram suggests for it.
            if (editing == null && c.rights.canMedia && text.trim().length in 1..8 && TgContentText.isEmoji(text.trim())) {
                StickerSuggest(content, text.trim(), chatId) { st -> content.sendSticker(st, replyTo?.id ?: 0); replyTo = null; quote = null; put("") }
            }
            if (panel && editing == null && !recording) TgPanel(
                content,
                onEmoji = { e -> val a = box.selection.min; val z = box.selection.max; val joined = box.text.substring(0, a) + e + box.text.substring(z); box = TextFieldValue(joined, TextRange(a + e.length)) },
                onSticker = { st -> content.sendSticker(st, replyTo?.id ?: 0); replyTo = null; quote = null },
                onGif = { g -> content.sendGif(g, replyTo?.id ?: 0); replyTo = null; quote = null },
                // The room of the panel follows the screen: a third of it, less while the keyboard is up, so that the messages and the box are never pushed out.
                maxHeight = (LocalConfiguration.current.screenHeightDp * (if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) 0.22f else 0.36f)).dp.coerceIn(120.dp, 320.dp),
                tools = {
                    ComposeTools(
                        box, { box = it }, if (c.kind != TgChatKind.Private && c.kind != TgChatKind.Bot && c.kind != TgChatKind.Secret) silent else null, { silent = !silent },
                        onTemplates = { templates = true }, onOptions = { options = true }, onSendAs = if (c.sendAs) ({ sendAsOpen = true }) else null,
                    )
                },
            )
            Suggestions(suggestions) { sg ->
                if (trigger != null) { val e = TgComplete.apply(box.text, trigger, box.selection.start, sg.insert); box = TextFieldValue(e.text, TextRange(e.start, e.end)) }
            }
            c.sendAsChat?.let { PageNote(stringResource(R.string.tg_a_as_line, it), Modifier.padding(horizontal = 16.dp).testTag("tg:sendas:line")) }
            VoiceQueueBar()
            if (locked) LockedRecordingBar(
                recorder,
                onStop = { locked = false; recording = false; recorder.stop()?.let { store.setVoiceDraft(chatId, it) } },
                onCancel = { locked = false; recording = false; recorder.cancel() },
            ) else if (voiceDraft != null) VoiceDraftBar(voiceDraft, onSend = { store.sendVoiceDraft() }, onDelete = { store.setVoiceDraft(chatId, null) })
            else {
                // One clean row, as on the stock Windows Phone messages: attach, the box, emoji, and one button that is the microphone while the box is empty and "send" after. The styles, phrases and
                // options of the send are in the panel of the emoji (a tab), so nothing else crowds the row.
                val micShown = editing == null && text.isBlank() && c.rights.canMedia && voiceSupported()
                val keyboard = LocalSoftwareKeyboardController.current
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).testTag("tg:bar"), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Without the right to send media the "+" is not offered.
                    if (editing == null && !recording && c.rights.canMedia) MetroText(
                        "+", Modifier.size(BAR_BUTTON).border(2.dp, LocalAccent.current).metroPress(onClick = attach.open).wrapContentSize().semantics { contentDescription = context.getString(R.string.tg_bar_attach) }.testTag("tg:attach"),
                        size = 28.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, textAlign = TextAlign.Center,
                    )
                    if (recording) RecordingBar(cancelling, Modifier.weight(1f))
                    else Box(Modifier.weight(1f).heightIn(max = 140.dp)) {
                        MetroTextBox(box, { v -> val grew = v.text != box.text; box = v.copy(text = v.text.take(TgStore.MAX_TEXT)); if (grew && v.text.isNotEmpty() && editing == null) store.typing() }, stringResource(R.string.tg_msg_hint), Modifier.testTag("tg:field"))
                    }
                    if (editing == null && !recording) MetroText(
                        "☺", Modifier.size(BAR_BUTTON).border(2.dp, if (panel) LocalAccent.current else LocalMetroColors.current.subtle).metroPress(onClick = { panel = !panel; if (panel) keyboard?.hide() }).wrapContentSize()
                            .semantics { contentDescription = context.getString(R.string.tg_r_panel) }.testTag("tg:panelbtn"),
                        size = 20.sp, weight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    )
                    // Hold to record (Android 10 and later: the system makes OGG with Opus only from there); the box says how to cancel. It is the last button, so it does not move when the others come and go.
                    if (micShown) MicButton(recorder, { store.sendVoice(it.file, it.seconds) }, { on, cancel -> recording = on; cancelling = cancel }, Modifier, onLocked = { locked = true; recording = true })
                    else if (!recording) MetroText(
                        "➤", Modifier.size(BAR_BUTTON).background(LocalAccent.current).metroPress(onClick = sendNow, onLongClick = { if (editing == null) options = true }).wrapContentSize()
                            .semantics { contentDescription = context.getString(R.string.tg_send) }.testTag("tg:send"),
                        size = 20.sp, weight = FontWeight.SemiBold, color = onAccent(), textAlign = TextAlign.Center,
                    )
                }
            }
        }
        AppBar(
            listOf(
                AppBarItem(Mark.Search, stringResource(R.string.tg_search_in)) { searching = !searching; if (!searching) query = "" },
                AppBarItem(Mark.Calendar, stringResource(R.string.tg_o_timeline), onTimeline),
                AppBarItem(Mark.Pin, stringResource(R.string.tg_l11_first)) { list = LIST_FIRST },
            ),
        )
    }

    viewing?.let { id -> TgViewer(viewables(c?.bubbles.orEmpty()), id, store, onForward = { forwarding = listOf(it.id) }, onClose = { viewing = null }, locked = protectedContent) }
    onceAsk?.let { b ->
        DialogFrame({ onceAsk = null }, title = stringResource(R.string.tg_m_once_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroText(stringResource(R.string.tg_m_once_ask), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroButton(stringResource(R.string.tg_m_once_open), Modifier.weight(1f).testTag("tg:once:open"), ButtonRole.Primary) { onceAsk = null; onceOpen = b }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:once:no")) { onceAsk = null }
                }
            }
        }
    }
    onceOpen?.let { b ->
        ScreenGuard.Force()
        TgViewer(listOf(b), b.id, store, onForward = {}, onClose = { onceOpen = null; store.openContent(chatId, b.id) }, locked = true, noForward = true)
    }
    attach.dialogs()
    actions?.let { b ->
        MessageActions(
            b, c, store,
            onReply = { actions = null; editing = null; quote = null; replyTo = b },
            onQuote = { actions = null; quoting = b },
            onPrivate = { actions = null; scope.launch { store.replyInPrivate(b)?.let(onOpen) } },
            onSelect = { actions = null; selected = listOf(b.id) },
            onDevice = { actions = null; if (b.media == null || !store.saveToDevice(chatId, b.media)) Toast.makeText(context, R.string.tg_save_device_no, Toast.LENGTH_SHORT).show() },
            onSave = { actions = null; scope.launch { if (store.saveToSaved(listOf(b.id))) Toast.makeText(context, R.string.tg_c_saved_done, Toast.LENGTH_SHORT).show() } },
            onCopy = { actions = null; TgClip.copy(context, b.text); codeCopied(context, b.text) },
            onForward = { actions = null; forwarding = listOf(b.id) },
            onRetry = { actions = null; store.retry(b.id) },
            // What the message looked like comes back as signs, so that changing a word does not lose its styles.
            onReplace = { actions = null; attach.replace(b.id) },
            onEdit = { actions = null; replyTo = null; quote = null; editing = b; put(TgMarks.toMarks(b.text, b.spans)) },
            onDelete = { actions = null; deleting = listOf(b.id) },
            onThread = { actions = null; openThread(b) },
            onCopyLink = { actions = null; scope.launch { store.messageLink(chatId, b.id, topic is TgTopic.Thread)?.let { copy(context, it); Toast.makeText(context, R.string.tg_o_link_done, Toast.LENGTH_SHORT).show() } } },
            onOpenLink = { actions = null; scope.launch { store.messageLink(chatId, b.id, topic is TgTopic.Thread)?.let { tapLink(TgTarget.Url(it)) } } },
            onLater = { actions = null; org = OrgDialog.Later(chatId, c?.title.orEmpty(), b.id) },
            onReport = { actions = null; reporting = b.id },
            rich = RichActions(
                translated = translations.containsKey(b.id),
                onTranslate = {
                    actions = null
                    if (translations.containsKey(b.id)) translations.remove(b.id)
                    else scope.launch { content.translate(chatId, b.id)?.let { translations[b.id] = it } ?: Toast.makeText(context, R.string.tg_r_tr_none, Toast.LENGTH_SHORT).show() }
                },
                onRead = { actions = null; reader = (c?.title.orEmpty()) to b.text },
                onOffline = { actions = null; Toast.makeText(context, if (content.queuePost(chatId, b.id, c?.title.orEmpty())) R.string.tg_r_off_added else R.string.tg_r_off_full, Toast.LENGTH_SHORT).show(); scope.launch { content.prefetch() } },
                onSaveGif = { id -> actions = null; scope.launch { if (content.saveGif(id)) Toast.makeText(context, R.string.tg_r_gif_kept, Toast.LENGTH_SHORT).show() } },
                onStopLive = { actions = null; scope.launch { content.stopLive(chatId, b.id) } },
            ),
            tools = ToolActions(
                canSeeViewers = { id -> s.conv.canSeeViewers(id) },
                onReactors = { actions = null; reactorsOf = b },
                onViewers = { actions = null; seenOf = b.id },
                onQuick = { e -> scope.launch { if (s.conv.setQuickReaction(e)) Toast.makeText(context, context.getString(R.string.tg_l11_quick_done, e), Toast.LENGTH_SHORT).show() } },
                onDeleteBy = { actions = null; delBy = b },
                onSpam = { actions = null; scope.launch { if (s.conv.reportSpam(chatId, listOf(b.id))) Toast.makeText(context, R.string.tg_l11_spam_done, Toast.LENGTH_SHORT).show() } },
                onLinkAt = { actions = null; linkAtOf = b.id },
                onHeard = { actions = null; store.openContent(chatId, b.id) },
                onAlbum = { actions = null; val n = s.files.fetchAlbum(b); Toast.makeText(context, context.getString(R.string.tg_l15_album_started, n), Toast.LENGTH_SHORT).show() },
                onRemoveFile = { actions = null; scope.launch { if (!s.files.removeLocal(b)) Toast.makeText(context, R.string.tg_l15_remove_fail, Toast.LENGTH_SHORT).show() } },
                onForwards = { actions = null; forwardsOf = b.id },
                onCopyPhoto = { actions = null; Toast.makeText(context, if (copyPicture(context, s.files.fileOf(b.media)?.path)) R.string.tg_l15_photo_copied else R.string.tg_l15_photo_copy_fail, Toast.LENGTH_SHORT).show() },
            ),
            onClose = { actions = null },
        )
    }
    reactorsOf?.let { b -> ReactorsDialog(chatId, b, s, store.chatOf(chatId)?.canBeReported == true) { reactorsOf = null } }
    seenOf?.let { id -> ViewersDialog(chatId, id, s) { seenOf = null } }
    forwardsOf?.let { id -> ForwardsDialog(chatId, id, s, onOpen) { forwardsOf = null } }
    phoneAsk?.let { n -> PhoneDialog(n, s, onOpen) { phoneAsk = null } }
    dateAsk?.let { at ->
        ConfirmDialog(
            stringResource(R.string.tg_l23_date), java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(at * 1000L)), stringResource(R.string.tg_l23_date_add), "tg:date",
            onYes = {
                dateAsk = null
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_INSERT, android.provider.CalendarContract.Events.CONTENT_URI)
                            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, at * 1000L).putExtra(android.provider.CalendarContract.Events.TITLE, c?.title.orEmpty()).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            onNo = { dateAsk = null },
        )
    }
    cardAsk?.let { n -> CardDialog(n, s) { cardAsk = null } }
    tagAsk?.let { t -> TagDialog(t, s, onHere = { searching = true; query = t }, onOpen = onOpen) { tagAsk = null } }
    linkAtOf?.let { id -> LinkAtDialog(chatId, id, topic is TgTopic.Thread, s) { linkAtOf = null } }
    delBy?.let { b ->
        ConfirmDialog(stringResource(R.string.tg_l11_del_by, b.sender ?: ""), stringResource(R.string.tg_l11_del_by_ask), stringResource(R.string.tg_delete), "tg:delby", { delBy = null; scope.launch { s.conv.deleteAllBy(chatId, b.senderId) } }, { delBy = null })
    }
    OrgDialogs(org, store.local) { org = null }
    if (sendAsOpen) SendAsDialog(chatId, s) { sendAsOpen = false }
    reporting?.let { id -> ReportDialog(chatId, listOf(id), s) { reporting = null } }
    quoting?.let { b -> QuoteDialog(b, onQuote = { q -> quoting = null; editing = null; replyTo = b; quote = q }, onClose = { quoting = null }) }
    deleting?.let { ids -> DeleteDialog(ids, store, onDone = { deleting = null; selected = null }) }
    forwarding?.let { ids -> ForwardDialog(store, onSend = { to, copy, noCaption -> forwarding = null; selected = null; store.forward(ids, to, copy, noCaption) }, onClose = { forwarding = null }) }
    if (options) SendOptionsDialog(
        TgMarks.hasLink(text), linkOpt, { linkOpt = it }, text.isNotBlank() && editing == null, c?.hasScheduled == true,
        onSchedule = { options = false; scheduling = true }, onScheduled = { options = false; scheduledList = true }, onClose = { options = false },
    )
    if (scheduling) SchedulePicker(
        0, c?.kind == TgChatKind.Private,
        onPick = { at -> scheduling = false; store.send(text, replyTo?.id ?: 0, silent, quote, at, linkOpt, external); put(""); replyTo = null; quote = null; external = null; linkOpt = TgLinkOpt.Normal },
        onOnline = { scheduling = false; store.send(text, replyTo?.id ?: 0, silent, quote, 0, linkOpt, external, whenOnline = true); put(""); replyTo = null; quote = null; external = null; linkOpt = TgLinkOpt.Normal },
        onClose = { scheduling = false },
    )
    if (scheduledList) ScheduledDialog(store, c?.kind == TgChatKind.Private, onClose = { scheduledList = false })
    if (templates) {
        val name = c?.title.orEmpty().let { if (c?.kind == TgChatKind.Group || c?.kind == TgChatKind.Channel) it else TgTemplates.firstName(it) }.takeIf { c?.saved != true }.orEmpty()
        val nowDate = Date()
        TemplatesDialog(
            start = text,
            fill = { t -> TgTemplates.fill(t, name, DateFormat.getDateFormat(context).format(nowDate), DateFormat.getTimeFormat(context).format(nowDate)) },
            onPick = { t -> templates = false; val a = box.selection.min; val z = box.selection.max; val joined = box.text.substring(0, a) + t + box.text.substring(z); box = TextFieldValue(joined, TextRange(a + t.length)) },
            onClose = { templates = false },
        )
    }
    list?.let { which ->
        val title = when (which) { LIST_PINNED -> R.string.tg_g_pinned; LIST_REACTIONS -> R.string.tg_l11_reactions_list; LIST_FIRST -> R.string.tg_l11_first; else -> R.string.tg_g_mentions }
        val items by produceState(emptyList<TgBubble>(), which, listTick) {
            value = when (which) { LIST_PINNED -> store.pinnedList(); LIST_REACTIONS -> s.conv.unreadReactions(chatId).also { if (it.isEmpty() && (c?.reactions ?: 0) > 0) s.conv.readAllReactions(chatId) }; LIST_FIRST -> s.conv.firstMessages(chatId); else -> store.unreadMentions().also { if (it.isEmpty() && (c?.mentions ?: 0) > 0) s.conv.readAllMentions(chatId) } }
        }
        DialogFrame({ list = null }, title = stringResource(title)) {
            if (items.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:list:empty"))
            Column(Modifier.testTag("tg:list"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // The whole list is read at once: the mentions or the reactions of the chat.
                if ((which == LIST_MENTIONS || which == LIST_REACTIONS) && items.isNotEmpty()) MetroButton(stringResource(R.string.tg_l11_read_all), Modifier.fillMaxWidth().testTag("tg:list:readall")) {
                    scope.launch { if (if (which == LIST_MENTIONS) s.conv.readAllMentions(chatId) else s.conv.readAllReactions(chatId)) { list = null } }
                }
                items.forEach { b ->
                    Column(Modifier.fillMaxWidth().testTag("tg:list:item")) {
                        b.sender?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1) }
                        MetroText(lineOf(b.kind, b.text), size = 16.sp, weight = FontWeight.Normal, maxLines = 4)
                        if (which == LIST_PINNED && items.size > 1) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetroButton("↑", Modifier.weight(1f).testTag("tg:list:up")) { scope.launch { store.movePinned(b.id, -1); listTick++ } }
                            MetroButton("↓", Modifier.weight(1f).testTag("tg:list:down")) { scope.launch { store.movePinned(b.id, 1); listTick++ } }
                        }
                        if (which == LIST_PINNED && c?.rights?.canPin == true) MetroButton(stringResource(R.string.tg_g_unpin), Modifier.fillMaxWidth().padding(top = 4.dp).testTag("tg:list:unpin")) { list = null; store.pin(b.id, false) }
                    }
                }
                if (which == LIST_PINNED && items.size > 1 && c?.rights?.canPin == true) MetroButton(
                    stringResource(if (confirmUnpinAll) R.string.tg_o_unpin_all_ask else R.string.tg_o_unpin_all), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:list:unpinall"), ButtonRole.Danger,
                ) { if (confirmUnpinAll) { confirmUnpinAll = false; list = null; store.unpinAll() } else confirmUnpinAll = true }
            }
        }
    }
    if (shaken) DialogFrame({ shaken = false }, title = stringResource(R.string.tg_l7_shake_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(stringResource(R.string.tg_l7_shake_ask), size = 14.sp, weight = FontWeight.Normal)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_l7_shake_yes), Modifier.weight(1f).testTag("tg:shake:yes"), ButtonRole.Danger) { shaken = false; put(""); replyTo = null; quote = null; external = null }
                MetroButton(stringResource(R.string.tg_l7_shake_no), Modifier.weight(1f).testTag("tg:shake:no")) { shaken = false }
            }
        }
    }
    link?.let { url -> LinkAsk(url, onOpen = { opened -> link = null; openLink(context, opened) }, onClose = { link = null }) }
    fileAsk?.let { (m, open) -> FileAsk(m.name, TgFileCheck.check(m.name, m.mime), onOpen = { fileAsk = null; open() }, onClose = { fileAsk = null }) }
    sensitiveAsk?.let { (body, kinds) -> SensitiveAsk(kinds, onSend = { sensitiveAsk = null; doSend(body) }, onClose = { sensitiveAsk = null }) }
    adDialog?.let { (a, w) -> SponsoredDialog(a, w, store) { adDialog = null } }
    tme?.let { (t, shown) -> TgLinkDialog(t, shown, s, onOpenChat = onOpen, onClose = { tme = null }) }
    loginAsk?.let { (message, button, ask) ->
        var write by remember { mutableStateOf(false) }
        DialogFrame({ loginAsk = null }, title = stringResource(R.string.tg_l13_login_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PageNote(stringResource(R.string.tg_l13_login_text, ask.domain), Modifier.testTag("tg:login:text"))
                if (ask.write) Toggle(stringResource(R.string.tg_l13_login_write), write, "tg:login:write", Modifier.fillMaxWidth()) { write = !write }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroButton(stringResource(R.string.tg_l13_login_yes), Modifier.weight(1f).testTag("tg:login:yes"), ButtonRole.Primary) {
                        loginAsk = null
                        scope.launch { val r = s.account.loginUrl(chatId, message, button, write); r.value?.let { tapLink(TgTarget.Url(it)) }; r.error?.let(store::setNotice) }
                    }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:login:no")) { loginAsk = null }
                }
            }
        }
    }
    askBtn?.let { (ask, msg) -> ShareToBotDialog(chatId, msg, ask, s, onClose = { askBtn = null }) }
    webAsk?.let { (name, bot, url) ->
        WebAskDialog(name, url, onOpen = {
            webAsk = null
            scope.launch { content.openWebApp(bot, url)?.let { (id, u) -> if (TgWebGuard.allowed(u)) { webLaunch = id; webApp.launch(TgWebAppActivity.intent(context, name, u)) } else content.closeWebApp(id) } }
        }, onClose = { webAsk = null })
    }
    botAnswer?.let { a ->
        DialogFrame({ botAnswer = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroText(a.text, Modifier.testTag("tg:botanswer"), size = 16.sp, weight = FontWeight.Normal)
                MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:botanswer:ok"), ButtonRole.Primary) { botAnswer = null }
            }
        }
    }
    if (commands) CommandsDialog(content, store, onPick = { t -> commands = false; box = TextFieldValue(t, TextRange(t.length)) }, onClose = { commands = false })
    PollCommandDialogs(content, pollCmd) { pollCmd = null }
    reader?.let { (t, txt) -> TgReader(t, txt, content.rich) { reader = null } }
    }
    }
}

private const val LIST_PINNED = 1
private const val LIST_MENTIONS = 2
private const val LIST_REACTIONS = 3
private const val LIST_FIRST = 4

/** The bar under the title with the message that is pinned: a tap opens the list of the pinned ones. */
@Composable
private fun PinnedBar(b: TgBubble, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).heightIn(min = 32.dp).background(LocalAccent.current))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            MetroText(stringResource(R.string.tg_g_pinned), size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText(lineOf(b.kind, b.text), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1, modifier = Modifier.testTag("tg:pinbar:text"))
        }
        MarkIcon(Mark.Pin, 16.dp, Modifier, LocalMetroColors.current.subtle)
    }
}

/** The page of a chat: the name of the app small, the chat large and lowercase, and under it who is writing. */
@Composable
private fun ThreadTitle(title: String, secret: Boolean, typing: String?, face: TgFace?, onInfo: () -> Unit) {
    // A tap on the title opens the page of information of the chat.
    Row(Modifier.fillMaxWidth().metroPress(onClick = onInfo).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp).testTag("tg:titlebar"), verticalAlignment = Alignment.CenterVertically) {
        TgAvatar(title, 44.dp, face = face)
        Box(Modifier.width(12.dp))
        Column {
            AppTitleLine()
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (secret) {
                    val description = stringResource(R.string.tg_sc_lock_desc)
                    MarkIcon(Mark.Lock, 24.dp, Modifier.padding(end = 6.dp).semantics { contentDescription = description }.testTag("tg:lock"), LocalAccent.current)
                }
                MetroText(title.lowercase(Locale.getDefault()), size = 36.sp, maxLines = 1, modifier = Modifier.testTag("tg:title"))
            }
            typing?.let { MetroText(it, size = 13.sp, weight = FontWeight.Normal, color = LocalAccent.current, maxLines = 1, modifier = Modifier.testTag("tg:typing")) }
        }
    }
}

@Composable
private fun Context(title: String, body: String, tag: String, media: TgMedia? = null, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).heightIn(min = 32.dp).background(LocalAccent.current))
        ReplyThumb(media, Modifier.padding(start = 8.dp).size(40.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            MetroText(title, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText(body, size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
        }
        MetroText("✕", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.metroPress(onClick = onClose).padding(8.dp).testTag("$tag:close"))
    }
}

/** The bubbles, newest at the bottom; the top asks for the older page. A new message brings the list down if it was at the bottom; else a button says how many came. */
@Composable
private fun Bubbles(
    c: TgConv, store: TgStore, onLink: (TgTarget) -> Unit, onLong: (TgBubble) -> Unit, onView: (Long) -> Unit, onReact: (TgBubble, TgReaction) -> Unit, onThread: (TgBubble) -> Unit, onAd: (TgSponsored, Boolean) -> Unit,
    marked: List<Long> = emptyList(), bg: TgBg = TgBg(), onDouble: ((TgBubble) -> Unit)? = null,
) {
    // The frauds the app can see on this phone (idea 74): the names of the contacts and of the sender, the links, the words. Bots are left out: their links are what they are for.
    val contacts by store.contacts.collectAsState()
    val known = remember(contacts) { contacts.orEmpty().map { it.id to it.name } }
    val scam: ((TgBubble) -> List<TgScamReason>)? = if (TgSafe.scamAlarm && c.kind != TgChatKind.Bot && c.kind != TgChatKind.Secret) { b ->
        if (b.outgoing || b.text.isEmpty()) emptyList() else TgScam.check(b.text, b.spans, b.sender ?: c.title.takeIf { c.kind == TgChatKind.Private }, b.senderId, known)
    } else null
    val listState = rememberLazyListState()
    val desc = remember(c.bubbles) { c.bubbles.asReversed() }
    val newest = c.bubbles.lastOrNull()
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 } }
    var seen by remember { mutableLongStateOf(0L) }
    LaunchedEffect(atBottom, newest?.id) { if (atBottom) seen = newest?.id ?: 0 }
    // Until the person touches the list it stays on the last message, whatever pages of older ones come in, and what is there when the chat opens is not "new": the number on the
    // jump button counts only what arrives after that.
    var touched by remember(c.chatId) { mutableStateOf(false) }
    LaunchedEffect(listState) { listState.interactionSource.interactions.collect { touched = true } }
    LaunchedEffect(c.bubbles.size) { if (!touched) { listState.scrollToItem(0); seen = newest?.id ?: 0 } }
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
    val fresh = if (atBottom || !touched) 0 else newSince(c.bubbles, seen)
    // Page Up and Page Down, or the volume keys if the person chose that: about one screen at a time (the list is reversed: the older messages are further on).
    fun page(direction: Int) { scope.launch { listState.animateScrollBy(direction * 0.85f * (listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset)) } }
    TgKeyHandler(TgShortcut.ScrollOlder) { page(1) }
    TgKeyHandler(TgShortcut.ScrollNewer) { page(-1) }
    Box(Modifier.fillMaxSize()) {
        ChatBackdrop(bg, Modifier.matchParentSize())
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("tg:bubbles"), state = listState, reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // The sponsored messages of a channel sit at the end of the history, as Telegram asks: every one that Telegram sends is shown, none is left out.
            items(c.sponsored, key = { "ad:${it.id}" }) { ad -> SponsoredCard(ad, store, onAd) }
            itemsIndexed(desc, key = { _, b -> b.id }) { i, b ->
                val older = desc.getOrNull(i + 1)
                Column(Modifier.padding(top = if (older?.outgoing != b.outgoing) 6.dp else 0.dp)) {
                    if (dayChanged(older?.date, b.date)) DayHeader(b.date * 1000L)
                    Bubble(if (sameSenderAsOlder(b, older)) b.copy(sender = null) else b, onLink, onLong, onView, onReact, onThread, marked = marked.isNotEmpty() && (b.id in marked || b.parts.any { it.id in marked }), onDouble = onDouble, scam = scam)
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

/** A message of the same person as the one before it, on the same day: the name is not repeated over it. */
internal fun sameSenderAsOlder(b: TgBubble, older: TgBubble?): Boolean =
    b.sender != null && older != null && !older.outgoing && b.senderId != 0L && older.senderId == b.senderId && !dayChanged(older.date, b.date)

/** An expandable quote shows this many characters until it is opened. */
private const val QUOTE_KEEP = 160

/** The side of the buttons of the bar of the message: 48 dp is the least a finger needs. */
private val BAR_BUTTON = 48.dp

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
private fun Bubble(b: TgBubble, onLink: (TgTarget) -> Unit, onLong: ((TgBubble) -> Unit)?, onView: (Long) -> Unit, onReact: (TgBubble, TgReaction) -> Unit, onThread: (TgBubble) -> Unit, marked: Boolean = false, onDouble: ((TgBubble) -> Unit)? = null, scam: ((TgBubble) -> List<TgScamReason>)? = null) {
    val onRange = LocalTgRange.current
    val view = androidx.compose.ui.platform.LocalView.current
    val a11y = LocalTgA11y.current
    val context = LocalContext.current
    val colors = LocalMetroColors.current
    // The privacy screen (idea 69): the content is covered until a touch uncovers it.
    val chat = LocalTgChatId.current
    val covered = TgSafe.privacy && chat != 0L && !TgCover.isShown(chat, b.id)
    val reasons = remember(b.id, b.text, scam) { scam?.invoke(b).orEmpty() }
    val accent = LocalAccent.current
    val failed = b.send == TgSend.Failed
    val fill = if (failed) Danger else if (b.outgoing) accent else colors.surface
    val ink = if (failed) Color.White else if (b.outgoing) onAccent() else colors.foreground
    val faint = if (failed) Color.White.copy(alpha = 0.85f) else if (b.outgoing) onAccent().copy(alpha = 0.75f) else colors.subtle
    val shape: Shape = BubbleShape(b.outgoing, TgLook.corners.radius)
    // A message of one to three emoji is drawn large; the text size is the choice of the person.
    val emoji = if (TgLook.bigEmoji && b.media == null && b.parts.isEmpty() && b.reply == null) TgBigEmoji.onlyEmoji(b.text) else 0
    val textSize = TgBigEmoji.size(18f, TgLook.textScale, emoji, TgLook.bigEmoji)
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
            Modifier.widthIn(max = width).semantics { customActions = a11y?.invoke(b).orEmpty() }.background(fill, shape).then(if (marked) Modifier.border(3.dp, if (b.outgoing) onAccent() else accent, shape) else Modifier).testTag("tg:bubble")
                .then(
                    if (covered) Modifier.metroPress(onClick = { TgCover.show(chat, b.id) }, onLongClick = { onLong?.invoke(b) })
                    else if (onLong != null) Modifier.metroPress(onClick = { onLong(b) }, onLongClick = { if (TgLook.touchBuzz) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onRange?.invoke(b.id) ?: onLong(b) }, onDoubleClick = onDouble?.let { d -> { d(b) } }) else Modifier,
                )
                .covered(covered)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + tail),
        ) {
            if (marked) MetroText("✓", size = 14.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:sel:mark"))
            b.sender?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1) }
            b.forwardedFrom?.let { MetroText(stringResource(R.string.tg_forwarded, it), (b.fromTarget?.let { t -> Modifier.metroPress(onClick = { onLink(t) }) } ?: Modifier).testTag("tg:forwarded"), size = 12.sp, weight = if (b.fromTarget != null) FontWeight.SemiBold else FontWeight.Normal, color = faint, maxLines = 1) }
            b.reply?.let { r ->
                Row(Modifier.padding(vertical = 3.dp).testTag("tg:quote"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).heightIn(min = 28.dp).background(faint))
                    ReplyThumb(r.media, Modifier.padding(start = 6.dp).size(36.dp))
                    Column(Modifier.padding(start = 6.dp)) {
                        r.who?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1) }
                        MetroText(lineOf(r.kind, r.text), size = 13.sp, weight = FontWeight.Normal, color = faint, maxLines = 2)
                    }
                }
            }
            // A quote that can be opened shows its first lines until the person asks for the rest; a time of the words ("1:23") opens the video of the message there.
            val timeTap = LocalTgTimeTap.current
            val onWords: (TgTarget) -> Unit = { t -> if (t is TgTarget.Time) timeTap(b.id, t.seconds) else onLink(t) }
            var expanded by remember(b.id, b.text) { mutableStateOf(false) }
            val foldable = remember(b.text, b.spans) { b.spans.any { it.expandable && it.end - it.start > QUOTE_KEEP } }
            val words: @Composable () -> Unit = {
                if (b.text.isNotEmpty() && b.media !is TgMedia.Sticker && b.media !is TgMedia.Checklist) {
                    val (shown, marks) = remember(b.text, b.spans, expanded) { if (foldable && !expanded) collapseQuotes(b.text, b.spans, QUOTE_KEEP) else b.text to b.spans }
                    RichText(shown, marks, ink, faint, onWords, textSize) { onLong?.invoke(b) }
                    if (foldable) MetroText(
                        stringResource(if (expanded) R.string.tg_l11_less else R.string.tg_l11_more), Modifier.metroPress(onClick = { expanded = !expanded }).padding(vertical = 4.dp).testTag("tg:quote:toggle"),
                        size = 13.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1,
                    )
                }
            }
            if (b.captionAbove && (b.media != null || b.parts.isNotEmpty())) words()
            if (b.media != null || b.parts.isNotEmpty()) MediaBlock(b, ink, faint, onView) { onLong?.invoke(b) }
            else if (b.kind != TgKind.Text && !(b.kind == TgKind.Service && b.text.isNotEmpty())) MetroText(kindLabel(b.kind), size = 14.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
            if (!(b.captionAbove && (b.media != null || b.parts.isNotEmpty()))) words()
            LocalTgTranslations.current[b.id]?.let { TranslatedLine(it, LocalTgContent.current?.language().orEmpty(), ink, faint) }
            b.link?.let { LinkCard(it, ink, faint, onLink) }
            if (reasons.isNotEmpty()) ScamLine(reasons, if (failed || b.outgoing) ink else Danger)
            b.markup?.let { BotButtons(b, it, ink) }
            if (b.reactions.isNotEmpty()) Row(Modifier.padding(top = 4.dp).testTag("tg:reactions"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                b.reactions.take(6).forEach { r ->
                    MetroText(
                        "${r.emoji} ${r.count}", Modifier.border(if (r.mine) 2.dp else 1.dp, if (r.mine) ink else faint).metroPress(enabled = !r.paid, onClick = { onReact(b, r) }).padding(horizontal = 8.dp, vertical = 3.dp).testTag("tg:reaction"),
                        size = 14.sp, weight = if (r.mine) FontWeight.SemiBold else FontWeight.Normal, color = ink, maxLines = 1,
                    )
                }
            }
            if (b.replies > 0) MetroText(
                stringResource(if (b.views > 0) R.string.tg_g_comments else R.string.tg_g_replies, b.replies), Modifier.padding(top = 4.dp).metroPress(onClick = { onThread(b) }).testTag("tg:replies"),
                size = 14.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1,
            )
            val meta = listOfNotNull(b.signature, if (b.views > 0) stringResource(R.string.tg_g_views, b.views) else null, if (b.edited) stringResource(R.string.tg_edited) else null, state)
            MetroText(meta.joinToString(" · "), size = 11.sp, weight = FontWeight.Normal, color = faint, modifier = Modifier.testTag("tg:state"))
        }
    }
}

/**
 * The words of a message with their entities: bold, italic, code and the rest, and links (addresses, names, hashtags) that can be tapped. What is behind a spoiler is covered until a touch on
 * the text uncovers all of it (a screen reader hears "spoiler", not the words, until then). [onLong] is the long press, which still opens the commands of the message.
 */
@Composable
private fun RichText(text: String, spans: List<TgSpan>, color: Color, faint: Color, onLink: (TgTarget) -> Unit, size: Float = 18f, onLong: () -> Unit = {}) {
    val link = rememberUpdatedState(onLink)
    val hidesSomething = spans.any { it.style == TgStyle.Spoiler }
    var revealed by remember(text) { mutableStateOf(false) }
    val covered = hidesSomething && !revealed
    val annotated = remember(text, spans, color, covered) {
        buildAnnotatedString {
            append(text)
            spans.forEach { s ->
                when (s.style) {
                    TgStyle.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
                    TgStyle.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                    TgStyle.Underline -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s.start, s.end)
                    TgStyle.Strike -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s.start, s.end)
                    TgStyle.Code, TgStyle.Pre -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = faint.copy(alpha = 0.25f)), s.start, s.end)
                    TgStyle.Quote -> addStyle(SpanStyle(fontStyle = FontStyle.Italic, background = faint.copy(alpha = 0.18f)), s.start, s.end)
                    TgStyle.Spoiler -> addStyle(if (covered) SpanStyle(color = Color.Transparent, background = faint.copy(alpha = 0.6f)) else SpanStyle(background = faint.copy(alpha = 0.35f)), s.start, s.end)
                    TgStyle.Link -> s.target?.let { t ->
                        // A link inside a spoiler is not offered while it is covered.
                        if (!(covered && spans.any { x -> x.style == TgStyle.Spoiler && x.start <= s.start && x.end >= s.end })) {
                            addLink(LinkAnnotation.Clickable("tg", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold))) { link.value(t) }, s.start, s.end)
                        }
                    }
                }
            }
        }
    }
    val word = stringResource(R.string.tg_spoiler)
    // What a screen reader hears while it is covered: the words around it, and the word "spoiler" in place of what is hidden.
    val label = remember(text, spans, word) {
        val b = StringBuilder()
        var at = 0
        spans.filter { it.style == TgStyle.Spoiler }.sortedBy { it.start }.forEach { sp -> if (sp.start >= at) { b.append(text, at, sp.start).append(word); at = sp.end } }
        b.append(text, at, text.length).toString()
    }
    BasicText(
        annotated,
        Modifier.testTag("tg:text").then(if (covered) Modifier.metroPress(onClick = { revealed = true }, onLongClick = onLong).clearAndSetSemantics { contentDescription = label } else Modifier),
        style = TextStyle(color = color, fontSize = size.sp, fontWeight = FontWeight.Normal, fontFamily = MetroFont),
    )
}

/** What the commands of a message do that are not about replying or sending: translate, read in the reading mode, queue for offline reading, keep a GIF, end a live location. */
private class RichActions(val translated: Boolean, val onTranslate: () -> Unit, val onRead: () -> Unit, val onOffline: () -> Unit, val onSaveGif: (Int) -> Unit, val onStopLive: () -> Unit)

@Composable
private fun MessageActions(
    b: TgBubble, c: TgConv?, store: TgStore, onReply: () -> Unit, onQuote: () -> Unit, onPrivate: () -> Unit, onSelect: () -> Unit, onDevice: () -> Unit, onSave: () -> Unit, onCopy: () -> Unit, onForward: () -> Unit,
    onRetry: () -> Unit, onEdit: () -> Unit, onReplace: () -> Unit, onDelete: () -> Unit, onThread: () -> Unit, onCopyLink: () -> Unit, onOpenLink: () -> Unit, onLater: () -> Unit, onReport: () -> Unit, rich: RichActions, tools: ToolActions, onClose: () -> Unit,
) {
    val canReply = c?.canWrite == true
    val locked = c?.protectedContent == true
    val files = TgMediaTools(store)
    val reactions by produceState(emptyList<String>(), b.id) { value = if (b.send == TgSend.Sent || b.send == TgSend.Read) store.availableReactions(b.id) else emptyList() }
    // Whether Telegram lets this message be answered from another chat (a group message answered in private).
    val inPrivate by produceState(false, b.id) { value = c?.kind == TgChatKind.Group && !b.outgoing && b.senderId != 0L && b.id > 0 && store.properties(b.id)?.canBeRepliedInAnotherChat == true }
    // The link of a message: only where Telegram makes one (a group with a public name or a channel), never in a private chat.
    val canLink by produceState(false, b.id) { value = b.id > 0 && (b.send == TgSend.Sent || b.send == TgSend.Read) && store.properties(b.id)?.canGetLink == true }
    val seen by produceState(false, b.id) { value = b.outgoing && c?.kind == TgChatKind.Group && b.id > 0 && tools.canSeeViewers(b.id) }
    val cleaner = c != null && c.kind == TgChatKind.Group && c.rights.canDelete && !b.outgoing && b.senderId != 0L && b.id > 0 && (store.chatOf(c.chatId)?.type as? TdApi.ChatTypeSupergroup)?.isChannel == false
    DialogFrame(onClose) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (reactions.isNotEmpty()) Row(Modifier.fillMaxWidth().testTag("tg:act:reactions"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                reactions.forEach { e ->
                    val mine = b.reactions.any { it.emoji == e && it.mine }
                    MetroText(
                        e, Modifier.weight(1f).border(if (mine) 2.dp else 1.dp, if (mine) LocalAccent.current else LocalMetroColors.current.subtle).metroPress(onClick = { onClose(); store.react(b.id, e, mine) }, onLongClick = { onClose(); tools.onQuick(e) }).padding(vertical = 6.dp).testTag("tg:act:react"),
                        size = 20.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center,
                    )
                }
            }
            if (b.send == TgSend.Failed) MetroButton(stringResource(R.string.tg_retry), Modifier.fillMaxWidth().testTag("tg:act:retry"), ButtonRole.Primary, onClick = onRetry)
            if (b.send != TgSend.Sending) {
                if (canReply) MetroButton(stringResource(R.string.tg_reply), Modifier.fillMaxWidth().testTag("tg:act:reply"), onClick = onReply)
                if (canReply && b.text.isNotBlank() && b.id > 0) MetroButton(stringResource(R.string.tg_c_quote_part), Modifier.fillMaxWidth().testTag("tg:act:quote"), onClick = onQuote)
                if (inPrivate) MetroButton(stringResource(R.string.tg_c_reply_private_btn), Modifier.fillMaxWidth().testTag("tg:act:private"), onClick = onPrivate)
                if (b.replies > 0) MetroButton(stringResource(if (b.views > 0) R.string.tg_g_comments else R.string.tg_g_replies, b.replies), Modifier.fillMaxWidth().testTag("tg:act:thread"), onClick = onThread)
                // A chat with protected content lets nothing out: no copy, no forward (Telegram says so as well).
                if (b.text.isNotEmpty() && !locked) MetroButton(stringResource(R.string.tg_copy), Modifier.fillMaxWidth().testTag("tg:act:copy"), onClick = onCopy)
                if (!locked) MetroButton(stringResource(R.string.tg_forward), Modifier.fillMaxWidth().testTag("tg:act:forward"), onClick = onForward)
                if (!locked && b.id > 0 && hasFile(b.media)) MetroButton(stringResource(R.string.tg_save_device), Modifier.fillMaxWidth().testTag("tg:act:device"), onClick = onDevice)
                if (!locked && c?.saved != true && b.id > 0) MetroButton(stringResource(R.string.tg_c_save), Modifier.fillMaxWidth().testTag("tg:act:save"), onClick = onSave)
                if (b.id > 0) MetroButton(stringResource(R.string.tg_c_select), Modifier.fillMaxWidth().testTag("tg:act:select"), onClick = onSelect)
                if (canLink) {
                    MetroButton(stringResource(R.string.tg_o_link_copy), Modifier.fillMaxWidth().testTag("tg:act:link"), onClick = onCopyLink)
                    MetroButton(stringResource(R.string.tg_o_link_open), Modifier.fillMaxWidth().testTag("tg:act:openlink"), onClick = onOpenLink)
                }
                if (b.reactions.isNotEmpty() && b.id > 0) MetroButton(stringResource(R.string.tg_l11_who_reacted), Modifier.fillMaxWidth().testTag("tg:act:reactors"), onClick = tools.onReactors)
                if (c?.kind == TgChatKind.Channel && b.id > 0 && b.views > 0 && (c.rights.role == TgRole.Admin || c.rights.role == TgRole.Owner)) MetroButton(stringResource(R.string.tg_l25_forwards), Modifier.fillMaxWidth().testTag("tg:act:forwards"), onClick = tools.onForwards)
                if (seen) MetroButton(stringResource(R.string.tg_l11_who_saw), Modifier.fillMaxWidth().testTag("tg:act:viewers"), onClick = tools.onViewers)
                if (canLink && (b.media is TgMedia.Clip || b.media is TgMedia.Audio || b.media is TgMedia.Voice)) MetroButton(stringResource(R.string.tg_l11_link_at), Modifier.fillMaxWidth().testTag("tg:act:linkat"), onClick = tools.onLinkAt)
                if (b.id > 0 && !b.outgoing && (b.media as? TgMedia.Voice)?.listened == false) MetroButton(stringResource(R.string.tg_l15_heard), Modifier.fillMaxWidth().testTag("tg:act:heard"), onClick = tools.onHeard)
                if (b.id > 0 && b.parts.size > 1 && files.pending(b).isNotEmpty()) MetroButton(stringResource(R.string.tg_l15_album), Modifier.fillMaxWidth().testTag("tg:act:album"), onClick = tools.onAlbum)
                if (!locked && b.media is TgMedia.Photo && files.fileOf(b.media)?.done == true) MetroButton(stringResource(R.string.tg_l15_photo_copy), Modifier.fillMaxWidth().testTag("tg:act:copyphoto"), onClick = tools.onCopyPhoto)
                if (b.id > 0 && files.local(b).isNotEmpty()) MetroButton(stringResource(R.string.tg_l15_remove), Modifier.fillMaxWidth().testTag("tg:act:removefile"), onClick = tools.onRemoveFile)
                if (b.id > 0) MetroButton(stringResource(R.string.tg_o_later_add), Modifier.fillMaxWidth().testTag("tg:act:later"), onClick = onLater)
                // The translation is made by Telegram: never for a secret chat, whose words must not leave the two phones.
                if (b.text.isNotBlank() && b.id > 0 && c?.kind != TgChatKind.Secret) MetroButton(stringResource(if (rich.translated) R.string.tg_r_tr_hide else R.string.tg_r_translate), Modifier.fillMaxWidth().testTag("tg:act:translate"), onClick = rich.onTranslate)
                if (TgReading.isLong(b.text)) MetroButton(stringResource(R.string.tg_r_read), Modifier.fillMaxWidth().testTag("tg:act:read"), onClick = rich.onRead)
                if (c?.kind == TgChatKind.Channel && b.id > 0 && c.protectedContent.not()) MetroButton(stringResource(R.string.tg_r_off_add), Modifier.fillMaxWidth().testTag("tg:act:offline"), onClick = rich.onOffline)
                (b.media as? TgMedia.Clip)?.takeIf { it.kind == ClipKind.Animation && !locked && b.id > 0 }?.let { g -> MetroButton(stringResource(R.string.tg_r_gif_keep), Modifier.fillMaxWidth().testTag("tg:act:savegif")) { rich.onSaveGif(g.file.id) } }
                (b.media as? TgMedia.Place)?.takeIf { it.live && it.expiresIn > 0 && b.outgoing && b.id > 0 }?.let { MetroButton(stringResource(R.string.tg_r_live_stop), Modifier.fillMaxWidth().testTag("tg:act:stoplive"), onClick = rich.onStopLive) }
                if (c?.rights?.canPin == true && b.id > 0) {
                    // In a private chat the pin is for both or for this account only; in a group or a channel it is for everybody.
                    if (b.pinned) MetroButton(stringResource(R.string.tg_g_unpin), Modifier.fillMaxWidth().testTag("tg:act:pin")) { onClose(); store.pin(b.id, false) }
                    else if (c.kind == TgChatKind.Private) {
                        MetroButton(stringResource(R.string.tg_o_pin_both), Modifier.fillMaxWidth().testTag("tg:act:pin")) { onClose(); store.pin(b.id, true) }
                        MetroButton(stringResource(R.string.tg_o_pin_me), Modifier.fillMaxWidth().testTag("tg:act:pinme")) { onClose(); store.pin(b.id, true, onlySelf = true) }
                    } else MetroButton(stringResource(R.string.tg_o_pin_all), Modifier.fillMaxWidth().testTag("tg:act:pin")) { onClose(); store.pin(b.id, true) }
                }
                // A voice message that is down: put it in the queue, or play the ones not heard yet from here (the queue goes on with the screen off).
                (b.media as? TgMedia.Voice)?.takeIf { it.file.done && it.file.path != null }?.let { v ->
                    val context = LocalContext.current
                    MetroButton(stringResource(R.string.tg_m_vq_add), Modifier.fillMaxWidth().testTag("tg:act:vq:add")) {
                        onClose(); TgVoiceQueue.of(context).add(VqItem(v.file.id, v.file.path!!, c?.chatId ?: 0, b.id, v.duration))
                    }
                    MetroButton(stringResource(R.string.tg_m_vq_from), Modifier.fillMaxWidth().testTag("tg:act:vq:from")) {
                        onClose()
                        val items = unheardFrom(c?.bubbles.orEmpty(), c?.chatId ?: 0, b.id)
                        if (items.isEmpty()) Toast.makeText(context, R.string.tg_m_vq_none, Toast.LENGTH_SHORT).show() else TgVoiceQueue.of(context).playFrom(items)
                    }
                }
                if (b.outgoing && b.kind == TgKind.Text && canReply) MetroButton(stringResource(R.string.tg_edit), Modifier.fillMaxWidth().testTag("tg:act:edit"), onClick = onEdit)
                else if (b.outgoing && canReply && store.canReplace(b.id)) {
                    MetroButton(stringResource(R.string.tg_m_edit_caption), Modifier.fillMaxWidth().testTag("tg:act:edit"), onClick = onEdit)
                    MetroButton(stringResource(R.string.tg_m_replace), Modifier.fillMaxWidth().testTag("tg:act:replace"), onClick = onReplace)
                }
            }
            if (!b.outgoing && b.id > 0 && c != null && store.chatOf(c.chatId)?.canBeReported == true) MetroButton(stringResource(R.string.tg_a_report), Modifier.fillMaxWidth().testTag("tg:act:report"), onClick = onReport)
            if (cleaner) {
                MetroButton(stringResource(R.string.tg_l11_spam), Modifier.fillMaxWidth().testTag("tg:act:spam"), onClick = tools.onSpam)
                MetroButton(stringResource(R.string.tg_l11_del_by, b.sender ?: ""), Modifier.fillMaxWidth().testTag("tg:act:delby"), ButtonRole.Danger, onClick = tools.onDeleteBy)
            }
            MetroButton(stringResource(R.string.tg_delete), Modifier.fillMaxWidth().testTag("tg:act:delete"), ButtonRole.Danger, onClick = onDelete)
        }
    }
}

/** The question before messages go: for me, and for everybody where Telegram allows it for all of them (it knows the time limits). */
@Composable
private fun DeleteDialog(ids: List<Long>, store: TgStore, onDone: () -> Unit) {
    val forAll by produceState(false, ids) { value = store.canDeleteAll(ids) }
    DialogFrame(onDone, title = stringResource(R.string.tg_delete_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ids.size > 1) PageNote(stringResource(R.string.tg_c_delete_n, ids.size), Modifier.testTag("tg:del:count"))
            MetroButton(stringResource(R.string.tg_delete_me), Modifier.fillMaxWidth().testTag("tg:del:me"), ButtonRole.Danger) { store.delete(ids, false); onDone() }
            if (forAll) MetroButton(stringResource(R.string.tg_delete_all), Modifier.fillMaxWidth().testTag("tg:del:all"), ButtonRole.Danger) { store.delete(ids, true); onDone() }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:del:no"), onClick = onDone)
        }
    }
}

/** The bar that takes the place of the box while messages are picked: what can be done to all of them. Nothing leaves a chat with protected content. */
@Composable
private fun SelectionBar(count: Int, c: TgConv?, locked: Boolean, onForward: () -> Unit, onCopy: () -> Unit, onSave: () -> Unit, onDelete: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(LocalMetroColors.current.surface).padding(12.dp).testTag("tg:selbar"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MetroText(stringResource(R.string.tg_c_picked, count), Modifier.weight(1f).testTag("tg:selbar:count"), size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText("✕", Modifier.metroPress(onClick = onCancel).padding(8.dp).testTag("tg:selbar:cancel"), size = 18.sp, weight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!locked) MetroButton(stringResource(R.string.tg_forward), Modifier.weight(1f).testTag("tg:sel:forward"), onClick = onForward)
            if (!locked) MetroButton(stringResource(R.string.tg_copy), Modifier.weight(1f).testTag("tg:sel:copy"), onClick = onCopy)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!locked && c?.saved != true) MetroButton(stringResource(R.string.tg_c_save), Modifier.weight(1f).testTag("tg:sel:save"), onClick = onSave)
            MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f).testTag("tg:sel:delete"), ButtonRole.Danger, onClick = onDelete)
        }
    }
}

/** The chats of the list to send a message to: as many as wanted, and "without the author" for a copy that does not say where it comes from. */
@Composable
private fun ForwardDialog(store: TgStore, onSend: (List<Long>, Boolean, Boolean) -> Unit, onClose: () -> Unit) {
    val rows by store.main.collectAsState()
    var picked by remember { mutableStateOf(listOf<Long>()) }
    var copy by remember { mutableStateOf(false) }
    var noCaption by remember { mutableStateOf(false) }
    DialogFrame(onClose, title = stringResource(R.string.tg_forward_title)) {
        LazyColumn(Modifier.heightIn(max = 300.dp).testTag("tg:fwd")) {
            itemsIndexed(rows, key = { _, r -> r.id }) { _, r ->
                Row(Modifier.fillMaxWidth().metroPress(onClick = { picked = if (r.id in picked) picked - r.id else picked + r.id }).padding(vertical = 8.dp).testTag("tg:fwd:chat"), verticalAlignment = Alignment.CenterVertically) {
                    TgAvatar(r.title, 36.dp, face = r.face)
                    Box(Modifier.size(10.dp))
                    MetroText(r.title, Modifier.weight(1f), size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                    if (r.id in picked) MetroText("✓", size = 20.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.testTag("tg:fwd:mark"))
                }
            }
        }
        val accent = LocalAccent.current
        MetroText(
            (if (copy) "☑ " else "☐ ") + stringResource(R.string.tg_g_noauthor), Modifier.fillMaxWidth().padding(top = 8.dp).metroPress(onClick = { copy = !copy }).testTag("tg:fwd:copy"),
            size = 16.sp, weight = FontWeight.SemiBold, color = if (copy) accent else LocalMetroColors.current.foreground,
        )
        MetroText(
            (if (noCaption) "☑ " else "☐ ") + stringResource(R.string.tg_l11_nocaption), Modifier.fillMaxWidth().padding(top = 4.dp).metroPress(onClick = { noCaption = !noCaption }).testTag("tg:fwd:nocaption"),
            size = 16.sp, weight = FontWeight.SemiBold, color = if (noCaption) accent else LocalMetroColors.current.foreground,
        )
        MetroButton(stringResource(R.string.tg_g_send_n, picked.size), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:fwd:send"), ButtonRole.Primary) { if (picked.isNotEmpty()) onSend(picked, copy, noCaption) }
    }
}

/**
 * A sponsored message of a channel (the terms of the API of Telegram): it says "sponsored", it is told to Telegram as viewed when it is on the screen (once),
 * and only a touch followed by the "open" that confirms the address counts as a click. "Why am I seeing this" shows what the sponsor and Telegram say about it, and
 * the message can be reported, with the reasons the API offers. Nothing here hides, filters or shrinks it.
 */
@Composable
private fun SponsoredCard(ad: TgSponsored, store: TgStore, onAd: (TgSponsored, Boolean) -> Unit) {
    val colors = LocalMetroColors.current
    LaunchedEffect(ad.id) { store.sponsoredShown(ad.id) }
    val url = safeUrl(ad.url)
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).background(colors.surface).padding(12.dp).testTag("tg:sponsored"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MetroText(stringResource(R.string.tg_g_sponsored).uppercase(Locale.getDefault()), Modifier.weight(1f).testTag("tg:sponsored:label"), size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText(stringResource(R.string.tg_g_why), Modifier.metroPress(onClick = { onAd(ad, true) }).padding(4.dp).testTag("tg:sponsored:why"), size = 12.sp, weight = FontWeight.SemiBold, color = colors.subtle, maxLines = 1)
        }
        Column(Modifier.then(if (url != null) Modifier.metroPress(onClick = { onAd(ad, false) }) else Modifier).testTag("tg:sponsored:body")) {
            if (ad.title.isNotBlank()) MetroText(ad.title, size = 18.sp, weight = FontWeight.SemiBold)
            if (ad.text.isNotBlank()) MetroText(ad.text, size = 16.sp, weight = FontWeight.Normal)
            if (ad.button.isNotBlank() && url != null) MetroText(ad.button, Modifier.padding(top = 4.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
        }
    }
}

/** The two questions of a sponsored message, out of the list (a dialog inside a lazy list gets no height): the address before it is opened, and "why am I seeing this". [why] false is the address. */
@Composable
private fun SponsoredDialog(ad: TgSponsored, why: Boolean, store: TgStore, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reasons by remember { mutableStateOf<TdApi.ReportSponsoredResult?>(null) }
    var answer by remember { mutableStateOf<Int?>(null) }
    val url = safeUrl(ad.url)
    if (!why && url != null) {
        DialogFrame(onClose, title = stringResource(R.string.tg_link_title)) {
            MetroText(url, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.padding(bottom = 12.dp).testTag("tg:sponsored:url"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_link_open), Modifier.weight(1f).testTag("tg:sponsored:open"), ButtonRole.Primary) {
                    onClose()
                    store.sponsoredClicked(ad.id)
                    openLink(context, url)
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:sponsored:no")) { onClose() }
            }
        }
    }
    if (why) {
        DialogFrame(onClose, title = stringResource(R.string.tg_g_why)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageNote(stringResource(R.string.tg_g_why_text))
                if (ad.sponsor.isNotBlank()) MetroText(ad.sponsor, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:sponsored:sponsor"))
                if (ad.why.isNotBlank()) MetroText(ad.why, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:sponsored:info"))
                answer?.let { PageNote(stringResource(it)) }
                val r = reasons
                if (r is TdApi.ReportSponsoredResultOptionRequired) {
                    MetroText(r.title.orEmpty(), size = 14.sp, weight = FontWeight.SemiBold)
                    r.options.orEmpty().filterNotNull().forEach { o ->
                        MetroButton(o.text.orEmpty(), Modifier.fillMaxWidth().testTag("tg:sponsored:reason")) {
                            scope.launch {
                                val x = store.sponsoredReport(ad.id, o.id)
                                reasons = null
                                if (x is TdApi.ReportSponsoredResultOk || x is TdApi.ReportSponsoredResultAdsHidden) { onClose() } else answer = R.string.tg_g_report_failed
                            }
                        }
                    }
                } else if (ad.canReport) MetroButton(stringResource(R.string.tg_g_report), Modifier.fillMaxWidth().testTag("tg:sponsored:report")) {
                    scope.launch {
                        val x = store.sponsoredReasons(ad.id)
                        when (x) {
                            is TdApi.ReportSponsoredResultOptionRequired -> reasons = x
                            is TdApi.ReportSponsoredResultOk, is TdApi.ReportSponsoredResultAdsHidden -> { onClose() }
                            is TdApi.ReportSponsoredResultPremiumRequired -> answer = R.string.tg_g_report_premium
                            else -> answer = R.string.tg_g_report_failed
                        }
                    }
                }
            }
        }
    }
}

/** Opens an address outside the app as the person chose (a tab over the app or the browser, see [TgLinks]); a word says so when nothing on the phone can. */
internal fun openLink(context: Context, url: String) {
    val toolbar = MetroAccents[Look.accent].toArgb()
    if (!TgLinks.open(context, url, TgLook.linksInTab, toolbar)) Toast.makeText(context, R.string.tg_l7_link_none, Toast.LENGTH_SHORT).show()
}
