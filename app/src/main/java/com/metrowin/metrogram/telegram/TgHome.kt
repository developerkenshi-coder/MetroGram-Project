package com.metrowin.metrogram.telegram

import androidx.compose.ui.graphics.toArgb
import com.metrowin.metrogram.ui.underWhite
import com.metrowin.metrogram.ui.ColorWheel
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import com.metrowin.metrogram.ui.takeOff
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.Danger
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.ui.semantics.heading
import com.metrowin.metrogram.ui.clockText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.AppBar
import com.metrowin.metrogram.ui.AppBarItem
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.LocalReduceMotion
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroFrame
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.Motion
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.PageSwitch
import com.metrowin.metrogram.ui.PivotHeader
import com.metrowin.metrogram.ui.featherRow
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import com.metrowin.metrogram.ui.scrollIndicator
import com.metrowin.metrogram.ui.whenText
import com.metrowin.metrogram.notify.LocalAskNotifications
import com.metrowin.metrogram.notify.CalmPage
import com.metrowin.metrogram.notify.NotifyAskDialog
import com.metrowin.metrogram.notify.NotifyControl
import com.metrowin.metrogram.notify.NotifyPage
import com.metrowin.metrogram.notify.Toggle
import com.metrowin.metrogram.lock.LocalData
import com.metrowin.metrogram.lock.SecurityPage
import com.metrowin.metrogram.notify.TgOpen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalResources

/**
 * The account once it is ready: a pivot of chats, contacts and settings, and a conversation that takes the place of the list when a chat is opened.
 * Only the id of the open chat is kept across a turn of the screen; no text of a message, no name, is saved outside the database of TDLib.
 */
@Composable
internal fun TgHome(state: TgAuth.Ready, offline: Boolean, connecting: Boolean, s: TgSession) {
    // The places the person went through, as text of ids (see [TgRoute]); the last one is on the screen and the back key takes it off.
    var places by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val stack = TgRoute.stackOf(places)
    fun set(l: List<TgRoute>) { places = TgRoute.textOf(l) }
    fun push(r: TgRoute) = set(stack + r)
    // A chat that is a forum opens on its topics; the chats reached from a page go over the pages, not on top of them.
    fun jump(id: Long) = set(listOf(if (s.store.isForum(id)) TgRoute.Topics(id) else TgRoute.Chat(id)))
    val incoming by TgIncoming.link.collectAsState()
    // Something another app shared (idea 47): the page that asks "to which chat" opens over what is on the screen, and goes when the share is done or given up.
    val shared by TgShare.pending.collectAsState()
    LaunchedEffect(shared) {
        if (shared != null && stack.lastOrNull() != TgRoute.Share) push(TgRoute.Share)
        else if (shared == null && stack.lastOrNull() == TgRoute.Share) set(stack.dropLast(1))
    }
    // The account is ready: the background mode the person chose (if any) is put in place; and a tap on a notification or a shortcut goes to its chat.
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(Unit) { NotifyControl.apply(context) }
    // The line of big downloads looks again every half minute (the phone may have been plugged in); the cleaning of old files runs once a day if the person chose it.
    LaunchedEffect(Unit) { TgSpace.runIfDue(s.account, s.store.box, System.currentTimeMillis() / 1000, context.cacheDir); while (true) { delay(30_000); s.store.tick(); TgSpace.runIfDue(s.account, s.store.box, System.currentTimeMillis() / 1000, context.cacheDir) } }
    val wanted by TgOpen.chat.collectAsState()
    // The chat may not be known yet right after the start (a forum must open on its topics): wait for it, but not for ever.
    val rows by s.store.main.collectAsState()
    LaunchedEffect(wanted, rows) {
        if (wanted == 0L) return@LaunchedEffect
        if (!s.store.knows(wanted)) delay(3000)
        val id = wanted
        TgOpen.chat.value = 0
        // A birthday notification: the chat opens with the greeting in the box (a draft, never sent).
        if (TgOpen.greet.value == id) {
            TgOpen.greet.value = 0
            val name = s.store.local.data.value.birthdays[id]?.name ?: s.store.nameOf(id)
            s.birthdays.prepareGreeting(id, TgBirthdays.greeting(resources.getString(R.string.tg_bd_message), name))
        }
        jump(id)
    }
    // The quick settings tile "Saved messages": the chat with oneself opens (it is made if it is the first time).
    val savedWanted by TgOpen.saved.collectAsState()
    LaunchedEffect(savedWanted) { if (savedWanted) { TgOpen.saved.value = false; s.store.saved()?.let(::jump) } }
    CompositionLocalProvider(LocalTgStore provides s.store, LocalTgContent provides s.content) {
    // F1 or Ctrl+/: the page that lists the keys (idea 91).
    TgKeyHandler(TgShortcut.Help) { push(TgRoute.Look) }
    // A live location that is still running (the app was closed) goes on: the service starts again when the app opens.
    val liveContext = LocalContext.current
    LaunchedEffect(Unit) { TgLiveService.ensure(liveContext) }
    Box(Modifier.fillMaxSize()) {
    PageSwitch(
        modifier = Modifier.fillMaxSize(),
        page = stack.lastOrNull(),
        onBack = { set(stack.dropLast(1)) },
        list = { MetroFrame(ime = true) { HomeList(state, offline, connecting, s, onOpen = ::jump, onNew = { push(TgRoute.New) }, onNotify = { push(TgRoute.Notify) }, onSecurity = { push(TgRoute.Security) }, onOrganize = { push(TgRoute.Organize) }, onLater = { push(TgRoute.Later) }, onDrafts = { push(TgRoute.Drafts) }, onOutbox = { push(TgRoute.Outbox) }, onMedia = { push(TgRoute.Media) }, onRich = { push(TgRoute.Rich) }, onProfile = { push(TgRoute.Profile) }, onBirthdays = { push(TgRoute.Birthdays) }, onLook = { push(TgRoute.Look) }, onRequests = { push(TgRoute.MsgRequests) }, onTools = { push(TgRoute.Tools) }, onSearchAll = { push(TgRoute.SearchAll) }, onRoute = ::push) } },
        detail = { r ->
            MetroFrame(ime = true) {
                key(r) {
                    when (r) {
                        is TgRoute.Chat -> ChatAccent(r.id) { TgConversationPage(r.id, r.topic, s, offline, onBack = { set(stack.dropLast(1)) }, onOpen = ::jump, onInfo = { push(TgRoute.Info(r.id)) }, onThread = { chat, t -> push(TgRoute.Chat(chat, t)) }, onTimeline = { push(TgRoute.Timeline(r.id)) }) }
                        is TgRoute.Info -> Over { TgInfoPage(r.id, s, onBack = { set(stack.dropLast(1)) }, onMembers = { push(TgRoute.Members(r.id)) }, onOpen = ::jump, onGone = { set(emptyList()) }, onTimeline = { push(TgRoute.Timeline(r.id)) }, onFind = { push(TgRoute.Find(r.id)) }, onRoute = ::push) }
                        is TgRoute.Members -> TgMembersPage(r.id, s, onOpen = ::jump)
                        is TgRoute.Topics -> TgTopicsPage(r.id, s, onPick = { t -> push(TgRoute.Chat(r.id, TgTopic.Forum(t))) }, onInfo = { push(TgRoute.Info(r.id)) })
                        TgRoute.New -> TgCreatePage(s, onDone = ::jump, onMine = { push(TgRoute.GroupsMine) })
                        TgRoute.Notify -> NotifyPage(onCalm = { push(TgRoute.Calm) }, onMore = { push(TgRoute.NotifyMore) })
                        TgRoute.NotifyMore -> Over { TgNotifyMorePage(s, onOpen = ::jump) }
                        TgRoute.Calm -> CalmPage(s.store.local, nameOf = { id -> s.store.chatOf(id)?.title ?: s.store.nameOf(id) })
                        TgRoute.Security -> SecurityPage(onOpen = ::push)
                        TgRoute.Sessions -> Over { TgSessionsPage(s, onLink = { push(TgRoute.LinkDevice) }, onCodes = { id -> scope.launch { s.store.privateChat(id)?.let(::jump) } }) }
                        TgRoute.Profile -> Over { TgProfilePage(s) }
                        TgRoute.LinkDevice -> Over { TgLinkDevicePage(s) }
                        TgRoute.Birthdays -> TgBirthdaysPage(s, onOpen = ::jump)
                        TgRoute.Look -> TgLookPage()
                        TgRoute.Tools -> TgToolsPage(onRoute = ::push)
                        TgRoute.Backup -> TgBackupPage(s.store.local)
                        is TgRoute.Export -> TgExportPage(r.id, s)
                        TgRoute.SearchAll -> TgSearchAllPage(s, offline, onOpen = ::jump)
                        TgRoute.Share -> shared?.let { item -> TgSharePage(item, s, onSent = ::jump) }
                        TgRoute.Integrations -> TgIntegrationsPage(s)
                        TgRoute.Diag -> TgDiagPage(s, network = { when { offline -> "none"; else -> TgPrefs.net(context).name } })
                        TgRoute.Activity -> TgActivityPage(TgActivityBook.of(context), nameOf = { id -> s.store.chatOf(id)?.title ?: s.store.nameOf(id) })
                        TgRoute.Guard -> TgGuardPage(s, onRequests = { push(TgRoute.MsgRequests) })
                        TgRoute.MsgRequests -> TgRequestsPage(s, onOpen = ::jump)
                        TgRoute.TwoStep -> Over { TgTwoStepPage(s) }
                        TgRoute.Privacy -> Over { TgPrivacyPage(s) }
                        TgRoute.Blocked -> Over { TgBlockedPage(s) }
                        TgRoute.Proxy -> Over { TgProxyPage(s) }
                        TgRoute.Storage -> Over { TgStoragePage(s) }
                        TgRoute.Drafts -> TgDraftsPage(s, onOpen = ::jump)
                        TgRoute.Outbox -> TgOutboxPage(s, onOpen = ::jump)
                        TgRoute.Organize -> TgOrganizePage(s, onRoute = ::push)
                        TgRoute.Folders -> TgFoldersPage(s)
                        TgRoute.Labels -> TgLabelsPage(s)
                        TgRoute.Later -> TgLaterPage(s, onOpen = ::jump)
                        TgRoute.Media -> TgMediaHubPage(onRoute = ::push)
                        TgRoute.MediaRules -> TgRulesPage(s)
                        TgRoute.Transfers -> TgTransfersPage(s)
                        TgRoute.Gallery -> TgGalleryPage(s)
                        TgRoute.Space -> Over { TgSpacePage(s) }
                        TgRoute.Data -> TgDataPage(s)
                        TgRoute.Rich -> TgRichPage(s, onRoute = ::push)
                        TgRoute.Offline -> TgOfflinePage(s)
                        TgRoute.Stickers -> TgStickersPage(s)
                        is TgRoute.Timeline -> TgTimelinePage(r.id, r.day, s, onFind = { push(TgRoute.Find(r.id)) })
                        is TgRoute.Requests -> TgRequestsPage(r.id, s)
                        is TgRoute.EventLog -> TgEventLogPage(r.id, s)
                        is TgRoute.GroupEdit -> TgGroupEditPage(r.id, s)
                        TgRoute.GroupsMine -> TgGroupsMinePage(s, onOpen = ::jump)
                        is TgRoute.Stats -> Over { TgStatsPage(r.id, s) }
                        is TgRoute.Find -> TgFindPage(r.id, s, onDay = { d -> push(TgRoute.Timeline(r.id, d.toEpochDay())) })
                    }
                }
            }
        },
    )
    // A `t.me` link that Android handed to the app: shown with its address and asked about, never followed by itself.
    if (LocalAskNotifications.current) NotifyAskDialog()
    incoming?.let { raw -> tmeOf(raw)?.let { t -> TgLinkDialog(t, raw, s, onOpenChat = ::jump, onClose = TgIncoming::clear) } ?: TgIncoming.clear() }
    }
    }
}

/** A box that fills the page, so that a dialog a page puts after its own column lies over it instead of being left without room. */
@Composable
internal fun Over(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) { content() }

/** The line that says what is wrong with the connection, if anything: no network, or still reaching for Telegram. */
@Composable
internal fun ConnectionLine(offline: Boolean, connecting: Boolean, modifier: Modifier = Modifier) {
    if (offline) ErrorText(stringResource(R.string.tg_no_network), "tg:offline", modifier)
    else if (connecting) PageNote(stringResource(R.string.tg_connecting), modifier.testTag("tg:connecting"))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeList(
    state: TgAuth.Ready, offline: Boolean, connecting: Boolean, s: TgSession, onOpen: (Long) -> Unit, onNew: () -> Unit, onNotify: () -> Unit, onSecurity: () -> Unit, onOrganize: () -> Unit, onLater: () -> Unit,
    onDrafts: () -> Unit, onOutbox: () -> Unit, onMedia: () -> Unit, onRich: () -> Unit, onProfile: () -> Unit, onBirthdays: () -> Unit, onLook: () -> Unit, onRequests: () -> Unit, onTools: () -> Unit, onSearchAll: () -> Unit, onRoute: (TgRoute) -> Unit = {},
) {
    val store = s.store
    val pager = rememberPagerState { 3 }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var composing by remember { mutableStateOf(false) }
    // A long touch on a line: what it offers, and the dialog of what is kept on this phone. They sit over the whole page, not in the page of the pivot.
    var acting by remember { mutableStateOf<Pair<TgChatRow, Boolean>?>(null) }
    var org by remember { mutableStateOf<OrgDialog?>(null) }
    var peeking by remember { mutableStateOf<TgChatRow?>(null) }
    BackHandler(enabled = searching || composing) { searching = false; query = ""; composing = false }
    // The keys of a physical keyboard (idea 91): search the list, a new group, the settings page.
    val scope = rememberCoroutineScope()
    TgKeyHandler(TgShortcut.Search) { if (pager.currentPage < 2) { searching = !searching; if (!searching) query = "" } }
    TgKeyHandler(TgShortcut.New, onNew)
    TgKeyHandler(TgShortcut.Settings) { scope.launch { pager.animateScrollToPage(2) } }
    // The shortcut "new message": the contacts page, ready to choose someone.
    val newMessage by TgOpen.compose.collectAsState()
    LaunchedEffect(newMessage) { if (newMessage) { TgOpen.compose.value = false; pager.scrollToPage(1); composing = true } }
    var ask by rememberSaveable { mutableStateOf(false) }
    var wipe by remember { mutableStateOf(false) }
    val people = remember { PeopleState() }
    // The lines of the phone book that were read are let go as the page of contacts is left.
    LaunchedEffect(pager.currentPage) { if (pager.currentPage != 1) people.book = null }
    val context = LocalContext.current
    // The question of the exit sits over the whole page, in a box of its own: in the frame (a column) it would be put under it.
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        PivotHeader(
            listOf(stringResource(R.string.tg_tab_chats), stringResource(R.string.tg_tab_contacts), stringResource(R.string.tg_tab_settings)),
            pager, Modifier.padding(start = 24.dp, top = 20.dp, bottom = 8.dp),
        )
        Column(Modifier.padding(horizontal = 24.dp)) {
            ConnectionLine(offline, connecting)
            NoticeLine(store)
            if (searching && pager.currentPage < 2) MetroTextField(query, { query = it }, stringResource(R.string.tg_search), Modifier.padding(bottom = 6.dp).testTag("tg:search"), action = ImeAction.Search)
            if (searching && pager.currentPage == 0) MetroButton(stringResource(R.string.tg_l10_sa_open), Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("tg:search:all"), onClick = onSearchAll)
        }
        val reduced = LocalReduceMotion.current
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().testTag("tg:pager")) { page ->
          // The flip (see the page transitions): the pages of the pivot turn like cards as they slide, unless motion is reduced.
          Box(Modifier.fillMaxSize().graphicsLayer {
            if (Look.transition == Look.FLIP && !reduced) {
                val away = (pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                cameraDistance = Motion.CAMERA * density
                rotationY = away * 35f
                alpha = 1f - 0.5f * kotlin.math.abs(away)
            }
          }) {
            when (page) {
                0 -> ChatsPage(s, searching, if (searching) query else "", onOpen, onPeek = { peeking = it }, onDrafts, onOutbox, onLater, onRequests) { row, inArchive -> acting = row to inArchive }
                1 -> PeoplePage(s, people, if (searching) query else "", composing, onOpen = { composing = false; onOpen(it) })
                else -> SettingsPage(state, onExit = { ask = true }, onNotify = onNotify, onSecurity = onSecurity, onOrganize = onOrganize, onMedia = onMedia, onRich = onRich, onProfile = onProfile, onBirthdays = onBirthdays, onLook = onLook, onTools = onTools, onRoute = onRoute)
            }
          }
        }
        when (pager.currentPage) {
            0 -> AppBar(
                listOfNotNull(
                    AppBarItem(Mark.Add, stringResource(R.string.tg_g_new_title), onNew),
                    if (com.metrowin.metrogram.call.Calls.available) AppBarItem(Mark.Phone, stringResource(R.string.tg_call_page)) { context.startActivity(com.metrowin.metrogram.call.CallsActivity.intent(context)) } else null,
                    AppBarItem(Mark.Search, stringResource(R.string.tg_search)) { searching = !searching; if (!searching) query = "" },
                ),
            )
            1 -> AppBar(
                listOf(
                    AppBarItem(Mark.Add, stringResource(R.string.tg_new)) { composing = !composing },
                    AppBarItem(Mark.Search, stringResource(R.string.tg_search)) { searching = !searching; if (!searching) query = "" },
                ),
            )
        }
    }
    // A tap on the title of the pivot or a swipe does not carry the search of one page to another.
    LaunchedEffect(pager.currentPage) { if (pager.currentPage == 2) { searching = false; query = "" } }
    acting?.let { (r, inArchive) -> ChatActions(r, inArchive, store, onOrg = { org = it }, onClose = { acting = null }, onPeek = { peeking = r }, onDelete = { id -> scope.launch { s.info.leave(id) } }) }
    peeking?.let { r -> PeekDialog(r.id, r.title, store, onOpen = { peeking = null; onOpen(r.id) }, onClose = { peeking = null }) }
    OrgDialogs(org, store.local) { org = null }
    PeopleDialogs(s, people) { composing = false; onOpen(it) }
    if (ask) {
        DialogFrame({ ask = false }, title = stringResource(R.string.tg_logout_title)) {
            PageNote(stringResource(R.string.tg_logout_text))
            Toggle(stringResource(R.string.tg_logout_wipe), wipe, "tg:exit:wipe", Modifier.fillMaxWidth().padding(vertical = 8.dp)) { wipe = !wipe }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_logout_yes), Modifier.weight(1f).testTag("tg:exit:ok"), ButtonRole.Danger) { ask = false; if (wipe) LocalData.wipe(context) else Telegram.leave(context, s) }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:exit:no")) { ask = false }
            }
        }
    }
    }
}

@Composable
private fun ChatsPage(s: TgSession, searching: Boolean, query: String, onOpen: (Long) -> Unit, onPeek: (TgChatRow) -> Unit, onDrafts: () -> Unit, onOutbox: () -> Unit, onLater: () -> Unit, onRequests: () -> Unit, onAct: (TgChatRow, Boolean) -> Unit) {
    val store = s.store
    val main by store.main.collectAsState()
    val drafts by store.drafts.collectAsState()
    val outbox by store.outbox.collectAsState()
    val scope = rememberCoroutineScope()
    val archive by store.archive.collectAsState()
    val loads by store.loads.collectAsState()
    var inArchive by remember { mutableStateOf(false) }
    BackHandler(enabled = inArchive) { inArchive = false }
    // A hidden archive shows after a pull down of the list; it hides again with the next scroll down, and when the page is left (this state goes with it).
    var revealed by remember { mutableStateOf(false) }
    var archiveMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // The folders of the account and the labels of this phone: a line of words over the list; a touch shows one folder or the chats with one label.
    val folders by store.folders.collectAsState()
    val folderRows by store.folder.collectAsState()
    val local by store.local.data.collectAsState()
    var folder by rememberSaveable { mutableIntStateOf(0) }
    var label by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(folder) { store.selectFolder(folder) }
    // The favorite folder is the one shown when the person comes back to this list or to the app (the folders come after the start, so it waits for them).
    var folderMenu by remember { mutableStateOf<Int?>(null) }
    // The folder editor from the list: (folder, step) with 0 as the folder for a new one.
    var folderEdit by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var needFav by remember { mutableStateOf(true) }
    LaunchedEffect(folders, local.favoriteFolder, needFav) {
        if (needFav && (local.favoriteFolder == 0 || folders.items.any { it.id == local.favoriteFolder })) { folder = local.favoriteFolder; label = 0; needFav = false }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) needFav = true }
        lifecycle.addObserver(o); onDispose { lifecycle.removeObserver(o) }
    }
    LaunchedEffect(folders, local.labels) {
        if (folder != 0 && folders.items.none { it.id == folder }) folder = 0
        if (label != 0 && local.labels.none { it.id == label }) label = 0
    }
    val plain = !inArchive && folder == 0 && label == 0
    val q = query.trim()
    var recent by remember { mutableStateOf<List<TgChatRow>>(emptyList()) }
    var top by remember { mutableStateOf<List<TgChatRow>>(emptyList()) }
    LaunchedEffect(searching) { if (searching) { recent = s.lists.recent(); top = s.lists.top() } else { recent = emptyList(); top = emptyList() } }
    val found by produceState(emptyList<TgChatRow>(), q) {
        value = emptyList()
        if (q.isNotEmpty()) { delay(300); value = store.searchChats(q) }
    }
    var onlyUnread by rememberSaveable { mutableStateOf(false) }
    val folderUnread by store.folderUnread.collectAsState()
    val rows0 = when { inArchive -> archive; label != 0 -> main.filter { label in local.chatLabels[it.id].orEmpty() }; folder != 0 -> folderRows; else -> main }
    val unreadHere = rows0.count { it.unread > 0 || it.markedUnread }
    val rows = if (onlyUnread) rows0.filter { it.unread > 0 || it.markedUnread } else rows0
    // The chat with oneself has a line of its own at the top (the Saved messages), so it is not among the others.
    val savedRow = main.firstOrNull { it.saved }
    // The strangers who wrote first wait in their own box when the person asked for it (idea 76); a search still finds them.
    val boxed = if (TgSafe.requests && q.isEmpty()) rows.filter { it.request != 0L } else emptyList()
    val shown = if (q.isEmpty()) rows.filter { !it.saved && it !in boxed } else (rows.filter { it.title.contains(q, ignoreCase = true) } + found).distinctBy { it.id }
    // Every list (all the chats, a folder, a label, the archive) has its own place and starts from the top.
    val listState = key(inArchive, folder, label, onlyUnread) { rememberLazyListState() }
    // A long pull at the top asks for the list again, with the dots while it comes.
    var pulled by remember { mutableFloatStateOf(0f) }
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(asking) { if (asking) { store.loadMore(inArchive); delay(1500); asking = false } }
    val enough = with(androidx.compose.ui.platform.LocalDensity.current) { 120.dp.toPx() }
    val pull = remember { object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (available.y > 8f && source == NestedScrollSource.UserInput) revealed = true
            if (source == NestedScrollSource.UserInput) pulled = if (consumed.y != 0f || available.y < 0f) 0f else pulled + available.y
            return Offset.Zero
        }
        override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
            if (pulled > enough) asking = true
            pulled = 0f
            return androidx.compose.ui.unit.Velocity.Zero
        }
    } }
    LaunchedEffect(listState) { snapshotFlow { listState.firstVisibleItemIndex > 1 }.collect { if (it) revealed = false } }
    val showArchive = archive.isNotEmpty() && (!local.archiveHidden || revealed)
    // What a swipe on a line does (the choices of the person; none by default on the left, so that the pivot still turns).
    fun swipe(sw: TgSwipe, row: TgChatRow) {
        when (sw) {
            TgSwipe.None -> {}
            TgSwipe.Archive -> store.archive(row.id, !inArchive)
            TgSwipe.Mute -> store.mute(row.id, if (row.muted) 0 else TgMute.FOREVER)
            TgSwipe.Pin -> store.pinChat(row.id, !row.pinned, inArchive)
            TgSwipe.Read -> if (row.unread > 0 || row.markedUnread) store.markRead(row.id) else store.markUnread(row.id)
        }
    }
    val order = remember(folders) { folders.items.map { it.id }.toMutableList().apply { add(folders.mainAt.coerceIn(0, size), 0) } }
    val sideways = if (inArchive || label != 0 || q.isNotEmpty() || folders.items.isEmpty()) Modifier else Modifier.pointerInput(order, folder) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var next: Int? = null
            var gone = 0f
            val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                next = order.getOrNull(order.indexOf(folder) + if (over < 0) 1 else -1)
                if (next != null) { change.consume(); gone = over }
            }
            val to = next
            if (first != null && to != null) {
                horizontalDrag(first.id) { gone += it.positionChange().x; it.consume() }
                if (kotlin.math.abs(gone) > 72.dp.toPx()) folder = to
            }
        }
    }
    Column(Modifier.fillMaxSize().then(sideways)) {
        if (!inArchive && q.isEmpty()) ChatFilters(folders, local.labels, TgView(folder, label), onFolderMenu = { folderMenu = it }, unread = folderUnread, onNew = { folderEdit = 0 to 0 }) { folder = it.folder; label = it.label }
        // Only the unread ones, or all of the list read with one call: shown when there is something unread (or the filter is on).
        if (q.isEmpty() && !searching && (unreadHere > 0 || onlyUnread)) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(Modifier.semantics { selected = onlyUnread }.metroPress(onClick = { onlyUnread = !onlyUnread }).padding(vertical = 6.dp).testTag("tg:onlyunread"), verticalAlignment = Alignment.CenterVertically) {
                MarkIcon(if (onlyUnread) Mark.BoxOn else Mark.Box, 16.dp, Modifier.padding(end = 6.dp), if (onlyUnread) LocalAccent.current else LocalMetroColors.current.subtle)
                MetroText(stringResource(R.string.tg_l11_only_unread), size = 14.sp, weight = FontWeight.SemiBold, color = if (onlyUnread) LocalAccent.current else LocalMetroColors.current.subtle, maxLines = 1)
            }
            if (label == 0 && unreadHere > 0) MetroText(
                stringResource(R.string.tg_l11_read_all), Modifier.metroPress(onClick = { scope.launch { s.lists.readList(if (inArchive) -1 else folder) } }).padding(vertical = 6.dp).testTag("tg:readall"),
                size = 14.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle, maxLines = 1,
            )
        }
        if (shown.isEmpty() && q.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MarkIcon(Mark.Search, 72.dp, color = LocalMetroColors.current.subtle)
            EmptyNote(Mark.Search, stringResource(R.string.tg_no_results), Modifier.testTag("tg:empty"))
        }
        if (asking) com.metrowin.metrogram.ui.MetroProgress(Modifier.testTag("tg:pulled"))
        androidx.compose.runtime.CompositionLocalProvider(LocalFind provides q) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp).nestedScroll(pull).scrollIndicator(listState).testTag("tg:chats"), state = listState) {
            // Holds the top: a folder whose chats arrive a moment later would otherwise keep what was on screen (the line of the next page) and land at the bottom.
            item(key = "head") { Box(Modifier.size(1.dp)) }
            if (TgLook.tiles && q.isEmpty() && plain && shown.any { it.pinned }) item(key = "tiles") { ChatTiles(shown.filter { it.pinned }, onOpen) }
            // An open search box with nothing typed: the chats found before and the people written to most, over the list.
            if (searching && q.isEmpty() && (recent.isNotEmpty() || top.isNotEmpty())) {
                if (recent.isNotEmpty()) item(key = "recent") {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        MetroText(stringResource(R.string.tg_l11_recent), Modifier.semantics { heading() }.weight(1f), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                        MetroText(stringResource(R.string.tg_l11_recent_clear), Modifier.metroPress(onClick = { scope.launch { if (s.lists.clearRecent()) recent = emptyList() } }).padding(6.dp).testTag("tg:recent:clear"), size = 13.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle, maxLines = 1)
                    }
                }
                items(recent.size, key = { "recent:${recent[it].id}" }) { i -> MetroText(recent[i].title, Modifier.fillMaxWidth().metroPress(onClick = { onOpen(recent[i].id) }).padding(vertical = 8.dp).testTag("tg:recent:row"), size = 20.sp, weight = FontWeight.Light, maxLines = 1) }
                if (top.isNotEmpty()) item(key = "top") {
                    Column(Modifier.fillMaxWidth()) {
                        MetroText(stringResource(R.string.tg_l11_top), Modifier.semantics { heading() }.padding(top = 10.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            top.forEach { r -> MetroText(r.title, Modifier.metroPress(onClick = { onOpen(r.id) }).padding(vertical = 8.dp).testTag("tg:top:row"), size = 18.sp, weight = FontWeight.Light, maxLines = 1) }
                        }
                    }
                }
            }
            if (plain && q.isEmpty()) item(key = "saved") {
                SavedRow(savedRow, Modifier.metroPress(onClick = { scope.launch { store.saved()?.let(onOpen) } }).testTag("tg:saved"))
            }
            if (plain && q.isEmpty() && local.later.isNotEmpty()) item(key = "later") {
                CountRow(stringResource(R.string.tg_o_later), local.later.size, Modifier.metroPress(onClick = onLater).testTag("tg:laterrow"), Mark.Clock)
            }
            if (plain && q.isEmpty() && drafts.isNotEmpty()) item(key = "drafts") {
                CountRow(stringResource(R.string.tg_c_drafts), drafts.size, Modifier.metroPress(onClick = onDrafts).testTag("tg:draftsrow"), Mark.Text)
            }
            if (plain && q.isEmpty() && outbox.isNotEmpty()) item(key = "outbox") {
                CountRow(stringResource(R.string.tg_c_outbox), outbox.size, Modifier.metroPress(onClick = onOutbox).testTag("tg:outboxrow"), Mark.Send)
            }
            if (plain && boxed.isNotEmpty()) item(key = "requests") {
                CountRow(stringResource(R.string.tg_l8_req_h), boxed.size, Modifier.metroPress(onClick = onRequests).testTag("tg:reqrow"), Mark.Person)
            }
            if (plain && q.isEmpty() && showArchive) item(key = "archive") {
                ArchiveRow(archive.sumOf { it.unread }, archive.size, Modifier.testTag("tg:archive").metroPress(onClick = { inArchive = true }, onLongClick = { archiveMenu = true }))
            }
            items(shown.size, key = { shown[it].id }) { i ->
                val row = shown[i]
                ChatRow(
                    row, local.chatLabels[row.id].orEmpty().mapNotNull { id -> local.labels.firstOrNull { it.id == id } },
                    Modifier.animateItem().swipeRow(local.swipeLeft != TgSwipe.None, local.swipeRight != TgSwipe.None, { swipe(local.swipeLeft, row) }, { swipe(local.swipeRight, row) }, swipeMark(local.swipeLeft), swipeMark(local.swipeRight))
                        .featherRow(i).metroPress(onClick = { if (q.isNotEmpty()) scope.launch { s.lists.remember(row.id) }; onOpen(row.id) }, onLongClick = { onAct(row, inArchive) }).testTag("tg:chat"), face = Modifier.metroPress(onClick = { onOpen(row.id) }, onLongClick = { onPeek(row) })
                )
            }
            // The end of what is here: the next page of chats is asked for, and again each time one came and the end is still on screen.
            if (q.isEmpty()) item(key = "more") { LaunchedEffect(shown.size, loads, inArchive, folder) { if (!inArchive && folder != 0) store.loadFolder() else store.loadMore(inArchive) } }
        }
        }
    }
    folderMenu?.let { FolderMenu(it, store, folders, local.favoriteFolder, onRead = { scope.launch { s.lists.readList(it) } }, onEdit = { f, step -> folderEdit = f to step }) { folderMenu = null } }
    folderEdit?.let { (f, step) -> FolderEditor(f, s, step) { folderEdit = null } }
    if (archiveMenu) DialogFrame({ archiveMenu = false }, title = stringResource(R.string.tg_archive)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(if (local.archiveHidden) R.string.tg_archive_show else R.string.tg_archive_hide), Modifier.fillMaxWidth().testTag("tg:archive:hide")) {
                archiveMenu = false
                revealed = false
                store.local.setArchiveHidden(!local.archiveHidden)
                if (!local.archiveHidden) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_archive_hidden_note)
            }
            MetroButton(stringResource(R.string.tg_archive_read), Modifier.fillMaxWidth().testTag("tg:archive:read")) { archiveMenu = false; store.markArchiveRead() }
        }
    }
}

/** A size of the list of chats, bigger than the rest of the text and following the text size chosen in the look settings. */
internal fun listSp(base: Int) = (base * TgLook.textScale / 100f).sp

/** The Saved messages: always the first line, with the last thing kept there when the chat is known. */
@Composable
private fun SavedRow(row: TgChatRow?, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Tile(Mark.Bookmark)
        Column(Modifier.weight(1f)) {
            MetroText(stringResource(R.string.tg_c_saved), size = 22.sp, weight = FontWeight.Light, maxLines = 1)
            MetroText(row?.let { lineOf(it.preview.kind, it.preview.text) } ?: stringResource(R.string.tg_c_saved_note), size = listSp(16), weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
        }
    }
}

/** A line of the list that stands for a list of its own (the drafts, the outbox), with how many it holds. */
@Composable
private fun CountRow(title: String, count: Int, modifier: Modifier, mark: Mark) {
    Row(modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Tile(mark)
        MetroText(title, Modifier.weight(1f), size = 22.sp, weight = FontWeight.Light, maxLines = 1)
        Badge(count)
    }
}

@Composable
private fun ArchiveRow(unread: Int, count: Int, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Tile(Mark.Archive)
        Column(Modifier.weight(1f)) {
            MetroText(stringResource(R.string.tg_archive), size = 22.sp, weight = FontWeight.Light, maxLines = 1)
            MetroText(pluralStringResource(R.plurals.tg_archive_count, count, count), size = listSp(16), weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
        }
        if (unread > 0) Badge(unread)
    }
}

/** A small square of the accent with a sign, in front of a line of the list that is not a chat. */
@Composable
private fun Tile(mark: Mark) {
    Box(Modifier.padding(end = 10.dp).size(56.dp).background(LocalAccent.current), contentAlignment = Alignment.Center) { MarkIcon(mark, 26.dp, color = onAccent()) }
}

/** The sign in front of the preview of a message that is not words. */
private fun kindMark(kind: TgKind): Mark? = when (kind) {
    TgKind.Photo -> Mark.Photo
    TgKind.Video, TgKind.Animation -> Mark.Video
    TgKind.Voice -> Mark.Mic
    TgKind.VideoNote -> Mark.Round
    TgKind.Audio -> Mark.Speaker
    TgKind.Document -> Mark.File
    TgKind.Location -> Mark.Place
    TgKind.Contact -> Mark.Person
    TgKind.Poll -> Mark.Poll
    TgKind.Call -> Mark.Phone
    else -> null
}

private fun swipeMark(s: TgSwipe): Mark? = when (s) {
    TgSwipe.None -> null
    TgSwipe.Archive -> Mark.Archive
    TgSwipe.Mute -> Mark.Moon
    TgSwipe.Pin -> Mark.Pin
    TgSwipe.Read -> Mark.Check
}

private val OnlineGreen = androidx.compose.ui.graphics.Color(0xFF339933)

/** What is typed in the search box, to show where a title has it. */
private val LocalFind = androidx.compose.runtime.compositionLocalOf { "" }

@Composable
internal fun Badge(n: Int) {
    val spoken = pluralStringResource(R.plurals.tg_a11y_unread, n, n)
    Box(Modifier.clearAndSetSemantics { contentDescription = spoken }.heightIn(min = 26.dp).widthIn(min = 26.dp).clip(CircleShape).background(LocalAccent.current).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        val still = LocalReduceMotion.current
        AnimatedContent(n, transitionSpec = { if (still) EnterTransition.None togetherWith ExitTransition.None else slideInVertically { it } + fadeIn() togetherWith slideOutVertically { -it } + fadeOut() }, label = "badge") { shownCount ->
            MetroText(if (shownCount > 999) "999+" else shownCount.toString(), size = listSp(15), weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
        }
    }
}

@Composable
private fun ChatRow(row: TgChatRow, labels: List<TgLabel>, modifier: Modifier, face: Modifier = Modifier) {
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val kind = when (row.kind) {
        TgChatKind.Private -> null
        TgChatKind.Group -> stringResource(R.string.tg_kind_group)
        TgChatKind.Channel -> stringResource(R.string.tg_kind_channel)
        TgChatKind.Bot -> stringResource(R.string.tg_kind_bot)
        TgChatKind.Secret -> stringResource(R.string.tg_kind_secret)
    }
    val line = when {
        row.typing != null -> (if (row.typing.isBlank()) stringResource(R.string.tg_typing) else stringResource(R.string.tg_typing_names, row.typing)) to true
        row.draft != null -> stringResource(R.string.tg_draft, row.draft.replace('\n', ' ')) to true
        else -> lineOf(row.preview.kind, row.preview.text) to false
    }
    val pinned = stringResource(R.string.tg_pinned)
    val secretDescription = stringResource(R.string.tg_sc_lock_desc)
    val muted = stringResource(R.string.tg_muted)
    val markedUnread = stringResource(R.string.tg_o_marked_unread)
    val autoDeleteDesc = stringResource(R.string.tg_l11_autodelete_desc)
    val reactionDesc = stringResource(R.string.tg_l11_reaction_desc)
    // With big text the date at the side would leave no room for the name: it goes on a line of its own.
    val big = LocalDensity.current.fontScale >= 1.3f
    val date: @Composable () -> Unit = { if (row.date > 0) MetroText(whenText(row.date * 1000L), size = listSp(14), weight = FontWeight.Normal, color = colors.subtle, maxLines = 1) }
    Row(modifier.fillMaxWidth().padding(vertical = if (TgLook.compact) 3.dp else if (TgLook.wide) 14.dp else 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            TgAvatar(row.title, if (TgLook.compact) 44.dp else if (TgLook.wide) 68.dp else 56.dp, face.takeOff("face:${row.title}"), face = row.face)
            if (row.online) Box(Modifier.align(Alignment.BottomEnd).size(14.dp).background(colors.background, CircleShape).padding(2.dp).background(OnlineGreen, CircleShape).testTag("tg:online"))
        }
        Box(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.kind == TgChatKind.Private) MarkIcon(Mark.Person, 18.dp, Modifier.padding(end = 4.dp), colors.subtle)
                else if (row.kind == TgChatKind.Secret) MarkIcon(Mark.Lock, 18.dp, Modifier.padding(end = 4.dp).semantics { contentDescription = secretDescription }.testTag("tg:lockicon"), accent)
                MetroText(row.title, Modifier.weight(1f, fill = false).alignByBaseline(), highlight = LocalFind.current, size = listSp(24), weight = if (row.unread > 0) FontWeight.SemiBold else FontWeight.Light, maxLines = 1)
                kind?.let { MetroText(it, Modifier.padding(start = 6.dp).alignByBaseline().testTag("tg:kind"), size = listSp(14), weight = FontWeight.SemiBold, color = accent, maxLines = 1) }
                labels.take(2).forEach { l -> MetroText("#" + l.name, Modifier.padding(start = 6.dp).alignByBaseline().testTag("tg:rowlabel"), size = listSp(14), weight = FontWeight.SemiBold, color = labelColor(l.color), maxLines = 1) }
            }
            if (big) date()
            // The privacy screen blurs the last words of a chat in the list (what is typed now, or being written, is not a message).
            Row(verticalAlignment = Alignment.CenterVertically) {
                val plain = row.typing == null && row.draft == null
                if (row.typing != null) TypingDots()
                // The own last message: one tick sent, two read.
                if (plain) row.sent?.let { MarkIcon(if (it == TgSend.Read) Mark.Checks else if (it == TgSend.Sending) Mark.Clock else Mark.Check, 16.dp, Modifier.padding(end = 4.dp), if (it == TgSend.Failed) Danger else accent) }
                val small = remember(row.thumb) { row.thumb?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()?.asImageBitmap() } }
                if (plain && small != null && !TgSafe.privacy) androidx.compose.foundation.Image(small, null, Modifier.padding(end = 6.dp).size(22.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else if (plain) kindMark(row.preview.kind)?.let { MarkIcon(it, 16.dp, Modifier.padding(end = 4.dp), colors.subtle) }
                MetroText(line.first, Modifier.covered(TgSafe.privacy && !line.second, stringResource(R.string.tg_l8_priv_line)), size = listSp(17), weight = FontWeight.Normal, color = if (row.typing == null && row.draft != null) Danger else if (line.second) accent else colors.subtle, maxLines = if (TgLook.compact) 1 else 2)
            }
        }
        Column(Modifier.padding(start = 8.dp).align(Alignment.Top).padding(top = 4.dp), horizontalAlignment = Alignment.End) {
            if (!big) date()
            Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (row.muted) MarkIcon(Mark.Moon, 18.dp, Modifier.semantics { contentDescription = muted }, colors.subtle)
                if (row.pinned) MarkIcon(Mark.Pin, 18.dp, Modifier.semantics { contentDescription = pinned }, colors.subtle)
                if (row.autoDelete > 0) MetroText("⏱", Modifier.semantics { contentDescription = autoDeleteDesc }.testTag("tg:autodelete"), size = listSp(14), weight = FontWeight.Normal, color = colors.subtle)
                if (row.mentions > 0) MetroText("@", Modifier.testTag("tg:mention"), size = listSp(20), weight = FontWeight.SemiBold, color = accent)
                if (row.reactions > 0) MetroText("♥", Modifier.semantics { contentDescription = reactionDesc }.testTag("tg:reactionmark"), size = listSp(20), weight = FontWeight.SemiBold, color = accent)
                if (row.unread > 0) Badge(row.unread)
                else if (row.markedUnread) MetroText("●", Modifier.semantics { contentDescription = markedUnread }.testTag("tg:markedunread"), size = listSp(20), weight = FontWeight.SemiBold, color = accent)
            }
        }
    }
}

@Composable
private fun SettingsPage(state: TgAuth.Ready, onExit: () -> Unit, onNotify: () -> Unit, onSecurity: () -> Unit, onOrganize: () -> Unit, onMedia: () -> Unit, onRich: () -> Unit, onProfile: () -> Unit, onBirthdays: () -> Unit, onLook: () -> Unit, onTools: () -> Unit, onRoute: (TgRoute) -> Unit = {}) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var query by rememberSaveable { mutableStateOf("") }
    // The words of every setting, read once in the language of the app.
    val texts = remember { TG_SETTINGS.map { TgSettingText(it, resources.getString(it.label), resources.getString(it.page), if (it.keys != 0) resources.getString(it.keys) else "") } }
    val found = remember(query) { matchSettings(query, texts) }
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroTextField(query, { query = it.take(60) }, stringResource(R.string.tg_l28_search), Modifier.testTag("tg:setsearch"), action = ImeAction.Search)
        if (query.isNotBlank()) {
            if (found.isEmpty()) PageNote(stringResource(R.string.tg_l28_none), Modifier.testTag("tg:setsearch:none"))
            found.forEach { e ->
                Column(Modifier.fillMaxWidth().metroPress(onClick = { e.setting.route?.let(onRoute); query = "" }).padding(vertical = 6.dp).testTag("tg:setsearch:hit")) {
                    MetroText(e.label, size = 22.sp, weight = FontWeight.Light, maxLines = 2)
                    MetroText(e.page, size = 15.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
                }
            }
            return@Column
        }
        PageNote(state.name?.let { stringResource(R.string.tg_ready_as, it) } ?: stringResource(R.string.tg_ready_plain), Modifier.testTag("tg:ready"))
        SettingRow(Mark.Person, stringResource(R.string.tg_pf_open), stringResource(R.string.tg_sub_profile), "tg:profile", onProfile)
        SettingRow(Mark.Calendar, stringResource(R.string.tg_bd_open), stringResource(R.string.tg_sub_birthdays), "tg:birthdays", onBirthdays)
        AccountsSection()
        SettingRow(Mark.Photo, stringResource(R.string.tg_l7_title), stringResource(R.string.tg_sub_look), "tg:look", onLook)
        // Ghost mode here, on the front page of the settings: it used to be inside the page of safety.
        Switch(stringResource(R.string.tg_f1_ghost), TgSafe.ghost, "tg:ghost") { TgSafe.chooseGhost(context, it) }
        FoldNote(stringResource(R.string.tg_f1_ghost_note))
        SettingRow(Mark.Tasks, stringResource(R.string.tg_o_organize_title), stringResource(R.string.tg_sub_organize), "tg:organize", onOrganize)
        SettingRow(Mark.File, stringResource(R.string.tg_m_title), stringResource(R.string.tg_sub_mediahub), "tg:mediahub", onMedia)
        SettingRow(Mark.Text, stringResource(R.string.tg_r_title), stringResource(R.string.tg_sub_richhub), "tg:richhub", onRich)
        SettingRow(Mark.Speaker, stringResource(R.string.tg_n_title), stringResource(R.string.tg_sub_notify), "tg:notify", onNotify)
        SettingRow(Mark.Flip, stringResource(R.string.tg_l10_title), stringResource(R.string.tg_sub_tools), "tg:tools", onTools)
        SettingRow(Mark.Lock, stringResource(R.string.tg_sec_open), stringResource(R.string.tg_sub_security), "tg:security", onSecurity)
        MetroButton(stringResource(R.string.tg_logout), Modifier.fillMaxWidth().testTag("tg:exit"), ButtonRole.Danger, mark = Mark.Close, onClick = onExit)
        PageNote(stringResource(R.string.tg_api_note), Modifier.padding(top = 8.dp).testTag("tg:unofficial"))
    }
}

/** The look: the theme (like the phone, dark, light) and the accent among the colours of Windows Phone. Nothing private is kept: two numbers. */
/** A phone as small as a tile, in the colours of a theme: the two halves of "as the phone" and of "dark at night". */
@Composable
private fun ThemePreview(mode: Int, accent: androidx.compose.ui.graphics.Color) {
    val black = androidx.compose.ui.graphics.Color.Black
    val white = androidx.compose.ui.graphics.Color.White
    androidx.compose.foundation.Canvas(Modifier.size(30.dp, 40.dp)) {
        val half = androidx.compose.ui.geometry.Size(size.width / 2, size.height)
        drawRect(if (mode == Look.LIGHT || mode == Look.NIGHT) white else black)
        if (mode == Look.SYSTEM) drawRect(white, androidx.compose.ui.geometry.Offset(size.width / 2, 0f), half)
        if (mode == Look.NIGHT) drawRect(black, size = half)
        repeat(3) { drawRect(accent, androidx.compose.ui.geometry.Offset(4.dp.toPx(), (6 + 11 * it).dp.toPx()), androidx.compose.ui.geometry.Size(8.dp.toPx(), 8.dp.toPx())) }
        drawRect(androidx.compose.ui.graphics.Color.Gray, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    }
}

@Composable
internal fun LookSettings() {
    val context = LocalContext.current
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    Heading(stringResource(R.string.ui_theme))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Look.SYSTEM to R.string.ui_theme_system, Look.DARK to R.string.ui_theme_dark, Look.LIGHT to R.string.ui_theme_light, Look.NIGHT to R.string.tg_l7_theme_night).forEach { (mode, label) ->
            val on = Look.theme == mode
            Box(
                Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.metroPress(onClick = { Look.chooseTheme(context, mode); Look.choosePaper(context, 0) }).border(2.dp, if (on) accent else ink).background(if (on) accent else Color.Transparent)
                    .padding(horizontal = 4.dp, vertical = 8.dp).testTag("tg:theme:$mode"),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemePreview(mode, accent)
                    MetroText(stringResource(label), size = 14.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink, textAlign = TextAlign.Center)
                }
            }
        }
    }
    if (Look.theme == Look.NIGHT) NightHours()
    Heading(stringResource(R.string.ui_accent))
    val name = stringResource(R.string.ui_accent)
    // Seven colours in a row, three rows: the 21 of Windows Phone.
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MetroAccents.chunked(7).forEachIndexed { row, colours ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                colours.forEachIndexed { i, colour ->
                    val index = row * 7 + i
                    Box(
                        Modifier.weight(1f).height(48.dp).background(colour).metroPress(onClick = { Look.chooseAccent(context, index) })
                            .semantics { contentDescription = "$name ${index + 1}"; selected = index == Look.accent }.testTag("tg:accent:$index"),
                        contentAlignment = Alignment.Center,
                    ) { if (index == Look.accent) MarkIcon(Mark.Check, 22.dp, color = Color.White) }
                }
            }
        }
    }
    var wheel by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroButton(stringResource(R.string.tg_acc_custom), Modifier.weight(1f).testTag("tg:accent:custom"), if (Look.accent == Look.CUSTOM) ButtonRole.Primary else ButtonRole.Normal) { wheel = true }
        if (android.os.Build.VERSION.SDK_INT >= 31) MetroButton(stringResource(R.string.tg_acc_system), Modifier.weight(1f).testTag("tg:accent:phone"), if (Look.accent == Look.PHONE) ButtonRole.Primary else ButtonRole.Normal) { Look.choosePhone(context) }
    }
    MetroButton(stringResource(R.string.tg_theme_edit), Modifier.fillMaxWidth().testTag("tg:theme:editor")) { editor = true }
    MetroButton(stringResource(R.string.tg_pin_icon), Modifier.fillMaxWidth().testTag("tg:pinicon")) { TgPinIcon.add(context, Look.accentColor(context).toArgb()) }
    if (wheel) DialogFrame({ wheel = false }, title = stringResource(R.string.tg_acc_custom)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ColorWheel(accent, 0.9f, Modifier.testTag("tg:wheel")) { Look.chooseCustom(context, underWhite(it).toArgb()) }
            Box(Modifier.fillMaxWidth().height(48.dp).background(accent))
            MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:wheel:ok")) { wheel = false }
        }
    }
    if (editor) ThemeEditor { editor = false }
}

/** The theme of one's own: the colour of the page and the accent, on two wheels, with a sample that changes as the finger moves. */
@Composable
private fun ThemeEditor(onClose: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalAccent.current
    var dark by remember { mutableStateOf(true) }
    DialogFrame(onClose, title = stringResource(R.string.tg_theme_edit)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().background(LocalMetroColors.current.background).padding(10.dp).testTag("tg:theme:sample")) { Sample() }
            MetroText(stringResource(R.string.tg_page_colour), size = 14.sp, weight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.ui_theme_dark), Modifier.weight(1f), if (dark) ButtonRole.Primary else ButtonRole.Normal) { dark = true }
                MetroButton(stringResource(R.string.ui_theme_light), Modifier.weight(1f), if (!dark) ButtonRole.Primary else ButtonRole.Normal) { dark = false }
            }
            // Dark pages are picked among dark colours and light ones among pale colours, so the words stay readable.
            ColorWheel(null, 1f, Modifier.testTag("tg:wheel:page")) { c -> Look.choosePaper(context, androidx.compose.ui.graphics.lerp(c, if (dark) Color.Black else Color.White, 0.85f).toArgb()) }
            MetroText(stringResource(R.string.tg_acc_app), size = 14.sp, weight = FontWeight.SemiBold)
            ColorWheel(accent, 0.9f, Modifier.testTag("tg:wheel:accent")) { Look.chooseCustom(context, underWhite(it).toArgb()) }
            MetroButton(stringResource(R.string.tg_l7_bg_remove), Modifier.fillMaxWidth().testTag("tg:theme:plain")) { Look.choosePaper(context, 0) }
            MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:theme:ok"), ButtonRole.Primary, onClick = onClose)
        }
    }
}

/** The hours of the theme "dark at night": each end moves an hour at a touch (the minus and the plus say what they move to a screen reader). */
@Composable
private fun NightHours() {
    val context = LocalContext.current
    fun hour(h: Int) = clockText(context, h * 60)
    PageNote(stringResource(R.string.tg_l7_night_hours, hour(Look.nightFrom), hour(Look.nightTo)), Modifier.testTag("tg:night:hours"))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            "−" to (R.string.tg_l7_from_less to { Look.chooseNight(context, Look.nightFrom - 1, Look.nightTo) }), "+" to (R.string.tg_l7_from_more to { Look.chooseNight(context, Look.nightFrom + 1, Look.nightTo) }),
            "−" to (R.string.tg_l7_to_less to { Look.chooseNight(context, Look.nightFrom, Look.nightTo - 1) }), "+" to (R.string.tg_l7_to_more to { Look.chooseNight(context, Look.nightFrom, Look.nightTo + 1) }),
        ).forEachIndexed { i, (sign, a) ->
            val (label, act) = a
            val d = stringResource(label)
            MetroButton(sign, Modifier.weight(1f).semantics { contentDescription = d }.testTag("tg:night:$i")) { act() }
        }
    }
}

/** What may come down without a tap: nothing (the default: the tiny preview is in the message, the file comes at a touch), on Wi-Fi only, or always. Only what is not too big (see [autoLimit]); video and music too. */
@Composable
internal fun MediaSettings() {
    val context = LocalContext.current
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    var auto by remember { mutableStateOf(TgPrefs.auto(context)) }
    PageNote(stringResource(R.string.tg_auto), Modifier.padding(top = 4.dp))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(TgAuto.Tap to R.string.tg_auto_tap, TgAuto.Wifi to R.string.tg_auto_wifi, TgAuto.Always to R.string.tg_auto_always).forEach { (mode, label) ->
            val on = auto == mode
            Box(
                Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.metroPress(onClick = { auto = mode; TgPrefs.chooseAuto(context, mode) }).border(2.dp, if (on) accent else ink).background(if (on) accent else Color.Transparent)
                    .padding(vertical = 8.dp).testTag("tg:auto:${mode.name}"),
                contentAlignment = Alignment.Center,
            ) { MetroText(stringResource(label), size = 14.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink, textAlign = TextAlign.Center) }
        }
    }
    FoldNote(stringResource(R.string.tg_auto_note))
}

/** One entry of the settings, as on Windows Phone: its sign, its name large and under it what is inside. */
@Composable
private fun SettingRow(mark: Mark, title: String, under: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().metroPress(onClick = onClick).padding(vertical = 6.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        MarkIcon(mark, 28.dp, Modifier.padding(end = 16.dp), LocalAccent.current)
        Column(Modifier.weight(1f)) {
            MetroText(title, size = 24.sp, weight = FontWeight.Light, maxLines = 2)
            MetroText(under, size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 2)
        }
    }
}

/** A long explanation shows its first lines and "more". */
@Composable
internal fun FoldNote(text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().metroPress(onClick = { open = !open })) {
        MetroText(text, size = MetroType.Note, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, lineHeight = 19.sp, maxLines = if (open) Int.MAX_VALUE else 2)
        if (!open) MetroText(stringResource(R.string.tg_more), size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
    }
}
