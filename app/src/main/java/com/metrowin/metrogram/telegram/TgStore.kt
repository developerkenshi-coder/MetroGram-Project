package com.metrowin.metrogram.telegram

import java.util.TreeMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

enum class TgChatKind { Private, Group, Channel, Bot, Secret }

/** A chat as one line of the list. [typing] is not null while someone writes (the names, empty for a private chat); [draft] is the text left unsent. */
data class TgChatRow(
    val id: Long, val title: String, val kind: TgChatKind, val preview: TgPreview, val date: Int, val unread: Int,
    val muted: Boolean, val pinned: Boolean, val draft: String?, val typing: String?, val face: TgFace? = null,
)

/** The photo of a chat or a person: the tiny blurred [mini] first, then the small [file] when it is down. */
class TgFace(val file: TgFile, val mini: ByteArray?)

enum class TgSend { Sending, Sent, Read, Failed }

/** The message that a message answers: [who] wrote it (null when it is not at hand), and what it said. */
data class TgReply(val id: Long, val who: String?, val kind: TgKind, val text: String)

data class TgBubble(
    val id: Long, val date: Int, val outgoing: Boolean, val sender: String?, val kind: TgKind, val text: String, val spans: List<TgSpan>,
    val reply: TgReply?, val forwardedFrom: String?, val edited: Boolean, val send: TgSend,
    val media: TgMedia? = null, val link: TgLinkCard? = null, val albumId: Long = 0, val parts: List<TgBubble> = emptyList(),
)

/** The open conversation: [bubbles] oldest first; [atStart] when the whole history is here; [draft] the text kept for this chat when it was opened. */
data class TgConv(
    val chatId: Long, val title: String, val kind: TgChatKind, val bubbles: List<TgBubble>, val atStart: Boolean, val loading: Boolean,
    val typing: String?, val canWrite: Boolean, val draft: String, val face: TgFace? = null,
)

class TgContact(val id: Long, val name: String, val phone: String = "", val face: TgFace? = null)

/**
 * What the screens know of the account: the chats, the open conversation, the contacts, built from what TDLib says ([onUpdate]) and the answers to what is asked.
 * It lives in memory only (the messages stay in the encrypted database of TDLib, nothing is written here) and logs nothing. [call] sends a function to TDLib.
 */
class TgStore(
    private val scope: CoroutineScope,
    private val call: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val now: () -> Long = System::currentTimeMillis,
    /** What the user lets the app download by itself, and whether the phone is on Wi-Fi now. */
    private val auto: () -> TgAuto = { TgAuto.Tap },
    private val wifi: () -> Boolean = { false },
) {
    private val lock = Any()
    private val chats = HashMap<Long, TdApi.Chat>()
    private val users = HashMap<Long, TdApi.User>()
    private val askedUsers = HashSet<Long>()
    private val writing = HashMap<Long, HashMap<Long, Long>>()
    private val files = HashMap<Int, TdApi.File>()
    private val faceIds = HashSet<Int>()
    private val temps = HashMap<Long, java.io.File>()

    private val _main = MutableStateFlow<List<TgChatRow>>(emptyList())
    private val _archive = MutableStateFlow<List<TgChatRow>>(emptyList())
    val main: StateFlow<List<TgChatRow>> = _main.asStateFlow()
    val archive: StateFlow<List<TgChatRow>> = _archive.asStateFlow()

    private val done = booleanArrayOf(false, false)
    private val busy = booleanArrayOf(false, false)
    private val _loads = MutableStateFlow(0)

    /** Goes up each time a page of chats came: a list that still shows its end asks for the next page. */
    val loads: StateFlow<Int> = _loads.asStateFlow()

    private val _notice = MutableStateFlow<TgError?>(null)

    /** The last thing that went wrong, for a line on the page; [clearNotice] takes it away. */
    val notice: StateFlow<TgError?> = _notice.asStateFlow()
    fun clearNotice() { _notice.value = null }

    private val _contacts = MutableStateFlow<List<TgContact>?>(null)
    val contacts: StateFlow<List<TgContact>?> = _contacts.asStateFlow()

    private var openId = 0L
    private val msgs = TreeMap<Long, TdApi.Message>()
    private var atStart = false
    private var loadingOlder = false
    private var draftOpened = ""
    private val viewed = HashSet<Long>()
    private var lastAction = 0L
    private val _conv = MutableStateFlow<TgConv?>(null)
    val conv: StateFlow<TgConv?> = _conv.asStateFlow()

    private fun fail(r: TdApi.Object): Boolean {
        if (r is TdApi.Error) { _notice.value = TgErrors.of(r); return true }
        return false
    }

    // ---- the list of chats

    /** The account is ready: the first pages of the chats and of the archive. */
    fun start() { loadMore(false); loadMore(true) }

    fun loadMore(archive: Boolean) {
        val i = if (archive) 1 else 0
        val list: TdApi.ChatList = if (archive) TdApi.ChatListArchive() else TdApi.ChatListMain()
        val before: Int
        synchronized(lock) {
            if (done[i] || busy[i]) return
            busy[i] = true
            before = chats.values.count { position(it, list) != null }
        }
        scope.launch {
            val r = call(TdApi.LoadChats(list, PAGE_CHATS))
            synchronized(lock) {
                busy[i] = false
                // 404: no more chats in this list. A page that brought none is the end as well (the updates come before the answer).
                if (r is TdApi.Error && r.code == 404 || r is TdApi.Ok && chats.values.count { position(it, list) != null } == before) done[i] = true
            }
            _loads.value++
        }
    }

    private fun sameList(a: TdApi.ChatList?, b: TdApi.ChatList): Boolean =
        a != null && a.javaClass == b.javaClass && (a !is TdApi.ChatListFolder || a.chatFolderId == (b as TdApi.ChatListFolder).chatFolderId)

    private fun position(c: TdApi.Chat, list: TdApi.ChatList): TdApi.ChatPosition? = c.positions?.firstOrNull { sameList(it.list, list) && it.order != 0L }

    private fun userName(u: TdApi.User?): String = listOfNotNull(u?.firstName, u?.lastName).filter { it.isNotBlank() }.joinToString(" ")

    private fun ensureUser(id: Long) {
        if (id == 0L || users.containsKey(id) || !askedUsers.add(id)) return
        scope.launch {
            val u = call(TdApi.GetUser(id)) as? TdApi.User ?: return@launch
            synchronized(lock) { users[id] = u; publish() }
        }
    }

    private fun kindOf(c: TdApi.Chat): TgChatKind = when (val t = c.type) {
        is TdApi.ChatTypePrivate -> if (users[t.userId]?.type is TdApi.UserTypeBot) TgChatKind.Bot else TgChatKind.Private
        is TdApi.ChatTypeSecret -> TgChatKind.Secret
        is TdApi.ChatTypeSupergroup -> if (t.isChannel) TgChatKind.Channel else TgChatKind.Group
        else -> TgChatKind.Group
    }

    private fun writingNames(chatId: Long): String? {
        val m = writing[chatId]?.filterValues { it > now() } ?: return null
        if (m.isEmpty()) return null
        val c = chats[chatId]
        return if (c != null && kindOf(c).let { it == TgChatKind.Private || it == TgChatKind.Bot || it == TgChatKind.Secret }) "" else m.keys.mapNotNull { users[it]?.let(::userName)?.takeIf(String::isNotBlank) }.joinToString(", ")
    }

    private fun row(c: TdApi.Chat, list: TdApi.ChatList): TgChatRow {
        val n = c.notificationSettings
        val draft = (c.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text?.takeIf { it.isNotBlank() }
        return TgChatRow(
            c.id, c.title.orEmpty(), kindOf(c), previewOf(c.lastMessage?.content), c.lastMessage?.date ?: 0, c.unreadCount,
            n != null && !n.useDefaultMuteFor && n.muteFor > 0, position(c, list)?.isPinned == true, draft, writingNames(c.id), face(c.photo),
        )
    }

    private fun latest(f: TdApi.File?): TgFile? = f?.let { fileOf(files[it.id] ?: it) }

    private fun face(p: TdApi.ChatPhotoInfo?): TgFace? = p?.small?.let { s -> faceIds.add(s.id); latest(s)?.let { TgFace(it, p.minithumbnail?.data) } }

    private fun face(p: TdApi.ProfilePhoto?): TgFace? = p?.small?.let { s -> faceIds.add(s.id); latest(s)?.let { TgFace(it, p.minithumbnail?.data) } }

    private fun rows(list: TdApi.ChatList): List<TgChatRow> =
        chats.values.mapNotNull { c -> position(c, list)?.let { c to it.order } }.sortedWith(compareByDescending<Pair<TdApi.Chat, Long>> { it.second }.thenByDescending { it.first.id }).map { row(it.first, list) }

    private fun publish() {
        _main.value = rows(TdApi.ChatListMain())
        _archive.value = rows(TdApi.ChatListArchive())
        publishConv()
    }

    /** A chat found by a search or made by a tap on a contact: kept like the ones of the list. */
    private fun remember(c: TdApi.Chat) {
        synchronized(lock) {
            if (!chats.containsKey(c.id)) { chats[c.id] = c; (c.type as? TdApi.ChatTypePrivate)?.let { ensureUser(it.userId) }; publish() }
        }
    }

    fun onUpdate(u: TdApi.Object) {
        synchronized(lock) { apply(u) }
    }

    private fun apply(u: TdApi.Object) {
        fun chat(id: Long) = chats[id]
        when (u) {
            is TdApi.UpdateNewChat -> { chats[u.chat.id] = u.chat; (u.chat.type as? TdApi.ChatTypePrivate)?.let { ensureUser(it.userId) }; publish() }
            is TdApi.UpdateChatTitle -> chat(u.chatId)?.let { it.title = u.title; publish() }
            is TdApi.UpdateChatLastMessage -> chat(u.chatId)?.let { it.lastMessage = u.lastMessage; it.positions = u.positions; publish() }
            is TdApi.UpdateChatPosition -> chat(u.chatId)?.let { c ->
                c.positions = c.positions.orEmpty().filter { !sameList(it.list, u.position.list) }.let { if (u.position.order != 0L) it + u.position else it }.toTypedArray()
                publish()
            }
            is TdApi.UpdateChatReadInbox -> chat(u.chatId)?.let { it.lastReadInboxMessageId = u.lastReadInboxMessageId; it.unreadCount = u.unreadCount; publish() }
            is TdApi.UpdateChatReadOutbox -> chat(u.chatId)?.let { it.lastReadOutboxMessageId = u.lastReadOutboxMessageId; publish() }
            is TdApi.UpdateChatNotificationSettings -> chat(u.chatId)?.let { it.notificationSettings = u.notificationSettings; publish() }
            is TdApi.UpdateChatDraftMessage -> chat(u.chatId)?.let { it.draftMessage = u.draftMessage; if (u.positions != null) it.positions = u.positions; publish() }
            is TdApi.UpdateUser -> { users[u.user.id] = u.user; publish() }
            is TdApi.UpdateFile -> { files[u.file.id] = u.file; if (u.file.id in faceIds) publish() else if (openId != 0L) publishConv() }
            is TdApi.UpdatePoll -> msgs.values.firstOrNull { (it.content as? TdApi.MessagePoll)?.poll?.id == u.poll.id }?.let { (it.content as TdApi.MessagePoll).poll = u.poll; publishConv() }
            is TdApi.UpdateChatAction -> {
                val who = when (val s = u.senderId) { is TdApi.MessageSenderUser -> s.userId; is TdApi.MessageSenderChat -> s.chatId; else -> 0L }
                val m = writing.getOrPut(u.chatId) { HashMap() }
                if (u.action is TdApi.ChatActionCancel) m.remove(who) else {
                    ensureUser(who)
                    m[who] = now() + WRITING_MS
                    scope.launch { delay(WRITING_MS + 100); synchronized(lock) { publish() } }
                }
                publish()
            }
            is TdApi.UpdateNewMessage -> if (u.message.chatId == openId) { msgs[u.message.id] = u.message; autoFetch(u.message); publishConv() }
            is TdApi.UpdateMessageContent -> if (u.chatId == openId) msgs[u.messageId]?.let { it.content = u.newContent; publishConv() }
            is TdApi.UpdateMessageEdited -> if (u.chatId == openId) msgs[u.messageId]?.let { it.editDate = u.editDate; publishConv() }
            is TdApi.UpdateDeleteMessages -> if (u.chatId == openId && u.isPermanent) { u.messageIds.forEach { msgs.remove(it) }; publishConv() }
            is TdApi.UpdateMessageSendSucceeded -> {
                dropTemp(u.oldMessageId)
                if (u.message.chatId == openId) { msgs.remove(u.oldMessageId); msgs[u.message.id] = u.message; publishConv() }
            }
            is TdApi.UpdateMessageSendFailed -> if (u.message.chatId == openId) {
                msgs.remove(u.oldMessageId); msgs[u.message.id] = u.message
                if (u.message.sendingState !is TdApi.MessageSendingStateFailed) u.message.sendingState = TdApi.MessageSendingStateFailed(u.error, false, false, false, false, 0, 0.0)
                publishConv()
            }
        }
    }

    // ---- searches

    private suspend fun chatsOf(ids: LongArray?): List<TgChatRow> {
        val found = ArrayList<TdApi.Chat>()
        for (id in ids?.distinct().orEmpty()) {
            val known = synchronized(lock) { chats[id] }
            val chat = known ?: (call(TdApi.GetChat(id)) as? TdApi.Chat)?.also { remember(it) }
            if (chat != null) found += chat
        }
        return synchronized(lock) { found.map { row(it, TdApi.ChatListMain()) } }
    }

    /** The chats that match [query]: the ones the phone knows, then the ones Telegram knows (two asks, the first answers at once). */
    suspend fun searchChats(query: String): List<TgChatRow> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val local = chatsOf((call(TdApi.SearchChats(q, null, 20)) as? TdApi.Chats)?.chatIds)
        val server = chatsOf((call(TdApi.SearchChatsOnServer(q, null, 20)) as? TdApi.Chats)?.chatIds)
        return (local + server).distinctBy { it.id }
    }

    /** The messages of the open chat that say [query], newest first. */
    suspend fun searchInChat(query: String): List<TgBubble> {
        val id = synchronized(lock) { openId }
        val q = query.trim()
        if (id == 0L || q.isEmpty()) return emptyList()
        val r = call(TdApi.SearchChatMessages(id, null, q, null, 0, 0, 50, null)) as? TdApi.FoundChatMessages ?: return emptyList()
        return synchronized(lock) { r.messages.orEmpty().filterNotNull().map { bubble(it, chats[id]) } }
    }

    // ---- contacts

    suspend fun loadContacts() {
        val ids = (call(TdApi.GetContacts()) as? TdApi.Users)?.userIds ?: return
        val found = coroutineScope {
            ids.map { id -> async { synchronized(lock) { users[id] } ?: call(TdApi.GetUser(id)) as? TdApi.User } }.awaitAll().filterNotNull()
        }
        synchronized(lock) { found.forEach { users[it.id] = it } }
        _contacts.value = synchronized(lock) { found.map { TgContact(it.id, userName(it).ifBlank { it.usernames?.editableUsername.orEmpty() }, it.phoneNumber.orEmpty(), face(it.profilePhoto)) } }.sortedBy { it.name.lowercase() }
    }

    /** The private chat with [userId] (made when it is the first), or null. */
    suspend fun privateChat(userId: Long): Long? = (call(TdApi.CreatePrivateChat(userId, false)).also(::fail) as? TdApi.Chat)?.also(::remember)?.id

    /** The chat of a public name (a user, a bot, a channel), or null: the name may be given with or without the @. */
    suspend fun publicChat(name: String): Long? {
        val n = name.trim().removePrefix("@")
        if (n.isEmpty()) return null
        return (call(TdApi.SearchPublicChat(n)).also(::fail) as? TdApi.Chat)?.also(::remember)?.id
    }

    // ---- the open conversation

    fun open(chatId: Long) {
        synchronized(lock) {
            if (openId == chatId) return
            closeLocked()
            openId = chatId
            atStart = false
            loadingOlder = false
            draftOpened = (chats[chatId]?.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()
            publishConv()
        }
        scope.launch { call(TdApi.OpenChat(chatId)); loadOlder() }
    }

    private fun closeLocked() {
        val id = openId
        if (id == 0L) return
        openId = 0
        msgs.clear()
        viewed.clear()
        _conv.value = null
        scope.launch { call(TdApi.CloseChat(id)) }
    }

    /** The screen of the conversation is gone: the messages leave the memory too. */
    fun close() { synchronized(lock) { closeLocked() } }

    /** The next page of the history, from the oldest message here; none is new when the first one of the chat is reached. */
    fun loadOlder() {
        val id: Long
        val from: Long
        synchronized(lock) {
            if (openId == 0L || atStart || loadingOlder) return
            loadingOlder = true
            id = openId
            from = if (msgs.isEmpty()) 0 else msgs.firstKey()
            publishConv()
        }
        scope.launch {
            val r = call(TdApi.GetChatHistory(id, from, 0, PAGE_MESSAGES, false))
            synchronized(lock) {
                loadingOlder = false
                if (openId == id) {
                    if (r is TdApi.Messages) {
                        val before = msgs.size
                        r.messages.orEmpty().filterNotNull().filter { it.chatId == id }.forEach { msgs[it.id] = it; autoFetch(it) }
                        if (msgs.size == before) atStart = true
                    } else fail(r)
                    publishConv()
                }
            }
        }
    }

    private fun publishConv() {
        val id = openId
        if (id == 0L) return
        val c = chats[id]
        val kind = c?.let(::kindOf) ?: TgChatKind.Private
        _conv.value = TgConv(
            id, c?.title.orEmpty(), kind, groupAlbums(msgs.values.map { bubble(it, c) }), atStart, loadingOlder, writingNames(id),
            kind != TgChatKind.Channel && c?.permissions?.canSendBasicMessages != false, draftOpened, face(c?.photo),
        )
    }

    private fun senderName(s: TdApi.MessageSender?): String? = when (s) {
        is TdApi.MessageSenderUser -> users[s.userId]?.let(::userName)?.takeIf { it.isNotBlank() }.also { if (it == null) ensureUser(s.userId) }
        is TdApi.MessageSenderChat -> chats[s.chatId]?.title
        else -> null
    }

    private fun origin(o: TdApi.MessageOrigin?): String? = when (o) {
        is TdApi.MessageOriginUser -> senderName(TdApi.MessageSenderUser(o.senderUserId))
        is TdApi.MessageOriginHiddenUser -> o.senderName
        is TdApi.MessageOriginChat -> chats[o.senderChatId]?.title
        is TdApi.MessageOriginChannel -> chats[o.chatId]?.title
        else -> null
    }

    private fun bubble(m: TdApi.Message, c: TdApi.Chat?): TgBubble {
        val preview = previewOf(m.content)
        val words = wordsOf(m.content)
        val kind = c?.let(::kindOf)
        val reply = (m.replyTo as? TdApi.MessageReplyToMessage)?.let { r ->
            val target = msgs[r.messageId]
            val quoted = r.quote?.text?.text?.takeIf { it.isNotBlank() }
            val p = previewOf(r.content ?: target?.content)
            TgReply(r.messageId, target?.let { senderName(it.senderId) }, p.kind, quoted ?: p.text)
        }
        val send = when {
            m.sendingState is TdApi.MessageSendingStateFailed -> TgSend.Failed
            m.sendingState != null -> TgSend.Sending
            c != null && m.id <= c.lastReadOutboxMessageId -> TgSend.Read
            else -> TgSend.Sent
        }
        return TgBubble(
            m.id, m.date, m.isOutgoing, if (!m.isOutgoing && (kind == TgChatKind.Group)) senderName(m.senderId) else null, preview.kind, words?.text ?: preview.text, spansOf(words),
            reply, origin(m.forwardInfo?.origin), m.editDate > 0, send, mediaOf(m.content, ::latest), linkOf(m.content, ::latest), m.mediaAlbumId,
        )
    }

    // ---- what the person does

    private fun text(t: String) = TdApi.InputMessageText(TdApi.FormattedText(t, emptyArray()), null, true)

    private fun fire(f: TdApi.Function<*>) { scope.launch { fail(call(f)) } }

    /** Sends a text to the open chat, as an answer to [replyTo] when it is not 0. The message comes back as an update, first still sending. */
    fun send(text: String, replyTo: Long = 0) {
        val t = text.trim().take(MAX_TEXT)
        val id = synchronized(lock) { openId }
        if (t.isEmpty() || id == 0L) return
        val reply = if (replyTo != 0L) TdApi.InputMessageReplyToMessage(replyTo, null, 0, null) else null
        fire(TdApi.SendMessage(id, null, reply, null, null, text(t)))
    }

    fun edit(messageId: Long, text: String) {
        val t = text.trim().take(MAX_TEXT)
        val id = synchronized(lock) { openId }
        if (t.isNotEmpty() && id != 0L) fire(TdApi.EditMessageText(id, messageId, null, text(t)))
    }

    fun delete(messageId: Long, forAll: Boolean) {
        val id = synchronized(lock) { openId }
        if (id != 0L) {
            synchronized(lock) { dropTemp(messageId) }
            fire(TdApi.DeleteMessages(id, longArrayOf(messageId), forAll))
        }
    }

    /** What the person may do to a message (delete it for everybody, edit it): asked of Telegram, which knows the rules and the time limits. */
    suspend fun properties(messageId: Long): TdApi.MessageProperties? {
        val id = synchronized(lock) { openId }
        return if (id == 0L) null else call(TdApi.GetMessageProperties(id, messageId)) as? TdApi.MessageProperties
    }

    fun forward(messageId: Long, toChatId: Long) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.ForwardMessages(toChatId, null, id, longArrayOf(messageId), null, false, false))
    }

    /** The text left in the box of [chatId] is kept by Telegram as its draft (empty: no draft). */
    fun saveDraft(chatId: Long, text: String, replyTo: Long = 0) {
        val t = text.take(MAX_TEXT)
        val draft = if (t.isBlank()) null else TdApi.DraftMessage(
            if (replyTo != 0L) TdApi.InputMessageReplyToMessage(replyTo, null, 0, null) else null, (now() / 1000).toInt(), TdApi.DraftMessageContentText(TdApi.FormattedText(t, emptyArray()), null), 0, null,
        )
        scope.launch { call(TdApi.SetChatDraftMessage(chatId, null, draft)) }
    }

    /** "Is writing" to the other side, as every Telegram app says it: at most once in 5 seconds, while the person types. */
    fun typing() {
        val id: Long
        synchronized(lock) {
            if (openId == 0L || now() - lastAction < ACTION_EVERY_MS) return
            id = openId
            lastAction = now()
        }
        scope.launch { call(TdApi.SendChatAction(id, null, "", TdApi.ChatActionTyping())) }
    }

    /**
     * The messages [ids] are on the screen and the screen is in front: Telegram is told they were read. Only incoming ones newer than what was read before,
     * each once. Nothing else marks a message as read.
     */
    fun view(ids: List<Long>) {
        val id: Long
        val fresh: List<Long>
        synchronized(lock) {
            if (openId == 0L) return
            id = openId
            val last = chats[id]?.lastReadInboxMessageId ?: 0
            fresh = ids.filter { it > last && msgs[it]?.isOutgoing == false && viewed.add(it) }
        }
        if (fresh.isNotEmpty()) fire(TdApi.ViewMessages(id, fresh.toLongArray(), TdApi.MessageSourceChatHistory(), false))
    }

    // ---- files

    /** Starts the download of [fileId] (a tap, or the policy of the user). The progress comes back as updates of the file. */
    fun download(fileId: Int, priority: Int = 16) {
        scope.launch {
            val r = call(TdApi.DownloadFile(fileId, priority, 0, 0, false))
            if (r is TdApi.File) synchronized(lock) { files[r.id] = r; if (openId != 0L) publishConv() } else fail(r)
        }
    }

    fun cancelDownload(fileId: Int) { scope.launch { call(TdApi.CancelDownloadFile(fileId, false)) } }

    /** A message that came in: the files the user's policy lets come down without a tap (never in a message of this phone). */
    private fun autoFetch(m: TdApi.Message) {
        if (m.isOutgoing) return
        val media = mediaOf(m.content, ::latest) ?: return
        autoFiles(media, auto(), wifi()).forEach { download(it.id, 1) }
    }

    // ---- sending

    private fun reply(to: Long) = if (to != 0L) TdApi.InputMessageReplyToMessage(to, null, 0, null) else null

    private fun caption(t: String) = TdApi.FormattedText(t.trim().take(MAX_CAPTION), emptyArray())

    /**
     * Sends [items] (files already in the private cache, see [TgOut]) to the open chat with a [caption] on the first: one message, or an album when there are more.
     * The files are deleted when the send is done, or at once when Telegram refuses it.
     */
    fun sendMedia(items: List<TgOutgoing>, caption: String, replyTo: Long = 0) {
        val id = synchronized(lock) { openId }
        if (id == 0L || items.isEmpty()) { items.forEach { TgOut.drop(it.file) }; return }
        // An album holds pictures and videos together, or files together, never both: two groups, the caption on the first.
        val groups = items.partition { it.kind != OutKind.Doc }.toList().filter { it.isNotEmpty() }
        groups.forEachIndexed { g, group ->
            val contents = group.mapIndexed { i, o -> o.content(caption(if (g == 0 && i == 0) caption else "")) }
            scope.launch {
                val r = if (contents.size == 1) call(TdApi.SendMessage(id, null, reply(replyTo), null, null, contents[0]))
                else call(TdApi.SendMessageAlbum(id, null, reply(replyTo), null, contents.toTypedArray()))
                val sent = when (r) { is TdApi.Message -> listOf(r); is TdApi.Messages -> r.messages.orEmpty().filterNotNull(); else -> emptyList() }
                if (sent.isEmpty()) { fail(r); group.forEach { TgOut.drop(it.file) } }
                else synchronized(lock) { sent.forEachIndexed { i, m -> group.getOrNull(i)?.let { temps[m.id] = it.file } } }
            }
        }
    }

    /** A voice message recorded in the private cache ([seconds] long, OGG with Opus). */
    fun sendVoice(file: java.io.File, seconds: Int) {
        val id = synchronized(lock) { openId }
        if (id == 0L) { TgOut.drop(file); return }
        scope.launch {
            val r = call(TdApi.SendMessage(id, null, null, null, null, TdApi.InputMessageVoiceNote(TdApi.InputVoiceNote(TdApi.InputFileLocal(file.path), seconds, ByteArray(0)), caption(""), null)))
            if (r is TdApi.Message) synchronized(lock) { temps[r.id] = file } else { fail(r); TgOut.drop(file) }
        }
    }

    fun sendLocation(lat: Double, lon: Double) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.SendMessage(id, null, null, null, null, TdApi.InputMessageLocation(TdApi.Location(lat, lon, 0.0))))
    }

    /** One of the contacts of the account, with the number Telegram gave. */
    fun sendContact(userId: Long) {
        val id = synchronized(lock) { openId }
        val u = synchronized(lock) { users[userId] } ?: return
        if (id != 0L && !u.phoneNumber.isNullOrBlank()) fire(TdApi.SendMessage(id, null, null, null, null, TdApi.InputMessageContact(TdApi.Contact(u.phoneNumber, u.firstName.orEmpty(), u.lastName.orEmpty(), "", userId))))
    }

    /** Sends again a message that failed: its file is still in the cache. */
    fun retry(messageId: Long) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.ResendMessages(id, longArrayOf(messageId), null, 0))
    }

    private fun dropTemp(messageId: Long) { temps.remove(messageId)?.let(TgOut::drop) }

    /** A vote on the poll of [messageId]: the numbers of the options (none takes the vote back). */
    fun vote(messageId: Long, options: IntArray) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.SetPollAnswer(id, messageId, options))
    }

    companion object {
        const val MAX_CAPTION = 1024
        const val PAGE_CHATS = 30
        const val PAGE_MESSAGES = 30
        const val MAX_TEXT = 4096
        const val WRITING_MS = 6000L
        const val ACTION_EVERY_MS = 5000L
    }
}
