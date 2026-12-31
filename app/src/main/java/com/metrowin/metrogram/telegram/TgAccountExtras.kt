package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.Mark
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.Loading
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

// Stories, Stars, gifts, boosts and the smaller commands of the account and of a chat.

private enum class More { Stories, Post, Stars, Gifts, Frequent, Bots }

private fun date(at: Int) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at * 1000L))

/** Says how [f] went: a toast with "done", or with the error of Telegram. */
private suspend fun TgStore.run(context: android.content.Context, f: TdApi.Function<*>): Boolean {
    val r = callTd(f)
    MetroToast.show(context, if (r is TdApi.Error) r.message else context.getString(R.string.tg_more_done))
    return r !is TdApi.Error
}

@Composable
private fun Item(text: String, tag: String, role: ButtonRole = ButtonRole.Normal, mark: Mark? = null, onClick: () -> Unit) =
    MetroButton(text, Modifier.fillMaxWidth().testTag("tg:more:$tag"), role, mark = mark, onClick = onClick)

/** The door to what concerns the whole account, at the bottom of the profile page. */
@Composable
internal fun MoreAccount(s: TgSession, onOpen: (Long) -> Unit) {
    val store = s.store
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf<More?>(null) }
    fun act(vararg f: TdApi.Function<*>) { scope.launch { f.forEach { store.run(context, it) } } }
    Item(stringResource(R.string.tg_more_stories), "stories", mark = Mark.Round) { page = More.Stories }
    Item(stringResource(R.string.tg_more_post), "post", mark = Mark.Camera) { page = More.Post }
    Item(stringResource(R.string.tg_more_stars), "stars", mark = Mark.Die) { page = More.Stars }
    Item(stringResource(R.string.tg_more_gifts), "gifts", mark = Mark.Box) { page = More.Gifts }
    Item(stringResource(R.string.tg_more_frequent), "frequent", mark = Mark.Person) { page = More.Frequent }
    Item(stringResource(R.string.tg_more_bots), "bots", mark = Mark.Gear) { page = More.Bots }
    Item(stringResource(R.string.tg_more_searches), "searches", mark = Mark.Search) { act(TdApi.ClearRecentlyFoundChats()) }
    Item(stringResource(R.string.tg_more_payments), "payments", mark = Mark.Lock) { act(TdApi.DeleteSavedCredentials(), TdApi.DeleteSavedOrderInfo()) }
    Item(stringResource(R.string.tg_more_calls), "calls", ButtonRole.Danger, mark = Mark.Phone) { act(TdApi.DeleteAllCallMessages(false)) }
    val close = { page = null }
    when (page) {
        More.Stories -> Stories(store, close)
        More.Post -> PostStory(store, close)
        More.Stars -> Stars(store, close)
        More.Gifts -> Gifts(store, store.meId(), close)
        More.Frequent -> People(store, R.string.tg_more_frequent, TdApi.GetTopChats(TdApi.TopChatCategoryUsers(), 30), onOpen, close) { TdApi.RemoveTopChat(TdApi.TopChatCategoryUsers(), it) }
        More.Bots -> People(store, R.string.tg_more_bots, TdApi.GetRecentInlineBots(), onOpen, close, null)
        null -> {}
    }
}

/** What concerns one chat, in its info page. */
@Composable
internal fun MoreChat(s: TgSession, chatId: Long) {
    if (s.store.chatOf(chatId)?.type is TdApi.ChatTypePrivate) {
        var locked by remember(chatId) { mutableStateOf(s.store.chatOf(chatId)?.hasProtectedContent == true) }
        val scope = rememberCoroutineScope()
        PremiumOnly(s.store, R.string.tg_why_protect) {
            Toggle(stringResource(R.string.tg_prem_protect), locked, "tg:prem:protect", Modifier.fillMaxWidth()) { scope.launch { if (s.groups.setLocked(chatId, !locked)) locked = !locked } }
        }
    }
    val store = s.store
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chat = store.chatOf(chatId) ?: return
    var silent by remember(chatId) { mutableStateOf(chat.defaultDisableNotification) }
    var gifts by remember { mutableStateOf(false) }
    val type = chat.type
    Toggle(stringResource(R.string.tg_more_silent), silent, "tg:more:silent", Modifier.fillMaxWidth()) {
        scope.launch { if (store.run(context, TdApi.ToggleChatDefaultDisableNotification(chatId, !silent))) silent = !silent }
    }
    if (type is TdApi.ChatTypeSecret) Item(stringResource(R.string.tg_more_close_secret), "closesecret", ButtonRole.Danger, mark = Mark.Lock) { scope.launch { store.run(context, TdApi.CloseSecretChat(type.secretChatId)) } }
    if (type is TdApi.ChatTypeSupergroup) Item(stringResource(R.string.tg_more_boost), "boost", mark = Mark.ArrowIn) {
        scope.launch {
            val slot = (store.callTd(TdApi.GetAvailableChatBoostSlots()) as? TdApi.ChatBoostSlots)?.slots?.firstOrNull { it.currentlyBoostedChatId == 0L }
            if (slot == null) MetroToast.show(context, R.string.tg_more_no_slot) else store.run(context, TdApi.BoostChat(chatId, intArrayOf(slot.slotId)))
        }
    }
    if (type is TdApi.ChatTypePrivate) Item(stringResource(R.string.tg_more_gifts), "chatgifts", mark = Mark.Box) { gifts = true }
    if (gifts) Gifts(store, chatId) { gifts = false }
}

/** Under the commands of a message: when it was read, and the payment of an invoice. */
@Composable
internal fun MoreMessage(store: TgStore, chatId: Long, b: TgBubble, private: Boolean) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val read by produceState(0, b.id) {
        if (private && b.outgoing && b.send == TgSend.Read && b.id > 0) value = (store.callTd(TdApi.GetMessageReadDate(chatId, b.id)) as? TdApi.MessageReadDateRead)?.readDate ?: 0
    }
    val invoice by produceState(false, b.id) { value = b.id > 0 && !b.outgoing && (store.callTd(TdApi.GetMessage(chatId, b.id)) as? TdApi.Message)?.content is TdApi.MessageInvoice }
    if (read > 0) PageNote(stringResource(R.string.tg_more_read_at, date(read)), Modifier.testTag("tg:more:readat"))
    var summary by remember { mutableStateOf(false) }
    if (b.id > 0 && b.text.length > 300) Item(stringResource(R.string.tg_prem_summary), "summary") { summary = true }
    if (summary) PremiumSummary(store, chatId, b.id, androidx.compose.ui.platform.LocalLocale.current.platformLocale.language) { summary = false }
    if (invoice) Item(stringResource(R.string.tg_more_pay), "pay", ButtonRole.Primary) { TgPay.ask(TdApi.InputInvoiceMessage(chatId, b.id)) }
}

// ---- stories

@Composable
private fun Stories(store: TgStore, onClose: () -> Unit) {
    val all by store.stories.collectAsState()
    var open by remember { mutableStateOf<TdApi.ChatActiveStories?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(Unit) { store.callTd(TdApi.LoadActiveStories(TdApi.StoryListMain())) }
    DialogFrame(onClose, title = stringResource(R.string.tg_more_stories), modifier = Modifier.testTag("tg:stories")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (all.isEmpty()) PageNote(stringResource(R.string.tg_more_none))
            PremiumOnly(store, R.string.tg_why_stories) {
                Item(stringResource(R.string.tg_prem_stealth), "stealth") { scope.launch { store.run(context, TdApi.ActivateStoryStealthMode()) } }
                Item(stringResource(R.string.tg_prem_archive), "archive") {
                    scope.launch {
                        val mine = (store.callTd(TdApi.GetChatArchivedStories(store.meId(), 0, 50)) as? TdApi.Stories)?.stories.orEmpty()
                        if (mine.isEmpty()) MetroToast.show(context, R.string.tg_more_none) else open = TdApi.ChatActiveStories().apply {
                            chatId = store.meId()
                            stories = mine.map { s -> TdApi.StoryInfo().apply { storyId = s.id; date = s.date } }.toTypedArray()
                        }
                    }
                }
            }
            all.values.sortedByDescending { it.order }.forEach { a ->
                val new = a.stories.any { it.storyId > a.maxReadStoryId }
                Item(store.chatOf(a.chatId)?.title.orEmpty() + if (new) " •" else "", "story", if (new) ButtonRole.Primary else ButtonRole.Normal) { open = a }
            }
        }
    }
    open?.let { a -> StoryViewer(store, a) { open = null } }
}

/** The stories of one chat, one after the other: a touch on the right goes on. */
@Composable
private fun StoryViewer(store: TgStore, a: TdApi.ChatActiveStories, onClose: () -> Unit) {
    var at by remember { mutableStateOf(a.stories.indexOfFirst { it.storyId > a.maxReadStoryId }.coerceAtLeast(0)) }
    val info = a.stories.getOrNull(at) ?: return
    val story by produceState<TdApi.Story?>(null, info.storyId) {
        value = null
        store.callTd(TdApi.OpenStory(a.chatId, info.storyId))
        value = store.callTd(TdApi.GetStory(a.chatId, info.storyId, false)) as? TdApi.Story
    }
    val close = { id: Int -> store.scope.launch { store.callTd(TdApi.CloseStory(a.chatId, id)) }; Unit }
    DialogFrame({ close(info.storyId); onClose() }, title = store.chatOf(a.chatId)?.title, modifier = Modifier.testTag("tg:story")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val content = story?.content
            val file = when (content) {
                is TdApi.StoryContentPhoto -> content.photo.sizes.lastOrNull()?.photo
                is TdApi.StoryContentVideo -> content.video.video
                else -> null
            }
            val path by produceState<String?>(null, file?.id) {
                value = null
                file?.let { value = (store.callTd(TdApi.DownloadFile(it.id, 16, 0, 0, true)) as? TdApi.File)?.local?.path }
            }
            val shown = Modifier.fillMaxWidth().aspectRatio(0.62f)
            val p = path
            when {
                p == null -> Loading(stringResource(R.string.tg_l20_loading))
                content is TdApi.StoryContentVideo -> InlineVideo(p, shown, muted = false, loop = false)
                else -> rememberFileImage(p, 1280)?.let { androidx.compose.foundation.Image(it, null, shown, contentScale = ContentScale.Fit) }
            }
            story?.caption?.text?.takeIf { it.isNotEmpty() }?.let { MetroText(it, size = 16.sp, weight = FontWeight.Normal) }
            if (story?.canGetInteractions == true) {
                val viewers by produceState(emptyList<String>(), info.storyId) {
                    value = (store.callTd(TdApi.GetStoryInteractions(info.storyId, "", false, false, true, "", 50)) as? TdApi.StoryInteractions)?.interactions.orEmpty()
                        .mapNotNull { (it.actorId as? TdApi.MessageSenderUser)?.userId }
                        .mapNotNull { id -> (store.userOf(id) ?: store.callTd(TdApi.GetUser(id)) as? TdApi.User)?.let { u -> "${u.firstName} ${u.lastName}".trim() } }
                }
                if (viewers.isNotEmpty()) PageNote(stringResource(R.string.tg_prem_viewers, viewers.joinToString(", ")), Modifier.testTag("tg:prem:viewers"))
            }
            // Keeping a copy of a story of another is for Premium, and never of one its author protected.
            val context = LocalContext.current
            path?.takeIf { isPremium() && story?.canBeForwarded == true && android.os.Build.VERSION.SDK_INT >= 29 }?.let { saved ->
                Item(stringResource(R.string.tg_prem_story_save), "storysave") {
                    val video = content is TdApi.StoryContentVideo
                    store.scope.launch(Dispatchers.IO) {
                        val ok = TgOut.saveToGallery(context, File(saved), if (video) "story.mp4" else "story.jpg", if (video) "video/mp4" else "image/jpeg")
                        withContext(Dispatchers.Main) { MetroToast.show(context, if (ok) R.string.tg_more_done else R.string.tg_send_failed) }
                    }
                }
            }
            Item("${at + 1} / ${a.stories.size}  →", "next") { close(info.storyId); if (at + 1 < a.stories.size) at++ else onClose() }
        }
    }
}

/** A photo of the gallery as a story of this account, for one day. */
@Composable
private fun PostStory(store: TgStore, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Uri?>(null) }
    var caption by remember { mutableStateOf("") }
    var everyone by remember { mutableStateOf(false) }
    var hours by remember { mutableStateOf(24) }
    val premium = isPremium()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo = it }
    DialogFrame(onClose, title = stringResource(R.string.tg_more_post), modifier = Modifier.testTag("tg:poststory")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Item(stringResource(if (photo == null) R.string.tg_more_pick else R.string.tg_more_picked), "pick") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            MetroTextField(caption, { caption = it }, stringResource(R.string.tg_more_caption), Modifier.fillMaxWidth())
            Toggle(stringResource(R.string.tg_more_everyone), everyone, "tg:more:everyone", Modifier.fillMaxWidth()) { everyone = !everyone }
            if (!premium) PremiumNote(store, R.string.tg_why_post) else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(6, 12, 24, 48).forEach { h -> Choice("$h h", hours == h, "tg:prem:hours:$h", Modifier.weight(1f)) { hours = h } }
            }
            photo?.let { uri ->
                Item(stringResource(R.string.tg_more_publish), "publish", ButtonRole.Primary) {
                    onClose()
                    // The copy stays in the cache until the system clears it: the upload goes on after this returns.
                    store.scope.launch {
                        val file = withContext(Dispatchers.IO) {
                            runCatching { File(context.cacheDir, "story.jpg").also { out -> context.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { i.copyTo(it) } } } }.getOrNull()
                        } ?: return@launch
                        val privacy = if (everyone) TdApi.StoryPrivacySettingsEveryone(LongArray(0)) else TdApi.StoryPrivacySettingsContacts(LongArray(0))
                        val r = store.callTd(
                            TdApi.PostStory(store.meId(), TdApi.InputStoryContentPhoto(TdApi.InputFileLocal(file.path), IntArray(0)), null, if (premium) TgMarks.parse(caption) else TdApi.FormattedText(caption, emptyArray()), null, privacy, IntArray(0), (if (premium) hours else 24) * 3600, null, true, false),
                        )
                        withContext(Dispatchers.Main) { MetroToast.show(context, if (r is TdApi.Error) r.message else resources.getString(R.string.tg_more_done)) }
                    }
                }
            }
        }
    }
}

// ---- Stars, gifts, people

@Composable
private fun Stars(store: TgStore, onClose: () -> Unit) {
    val data by produceState<TdApi.Object?>(null) { value = store.callTd(TdApi.GetStarTransactions(TdApi.MessageSenderUser(store.meId()), "", null, "", 50)) }
    DialogFrame(onClose, title = stringResource(R.string.tg_more_stars), modifier = Modifier.testTag("tg:stars")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val d = data) {
                null -> Loading(stringResource(R.string.tg_l20_loading))
                is TdApi.StarTransactions -> {
                    MetroText("★ ${d.starAmount.starCount}", size = 40.sp, weight = FontWeight.Light)
                    d.transactions.forEach { t ->
                        Row(Modifier.fillMaxWidth()) {
                            MetroText(date(t.date), Modifier.weight(1f), size = 15.sp, weight = FontWeight.Normal)
                            MetroText((if (t.starAmount.starCount > 0) "+" else "") + "★ ${t.starAmount.starCount}", size = 15.sp, weight = FontWeight.SemiBold)
                        }
                    }
                }
                else -> PageNote((d as? TdApi.Error)?.message.orEmpty())
            }
        }
    }
}

@Composable
private fun Gifts(store: TgStore, ownerId: Long, onClose: () -> Unit) {
    val silent = stringResource(R.string.tg_more_no_answer)
    val data by produceState<TdApi.Object?>(null, ownerId) {
        // Telegram may never answer this one: not a spinner for ever.
        value = kotlinx.coroutines.withTimeoutOrNull(10_000) { store.callTd(TdApi.GetReceivedGifts("", TdApi.MessageSenderUser(ownerId), 0, false, false, false, false, false, false, false, false, false, "", 50)) }
            ?: TdApi.Error(408, silent)
    }
    DialogFrame(onClose, title = stringResource(R.string.tg_more_gifts), modifier = Modifier.testTag("tg:gifts")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (val d = data) {
                null -> Loading(stringResource(R.string.tg_l20_loading))
                is TdApi.ReceivedGifts -> {
                    if (d.gifts.isEmpty()) PageNote(stringResource(R.string.tg_more_none))
                    d.gifts.forEach { g ->
                        val name = when (val x = g.gift) {
                            is TdApi.SentGiftRegular -> "${x.gift.sticker.emoji}  ★ ${x.gift.starCount}"
                            is TdApi.SentGiftUpgraded -> "${x.gift.title} #${x.gift.number}"
                            else -> "🎁"
                        }
                        MetroText("$name · ${date(g.date)}", size = 17.sp, weight = FontWeight.Normal)
                    }
                }
                else -> PageNote((d as? TdApi.Error)?.message.orEmpty())
            }
        }
    }
}

/** The people or bots [ask] gives: a touch opens the chat, ✕ (when [remove] is there) takes them from the list. */
@Composable
private fun People(store: TgStore, title: Int, ask: TdApi.Function<*>, onOpen: (Long) -> Unit, onClose: () -> Unit, remove: ((Long) -> TdApi.Function<*>)?) {
    val scope = rememberCoroutineScope()
    var ids by remember { mutableStateOf<List<Long>?>(null) }
    LaunchedEffect(title) {
        ids = when (val r = store.callTd(ask)) {
            is TdApi.Chats -> r.chatIds.toList()
            is TdApi.Users -> r.userIds.toList()
            else -> emptyList()
        }
    }
    DialogFrame(onClose, title = stringResource(title), modifier = Modifier.testTag("tg:people")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val list = ids
            if (list == null) Loading(stringResource(R.string.tg_l20_loading))
            else if (list.isEmpty()) PageNote(stringResource(R.string.tg_more_none))
            list?.forEach { id ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val name = store.chatOf(id)?.title ?: store.nameOf(id)
                    MetroText(name, Modifier.weight(1f).metroPress(onClick = { scope.launch { store.privateChat(id)?.let { onClose(); onOpen(it) } } }).padding(vertical = 8.dp), size = 20.sp, weight = FontWeight.Light, maxLines = 1)
                    if (remove != null) MetroText("✕", Modifier.metroPress(onClick = { scope.launch { store.callTd(remove(id)); ids = list - id } }).padding(12.dp).label(R.string.tg_a11y_remove), size = 18.sp, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}
