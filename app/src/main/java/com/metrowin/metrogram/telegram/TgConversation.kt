package com.metrowin.metrogram.telegram

import androidx.compose.ui.res.pluralStringResource
import com.metrowin.metrogram.ui.LocalReduceMotion
import com.metrowin.metrogram.ui.rollOnChange
import com.metrowin.metrogram.ui.riseIn
import com.metrowin.metrogram.ui.openIn
import com.metrowin.metrogram.ui.dissolve
import com.metrowin.metrogram.ui.departed
import com.metrowin.metrogram.ui.Motion
import com.metrowin.metrogram.ui.takeOff
import androidx.compose.ui.focus.focusRequester
import com.metrowin.metrogram.ui.scrollIndicator
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import com.metrowin.metrogram.ui.AppMore
import com.metrowin.metrogram.ui.titled
import com.metrowin.metrogram.ui.ThemeStyle
import com.metrowin.metrogram.ui.LocalStyle
import com.metrowin.metrogram.ui.panel
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.classic
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxScope
import com.metrowin.metrogram.ui.land
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.metrowin.metrogram.ui.MetroProgress
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import android.content.Intent
import android.content.Context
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.metrowin.metrogram.lock.ScreenGuard
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.steppedBack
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import com.metrowin.metrogram.ui.currentLocale
import androidx.compose.ui.platform.LocalWindowInfo

/**
 * One chat, or one topic of a forum, or the thread of the answers to a message: the bubbles (the newest at the bottom, older pages when the top is reached), the
 * box to write in, and what is done to a message with a long press. The text in the box is kept by Telegram as the draft of the chat, not here; messages are read
 * (told to Telegram) only when they are on the screen and this screen is in front. What the person may do is asked of the rights of the chat before a command is shown.
 */
@Composable
internal fun TgConversationPage(
    chatId: Long, topic: TgTopic?, s: TgSession, offline: Boolean, onBack: () -> Unit, onOpen: (Long) -> Unit, onInfo: () -> Unit, onThread: (Long, TgTopic.Thread) -> Unit,
    onTimeline: () -> Unit = {},
    onMonth: (Long) -> Unit = {},
) {
    val store = s.store
    val context = LocalContext.current
    val resources = LocalResources.current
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
    var gone by remember(chatId) { mutableStateOf(emptySet<Long>()) }
    val crumble = remember { androidx.compose.animation.core.Animatable(0f) }
    var forwarding by remember(chatId) { mutableStateOf<List<Long>?>(null) }
    var quoting by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var selected by remember(chatId) { mutableStateOf<List<Long>?>(null) }
    var link by remember(chatId) { mutableStateOf<String?>(null) }
    // L8: a file that looks dangerous waits for a yes; a message with private data, too (ideas 73 and 77).
    var fileAsk by remember(chatId) { mutableStateOf<Pair<TgMedia.Doc, () -> Unit>?>(null) }
    var sensitiveAsk by remember(chatId) { mutableStateOf<Pair<String, Set<TgSensitive>>?>(null) }
    var tme by remember(chatId) { mutableStateOf<Pair<TgTme, String>?>(null) }
    var searching by remember(chatId) { mutableStateOf(false) }
    var bigPhoto by remember(chatId) { mutableStateOf(false) }
    val chatRows = store.main.collectAsState()
    val others by remember(chatId) { androidx.compose.runtime.derivedStateOf { chatRows.value.count { it.id != chatId && it.unread > 0 && !it.muted } } }
    // The message a quote was touched in, to go back to it.
    var backTo by remember(chatId) { mutableStateOf<Long?>(null) }
    // A result touched: the chat goes there, and a bar walks through the others.
    var hits by remember(chatId) { mutableStateOf<Pair<List<Long>, Int>?>(null) }
    var zoomed by remember(chatId) { mutableStateOf(false) }
    // Whether the person has gone up in the history: the title gets smaller.
    var away by remember(chatId) { mutableStateOf(false) }
    var savedOpen by remember(chatId) { mutableStateOf(false) }
    var instantUrl by remember(chatId) { mutableStateOf<String?>(null) }
    var query by remember(chatId) { mutableStateOf("") }
    var restored by remember(chatId) { mutableStateOf(false) }
    var viewing by remember(chatId) { mutableStateOf<Long?>(null) }
    var window by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var onceAsk by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var onceOpen by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var recording by remember(chatId) { mutableStateOf(false) }
    var locked by remember(chatId) { mutableStateOf(false) }
    val drafts by store.voiceDrafts.collectAsState()
    val voiceDraft = drafts[chatId]
    var cancelling by remember(chatId) { mutableStateOf(false) }
    val walkie = c?.kind == TgChatKind.Group && store.local.data.collectAsState().value.let { chatId in it.walkie && (it.more.walkieUntil[chatId] ?: Long.MAX_VALUE) > System.currentTimeMillis() }
    if (walkie) WalkieListen(chatId, c?.bubbles.orEmpty(), store, recording)
    val forumTopic = (topic as? TgTopic.Forum)?.id
    var silent by remember(chatId, topic) { mutableStateOf(forumTopic != null && s.store.local.topicPref(chatId, forumTopic).silent) }
    val topicRows = rememberTopics(chatId, s.store, forumTopic != null)
    val topicRow = topicRows.firstOrNull { it.id.toLong() == forumTopic }
    // When this topic was last left, for the words about what came since; the visit of now is noted.
    val since = remember(chatId, topic) { if (forumTopic == null) 0L else s.store.local.topicPref(chatId, forumTopic).lastVisit.also { s.store.local.editTopic(chatId, forumTopic) { p -> p.copy(lastVisit = System.currentTimeMillis()) } } }
    val swipeAt by rememberUpdatedState(topicRows)
    var effect by remember(chatId) { mutableStateOf(0L) }
    var quickOpen by remember(chatId) { mutableStateOf(false) }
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
    var promise by remember(chatId) { mutableStateOf<Long?>(null) }
    var pinning by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var pollTimes by remember(chatId) { mutableStateOf<List<String>?>(null) }
    // A message that names a missing attachment, or is in a language the chat does not use: the question, and the text that waits.
    var doubt by remember(chatId) { mutableStateOf<Pair<String, Int>?>(null) }
    var org by remember(chatId) { mutableStateOf<OrgDialog?>(null) }
    var plusFor by remember(chatId) { mutableStateOf<TgBubble?>(null) }
    var plusDraw by remember(chatId) { mutableStateOf<java.io.File?>(null) }
    var comparing by remember(chatId) { mutableStateOf<List<String>?>(null) }
    var unlocked by remember(chatId) { mutableStateOf(false) }
    var adDialog by remember(chatId) { mutableStateOf<Pair<TgSponsored, Boolean>?>(null) }
    val content = s.content
    // The tools of a group (kept on this phone): what is shown, the panel, the card of a member.
    var only by remember(chatId) { mutableStateOf(TgOnly.All) }
    var kit by remember(chatId) { mutableStateOf<Boolean?>(null) }
    var card by remember(chatId) { mutableStateOf<Pair<Long, String>?>(null) }
    var extras by remember(chatId) { mutableStateOf<List<TgBubble>?>(null) }
    var slowLeft by remember(chatId) { mutableIntStateOf(0) }
    var forwardText by remember(chatId) { mutableStateOf<String?>(null) }
    var panel by remember(chatId) { mutableStateOf(false) }
    var panelBig by remember(chatId) { mutableStateOf(false) }
    var toKeyboard by remember(chatId) { mutableStateOf(false) }
    var reader by remember(chatId) { mutableStateOf<Pair<String, String>?>(null) }
    val translations = remember(chatId) { mutableStateMapOf<Long, String>() }
    // A chat set to translate by itself: each incoming message with words is asked once, the last few first; a failure is not asked again.
    val localData by store.local.data.collectAsState()
    val group = c?.kind == TgChatKind.Group
    val channel = c?.kind == TgChatKind.Channel
    val chPref = localData.channel.pref(chatId)
    var chSheet by remember(chatId) { mutableStateOf(false) }
    var chPost by remember(chatId) { mutableStateOf<Pair<Int, TgBubble>?>(null) }
    var threadMode by remember(chatId, topic) { mutableStateOf(TgThreadView.All) }
    val gp = localData.groups[chatId] ?: TgGroupPref()
    val admins by produceState(emptyList<TgMember>(), chatId, group) { value = if (group) s.info.members(chatId, "", 0, TgMemberFilter.Admins) else emptyList() }
    // Who wrote lately and joined the group in the last days (asked once for each, at most 40).
    var newIds by remember(chatId) { mutableStateOf(emptySet<Long>()) }
    val asked = remember(chatId) { mutableSetOf<Long>() }
    LaunchedEffect(group, c?.bubbles?.size) {
        if (!group) return@LaunchedEffect
        c?.bubbles.orEmpty().asReversed().map { it.senderId }.distinct().filter { it != 0L && it !in asked }.take((40 - asked.size).coerceAtLeast(0)).forEach { id ->
            asked += id
            if (isNewMember(store.memberTimes(chatId, id).first)) newIds = newIds + id
        }
    }
    val lastOwn = c?.bubbles?.lastOrNull { it.outgoing }?.id ?: 0L
    LaunchedEffect(chatId, group, lastOwn) {
        if (!group) return@LaunchedEffect
        slowLeft = store.slowModeLeft(chatId)
        while (slowLeft > 0) { delay(1000); slowLeft-- }
    }
    // The speed of the voice messages is remembered for each group.
    val play by TgPlayer.state.collectAsState()
    LaunchedEffect(chatId, group, channel) { if ((group || channel) && gp.voiceSpeed > 0f) TgPlayer.setSpeed(gp.voiceSpeed) }
    val speedAtOpen = remember(chatId) { TgPlayer.state.value.speed }
    LaunchedEffect(channel, play.fileId) {
        if (!channel || play.fileId == 0 || play.len < 600_000) return@LaunchedEffect
        val at = store.box.position(play.fileId)
        if (at > 0 && TgPlayer.state.value.pos < 3000) TgPlayer.seek(at.toFloat() / play.len)
        while (true) { delay(5000); TgPlayer.state.value.takeIf { it.playing && it.fileId == play.fileId }?.let { store.box.setPosition(it.fileId, it.pos, it.len) } }
    }
    LaunchedEffect(play.speed) { if ((group || channel) && play.playing && (gp.voiceSpeed > 0f || play.speed != speedAtOpen)) store.local.editGroup(chatId) { it.copy(voiceSpeed = play.speed) } }
    // A separate text for each message that is being answered.
    val replyDrafts = remember(chatId) { mutableMapOf<Long, String>() }
    var replyKey by remember(chatId) { mutableLongStateOf(0L) }
    LaunchedEffect(replyTo?.id) {
        val next = replyTo?.id ?: 0L
        if (next == replyKey) return@LaunchedEffect
        val saved = replyDrafts.remove(next)
        if (editing == null && (saved != null || (replyKey != 0L && next != 0L))) { replyDrafts[replyKey] = text; put(saved.orEmpty()) }
        replyKey = next
    }
    // The rules of a group, shown once before the first message of somebody who has just joined.
    var rules by remember(chatId) { mutableStateOf<String?>(null) }
    LaunchedEffect(chatId, group) {
        if (group && !gp.rulesSeen && isNewMember(store.memberTimes(chatId, store.meId()).first)) rules = s.info.info(chatId)?.description?.takeIf { it.isNotBlank() }
    }
    val autoTr = chatId in localData.autoTranslate && c?.kind != TgChatKind.Secret
    val tried = remember(chatId) { mutableSetOf<Long>() }
    LaunchedEffect(autoTr, c?.bubbles?.size) {
        if (!autoTr) return@LaunchedEffect
        c?.bubbles.orEmpty().takeLast(30).filter { !it.outgoing && it.id > 0 && it.text.isNotBlank() && it.id !in tried && it.id !in translations }.forEach { b ->
            tried += b.id
            val left = content.rich.data.value.noTranslate.toSet()
            if (left.isNotEmpty() && leftOut(languageOf(context, b.text), left)) return@forEach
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
    // What the open page belongs to: the bot, the message of a game, the button of the keyboard.
    var webFrom by remember(chatId) { mutableStateOf(Triple(0L, 0L, "")) }
    var sharing by remember(chatId) { mutableStateOf<Long?>(null) }
    var switching by remember(chatId) { mutableStateOf<String?>(null) }
    var webEvent by remember(chatId) { mutableStateOf<Pair<String, String>?>(null) }
    val webApp = rememberWebApp({ webLaunch.takeIf { it != 0L }?.let { id -> webLaunch = 0L; scope.launch { content.closeWebApp(id) } } }) { key, value -> webEvent = key to value }
    val recorder = LocalVoiceRecorder.current ?: remember(chatId) { MediaVoiceRecorder(context) { store.local.plus(chatId).cleanVoice } }
    EarPlayback()
    // "Voice" of a favorite: the chat opens with the recording already going (kept open, like a slide up), if the microphone is allowed; otherwise it is only the chat, and the hold on the microphone asks.
    LaunchedEffect(chatId) {
        if (com.metrowin.metrogram.notify.TgOpen.voice.value == chatId) {
            com.metrowin.metrogram.notify.TgOpen.voice.value = 0
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED && recorder.start()) { locked = true; recording = true }
        }
    }
    val attach = rememberAttach(store, { replyTo?.id ?: 0L }, { c?.kind == TgChatKind.Private }, { c?.kind }, { if (editing == null) text.trim() else "" }, { put(""); store.saveDraft(chatId, "") }, {
        s.big.menuBots().filter { m -> when (c?.kind) { TgChatKind.Private -> m.supportsUserChats; TgChatKind.Bot -> m.supportsBotChats; TgChatKind.Group -> m.supportsGroupChats; TgChatKind.Channel -> m.supportsChannelChats; else -> false } || (c?.saved == true && m.supportsSelfChat) }
            .map { m -> m.name to { webFrom = Triple(m.botUserId, 0L, ""); webAsk = Triple(m.name, m.botUserId, "") } }
    }, { t -> put((box.text + t).take(TgStore.MAX_TEXT)) }, { put(it.take(TgStore.MAX_TEXT)) })

    DisposableEffect(chatId, topic) {
        store.open(chatId, topic)
        onDispose { store.close() }
    }
    // The draft kept by Telegram comes into the box once, when the chat is opened; an answer left from another chat waits for this one.
    LaunchedEffect(c?.chatId, c?.draftKnown) { if (c != null && c.draftKnown && !restored) { restored = true; if (text.isEmpty()) put(c.draft); store.takeExternal(chatId)?.let { external = it } } }
    val draft by rememberUpdatedState(text)
    val inEdit by rememberUpdatedState(editing)
    val inReply by rememberUpdatedState(replyTo)
    // The text left in the box goes to Telegram as the draft when the screen goes away or the app leaves the front (an edit is not a draft).
    fun keep() { if ((restored || draft.isNotEmpty()) && inEdit == null) store.saveDraft(chatId, draft, inReply?.id ?: 0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keep() }
    DisposableEffect(chatId) { onDispose { keep() } }
    BackHandler(enabled = searching || panel || replyTo != null || editing != null || selected != null || external != null) {
        when {
            selected != null -> selected = null
            searching -> { searching = false; query = "" }
            panel -> panel = false
            editing != null -> { editing = null; put("") }
            external != null -> external = null
            else -> { replyTo = null; quote = null }
        }
    }

    val plus = localData.plus[chatId] ?: TgChatPlus()
    if (plus.locked && !unlocked) { ChatLock(c?.title.orEmpty(), { unlocked = true }, onBack); return }
    LaunchedEffect(chatId) {
        if (com.metrowin.metrogram.notify.TgOpen.call.value == chatId) { com.metrowin.metrogram.notify.TgOpen.call.value = 0; com.metrowin.metrogram.call.Calls.place(context, chatId, false) }
    }

    val results by produceState(emptyList<TgBubble>(), query, searching) {
        value = emptyList()
        if (searching && query.isNotBlank()) { delay(300); value = store.searchInChat(query) }
    }
    val tapLink: (TgTarget) -> Unit = { target ->
        when (target) {
            is TgTarget.Url -> { val t = tmeOf(target.url); val web = safeUrl(target.url); if (t != null) tme = t to target.url else if (channel && chPref.instant && web?.startsWith("http") == true) instantUrl = web else link = web }
            is TgTarget.Mention -> scope.launch { store.publicChat(target.name)?.let(onOpen) }
            is TgTarget.Hashtag -> tagAsk = target.tag
            is TgTarget.Phone -> phoneAsk = target.number
            is TgTarget.Card -> cardAsk = target.number
            is TgTarget.Time, is TgTarget.Emoji -> Unit
            is TgTarget.When -> dateAsk = target.at
            is TgTarget.Chat -> onOpen(target.id)
            is TgTarget.User -> scope.launch { store.privateChat(target.id)?.let(onOpen) }
        }
    }
    fun botOf(b: TgBubble): Long = b.viaBot.takeIf { it != 0L } ?: b.senderId.takeIf { it != 0L } ?: c?.botId ?: 0L
    // `@bot words`, as the box of an inline bot wants it.
    fun switchText(b: TgBubble, query: String): String? = store.userOf(botOf(b))?.usernames?.activeUsernames?.firstOrNull()?.let { "@$it $query" }
    val botButton: (TgBubble, TgButton) -> Unit = { b, btn ->
        when (btn.kind) {
            TgBtnKind.Callback -> scope.launch {
                content.callback(b.id, btn.payload)?.let { a ->
                    if (a.url.isNotBlank()) tapLink(TgTarget.Url(a.url)) else if (a.alert) botAnswer = a else if (a.text.isNotBlank()) com.metrowin.metrogram.ui.MetroToast.show(context, a.text)
                }
            }
            TgBtnKind.Url -> tapLink(TgTarget.Url(btn.payload))
            TgBtnKind.Copy -> TgClip.copy(context, btn.payload)
            TgBtnKind.Buy -> TgPay.ask(TdApi.InputInvoiceMessage(chatId, b.id))
            // "Log in with Telegram": the site is named by Telegram, and nothing opens before the person says yes.
            TgBtnKind.Login -> scope.launch {
                val id = btn.payload.toLongOrNull() ?: return@launch
                val r = s.account.loginInfo(chatId, b.id, id)
                r.value?.second?.let { tapLink(TgTarget.Url(it)) }
                r.value?.first?.let { loginAsk = Triple(b.id, id, it) }
                r.error?.let(store::setNotice)
            }
            TgBtnKind.WebApp -> { webFrom = Triple(botOf(b), b.id, ""); webAsk = Triple(b.sender ?: c?.title.orEmpty(), botOf(b), btn.payload) }
            TgBtnKind.Game -> (b.parts.firstOrNull()?.media ?: b.media).let { it as? TgMedia.Game }?.let { g ->
                scope.launch { content.gameUrl(b.id, g.short)?.takeIf(TgWebGuard::allowed)?.let { webFrom = Triple(0L, b.id, ""); webApp.launch(TgWebAppActivity.intent(context, g.title, it, game = true)) } }
            }
            TgBtnKind.SwitchHere -> switchText(b, btn.payload)?.let { put(it) }
            TgBtnKind.SwitchPick -> switching = switchText(b, btn.payload)
            else -> Unit
        }
    }
    webEvent?.let { (key, value) ->
        LaunchedEffect(key, value) {
            webEvent = null
            val (bot, message, button) = webFrom
            when (key) {
                TgWebAppActivity.LINK -> tapLink(TgTarget.Url(value))
                TgWebAppActivity.QUERY -> store.userOf(bot)?.usernames?.activeUsernames?.firstOrNull()?.let { put("@$it $value") }
                TgWebAppActivity.DATA -> content.sendWebAppData(bot, button, value)
                TgWebAppActivity.SHARE -> sharing = message.takeIf { it != 0L }
            }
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
    var headMembers by remember(chatId) { mutableIntStateOf(0) }
    val doSend = { body: String ->
        cue(true)
        val e = editing
        // In slow mode the message waits in the queue of Telegram and goes when its time comes.
        val queued = if (slowLeft > 0) (System.currentTimeMillis() / 1000).toInt() + maxOf(slowLeft + 1, 11) else 0
        if (e != null) { if (e.text != body) store.local.editPlus(chatId) { it.edited(e.id, e.text) }; store.edit(e.id, body) }
        else {
            val to = replyTo?.id ?: 0; val q = quote; val link = linkOpt; val ext = external; val fx = effectFor(effect, c?.kind); val quiet = silent; val wait = plus.delaySec
            val words = if (channel) signed(body, chPref.signature) else body
            if (channel && chPref.remindDays > 0) keepInTouch(context, store, chatId, resources.getString(R.string.tg_ch_publish_reminder), chPref.remindDays)
            val go = { store.send(words, to, quiet, q, queued.toLong(), link, ext, effect = fx, to = chatId) }
            if (wait > 0 && queued == 0) TgPending.start(store, chatId, wait, { put(body) }, go) else go()
            effect = 0
        }
        if (e == null && queued != 0) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_gk_queued)
        replyDrafts.remove(replyKey)
        put(""); editing = null; replyTo = null; quote = null; external = null; linkOpt = TgLinkOpt.Normal
        if (e == null) promise = promiseIn(body)
    }
    val sendNow = {
        val body = text.trim()
        // A picture or a file may lose its words: an empty caption is a way to edit it.
        if (body.isNotEmpty() || editing?.let { store.canReplace(it.id) } == true) {
            // An IBAN, a card number or a password in a message to a group or a channel: the person is asked first (idea 77).
            val kinds = if (TgSafe.sensitive && (c?.kind == TgChatKind.Group || c?.kind == TgChatKind.Channel)) TgSensitiveData.find(body) else emptySet()
            val bubbles = c?.bubbles.orEmpty()
            val why = when {
                editing != null -> null
                group && callsEveryone(body) -> R.string.tg_gk_everyone
                group && gp.confirmBig && (headMembers > 100) -> R.string.tg_gk_big_group
                mentionsAttachment(body) && bubbles.takeLast(3).none { it.outgoing && it.media != null && it.date > System.currentTimeMillis() / 1000 - 300 } -> R.string.tg_x_no_attach
                wrongLanguage(body, bubbles) -> R.string.tg_x_wrong_lang
                c?.kind == TgChatKind.Private && wrongName(body, c.title, store.contacts.value.orEmpty().map { it.name }) != null -> R.string.tg_cp_wrong_name
                else -> null
            }
            if (kinds.isNotEmpty()) sensitiveAsk = body to kinds else if (why != null) doubt = body to why else doSend(body)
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
    // A chat may choose its own gesture and reaction; 0 follows the choice of the app.
    val gesture = if (plus.doubleTap != 0) plus.doubleTap else if (TgLook.doubleTap) 1 else 4
    val doubleReact: ((TgBubble) -> Unit)? = if (gesture != 4 && !selecting) { b ->
        when (gesture) {
            2 -> if (b.outgoing && b.kind == TgKind.Text && b.id > 0 && c?.canWrite == true) { replyTo = null; quote = null; editing = b; put(TgMarks.toMarks(b.text, b.spans)) }
            3 -> if (c?.canWrite == true) { editing = null; quote = null; replyTo = b }
            else -> if (b.send == TgSend.Sent || b.send == TgSend.Read) scope.launch {
                val mine = b.reactions.firstOrNull { it.mine }
                if (mine != null) store.react(b.id, mine.emoji, true) else store.availableReactions(b.id).let { all -> plus.react.takeIf { it in all } ?: store.defaultReaction?.takeIf { it in all } ?: all.firstOrNull() }?.let { store.react(b.id, it, false) }
            }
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
    // Calls are only with a person: not a bot, not the Saved messages, not a group.
    val callContext = LocalContext.current
    val callBack: ((Boolean) -> Unit)? = if (c?.kind == TgChatKind.Private && !c.saved && com.metrowin.metrogram.call.Calls.available) {
        { video -> com.metrowin.metrogram.call.Calls.place(callContext, chatId, video) }
    } else null
    // A message pulled to the left is answered.
    val pullReply: ((TgBubble) -> Unit)? = if (c?.canWrite == true && !selecting) { b -> editing = null; quote = null; replyTo = b } else null
    CompositionLocalProvider(
        LocalTgCallBack provides callBack, LocalTgSwipeReply provides pullReply, LocalTgInstant provides { instantUrl = it },
        LocalTgA11y provides a11y, LocalTgRange provides (if (selecting) range else null), LocalTgButtons provides botButton, LocalTgTranslations provides translations, LocalTgPollCommand provides { b, cmd -> pollCmd = b to cmd }, LocalTgChatId provides chatId, LocalTgFileGuard provides fileGuard,
        LocalTgTimeTap provides { id, sec ->
            // A time in the words opens the video of that message (or of the one it answers) at that moment.
            val all = c?.bubbles.orEmpty().flatMap { it.parts.ifEmpty { listOf(it) } }
            val own = all.firstOrNull { it.id == id }
            val target = listOfNotNull(own, own?.reply?.id?.let { rid -> all.firstOrNull { it.id == rid } }).firstOrNull { it.media is TgMedia.Clip }
            (target?.media as? TgMedia.Clip)?.let { clip -> store.box.setPosition(clip.file.id, sec * 1000, clip.duration * 1000); viewing = target.id }
        },
    ) {
    // Online, last seen, members: read again every few seconds (Telegram moves them without touching the messages).
    val head by produceState<TgHead?>(null, chatId, c?.title) { while (true) { value = store.headOf(chatId); headMembers = value?.members ?: 0; delay(5000) } }
    val headLine = head?.let { h ->
        when {
            h.presence != null -> presenceText(h.presence)
            h.members <= 0 -> null
            else -> pluralStringResource(if (h.channel) R.plurals.tg_g_subscribers else R.plurals.tg_g_members_n, h.members, h.members) + if (h.online > 1) ", ${h.online} " + stringResource(R.string.tg_g_online) else ""
        }
    }.orEmpty().let { line -> listOf(line, plusStatus(chatId, c, s)).filter { it.isNotEmpty() }.joinToString(" · ") }
    Box(Modifier.fillMaxSize().acceptDrops(c?.canWrite == true) { d -> if (d.uris.isNotEmpty()) attach.drop(d.uris) else if (d.text.isNotEmpty()) put(box.text + d.text) }) {
    Column(Modifier.fillMaxSize().steppedBack(actions != null)) {
        var across by remember { mutableFloatStateOf(0f) }
        // A swipe on the title of a topic goes to the one beside it.
        Box(if (forumTopic == null) Modifier else Modifier.pointerInput(forumTopic) {
            detectHorizontalDragGestures(
                onDragStart = { across = 0f },
                onDragEnd = { if (kotlin.math.abs(across) > 64.dp.toPx()) nextTopic(swipeAt, forumTopic, if (across < 0) 1 else -1)?.let { com.metrowin.metrogram.notify.TgOpen.go(chatId, it) } },
            ) { _, x -> across += x }
        }) {
        ThreadTitle(topicRow?.name ?: c?.title.orEmpty(), c?.kind == TgChatKind.Secret, c?.typing?.let { if (it.isBlank()) stringResource(R.string.tg_typing) else stringResource(R.string.tg_typing_names, it) }, c?.face, onInfo, callBack, status = if (topicRow != null) c?.title.orEmpty() else headLine, onStatus = if (group && topicRow == null) ({ kit = true }) else null, small = { away }, onBack = if (TgLook.backArrow && !com.metrowin.metrogram.ui.twoPane()) onBack else null, others = others, onFace = if (c?.face != null && c.saved == false) { { bigPhoto = true } } else null, more = if (classic) emptyList() else listOfNotNull(
            if (group) AppBarItem(Mark.Tasks, stringResource(R.string.tg_gk_title)) { kit = false } else if (channel) AppBarItem(Mark.Tasks, stringResource(R.string.tg_ch_title)) { chSheet = true } else null,
            AppBarItem(Mark.Search, stringResource(R.string.tg_search_in)) { searching = !searching; if (!searching) query = "" },
            AppBarItem(Mark.Calendar, stringResource(R.string.tg_o_timeline), onTimeline),
            AppBarItem(Mark.Pin, stringResource(R.string.tg_l11_first)) { list = LIST_FIRST },
        ))
        }
        if (forumTopic != null) TopicBar(chatId, forumTopic, topicRows, s, since, c?.bubbles.orEmpty(), onReport = { c?.bubbles?.lastOrNull()?.let { reporting = it.id } })
        ConnectionLine(offline, false, Modifier.padding(horizontal = 24.dp))
        if (c?.loading == true) MetroProgress(Modifier.testTag("tg:progress"))
        NoticeLine(store, Modifier.padding(horizontal = 24.dp))
        if (c != null && c.kind == TgChatKind.Secret) SecretBanner(c, s)
        c?.let { MusicBar(it.bubbles) }
        val pins by produceState(0, chatId, c?.pinned?.id) { value = if (c?.pinned != null) store.pinnedList().size else 0 }
        com.metrowin.metrogram.call.GroupCallBar(chatId)
        if (group && gp.hiddenPins.isEmpty().not() && c?.pinned?.id in gp.hiddenPins) Unit
        else c?.pinned?.let { p -> PinnedBar(p, pins, Modifier.metroPress(onClick = { list = LIST_PINNED }).testTag("tg:pinbar")) }
        val note = localData.notes[chatId]
        if (group && note != null) MetroText(note, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).metroPress(onClick = { kit = false }).testTag("tg:gk:notebar"), size = 14.sp, weight = FontWeight.Normal, color = LocalAccent.current, maxLines = 2)
        if (only != TgOnly.All) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("tg:gk:filterbar"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_gk_load_older), Modifier.weight(1f).testTag("tg:gk:older")) { store.loadOlder() }
            MetroButton(stringResource(R.string.tg_gk_only_all), Modifier.weight(1f).testTag("tg:gk:unfilter")) { only = TgOnly.All }
        }
        if (c?.hasScheduled == true) Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp).metroPress(onClick = { scheduledList = true }).testTag("tg:scheduledbar"), verticalAlignment = Alignment.CenterVertically) {
            MarkIcon(Mark.Clock, 18.dp, Modifier.padding(end = 6.dp), LocalAccent.current)
            MetroText(stringResource(R.string.tg_c_scheduled), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
        }
        if (c?.kind == TgChatKind.Private && !c.saved) StrangerBar(chatId, s)
        ChatPlusBars(chatId, c, s, box = { text }, put = { put(it) })
        if (channel && topic == null && c != null) ChannelBars(chatId, c, s)
        if (topic is TgTopic.Thread) ThreadBar(threadMode) { threadMode = it }
        if (c?.saved == true) MetroButton(stringResource(R.string.tg_d_saved), Modifier.padding(horizontal = 24.dp, vertical = 4.dp).testTag("tg:d:saved:open")) { savedOpen = true }
        if (savedOpen) SavedDialog(s) { savedOpen = false }
        if (searching) Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            MetroTextField(query, { query = it }, stringResource(R.string.tg_search_in), Modifier.weight(1f).testTag("tg:insearch"), action = ImeAction.Search)
            val byDate = stringResource(R.string.tg_u_bydate)
            Box(Modifier.size(48.dp).semantics { contentDescription = byDate }.metroPress(onClick = { zoomed = true }).testTag("tg:insearch:date"), contentAlignment = Alignment.Center) { MarkIcon(Mark.Clock, 22.dp) }
        }
        hits?.takeIf { !searching }?.let { (ids, at) ->
            fun go(to: Int) { if (to in ids.indices) { hits = ids to to; store.jumpTo(ids[to]) } }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag("tg:hits"), verticalAlignment = Alignment.CenterVertically) {
                MetroText(stringResource(R.string.tg_u_hit_of, at + 1, ids.size), Modifier.weight(1f), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                listOf(Triple(R.string.tg_u_older, Mark.Down, 180f), Triple(R.string.tg_u_newer, Mark.Down, 0f), Triple(R.string.tg_u_remove, Mark.Close, 0f)).forEachIndexed { i, (word, mark, turn) ->
                    val label = stringResource(word)
                    Box(Modifier.size(48.dp).semantics { contentDescription = label }.metroPress(onClick = { when (i) { 0 -> go(at + 1); 1 -> go(at - 1); else -> hits = null } }).testTag("tg:hits:$i"), contentAlignment = Alignment.Center) { MarkIcon(mark, 20.dp, Modifier.graphicsLayer { rotationZ = turn }) }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (searching && query.isNotBlank()) {
                if (results.isEmpty()) Column(Modifier.padding(horizontal = 24.dp)) {
                    PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:noresults"))
                    PageNote(stringResource(R.string.tg_u_search_tip))
                }
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("tg:results"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(results, key = { _, b -> b.id }) { i, b ->
                        Box {
                            androidx.compose.runtime.CompositionLocalProvider(LocalTgFound provides query) { Bubble(b, tapLink, null, {}, { _, _ -> }, {}) }
                            Box(Modifier.matchParentSize().metroPress(onClick = { backTo = c?.bubbles?.lastOrNull()?.id; hits = results.map { it.id } to i; searching = false; query = ""; store.jumpTo(b.id) }).testTag("tg:results:go"))
                        }
                    }
                }
            } else if (c != null) {
                // A chat with a bot where nobody wrote yet: what the bot says, and Start.
                if (c.botId != 0L && c.bubbles.isEmpty() && c.atStart && !c.loading) BotIntro(c.botId, chatId, s)
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalTgJump provides { id, from -> backTo = from; store.jumpTo(id) },
                    LocalTgGroup provides if (group) TgGroupView(gp, newIds, admins) { id, name -> card = id to name } else null,
                    LocalTgFlat provides plus.flat,
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.platform.LocalDensity.current.let { d -> if (plus.scale == 0) d else androidx.compose.ui.unit.Density(d.density, d.fontScale * plus.scale / 100f) },
                ) { Box(Modifier.steppedBack(actions != null)) {
                    if (channel && topic == null && chPref.view != TgPostView.Chat) ChannelPosts(c.copy(bubbles = shownPosts(c.bubbles, chPref.hide)), chPref.view, store, onAd = { a, w -> adDialog = a to w }, onOpen = { b -> if (b.media != null && b.text.isBlank()) viewing = b.id else reader = c.title to b.text }, onLong = { actions = it })
                    else Bubbles(
                    when {
                        group -> c.copy(bubbles = shownBubbles(c.bubbles, gp, only, admins.map { it.userId }.toSet()).let { if (topic is TgTopic.Thread) threadView(it, threadMode) else it })
                        channel -> c.copy(bubbles = shownPosts(c.bubbles, chPref.hide))
                        else -> c
                    }, store, tapLink, onLong = { if (selecting) toggle(it.id) else actions = it }, onView = { id -> if (selecting) toggle(id) else c.bubbles.firstOrNull { it.id == id }?.takeIf { it.oneView }?.let { onceAsk = it } ?: run { viewing = id } },
                    onReact = { b, r -> store.react(b.id, r.emoji, r.mine, r.custom) }, onThread = openThread, onAd = { a, w -> adDialog = a to w }, marked = selected.orEmpty(),
                    bg = rememberBackground(chatId, store.local), gone = gone, goneBy = { crumble.value }, onDouble = doubleReact, onDay = { zoomed = true }, onAway = { away = it },
                ) } }
                if (c.kind == TgChatKind.Private && !c.saved && c.botId == 0L && c.canWrite && c.bubbles.isEmpty() && c.atStart && !c.loading) GreetingStickers(s, Modifier.align(Alignment.Center))
                Row(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    backTo?.let { id -> MetroButton(stringResource(R.string.tg_u_return), Modifier.testTag("tg:jumpreturn"), mark = Mark.Reply) { backTo = null; store.jumpTo(id) } }
                    if (c.mentions > 0) MetroButton("@ ${c.mentions}", Modifier.label(R.string.tg_a11y_mentions).testTag("tg:mentions")) { list = LIST_MENTIONS }
                    if (c.reactions > 0) MetroButton("♥ ${c.reactions}", Modifier.label(R.string.tg_a11y_reactions).testTag("tg:reactionsbtn")) { list = LIST_REACTIONS }
                }
            }
        }
        MoreBars(
            chatId, c, s, promise,
            onPromise = { yes -> promise?.takeIf { yes }?.let { remindPromise(context, store.local, chatId, c?.title.orEmpty(), it) }; promise = null },
            onSchedule = if (text.isNotBlank() && editing == null) ({ scheduling = true }) else null,
            onPoll = { pollTimes = it },
        )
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
                onSave = { val ids = selected.orEmpty().sorted(); selected = null; scope.launch { if (store.saveToSaved(ids)) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_c_saved_done) } },
                onDelete = { deleting = selected.orEmpty().sorted() },
                onCancel = { selected = null },
                onMore = {
                    val ids = selected.orEmpty().toSet()
                    extras = c?.bubbles.orEmpty().flatMap { it.parts.ifEmpty { listOf(it) } }.filter { it.id in ids }.takeIf { it.isNotEmpty() }
                },
            )
        } else if (c != null && c.kind == TgChatKind.Channel && !c.rights.member) {
            MetroButton(stringResource(R.string.tg_g_join), Modifier.fillMaxWidth().padding(16.dp).testTag("tg:joinchannel"), ButtonRole.Primary) { scope.launch { s.info.join(chatId) } }
        } else if (c != null && !c.canWrite && c.kind == TgChatKind.Channel) {
            // Nothing to write in a channel: its one command sits where the box would be.
            var muted by remember(chatId) { mutableStateOf((store.chatOf(chatId)?.notificationSettings?.muteFor ?: 0) > 0) }
            MetroButton(stringResource(if (muted) R.string.tg_g_unsilence else R.string.tg_g_silence), Modifier.fillMaxWidth().padding(16.dp).testTag("tg:channelmute")) { muted = !muted; store.mute(chatId, if (muted) TgMute.FOREVER else 0) }
        } else if (c != null && !c.canWrite) PageNote(stringResource(R.string.tg_cannot_write), Modifier.padding(horizontal = 24.dp, vertical = 8.dp).testTag("tg:readonly"))
        else if (c != null) {
            external?.let { x -> Context(stringResource(R.string.tg_c_reply_private, x.who ?: ""), lineOf(x.kind, x.text), "tg:extbar") { external = null } }
            if (text.length > TgStore.MAX_TEXT - 200) MetroText(stringResource(R.string.tg_u_chars, TgStore.MAX_TEXT - text.length), Modifier.padding(horizontal = 24.dp).testTag("tg:counter"), size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            replyTo?.let { r -> Context((r.sender ?: r.reply?.who)?.let { stringResource(R.string.tg_replying, it) } ?: stringResource(R.string.tg_reply), quote?.text ?: lineOf(r.kind, r.text), "tg:replybar", r.media ?: r.parts.firstOrNull()?.media) { replyTo = null; quote = null } }
            editing?.let { e -> Context(stringResource(R.string.tg_editing), lineOf(e.kind, e.text), "tg:editbar") { editing = null; put("") } }
            if (c.botId != 0L || c.keyboard != null) {
                val menu by produceState<Pair<String, String>?>(null, c.botId) { value = if (c.botId != 0L) content.menuApp(c.botId) else null }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (c.botId != 0L) Toggle("/", false, "tg:bot:commands", Modifier.label(R.string.tg_a11y_commands)) { commands = true }
                    menu?.let { (name, url) -> Toggle("▣ " + name.ifBlank { stringResource(R.string.tg_r_app_menu) }, false, "tg:bot:menu") { webFrom = Triple(c.botId, 0L, ""); webAsk = Triple(c.title, c.botId, url) } }
                    if (c.keyboard != null && kbHidden) Toggle("⌨", false, "tg:bot:keyboard", Modifier.label(R.string.tg_a11y_keyboard)) { kbHidden = false }
                }
            }
            c.keyboard?.takeIf { !kbHidden }?.let { kb -> BotKeyboard(kb, onText = { t -> store.send(t) }, onHide = { kbHidden = true }, onAsk = { b -> b.ask?.let { askBtn = it to kb.source } }, onWeb = { btn ->
                val bot = c.botId
                if (bot != 0L) scope.launch { content.keyboardApp(bot, btn.payload)?.takeIf(TgWebGuard::allowed)?.let { webFrom = Triple(bot, 0L, btn.text); webApp.launch(TgWebAppActivity.intent(context, c.title, it, keyboard = true)) } }
            }) }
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
                // The room of the panel follows the screen: a third of it, less while the keyboard is up, so that the messages and the box are never pushed out. Grown or searched, the box
                // is away and the panel takes most of what the keyboard leaves.
                maxHeight = with(LocalDensity.current) {
                    val window = LocalWindowInfo.current.containerSize.height
                    val keys = WindowInsets.ime.getBottom(this)
                    if (panelBig) ((window - keys) * 0.72f).toDp().coerceAtLeast(200.dp) else (window * (if (keys > 0) 0.22f else 0.36f)).toDp().coerceIn(120.dp, 320.dp)
                },
                onBig = { panelBig = it }, onBack = { panel = false; toKeyboard = true },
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
            if (c.anonymous && c.sendAsChat == null && c.kind == TgChatKind.Group) PageNote(stringResource(R.string.tg_gk_anonymous), Modifier.padding(horizontal = 16.dp).testTag("tg:sendas:anon"))
            if (locked) LockedRecordingBar(
                recorder,
                onStop = { locked = false; recording = false; recorder.stop()?.let { store.setVoiceDraft(chatId, it) } },
                onCancel = { locked = false; recording = false; recorder.cancel() },
            ) else if (voiceDraft != null) VoiceDraftBar(voiceDraft, onSend = { store.sendVoiceDraft(it) }, onDelete = { store.setVoiceDraft(chatId, null) }, canOnce = c.kind == TgChatKind.Private)
            else if (!(panel && panelBig)) {
                // One clean row, as on the stock Windows Phone messages: attach, the box, emoji, and one button that is the microphone while the box is empty and "send" after. The styles, phrases and
                // options of the send are in the panel of the emoji (a tab), so nothing else crowds the row.
                val micShown = editing == null && text.isBlank() && c.rights.canMedia && voiceSupported()
                val keyboard = LocalSoftwareKeyboardController.current
                val boxFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(toKeyboard) { if (toKeyboard) { runCatching { boxFocus.requestFocus() }; keyboard?.show(); toKeyboard = false } }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).testTag("tg:bar"), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Without the right to send media the "+" is not offered.
                    if (editing == null && !recording && c.rights.canMedia) Box(
                        Modifier.size(BAR_BUTTON).border(2.dp, LocalAccent.current, controlShape(radius = 26.dp)).metroPress(onClick = attach.open).semantics { contentDescription = resources.getString(R.string.tg_bar_attach) }.testTag("tg:attach"),
                        contentAlignment = Alignment.Center,
                    ) { MarkIcon(Mark.Add, 24.dp, color = LocalAccent.current) }
                    if (recording) RecordingBar(cancelling, Modifier.weight(1f), level = recorder::level, spoken = recorder::spokenMs)
                    else Box(Modifier.weight(1f).heightIn(max = 140.dp).focusRequester(boxFocus)) {
                        ReceiveKeyboardImages({ uri -> if (editing == null && c.rights.canMedia) attach.drop(listOf(uri)) }) {
                        MetroTextBox(box, { v -> val grew = v.text != box.text; box = v.copy(text = v.text.take(TgStore.MAX_TEXT)); if (grew && v.text.isNotEmpty() && editing == null) store.typing() }, stringResource(R.string.tg_msg_hint), Modifier.testTag("tg:field"))
                        }
                    }
                    if (editing == null && !recording) Box(
                        Modifier.size(BAR_BUTTON).border(2.dp, if (panel) LocalAccent.current else LocalMetroColors.current.subtle, controlShape(radius = 26.dp)).metroPress(onClick = { panel = !panel; if (panel) keyboard?.hide() })
                            .semantics { contentDescription = resources.getString(R.string.tg_r_panel) }.testTag("tg:panelbtn"),
                        contentAlignment = Alignment.Center,
                    ) { MarkIcon(Mark.Smile, 26.dp) }
                    // Hold to record (Android 10 and later: the system makes OGG with Opus only from there); the box says how to cancel. It is the last button, so it does not move when the others come and go.
                    if (micShown) MicButton(recorder, { store.sendVoice(it.file, it.seconds) }, { on, cancel -> recording = on; cancelling = cancel }, Modifier, onLocked = { locked = true; recording = true })
                    else if (!recording) Box(
                        Modifier.size(BAR_BUTTON).popIn().background(LocalAccent.current, controlShape(radius = 26.dp)).metroPress(onClick = sendNow, onLongClick = { if (editing == null) options = true })
                            .semantics { contentDescription = resources.getString(R.string.tg_send) }.testTag("tg:send"),
                        contentAlignment = Alignment.Center,
                    ) { if (slowLeft > 0 && editing == null) MetroText("$slowLeft", size = 15.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1) else MarkIcon(Mark.Send, 24.dp, color = onAccent()) }
                }
                if (walkie && editing == null && c.rights.canMedia && voiceSupported()) MicButton(
                    recorder, { store.sendVoice(it.file, it.seconds) }, { on, cancel -> recording = on; cancelling = cancel },
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp).height(72.dp),
                    onLocked = { locked = true; recording = true }, word = stringResource(R.string.tg_walkie_hold),
                )
            }
        }
        if (classic && !(panel && panelBig) && androidx.compose.ui.platform.LocalConfiguration.current.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE)
        AppBar(
            listOfNotNull(
                if (group) AppBarItem(Mark.Tasks, stringResource(R.string.tg_gk_title)) { kit = false } else null,
                AppBarItem(Mark.Search, stringResource(R.string.tg_search_in)) { searching = !searching; if (!searching) query = "" },
                AppBarItem(Mark.Calendar, stringResource(R.string.tg_o_timeline), onTimeline),
                AppBarItem(Mark.Pin, stringResource(R.string.tg_l11_first)) { list = LIST_FIRST },
            ),
            // The messages keep the room: the buttons come up with the three dots.
            small = { true },
        )
    }

    if (bigPhoto) {
        // The same pictures the page of information shows: the one of now at once, then all a person has put up.
        val info by produceState<TgInfoData?>(null, chatId) { value = s.info.info(chatId) }
        var all by remember { mutableStateOf<List<TgMedia.Photo>>(emptyList()) }
        LaunchedEffect(info?.userId) { info?.userId?.takeIf { it != 0L }?.let { all = s.info.photos(it) } }
        info?.let { d -> d.face?.let { face ->
            val now = TgMedia.Photo(listOfNotNull(TgPic(face.file, 160, 160), d.large?.let { TgPic(it, 640, 640) }), face.mini, 640, 640)
            TgPhotos(all.ifEmpty { listOf(now) }, 0, s.store, "tg:head:large", { bigPhoto = false })
        } }
    }
    viewing?.let { id -> TgViewer(viewables(c?.bubbles.orEmpty()), id, store, onForward = { forwarding = listOf(it.id) }, onClose = { viewing = null }, locked = protectedContent, onSmall = { window = it; viewing = null }, queue = channel && chPref.videoQueue) }
    window?.takeIf { viewing == null }?.let { b -> (b.media as? TgMedia.Clip)?.let { clip -> SmallVideo(clip, store, onOpen = { window = null; viewing = b.id }, onClose = { window = null }) } }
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
            onDevice = { actions = null; if (b.media == null || !store.saveToDevice(chatId, b.media)) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_save_device_no) },
            onSave = { actions = null; scope.launch { if (store.saveToSaved(listOf(b.id))) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_c_saved_done) } },
            onCopy = { actions = null; TgClip.copy(context, b.text); codeCopied(context, b.text) },
            onForward = { actions = null; forwarding = listOf(b.id) },
            onRetry = { actions = null; store.retry(b.id) },
            // What the message looked like comes back as signs, so that changing a word does not lose its styles.
            onReplace = { actions = null; attach.replace(b.id) },
            onEdit = { actions = null; replyTo = null; quote = null; editing = b; put(TgMarks.toMarks(b.text, b.spans)) },
            onDelete = { actions = null; deleting = listOf(b.id) },
            onThread = { actions = null; openThread(b) },
            onCopyLink = { actions = null; scope.launch { store.messageLink(chatId, b.id, topic is TgTopic.Thread)?.let { copy(context, it); com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_o_link_done) } } },
            onOpenLink = { actions = null; scope.launch { store.messageLink(chatId, b.id, topic is TgTopic.Thread)?.let { tapLink(TgTarget.Url(it)) } } },
            onLater = { actions = null; org = OrgDialog.Later(chatId, c?.title.orEmpty(), b.id) },
            onDesk = { actions = null; pinning = b },
            onReport = { actions = null; reporting = b.id },
            rich = RichActions(
                translated = translations.containsKey(b.id),
                onTranslate = {
                    actions = null
                    if (translations.containsKey(b.id)) translations.remove(b.id)
                    else scope.launch { content.translate(chatId, b.id)?.let { translations[b.id] = it } ?: com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_r_tr_none) }
                },
                onRead = { actions = null; reader = (c?.title.orEmpty()) to b.text },
                onOffline = { actions = null; com.metrowin.metrogram.ui.MetroToast.show(context, if (content.queuePost(chatId, b.id, c?.title.orEmpty())) R.string.tg_r_off_added else R.string.tg_r_off_full); scope.launch { content.prefetch() } },
                onSaveGif = { id -> actions = null; scope.launch { if (content.saveGif(id)) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_r_gif_kept) } },
                onStopLive = { actions = null; scope.launch { content.stopLive(chatId, b.id) } },
                onProfileMusic = { a -> actions = null; scope.launch { val e = s.extra.addProfileMusic(a.file.id, a.duration, a.title, a.performer); com.metrowin.metrogram.ui.MetroToast.show(context, if (e == null) R.string.tg_l22_saved else R.string.tg_err_other) } },
            ),
            tools = ToolActions(
                canSeeViewers = { id -> s.conv.canSeeViewers(id) },
                onReactors = { actions = null; reactorsOf = b },
                onViewers = { actions = null; seenOf = b.id },
                onQuick = { e -> scope.launch { if (s.conv.setQuickReaction(e)) com.metrowin.metrogram.ui.MetroToast.show(context, resources.getString(R.string.tg_l11_quick_done, e)) } },
                onDeleteBy = { actions = null; delBy = b },
                onSpam = { actions = null; scope.launch { if (s.conv.reportSpam(chatId, listOf(b.id))) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_l11_spam_done) } },
                onLinkAt = { actions = null; linkAtOf = b.id },
                onHeard = { actions = null; store.openContent(chatId, b.id) },
                onAlbum = { actions = null; val n = s.files.fetchAlbum(b); com.metrowin.metrogram.ui.MetroToast.show(context, resources.getQuantityString(R.plurals.tg_l15_album_started, n, n)) },
                onRemoveFile = { actions = null; scope.launch { if (!s.files.removeLocal(b)) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_l15_remove_fail) } },
                onForwards = { actions = null; forwardsOf = b.id },
                onCopyPhoto = { actions = null; com.metrowin.metrogram.ui.MetroToast.show(context, if (copyPicture(context, s.files.fileOf(b.media)?.path)) R.string.tg_l15_photo_copied else R.string.tg_l15_photo_copy_fail) },
            ),
            onClose = { actions = null },
            extra = { row ->
                if (c?.kind == TgChatKind.Group) GroupMessageRows(b, c, s, row, put = { t -> replyTo = b; put(t) }, onClose = { actions = null })
                if (b.send != TgSend.Sending) row(R.string.tg_cp_title, "plus") { actions = null; plusFor = b }
                if (c?.kind == TgChatKind.Channel && b.id > 0) PostRows(b, c, s, row, show = { actions = null; chPost = it to b }, onClose = { actions = null })
            },
        )
    }
    if (chSheet) ChannelDialog(chatId, c?.title.orEmpty(), s, onGo = { store.jumpTo(it) }) { chSheet = false }
    chPost?.let { (page, b) -> c?.let { PostDialog(page, b, it, s) { chPost = null } } }
    kit?.let { online -> GroupKitDialog(chatId, s, c?.title.orEmpty(), only, { only = it }, put = { t -> put(text + t) }, onGo = { store.jumpTo(it) }, onClose = { kit = null }, online = online) }
    card?.let { (id, name) -> MemberCard(chatId, id, name, s, onGo = { store.jumpTo(it) }) { card = null } }
    extras?.let { picked ->
        SelectionExtras(
            picked, protectedContent, s, c?.title.orEmpty(), onForwardText = { t -> selected = null; forwardText = t },
            onReply = { t, b -> selected = null; replyTo = b; put(t) }, put = { t -> selected = null; put(t) }, onClose = { extras = null },
            onCompare = picked.filter { it.media is TgMedia.Photo }.mapNotNull { s.files.fileOf(it.media)?.path }.takeIf { it.size == 2 && picked.size == 2 }?.let { paths -> { extras = null; selected = null; comparing = paths } },
            onPrint = if (protectedContent) null else ({ printLines(context, c?.title.orEmpty(), picked.map { lineOfBubble(it) }); extras = null; selected = null }),
        )
    }
    forwardText?.let { t -> ForwardDialog(store, onSend = { to, _, _, _ -> forwardText = null; scope.launch { to.forEach { store.sendShared(it, t, emptyList()) } } }, onClose = { forwardText = null }) }
    rules?.let { words -> ConfirmDialog(stringResource(R.string.tg_gk_rules), words, stringResource(android.R.string.ok), "tg:gk:rulesask", { rules = null; store.local.editGroup(chatId) { it.copy(rulesSeen = true) } }, { rules = null }) }
    plusFor?.let { b -> PlusMessageDialog(b, chatId, c?.title.orEmpty(), chatId.takeIf { c?.kind == TgChatKind.Private } ?: 0L, protectedContent, s, onDraw = { plusDraw = it }) { plusFor = null } }
    plusDraw?.let { file ->
        TgPhotoEditor(file, onDone = { e ->
            plusDraw = null
            scope.launch {
                val out = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { val to = TgOut.target(context, "send", "drawn.jpg"); TgPhotoEdit.save(file, to, e)?.let { TgOutgoing(to, OutKind.Photo, it.first, it.second, 0) }.also { TgOut.drop(file) } }
                if (out != null) store.sendTo(chatId, out.content(TdApi.FormattedText("", emptyArray())))
            }
        }, onCancel = { plusDraw = null; TgOut.drop(file) })
    }
    comparing?.let { CompareDialog(it) { comparing = null } }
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
        // What is about to go is shown first (the newest ones).
        val theirs by produceState<List<TgBubble>?>(null, b.senderId) { value = store.messagesOf(chatId, b.senderId) }
        DialogFrame({ delBy = null }, title = stringResource(R.string.tg_l11_del_by, b.sender ?: "")) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageNote(stringResource(R.string.tg_l11_del_by_ask))
                theirs.orEmpty().take(8).forEach { MetroText(lineOf(it.kind, it.text), Modifier.testTag("tg:delby:line"), size = 14.sp, weight = FontWeight.Normal, maxLines = 2) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f).testTag("tg:delby:yes"), ButtonRole.Danger) { delBy = null; scope.launch { s.conv.deleteAllBy(chatId, b.senderId) } }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:delby:no")) { delBy = null }
                }
            }
        }
    }
    OrgDialogs(org, store.local) { org = null }
    if (zoomed) MonthZoom(onPick = { zoomed = false; onMonth(it.toEpochDay()) }, onClose = { zoomed = false })
    pinning?.let { b -> PinDialog(chatId, c?.title.orEmpty(), b, store.local) { pinning = null } }
    pollTimes?.let { t -> PollDialog(false, onSend = { d -> content.sendPoll(d, 0) }, onClose = { pollTimes = null }, start = t) }
    doubt?.let { (body, why) -> ConfirmDialog(stringResource(R.string.tg_x_sure), stringResource(why), stringResource(R.string.tg_x_send_anyway), "tg:doubt", { doubt = null; doSend(body) }, { doubt = null }) }
    if (sendAsOpen) SendAsDialog(chatId, s) { sendAsOpen = false }
    reporting?.let { id -> ReportDialog(chatId, listOf(id), s) { reporting = null } }
    quoting?.let { b -> QuoteDialog(b, onQuote = { q -> quoting = null; editing = null; replyTo = b; quote = q }, onClose = { quoting = null }) }
    val stillHere = LocalReduceMotion.current
    deleting?.let { ids ->
        DeleteDialog(ids, store, onDone = { deleting = null; selected = null }) { delete ->
            if (stillHere) delete() else scope.launch {
                gone = ids.toSet()
                crumble.snapTo(0f)
                crumble.animateTo(1f, androidx.compose.animation.core.tween(280))
                delete()
                // If it did not go, it shows again.
                kotlinx.coroutines.delay(1_500)
                gone = emptySet()
            }
        }
    }
    forwarding?.let { ids -> ForwardDialog(store, onSend = { to, copy, noCaption, topics -> forwarding = null; selected = null; store.forward(ids, to, copy, noCaption, topics) }, onClose = { forwarding = null }) }
    if (options) SendOptionsDialog(
        TgMarks.hasLink(text), linkOpt, { linkOpt = it }, text.isNotBlank() && editing == null, c?.hasScheduled == true,
        onSchedule = { options = false; scheduling = true }, onScheduled = { options = false; scheduledList = true }, onClose = { options = false },
        extra = {
            PlusSendOptions(chatId, text, c, s, put = { put(it) }, onMorning = { at -> store.send(text, replyTo?.id ?: 0, silent, quote, at, linkOpt, external); put(""); replyTo = null; quote = null; external = null }, onClose = { options = false })
            if (c?.kind == TgChatKind.Private || c?.kind == TgChatKind.Bot) EffectPicker(s.big, effect) { effect = it }
            if (c?.kind == TgChatKind.Private) MetroButton(stringResource(R.string.tg_big_quick), Modifier.fillMaxWidth().testTag("tg:big:quick")) { options = false; quickOpen = true }
        },
    )
    if (quickOpen) QuickRepliesDialog(s, chatId) { quickOpen = false }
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
        var find by remember(which) { mutableStateOf("") }
        DialogFrame({ list = null }, title = stringResource(title)) {
            if (items.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:list:empty"))
            Column(Modifier.testTag("tg:list"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // The whole list is read at once: the mentions or the reactions of the chat.
                if ((which == LIST_MENTIONS || which == LIST_REACTIONS) && items.isNotEmpty()) MetroButton(stringResource(R.string.tg_l11_read_all), Modifier.fillMaxWidth().testTag("tg:list:readall")) {
                    scope.launch { if (if (which == LIST_MENTIONS) s.conv.readAllMentions(chatId) else s.conv.readAllReactions(chatId)) { list = null } }
                }
                if (which == LIST_PINNED && items.size > 3) MetroTextField(find, { find = it }, stringResource(R.string.tg_search_in), Modifier.testTag("tg:list:find"))
                if (which == LIST_PINNED && gp.hiddenPins.isNotEmpty()) MetroButton(stringResource(R.string.tg_gk_show_hidden, gp.hiddenPins.size), Modifier.fillMaxWidth().testTag("tg:list:showhidden")) { store.local.editGroup(chatId) { it.copy(hiddenPins = emptySet()) } }
                items.filter { which != LIST_PINNED || (it.id !in gp.hiddenPins && it.text.contains(find, ignoreCase = true)) }.forEach { b ->
                    Column(Modifier.fillMaxWidth().metroPress(onClick = { list = null; store.jumpTo(b.id) }).testTag("tg:list:item")) {
                        b.sender?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1) }
                        MetroText(lineOf(b.kind, b.text), size = 16.sp, weight = FontWeight.Normal, maxLines = 4)
                        if (which == LIST_PINNED && items.size > 1) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetroButton("↑", Modifier.weight(1f).label(R.string.tg_a11y_up).testTag("tg:list:up")) { scope.launch { store.movePinned(b.id, -1); listTick++ } }
                            MetroButton("↓", Modifier.weight(1f).label(R.string.tg_a11y_down).testTag("tg:list:down")) { scope.launch { store.movePinned(b.id, 1); listTick++ } }
                        }
                        if (which == LIST_PINNED && c?.kind == TgChatKind.Group) MetroButton(stringResource(R.string.tg_gk_hide_pin), Modifier.fillMaxWidth().padding(top = 4.dp).testTag("tg:list:hide")) { store.local.editGroup(chatId) { it.copy(hiddenPins = it.hiddenPins + b.id) } }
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
    instantUrl?.let { url -> InstantViewDialog(url, s, onBrowser = { instantUrl = null; link = safeUrl(url) }, onClose = { instantUrl = null }, onLink = { to -> instantUrl = null; link = safeUrl(to) }) }
    link?.let { url -> LinkAsk(url, onOpen = { opened -> link = null; openLink(context, opened) }, onClose = { link = null }, stranger = store.userOf(chatId)?.let { !it.isContact && c?.kind == TgChatKind.Private } == true) }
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
    sharing?.let { id -> ForwardDialog(store, onSend = { to, _, _, _ -> sharing = null; scope.launch { to.forEach { content.shareGame(id, it) } } }, onClose = { sharing = null }) }
    switching?.let { words ->
        ChatPicker(stringResource(R.string.tg_forward_title), store.main.collectAsState().value, emptyList(), "tg:switch", { picked -> picked.firstOrNull()?.let { store.saveDraft(it, words); onOpen(it) } }, { switching = null })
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
private fun PinnedBar(b: TgBubble, count: Int, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // One piece for each pinned message (five at most); the one shown is the newest, at the bottom.
        val bar = LocalAccent.current
        androidx.compose.foundation.Canvas(Modifier.size(3.dp, 36.dp)) {
            val n = count.coerceIn(1, 5)
            val gap = 2.dp.toPx()
            val h = (size.height - gap * (n - 1)) / n
            repeat(n) { drawRect(bar.copy(alpha = if (it == n - 1) 1f else 0.4f), Offset(0f, it * (h + gap)), Size(size.width, h)) }
        }
        ReplyThumb(b.media ?: b.parts.firstOrNull()?.media, Modifier.padding(start = 8.dp).size(36.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            MetroText(stringResource(R.string.tg_g_pinned) + if (count > 1) " · " + stringResource(R.string.tg_u_hit_of, 1, count) else "", size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText(lineOf(b.kind, b.text), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1, modifier = Modifier.testTag("tg:pinbar:text"))
        }
        MarkIcon(Mark.Pin, 16.dp, Modifier, LocalMetroColors.current.subtle)
    }
}

/** The page of a chat: the name of the app small, the chat large and lowercase, and under it who is writing. */
@Composable
private fun ThreadTitle(title: String, secret: Boolean, typing: String?, face: TgFace?, onInfo: () -> Unit, onCall: ((Boolean) -> Unit)? = null, more: List<AppBarItem> = emptyList(), status: String = "", small: () -> Boolean = { false }, onBack: (() -> Unit)? = null, onFace: (() -> Unit)? = null, others: Int = 0, onStatus: (() -> Unit)? = null) {
    // A tap on the title opens the page of information of the chat.
    val old = classic
    val shrunk by androidx.compose.animation.core.animateFloatAsState(if (small()) 1f else 0f, label = "title")
    // Glass is the bar of iOS (the name in the middle, the face at the end); Droid a tonal card with the face first.
    val glass = LocalStyle.current == ThemeStyle.Glass
    val frame = if (old) Modifier.fillMaxWidth().metroPress(onClick = onInfo).padding(start = 24.dp, end = 16.dp, top = (10 - 8 * shrunk).dp, bottom = (6 - 4 * shrunk).dp)
        else Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).panel().metroPress(onClick = onInfo).padding(start = if (glass) 16.dp else 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
    val showPhoto = stringResource(R.string.tg_u_photo)
    val tapFace = if (onFace == null) Modifier else Modifier.semantics { contentDescription = showPhoto }.metroPress(onClick = onFace).testTag("tg:head:face")
    Row(frame.testTag("tg:titlebar"), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            // Beside the way back, how many other chats wait.
            val back = stringResource(R.string.tg_u_back)
            Row(Modifier.heightIn(min = 48.dp).semantics { contentDescription = back }.metroPress(onClick = onBack).padding(end = 8.dp).testTag("tg:head:back"), verticalAlignment = Alignment.CenterVertically) {
                MarkIcon(Mark.Down, 22.dp, Modifier.graphicsLayer { rotationZ = 90f })
                if (others > 0) MetroText("$others", Modifier.testTag("tg:head:others"), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            }
        }
        if (!glass) TgAvatar(title, (44 - 12 * shrunk).dp, Modifier.takeOff("face:$title").land("face:$title").then(tapFace), face = face)
        Box(Modifier.width(if (glass) 0.dp else 12.dp))
        Column(Modifier.weight(1f), horizontalAlignment = if (glass) Alignment.CenterHorizontally else Alignment.Start) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (secret) {
                    val description = stringResource(R.string.tg_sc_lock_desc)
                    MarkIcon(Mark.Lock, 24.dp, Modifier.padding(end = 6.dp).semantics { contentDescription = description }.testTag("tg:lock"), LocalAccent.current)
                }
                MetroText(title.titled(), size = if (old) (30 - 10 * shrunk).sp else 18.sp, weight = if (old) FontWeight.Light else FontWeight.SemiBold, maxLines = 1, modifier = Modifier.takeOff("title:$title").land("title:$title").testTag("tg:title"))
                StatusBadge(LocalTgChatId.current)
            }
            if (typing == null && status.isNotEmpty()) MetroText(status, size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1, modifier = Modifier.rollOnChange(status).then(if (onStatus != null) Modifier.metroPress(onClick = onStatus) else Modifier).testTag("tg:head:status"))
            typing?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TypingDots()
                    MetroText(it, size = 13.sp, weight = FontWeight.Normal, color = LocalAccent.current, maxLines = 1, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("tg:typing"))
                }
            }
        }
        if (onCall != null) listOf(false to R.string.tg_call_voice, true to R.string.tg_call_video).forEach { (video, label) ->
            val description = stringResource(label)
            Box(Modifier.size(48.dp).metroPress(onClick = { onCall(video) }).semantics { contentDescription = description }.testTag(if (video) "tg:call:video" else "tg:call:voice"), contentAlignment = Alignment.Center) {
                MarkIcon(if (video) Mark.Video else Mark.Phone, 24.dp)
            }
        }
        if (!old) AppMore(more)
        if (glass) TgAvatar(title, 40.dp, Modifier.padding(start = 4.dp).takeOff("face:$title").land("face:$title").then(tapFace), face = face)
    }
}

@Composable
private fun Context(title: String, body: String, tag: String, media: TgMedia? = null, onClose: () -> Unit) {
    val wash = if (tag == "tg:editbar") Modifier.background(LocalAccent.current.copy(alpha = 0.18f), controlShape(radius = 16.dp)) else Modifier
    Row(Modifier.fillMaxWidth().riseIn().padding(horizontal = if (classic) 24.dp else 16.dp).then(wash).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        MarkIcon(Mark.Reply, 20.dp, Modifier.padding(end = 8.dp), LocalAccent.current)
        Box(Modifier.width(3.dp).heightIn(min = 32.dp).background(LocalAccent.current, controlShape(radius = 16.dp)))
        ReplyThumb(media, Modifier.padding(start = 8.dp).size(40.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            MetroText(title, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText(body, size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
        }
        Box(Modifier.size(48.dp).metroPress(onClick = onClose).label(R.string.tg_a11y_close).testTag("$tag:close"), contentAlignment = Alignment.Center) { MarkIcon(Mark.Close, 16.dp) }
    }
}

/** The bubbles, newest at the bottom; the top asks for the older page. A new message brings the list down if it was at the bottom; else a button says how many came. */
@Composable
private fun Bubbles(
    c: TgConv, store: TgStore, onLink: (TgTarget) -> Unit, onLong: (TgBubble) -> Unit, onView: (Long) -> Unit, onReact: (TgBubble, TgReaction) -> Unit, onThread: (TgBubble) -> Unit, onAd: (TgSponsored, Boolean) -> Unit,
    marked: List<Long> = emptyList(), bg: TgBg = TgBg(), onDouble: ((TgBubble) -> Unit)? = null, onDay: () -> Unit = {}, onAway: (Boolean) -> Unit = {},
    gone: Set<Long> = emptySet(), goneBy: () -> Float = { 0f },
) {
    // The frauds the app can see on this phone (idea 74): the names of the contacts and of the sender, the links, the words. Bots are left out: their links are what they are for.
    val contacts by store.contacts.collectAsState()
    val known = remember(contacts) { contacts.orEmpty().map { it.id to it.name } }
    // Kept the same from one update of the chat to the next, or every bubble on screen would be checked again each time.
    val scam: ((TgBubble) -> List<TgScamReason>)? = remember(c.kind, c.title, known, TgSafe.scamAlarm) {
        if (TgSafe.scamAlarm && c.kind != TgChatKind.Bot && c.kind != TgChatKind.Secret) { b: TgBubble ->
            if (b.outgoing || b.text.isEmpty()) emptyList() else TgScam.check(b.text, b.spans, b.sender ?: c.title.takeIf { c.kind == TgChatKind.Private }, b.senderId, known)
        } else null
    }
    val listState = rememberLazyListState()
    val desc = remember(c.bubbles) { c.bubbles.asReversed() }
    val newest = c.bubbles.lastOrNull()
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 } }
    var seen by remember { mutableLongStateOf(0L) }
    LaunchedEffect(atBottom, newest?.id) { if (atBottom) seen = newest?.id ?: 0 }
    LaunchedEffect(Unit) { snapshotFlow { listState.firstVisibleItemIndex > 3 }.collect { onAway(it) } }
    // Until the person touches the list it stays on the last message, whatever pages of older ones come in, and what is there when the chat opens is not "new": the number on the
    // jump button counts only what arrives after that.
    // Where the person was reading, kept across a process that dies: the message at the bottom edge (0: the last one) and how far it is scrolled.
    // A topic of a forum is found again where it was left.
    val topicId = (c.topic as? TgTopic.Forum)?.id
    var anchor by rememberSaveable(c.chatId, c.topic, key = "tg:at:${c.chatId}:${c.topic}") { mutableLongStateOf(if (topicId != null) store.local.topicPref(c.chatId, topicId).at else 0L) }
    DisposableEffect(c.chatId, c.topic) { onDispose { if (topicId != null) store.local.editTopic(c.chatId, topicId) { it.copy(at = anchor) } } }
    var anchorOffset by rememberSaveable(c.chatId, c.topic, key = "tg:off:${c.chatId}:${c.topic}") { mutableIntStateOf(0) }
    val back = remember(c.chatId, c.topic) { anchor }
    val backOffset = remember(c.chatId, c.topic) { anchorOffset }
    var returning by remember(c.chatId, c.topic) { mutableStateOf(back != 0L) }
    var touched by remember(c.chatId) { mutableStateOf(back != 0L) }
    LaunchedEffect(listState) { listState.interactionSource.interactions.collect { touched = true; returning = false } }
    LaunchedEffect(Unit) { if (back != 0L) store.jumpTo(back) }
    LaunchedEffect(returning) {
        if (returning) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.collect { (i, off) ->
            val key = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.key as? Long
            if (i == 0 && off == 0) anchor = 0 else if (key != null) { anchor = key; anchorOffset = off }
        }
    }
    // When messages waited, the list opens at the first one that was not read (once the pages down to it are in), not at the last message.
    val firstUnread = remember(desc, c.unreadFrom) { if (c.unreadFrom < 0) -1 else desc.indexOfLast { !it.outgoing && it.id > c.unreadFrom } }
    var jumped by remember(c.chatId, c.topic) { mutableStateOf(false) }
    LaunchedEffect(c.bubbles.size, c.loading) {
        if (touched || jumped) return@LaunchedEffect
        seen = newest?.id ?: 0
        if (firstUnread > 0 && !c.loading) {
            jumped = true
            val at = c.sponsored.size + firstUnread
            listState.scrollToItem(at)
            // The list is reversed: the message sits at the bottom edge now; it goes to the top edge, the ones after it below.
            val info = listState.layoutInfo
            val room = info.viewportEndOffset - info.viewportStartOffset - (info.visibleItemsInfo.firstOrNull { it.index == at }?.size ?: 0)
            if (room > 0) listState.scrollToItem(at, -room)
        } else listState.scrollToItem(0)
    }
    // The message a jump arrived at shines for a moment.
    var flash by remember(c.chatId, c.topic) { androidx.compose.runtime.mutableLongStateOf(0L) }
    val shine = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(flash) {
        if (flash == 0L) return@LaunchedEffect
        shine.snapTo(1f)
        shine.animateTo(0f, androidx.compose.animation.core.tween(1200, easing = Motion.Accelerate))
        flash = 0
    }
    LaunchedEffect(c.jumpTo, c.bubbles) {
        val at = if (c.jumpTo == 0L) -1 else desc.indexOfFirst { b -> b.id == c.jumpTo || b.parts.any { it.id == c.jumpTo } }
        if (at >= 0) {
            touched = true
            listState.scrollToItem(c.sponsored.size + (if (c.typing != null) 1 else 0) + at, if (returning && c.jumpTo == back) backOffset else 0)
            // What was there when the person comes back is not "new".
            if (returning) seen = c.bubbles.lastOrNull()?.id ?: 0 else flash = desc[at].id
            returning = false
            store.jumpShown()
        }
    }
    // At (or one message above) the bottom a new message stays in sight; an own message always does.
    LaunchedEffect(newest?.id) { if (!returning && newest != null && (newest.outgoing || (!(jumped && !touched) && listState.firstVisibleItemIndex <= 1))) listState.scrollToItem(0) }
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
    val pinchContext = LocalContext.current
    // Only what arrives while the chat is on screen makes an entrance, and only once.
    var newestAtOpen by remember { androidx.compose.runtime.mutableLongStateOf(Long.MIN_VALUE) }
    if (newestAtOpen == Long.MIN_VALUE && c.bubbles.isNotEmpty() && !c.loading) newestAtOpen = c.bubbles.maxOf { it.id }
    val entered = remember { HashSet<Long>() }
    Box(Modifier.fillMaxSize()) {
        // A background chosen here for this chat wins over the one of Telegram.
        val server = if (bg == TgLook.background) serverBackground(c.chatId) else null
        if (server != null) ServerBackdrop(server.first, server.second, Modifier.matchParentSize())
        else ChatBackdrop(bg, Modifier.matchParentSize()) { listState.firstVisibleItemIndex / 60f }
        LazyColumn(
            Modifier.fillMaxSize().scrollIndicator(listState).padding(horizontal = if (classic) 20.dp else 16.dp).pinchText(pinchContext).testTag("tg:bubbles"), state = listState, reverseLayout = true,
            // Air between the last message and the box.
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // Who is writing shows where their message will appear.
            if (c.typing != null) item(key = "typing") {
                Row(Modifier.animateItem().background(LocalMetroColors.current.surface, controlShape()).padding(horizontal = 14.dp, vertical = 10.dp).testTag("tg:typing:bubble")) { TypingDots() }
            }
            // The sponsored messages of a channel sit at the end of the history, as Telegram asks: every one that Telegram sends is shown, none is left out.
            items(c.sponsored, key = { "ad:${it.id}" }) { ad -> SponsoredCard(ad, store, onAd) }
            itemsIndexed(desc, key = { _, b -> b.id }, contentType = { _, b -> b.kind }) { i, b ->
                val older = desc.getOrNull(i + 1)
                val newer = desc.getOrNull(i - 1)
                // A new message makes room for itself and the others move up; a deleted one fades and they close over it.
                val arriving = newestAtOpen != Long.MIN_VALUE && b.id > newestAtOpen && b.id !in entered
                // Decided once: a sticker or a GIF just touched flies from its place, anything else comes in as messages do.
                val isNew = remember(b.id) { arriving }
                val flies = remember(b.id) { isNew && b.outgoing && departed("sent") }
                if (flies) androidx.compose.runtime.SideEffect { entered.add(b.id) }
                val accent = LocalAccent.current
                Column(
                    Modifier.animateItem()
                        .then(if (flies) Modifier.land("sent") else Modifier.arrive(arriving, b.outgoing) { entered.add(b.id) })
                        .then(if (flash == b.id) Modifier.land("jump").drawBehind { drawRect(accent.copy(alpha = 0.45f * shine.value)) } else Modifier)
                        .dissolve { if (b.id in gone) goneBy() else 0f }
                        .padding(top = if (older?.outgoing != b.outgoing) 6.dp else 0.dp),
                ) {
                    if (dayChanged(older?.date, b.date)) DayHeader(b.date * 1000L, Modifier.metroPress(onClick = onDay).testTag("tg:day"))
                    else if (longGap(older?.date, b.date)) MetroText(android.text.format.DateFormat.getTimeFormat(pinchContext).format(java.util.Date(b.date * 1000L)), Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("tg:gap"), size = 12.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle, textAlign = TextAlign.Center)
                    if (i == firstUnread) MetroText(stringResource(R.string.tg_unread_line), Modifier.openIn().fillMaxWidth().padding(vertical = 6.dp).background(LocalAccent.current.copy(alpha = 0.25f), controlShape(radius = 14.dp)).padding(vertical = 4.dp).testTag("tg:unreadline"), size = 13.sp, weight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    // In a group the face of who writes stands by the last message of each run of theirs.
                    val faced = c.kind == TgChatKind.Group && !b.outgoing && b.kind != TgKind.Service
                    val view = LocalTgGroup.current
                    val peer = view?.pref?.peer(b.senderId)
                    var opened by remember(b.id) { mutableStateOf(false) }
                    val collapsed = view != null && !b.outgoing && !opened && (peer?.muted == true || (view.pref.hideSuspicious && b.spans.any { it.style == TgStyle.Link } && TgScam.check(b.text, b.spans, b.sender, b.senderId, emptyList()).isNotEmpty()))
                    val last = newer == null || !sameRun(newer, b)
                    if (collapsed) MetroText(
                        stringResource(R.string.tg_gk_collapsed, peer?.nick?.ifBlank { null } ?: senderOf(desc, b)), Modifier.fillMaxWidth().metroPress(onClick = { opened = true }).padding(vertical = 6.dp).testTag("tg:gk:collapsed"),
                        size = 13.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle, textAlign = TextAlign.Center,
                    )
                    else Row((if (peer?.marked == true && !b.outgoing) Modifier.background(accent.copy(alpha = 0.18f), controlShape(radius = 14.dp)) else Modifier), verticalAlignment = Alignment.Bottom) {
                        // While messages are picked, a square at the margin says which ones.
                        if (marked.isNotEmpty() && b.kind != TgKind.Service) MarkIcon(if (b.id in marked) Mark.BoxOn else Mark.Box, 22.dp, Modifier.align(Alignment.CenterVertically).padding(end = 8.dp).metroPress(onClick = { onLong(b) }).testTag("tg:sel:box"), if (b.id in marked) LocalAccent.current else LocalMetroColors.current.subtle)
                        if (faced) Box(Modifier.width(36.dp)) { if (last) TgAvatar(senderOf(desc, b), 30.dp, (if (view != null && b.senderId != 0L) Modifier.metroPress(onClick = { view.onMember(b.senderId, senderOf(desc, b)) }, onLongClick = { view.onMember(b.senderId, senderOf(desc, b)) }) else Modifier).testTag("tg:sender:face"), face = b.senderFace) }
                        Box(Modifier.weight(1f)) {
                            androidx.compose.runtime.CompositionLocalProvider(LocalTgArriving provides isNew) { Bubble(if (sameSenderAsOlder(b, older)) b.copy(sender = null) else b.copy(sender = view?.nameOf(b) ?: b.sender), onLink, onLong, onView, onReact, onThread, marked = marked.isNotEmpty() && (b.id in marked || b.parts.any { it.id in marked }), onDouble = onDouble, scam = scam?.takeIf { older == null || !sameRun(older, b) || it(older).isEmpty() }, pointed = newer == null || !sameRun(newer, b)) }
                        }
                    }
                    view?.warningFor(b, desc)?.let { MetroText(it, Modifier.fillMaxWidth().padding(start = 36.dp).testTag("tg:gk:warning"), size = 12.sp, weight = FontWeight.SemiBold, color = Danger) }
                }
            }
            if (!c.atStart) item(key = "more") { LaunchedEffect(c.bubbles.size) { store.loadOlder() } }
        }
        // While the list moves, the day of what is at the top stays in sight.
        val topDay by remember(desc) { derivedStateOf { if (!listState.isScrollInProgress) null else listState.layoutInfo.visibleItemsInfo.lastOrNull { it.key is Long }?.key?.let { id -> desc.firstOrNull { it.id == id }?.date } } }
        val busiest = remember(desc) { busiestHour(desc.map { it.date }) }
        var lastDay by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        topDay?.let { lastDay = it }
        androidx.compose.animation.AnimatedVisibility(
            topDay != null, Modifier.align(Alignment.TopCenter),
            enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(300, delayMillis = 400)),
        ) { Box(Modifier.padding(top = 6.dp).panel(controlShape()).padding(horizontal = 14.dp)) { DayHeader(lastDay * 1000L, Modifier.metroPress(onClick = onDay).testTag("tg:day:float"), wide = false, tail = if (c.kind == TgChatKind.Group) busiest?.let { stringResource(R.string.tg_gk_busiest, "%02d:00".format(it)) } else null) } }
        ScrollGrip(listState, Modifier.align(Alignment.TopEnd)) {
            val id = listState.layoutInfo.visibleItemsInfo.lastOrNull { it.key is Long }?.key
            desc.firstOrNull { it.id == id }?.date?.let { it * 1000L }
        }
        if (!atBottom) {
            // The jump to the last message, with the number of the ones that came while the person was reading above.
            val said = if (fresh > 0) stringResource(R.string.tg_new_messages, fresh) else stringResource(R.string.tg_jump)
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 8.dp).riseIn(bounce = true).heightIn(min = 48.dp).widthIn(min = 48.dp).background(LocalMetroColors.current.background, androidx.compose.foundation.shape.CircleShape)
                    .border(2.dp, LocalMetroColors.current.foreground, androidx.compose.foundation.shape.CircleShape).metroPress(onClick = { scope.launch { listState.animateScrollToItem(0) } }).semantics { contentDescription = said }.padding(horizontal = 12.dp).testTag("tg:jump"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                if (fresh > 0) MetroText(fresh.toString(), Modifier.padding(end = 8.dp).rollOnChange(fresh), size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                MarkIcon(Mark.Down, 22.dp)
            }
        }
    }
}

/** Two fingers that open or close over the messages make their text larger or smaller, one step of the sizes at a time. One finger scrolls as always. */
private fun Modifier.pinchText(context: Context): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var zoom = 1f
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.changes.none { it.pressed }) break
            if (e.changes.count { it.pressed } < 2) continue
            zoom *= e.calculateZoom()
            e.changes.forEach { it.consume() }
            val step = if (zoom > 1.2f) 1 else if (zoom < 0.83f) -1 else 0
            if (step != 0) {
                val sizes = TgLook.TEXT_SCALES
                sizes.toList().getOrNull(sizes.indexOf(TgLook.textScale) + step)?.let { TgLook.chooseText(context, it) }
                zoom = 1f
            }
        }
    }
}

@Composable
internal fun TypingDots() {
    val color = LocalAccent.current
    val still = com.metrowin.metrogram.ui.LocalReduceMotion.current
    val t = if (still) 0f else androidx.compose.animation.core.rememberInfiniteTransition(label = "typing").animateFloat(0f, 3f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "typing").value
    androidx.compose.foundation.Canvas(Modifier.padding(end = 6.dp).size(20.dp, 10.dp)) {
        repeat(3) { i -> drawRect(color, androidx.compose.ui.geometry.Offset(i * 7.dp.toPx(), if (!still && t.toInt() == i) 1.dp.toPx() else 5.dp.toPx()), androidx.compose.ui.geometry.Size(4.dp.toPx(), 4.dp.toPx())) }
    }
}

/** Comes in growing, so that the change from the microphone is seen. */
@Composable
private fun Modifier.popIn(): Modifier {
    val still = com.metrowin.metrogram.ui.LocalReduceMotion.current
    val size = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0.6f) }
    LaunchedEffect(Unit) { size.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.5f)) }
    return graphicsLayer { scaleX = size.value; scaleY = size.value }
}

/** The name of who wrote [b]: the bubbles of a run carry it only on the first one. */
private fun senderOf(all: List<TgBubble>, b: TgBubble): String = b.sender ?: all.firstOrNull { it.senderId == b.senderId && it.sender != null }?.sender.orEmpty()

/** A message that arrives comes up from where messages are written (one's own) or turns in from the side (the other's). */
@Composable
private fun Modifier.arrive(now: Boolean, outgoing: Boolean, done: () -> Unit): Modifier {
    val still = com.metrowin.metrogram.ui.LocalReduceMotion.current
    val away = remember { androidx.compose.animation.core.Animatable(if (now && !still) 1f else 0f) }
    LaunchedEffect(Unit) { if (away.value > 0f) { done(); away.animateTo(0f, androidx.compose.animation.core.tween(300, easing = com.metrowin.metrogram.ui.Motion.Decelerate)) } }
    return graphicsLayer {
        val k = away.value
        if (k > 0f) {
            if (outgoing) { translationY = k * 56.dp.toPx(); alpha = 1f - k }
            else { transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f); rotationZ = -6f * k; translationX = -k * 32.dp.toPx(); alpha = 1f - k }
        }
    }
}

/** A grip at the right edge that runs through a long history while it is dragged; it shows while the list moves. */
@Composable
private fun BoxScope.ScrollGrip(state: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier, date: () -> Long?) {
    var held by remember { mutableStateOf(false) }
    var height by remember { androidx.compose.runtime.mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    val show by remember { derivedStateOf { state.layoutInfo.totalItemsCount > 30 && (held || state.isScrollInProgress) } }
    Box(Modifier.matchParentSize().onSizeChanged { height = it.height.coerceAtLeast(1) })
    if (!show) return
    val grip = with(LocalDensity.current) { 48.dp.toPx() }
    // The list is reversed: the first item is at the bottom.
    val at = 1f - state.firstVisibleItemIndex.toFloat() / (state.layoutInfo.totalItemsCount - 1).coerceAtLeast(1)
    Box(
        modifier.offset { androidx.compose.ui.unit.IntOffset(0, (at * (height - grip)).toInt()) }.size(24.dp, 48.dp).background(LocalAccent.current, controlShape(radius = 16.dp))
            .pointerInput(Unit) {
                var from = 0f
                detectDragGestures(onDragStart = { held = true; from = 1f - state.firstVisibleItemIndex.toFloat() / (state.layoutInfo.totalItemsCount - 1).coerceAtLeast(1) }, onDragEnd = { held = false }, onDragCancel = { held = false }) { change, d ->
                    change.consume()
                    from = (from + d.y / (height - grip).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    scope.launch { state.scrollToItem(((1f - from) * (state.layoutInfo.totalItemsCount - 1)).toInt()) }
                }
            }.testTag("tg:scrollgrip"),
    )
    // While the grip is held, the date of what is on screen, large in the middle.
    if (held) date()?.let { millis ->
        MetroText(
            DateUtils.formatDateTime(LocalContext.current, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH),
            Modifier.align(Alignment.Center).background(LocalAccent.current, controlShape(radius = 16.dp)).padding(horizontal = 20.dp, vertical = 12.dp).testTag("tg:grip:date"), size = 28.sp, color = onAccent(), maxLines = 1,
        )
    }
}

/** Whether [b] goes on the run of messages of [older]: the same side, the same person, the same day. */
private fun sameRun(b: TgBubble, older: TgBubble): Boolean = b.outgoing == older.outgoing && b.senderId == older.senderId && !dayChanged(older.date, b.date)

/** A message of the same person as the one before it, on the same day: the name is not repeated over it. */
internal fun sameSenderAsOlder(b: TgBubble, older: TgBubble?): Boolean =
    b.sender != null && older != null && !older.outgoing && b.senderId != 0L && older.senderId == b.senderId && !dayChanged(older.date, b.date)

/** An expandable quote shows this many characters until it is opened. */
internal const val QUOTE_KEEP = 160

/** The side of the buttons of the bar of the message: 48 dp is the least a finger needs. */
private val BAR_BUTTON = 52.dp

@Composable
private fun DayHeader(millis: Long, tag: Modifier = Modifier.testTag("tg:day"), wide: Boolean = true, tail: String? = null) {
    val context = LocalContext.current
    val today = dayOf(System.currentTimeMillis())
    val text = when (dayOf(millis)) {
        today -> stringResource(R.string.live_today)
        today.minusDays(1) -> stringResource(R.string.messages_yesterday)
        else -> DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
    }
    val ruled = classic && wide
    val subtle = LocalMetroColors.current.subtle
    val line = if (ruled) Modifier.drawBehind { drawRect(subtle.copy(alpha = 0.35f), Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) } else Modifier
    MetroText(text.replaceFirstChar { it.titlecase(currentLocale()) } + if (tail != null) " · $tail" else "", size = 12.sp, weight = FontWeight.SemiBold, color = subtle, textAlign = if (ruled) TextAlign.Start else TextAlign.Center, modifier = (if (wide) Modifier.fillMaxWidth() else Modifier).padding(vertical = if (wide) 10.dp else 4.dp).then(line).then(tag))
}

/** Opens an address outside the app as the person chose (a tab over the app or the browser, see [TgLinks]); a word says so when nothing on the phone can. */
internal fun openLink(context: Context, url: String) {
    val toolbar = Look.accentColor(context).toArgb()
    if (!TgLinks.open(context, url, TgLook.linksInTab, toolbar)) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_l7_link_none)
}
