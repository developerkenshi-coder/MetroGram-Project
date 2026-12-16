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
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi

enum class TgChatKind { Private, Group, Channel, Bot, Secret }

/** What the gallery of all media shows: both, only pictures, only videos. */
enum class TgGalleryKind { All, Photos, Videos }

/** A chat as one line of the list. [typing] is not null while someone writes (the names, empty for a private chat); [draft] is the text left unsent. */
data class TgChatRow(
    val id: Long, val title: String, val kind: TgChatKind, val preview: TgPreview, val date: Int, val unread: Int,
    val muted: Boolean, val pinned: Boolean, val draft: String?, val typing: String?, val face: TgFace? = null, val mentions: Int = 0,
    /** The chat with oneself: the Saved messages. */
    val saved: Boolean = false,
    /** The person marked it as unread by hand (a dot in place of a number). */
    val markedUnread: Boolean = false,
    /** A message request (idea 76): a stranger, not a contact, to whom nothing was written, with the offer of Telegram to report or add them; the user id of that person. */
    val request: Long = 0,
    /** Messages with a reaction not seen yet; the time after which new messages of the chat go (seconds, 0 for none). */
    val reactions: Int = 0, val autoDelete: Int = 0,
)

/** A folder of chats of the account (Telegram keeps them, so they come on every device). */
data class TgFolder(val id: Int, val name: String, /** The name of the icon Telegram gave it ("Work", "Cat"…), empty when none. */ val icon: String = "")

/** The folders in the order the account has them; [mainAt] is the place of the list of all chats among them. */
data class TgFolders(val items: List<TgFolder> = emptyList(), val mainAt: Int = 0)

/** The photo of a chat or a person: the tiny blurred [mini] first, then the small [file] when it is down. */
class TgFace(val file: TgFile, val mini: ByteArray?)

enum class TgSend { Sending, Sent, Read, Failed }

/** The message that a message answers: [who] wrote it (null when it is not at hand), and what it said. */
data class TgReply(val id: Long, val who: String?, val kind: TgKind, val text: String, /** The picture or video it answers (to show which one). */ val media: TgMedia? = null)

data class TgBubble(
    val id: Long, val date: Int, val outgoing: Boolean, val sender: String?, val kind: TgKind, val text: String, val spans: List<TgSpan>,
    val reply: TgReply?, val forwardedFrom: String?, val edited: Boolean, val send: TgSend,
    val media: TgMedia? = null, val link: TgLinkCard? = null, val albumId: Long = 0, val parts: List<TgBubble> = emptyList(),
    /** A post of a channel: how many saw it and who signed it; [replies] is the number of answers (comments) in its thread; [mentioned] is an unread mention of this account. */
    val views: Int = 0, val signature: String? = null, val reactions: List<TgReaction> = emptyList(), val replies: Int = 0, val pinned: Boolean = false, val mentioned: Boolean = false,
    /** The user who wrote it (0 when it is not a person); a photo or video hidden behind a spoiler; the time it is set to go (seconds since 1970; -1 when it waits for the other side to be online; 0 for a message already sent). */
    val senderId: Long = 0, val spoiler: Boolean = false, val scheduled: Int = 0,
    /** A picture or video to be seen once: it shows no preview and leaves when it has been seen. */
    val oneView: Boolean = false,
    /** The buttons a bot put under this message (null when none). */
    val markup: TgMarkup? = null,
    /** The caption is shown over the picture or video (the sender chose so). */
    val captionAbove: Boolean = false,
    /** Where the forwarded original came from, to open (a person's chat or a channel); null when unknown or hidden. */
    val fromTarget: TgTarget? = null,
)

/** The open conversation: [bubbles] oldest first; [atStart] when the whole history is here; [draft] the text kept for this chat when it was opened. */
data class TgConv(
    val chatId: Long, val title: String, val kind: TgChatKind, val bubbles: List<TgBubble>, val atStart: Boolean, val loading: Boolean,
    val typing: String?, val canWrite: Boolean, val draft: String, val face: TgFace? = null,
    val rights: TgRights = TgRights(), val protectedContent: Boolean = false, val pinned: TgBubble? = null, val mentions: Int = 0, val sponsored: List<TgSponsored> = emptyList(),
    val topic: TgTopic? = null, val forum: Boolean = false,
    /** For a secret chat: whether it is waiting, ready or closed; null for any other chat. */
    val secret: TgSecretState? = null,
    /** The time after which new messages disappear (a secret chat's self-destruct timer, or the auto-delete of a chat), in seconds; 0 for none. */
    val autoDelete: Int = 0,
    /** The chat is the Saved messages; some message of it waits to be sent later. */
    val saved: Boolean = false, val hasScheduled: Boolean = false,
    /** The keyboard a bot asked for in place of the one of the phone (null when none); [botId] is the bot of a private chat with one (0 otherwise). */
    val keyboard: TgMarkup? = null, val botId: Long = 0,
    /** The chat lets the person post as somebody else (a group, a channel); [sendAsChat] is the title of the chat he posts as now (null: as himself). */
    val sendAs: Boolean = false, val sendAsChat: String? = null,
    /** Messages of the chat that have a reaction not seen yet (the heart button). */
    val reactions: Int = 0,
)

/** The message of a group that is answered from the private chat with its writer: the place of the answer is [toChat]. */
class TgExternal(val toChat: Long, val chatId: Long, val messageId: Long, val who: String?, val kind: TgKind, val text: String)

/** A message of this account that has not gone yet: still [failed] or sending. */
data class TgOutItem(val chatId: Long, val title: String, val id: Long, val kind: TgKind, val text: String, val spans: List<TgSpan>, val date: Int, val failed: Boolean, val why: String?)

/** A line of the suggestions under the box: [shown] to read, [insert] to put in the text. */
data class TgSuggest(val shown: String, val insert: String)

class TgContact(val id: Long, val name: String, val phone: String = "", val face: TgFace? = null, /** When the person was last seen, in seconds (online now: the time of asking; 0: unknown, hidden). */ val seen: Long = 0)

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
    /** What the app keeps on this phone about the organization of chats (notes, labels, read later, rules): sealed, never sent. */
    val local: TgLocal = TgLocal(),
    /** What the app keeps about media on this phone: the rules of download, favorite chats, the data counter (see [TgMediaBox]). */
    val box: TgMediaBox = TgMediaBox(),
    /** The kind of network now, and whether the phone is charging (for the rules by network and the smart download). */
    private val net: () -> TgNet = { if (wifi()) TgNet.Wifi else TgNet.Mobile },
    private val charging: () -> Boolean = { false },
    /** What the app keeps about rich contents on this phone: the language of translations, the reading mode, the queue to read offline, the live locations (see [TgRich]). */
    val rich: TgRich = TgRich(),
) {
    private val lock = Any()
    private val chats = HashMap<Long, TdApi.Chat>()
    private val users = HashMap<Long, TdApi.User>()
    private val secrets = HashMap<Int, TdApi.SecretChat>()
    private val askedUsers = HashSet<Long>()
    private val writing = HashMap<Long, HashMap<Long, Long>>()
    private val files = HashMap<Int, TdApi.File>()
    private val faceIds = HashSet<Int>()
    private val temps = HashMap<Long, java.io.File>()
    private val supergroups = HashMap<Long, TdApi.Supergroup>()
    private val basicGroups = HashMap<Long, TdApi.BasicGroup>()
    private val askedGroups = HashSet<Long>()
    private var floodUntil = 0L
    private var meId = 0L

    /** The reaction of a double tap that Telegram says is the person's quick one (null: the first one offered). */
    @Volatile var defaultReaction: String? = null

    /** What Telegram says about who is told of reactions; null until it says it. */
    @Volatile var reactionNotes: TdApi.ReactionNotificationSettings? = null

    /** What Telegram suggests the person does with the account (a password, a number to check, a photo), as it says it; the ones about a paid plan are left out. */
    private val _suggested = MutableStateFlow<List<TdApi.SuggestedAction>>(emptyList())
    val suggested: StateFlow<List<TdApi.SuggestedAction>> = _suggested.asStateFlow()

    /** The choices of the account about saving pictures and videos to the gallery by themselves (kept by Telegram on the server). Null until it says. */
    @Volatile var autosave: TdApi.AutosaveSettings? = null

    /** Writes a picture or video to the gallery: the file, its name, whether it is a video. Set by whoever builds the store; null: nothing is written. */
    @Volatile var saveGallery: ((java.io.File, String, Boolean) -> Unit)? = null
    private val autosaving = HashMap<Int, Boolean>()
    private val pending = LinkedHashMap<Pair<Long, Long>, TdApi.Message>()
    private var keyboardMessage: TdApi.Message? = null
    private val liveExpected = HashMap<Pair<Long, Long>, Long>()
    private class FileInfo(val chatId: Long, val name: String, val size: Long, val keep: Boolean = true)
    private val fileInfo = HashMap<Int, FileInfo>()
    private val queue = TgQueue()
    private val seenDown = HashMap<Int, Long>()
    private val seenUp = HashMap<Int, Long>()
    private val pendingUsage = HashMap<Long, LongArray>()
    private var usageFlushed = 0L

    private val _main = MutableStateFlow<List<TgChatRow>>(emptyList())
    private val _archive = MutableStateFlow<List<TgChatRow>>(emptyList())
    val main: StateFlow<List<TgChatRow>> = _main.asStateFlow()
    val archive: StateFlow<List<TgChatRow>> = _archive.asStateFlow()

    private val _folders = MutableStateFlow(TgFolders())

    /** The folders of the account, as Telegram last said. */
    val folders: StateFlow<TgFolders> = _folders.asStateFlow()
    private val _folderUnread = MutableStateFlow<Map<Int, Int>>(emptyMap())

    /** How many chats with something unread (and not silenced) each folder holds, as Telegram counts them; the key 0 is the list of all chats. */
    val folderUnread: StateFlow<Map<Int, Int>> = _folderUnread.asStateFlow()
    private var folderOpen = 0
    private val folderDone = HashSet<Int>()
    private var folderBusy = false
    private val _folder = MutableStateFlow<List<TgChatRow>>(emptyList())

    /** The chats of the folder chosen with [selectFolder] (empty when none is). */
    val folder: StateFlow<List<TgChatRow>> = _folder.asStateFlow()
    private val ruled = HashSet<Long>()

    private val _drafts = MutableStateFlow<List<TgChatRow>>(emptyList())

    /** The chats that hold a text left unsent (Telegram keeps it as the draft), the newest first. */
    val drafts: StateFlow<List<TgChatRow>> = _drafts.asStateFlow()

    private val _outbox = MutableStateFlow<List<TgOutItem>>(emptyList())

    /** The messages of this account that are still sending or did not go, in any chat, as seen since the app opened. */
    val outbox: StateFlow<List<TgOutItem>> = _outbox.asStateFlow()

    private val _external = MutableStateFlow<TgExternal?>(null)
    val external: StateFlow<TgExternal?> = _external.asStateFlow()

    private val done = booleanArrayOf(false, false)
    private val busy = booleanArrayOf(false, false)
    private val _loads = MutableStateFlow(0)

    /** Goes up each time a page of chats came: a list that still shows its end asks for the next page. */
    val loads: StateFlow<Int> = _loads.asStateFlow()

    private val _notice = MutableStateFlow<TgError?>(null)

    /** The last thing that went wrong, for a line on the page; [clearNotice] takes it away. */
    val notice: StateFlow<TgError?> = _notice.asStateFlow()
    fun clearNotice() { _notice.value = null }

    /** Shows [e] as the notice of the page (for what a tool outside the store could not do). */
    fun setNotice(e: TgError) { _notice.value = e }

    private val _contacts = MutableStateFlow<List<TgContact>?>(null)
    val contacts: StateFlow<List<TgContact>?> = _contacts.asStateFlow()

    private var openId = 0L
    private var openTopic: TgTopic? = null
    private var pinnedMessage: TdApi.Message? = null
    private var sponsored: List<TdApi.SponsoredMessage> = emptyList()
    private val sponsoredSeen = HashSet<Long>()
    private val msgs = TreeMap<Long, TdApi.Message>()
    private var atStart = false
    private var loadingOlder = false
    private var draftOpened = ""
    private val viewed = HashSet<Long>()
    private val viewedReactions = HashSet<Long>()
    private var lastAction = 0L
    private val _conv = MutableStateFlow<TgConv?>(null)
    val conv: StateFlow<TgConv?> = _conv.asStateFlow()

    private fun fail(r: TdApi.Object, where: String = ""): Boolean {
        if (r is TdApi.Error) {
            val e = TgErrors.of(r, where)
            if (e is TgError.FloodWait && e.seconds > 0) floodUntil = now() + e.seconds * 1000L
            _notice.value = e
            return true
        }
        return false
    }

    /** Seconds still to wait because Telegram said "too many requests" (0: none). Nothing that writes is sent before this is over. */
    fun floodLeft(): Int = ((floodUntil - now() + 999) / 1000).toInt().coerceAtLeast(0)

    /** True while the wait that Telegram asked for runs: the notice then says how long. */
    private fun waiting(): Boolean {
        val left = floodLeft()
        if (left > 0) _notice.value = TgError.FloodWait(left)
        return left > 0
    }

    private fun statusOf(c: TdApi.Chat?): TdApi.ChatMemberStatus? = when (val t = c?.type) {
        is TdApi.ChatTypeSupergroup -> supergroups[t.supergroupId]?.status
        is TdApi.ChatTypeBasicGroup -> basicGroups[t.basicGroupId]?.status
        else -> null
    }

    private fun ensureGroup(c: TdApi.Chat?) {
        val t = c?.type
        val key = when (t) { is TdApi.ChatTypeSupergroup -> t.supergroupId; is TdApi.ChatTypeBasicGroup -> -t.basicGroupId; else -> return }
        if (askedGroups.contains(key) && (key > 0 && supergroups.containsKey(key) || key < 0 && basicGroups.containsKey(-key)) || !askedGroups.add(key)) return
        scope.launch {
            val r = if (key > 0) call(TdApi.GetSupergroup(key)) else call(TdApi.GetBasicGroup(-key))
            synchronized(lock) {
                if (r is TdApi.Supergroup) supergroups[r.id] = r else if (r is TdApi.BasicGroup) basicGroups[r.id] = r
                publish()
            }
        }
    }

    private fun isForum(c: TdApi.Chat?): Boolean = (c?.type as? TdApi.ChatTypeSupergroup)?.let { supergroups[it.supergroupId]?.isForum } == true

    /** A chat that is a forum opens on its list of topics. */
    fun isForum(chatId: Long): Boolean = synchronized(lock) { isForum(chats[chatId]) }

    /** Has the client told about this chat yet? */
    fun knows(chatId: Long): Boolean = synchronized(lock) { chats.containsKey(chatId) }

    // ---- what TgInfo and the screens need to look up

    internal fun chatOf(id: Long): TdApi.Chat? = synchronized(lock) { chats[id] }

    /** The chat on the screen (0 for none): its notifications are not shown. */
    internal fun openChatId(): Long = synchronized(lock) { openId }
    internal fun meId(): Long = synchronized(lock) { meId }
    internal fun userOf(id: Long): TdApi.User? = synchronized(lock) { users[id] }
    internal fun nameOf(id: Long): String = synchronized(lock) { userName(users[id]) }
    internal fun faceOf(u: TdApi.User?): TgFace? = synchronized(lock) { face(u?.profilePhoto) }
    internal suspend fun callTd(f: TdApi.Function<*>): TdApi.Object = call(f)

    /** The face of a photo of a profile: the size nearest to 320 pixels, followed so that its file comes down. */
    internal fun faceOfPhoto(p: TdApi.ChatPhoto?): TgFace? = synchronized(lock) {
        p?.sizes?.minByOrNull { kotlin.math.abs(it.width - 320) }?.photo?.let { f -> faceIds.add(f.id); latest(f)?.let { TgFace(it, p.minithumbnail?.data) } }
    }
    internal fun failed(r: TdApi.Object): Boolean = fail(r)
    internal fun supergroupOf(id: Long): TdApi.Supergroup? = synchronized(lock) { supergroups[id] }
    internal fun basicGroupOf(id: Long): TdApi.BasicGroup? = synchronized(lock) { basicGroups[id] }
    internal fun rightsIn(chatId: Long): TgRights = synchronized(lock) {
        val c = chats[chatId]
        rightsOf(c, statusOf(c), c?.let(::kindOf) == TgChatKind.Channel, c?.let(::kindOf) == TgChatKind.Group)
    }
    internal fun knowChat(c: TdApi.Chat) = remember(c)
    internal fun knowUser(u: TdApi.User) { synchronized(lock) { users[u.id] = u } }
    internal fun knowGroups(sg: TdApi.Supergroup?, bg: TdApi.BasicGroup?) { synchronized(lock) { sg?.let { supergroups[it.id] = it }; bg?.let { basicGroups[it.id] = it }; publish() } }

    /** The chats [ids] as lines (asked of Telegram when the phone does not know them). */
    internal suspend fun chatRows(ids: LongArray?): List<TgChatRow> = chatsOf(ids)

    /** [messages] as bubbles of the chat [chatId], with no memory of them kept. */
    internal fun bubblesOf(messages: List<TdApi.Message>, chatId: Long): List<TgBubble> = synchronized(lock) { val c = chats[chatId]; messages.map { bubble(it, c) } }

    // ---- the list of chats

    /** The account is ready: the first pages of the chats and of the archive. */
    fun start() {
        loadMore(false); loadMore(true)
        scope.launch { (call(TdApi.GetMe()) as? TdApi.User)?.let { u -> synchronized(lock) { meId = u.id; users[u.id] = u; publish() } } }
        scope.launch { (call(TdApi.GetAutosaveSettings()) as? TdApi.AutosaveSettings)?.let { autosave = it } }
    }

    private fun suggestible(a: TdApi.SuggestedAction) = a is TdApi.SuggestedActionCheckPassword || a is TdApi.SuggestedActionCheckPhoneNumber || a is TdApi.SuggestedActionSetPassword ||
        a is TdApi.SuggestedActionEnableArchiveAndMuteNewChats || a is TdApi.SuggestedActionSetBirthdate || a is TdApi.SuggestedActionSetProfilePhoto || a is TdApi.SuggestedActionSetLoginEmailAddress

    private fun isSaved(c: TdApi.Chat?) = meId != 0L && (c?.type as? TdApi.ChatTypePrivate)?.userId == meId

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

    /** Nothing leaves a chat with protected content, and nothing leaves a secret chat at all: no copy, no forward, no save. */
    private fun protectedOf(c: TdApi.Chat?) = c?.hasProtectedContent == true || c?.type is TdApi.ChatTypeSecret

    /** The secret chat behind [c], as TDLib last said it, or null. */
    internal fun secretOf(c: TdApi.Chat): TdApi.SecretChat? = (c.type as? TdApi.ChatTypeSecret)?.let { synchronized(lock) { secrets[it.secretChatId] } }

    internal fun knowSecret(s: TdApi.SecretChat) { synchronized(lock) { secrets[s.id] = s }; publish() }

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

    /**
     * What the screens write for a service message (somebody joined, changed the name, pinned a message…): the code of what happened and the names, turned into a line by
     * whoever sets this (the words are in the resources of the app). Until it is set the code and the names are shown as they are.
     */
    @Volatile var serviceText: (String, List<String>) -> String = { code, args -> (listOf(code) + args).joinToString(" ") }

    private fun userNames(ids: LongArray?): String = (ids ?: LongArray(0)).joinToString(", ") { id -> senderName(TdApi.MessageSenderUser(id)).orEmpty() }.ifBlank { "…" }

    /** The line of a service message, or null when [m] is not one that has a line. Called with the lock held. */
    private fun serviceLine(m: TdApi.Message): String? {
        val who = senderName(m.senderId).orEmpty().ifBlank { "…" }
        fun line(code: String, vararg a: String) = serviceText(code, listOf(*a))
        return when (val c = m.content) {
            is TdApi.MessageContactRegistered -> line("registered", who)
            is TdApi.MessageBasicGroupChatCreate -> line("created", who, c.title.orEmpty())
            is TdApi.MessageSupergroupChatCreate -> line("created", who, c.title.orEmpty())
            is TdApi.MessageChatChangeTitle -> line("title", who, c.title.orEmpty())
            is TdApi.MessageChatAddMembers -> if ((c.memberUserIds ?: LongArray(0)).singleOrNull() == (m.senderId as? TdApi.MessageSenderUser)?.userId) line("joined", who) else line("added", who, userNames(c.memberUserIds))
            is TdApi.MessageChatJoinByLink -> line("joined_link", who)
            is TdApi.MessageChatJoinByRequest -> line("joined_request", who)
            is TdApi.MessageChatDeleteMember -> if (c.userId == (m.senderId as? TdApi.MessageSenderUser)?.userId) line("left", who) else line("removed", who, userNames(longArrayOf(c.userId)))
            is TdApi.MessagePinMessage -> line("pinned", who)
            is TdApi.MessageChatChangePhoto -> line("photo", who)
            is TdApi.MessageChatDeletePhoto -> line("photo_del", who)
            is TdApi.MessageScreenshotTaken -> line("screenshot", who)
            is TdApi.MessageChatSetMessageAutoDeleteTime -> line(if (c.messageAutoDeleteTime > 0) "autodel_on" else "autodel_off", who)
            is TdApi.MessageVideoChatStarted -> line("vc_start")
            is TdApi.MessageVideoChatEnded -> line("vc_end")
            is TdApi.MessageChatUpgradeTo, is TdApi.MessageChatUpgradeFrom -> line("upgrade")
            is TdApi.MessageCustomServiceAction -> c.text.orEmpty()
            is TdApi.MessageForumTopicCreated -> line("topic_new", who, c.name.orEmpty())
            is TdApi.MessageForumTopicEdited -> line("topic_edit", who)
            is TdApi.MessageForumTopicIsClosedToggled -> line(if (c.isClosed) "topic_closed" else "topic_open", who)
            is TdApi.MessageForumTopicIsHiddenToggled -> line(if (c.isHidden) "topic_hidden" else "topic_shown", who)
            is TdApi.MessageChatSetTheme -> line("theme", who)
            is TdApi.MessageChatSetBackground -> line("background", who)
            is TdApi.MessageChatHasProtectedContentToggled -> line(if (c.newHasProtectedContent) "protect_on" else "protect_off", who)
            is TdApi.MessageChatShared, is TdApi.MessageUsersShared -> line("shared", who)
            is TdApi.MessageBotWriteAccessAllowed -> line("bot_write", who)
            is TdApi.MessageWebAppDataSent, is TdApi.MessageWebAppDataReceived -> line("webapp_data")
            is TdApi.MessagePollOptionAdded, is TdApi.MessagePollOptionDeleted -> line("poll_option", who)
            is TdApi.MessageVideoChatScheduled -> line("vc_sched")
            is TdApi.MessageInviteVideoChatParticipants -> line("vc_invite", who)
            is TdApi.MessageChatOwnerChanged, is TdApi.MessageChatOwnerLeft -> line("owner")
            is TdApi.MessageChatBoost -> line("boost", who)
            is TdApi.MessageExpiredPhoto, is TdApi.MessageExpiredVideo, is TdApi.MessageExpiredVideoNote, is TdApi.MessageExpiredVoiceNote -> line("expired")
            is TdApi.MessageInvoice -> line("invoice", c.productInfo?.title.orEmpty())
            is TdApi.MessageStory -> line("story")
            is TdApi.MessagePaidMedia -> line("paid")
            is TdApi.MessageGift, is TdApi.MessageUpgradedGift, is TdApi.MessageGiftedPremium, is TdApi.MessageGiftedStars, is TdApi.MessageGiftedGrams, is TdApi.MessagePremiumGiftCode -> line("gift")
            is TdApi.MessageGiveaway, is TdApi.MessageGiveawayCreated, is TdApi.MessageGiveawayCompleted, is TdApi.MessageGiveawayWinners, is TdApi.MessageGiveawayPrizeStars -> line("giveaway")
            is TdApi.MessageGroupCall -> line("vc_start")
            else -> line("unsupported")
        }
    }

    private fun previewMsg(m: TdApi.Message?): TgPreview {
        val p = previewOf(m?.content)
        return if (m != null && p.kind == TgKind.Service) TgPreview(TgKind.Service, serviceLine(m).orEmpty()) else p
    }

    private fun row(c: TdApi.Chat, list: TdApi.ChatList): TgChatRow {
        val n = c.notificationSettings
        val draft = (c.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text?.takeIf { it.isNotBlank() }
        return TgChatRow(
            c.id, c.title.orEmpty(), kindOf(c), previewMsg(c.lastMessage), c.lastMessage?.date ?: 0, c.unreadCount,
            n != null && !n.useDefaultMuteFor && n.muteFor > 0, position(c, list)?.isPinned == true, draft, writingNames(c.id), face(c.photo), c.unreadMentionCount, isSaved(c), c.isMarkedAsUnread,
            requestOf(c), c.unreadReactionCount, c.messageAutoDeleteTime,
        )
    }

    /** The user id of a stranger who wrote first (the bar of Telegram offers to report, block or add them, which it stops doing once the person writes back), or 0. Verified accounts, bots and the service are never requests. */
    private fun requestOf(c: TdApi.Chat): Long {
        val id = (c.type as? TdApi.ChatTypePrivate)?.userId ?: return 0
        if (id == meId || id == TgScam.SERVICE_ID || id in local.data.value.accepted || c.lastMessage?.isOutgoing == true) return 0
        val u = users[id] ?: return 0
        if (u.isContact || u.type !is TdApi.UserTypeRegular || u.isSupport || u.verificationStatus?.isVerified == true) return 0
        val bar = c.actionBar
        return if (bar is TdApi.ChatActionBarReportSpam || bar is TdApi.ChatActionBarReportAddBlock || bar is TdApi.ChatActionBarAddContact) id else 0
    }

    /** The person let this stranger be: the chat leaves the box of requests and goes back in the list, for good. */
    fun acceptRequest(userId: Long) { local.accept(userId); synchronized(lock) { publish() } }

    /**
     * The last [limit] messages of [chatId], oldest first, without opening the chat: nothing is marked as read and nothing is said to the other side (idea 70). The chat stays closed here,
     * so the list is not kept: it is only returned.
     */
    suspend fun peek(chatId: Long, limit: Int = 12): List<TgBubble> {
        val r = call(TdApi.GetChatHistory(chatId, 0, 0, limit, false)) as? TdApi.Messages ?: return emptyList()
        return bubblesOf(r.messages.orEmpty().filterNotNull().reversed(), chatId)
    }

    private fun latest(f: TdApi.File?): TgFile? = f?.let { fileOf(files[it.id] ?: it) }

    private fun face(p: TdApi.ChatPhotoInfo?): TgFace? = p?.small?.let { s -> faceIds.add(s.id); latest(s)?.let { TgFace(it, p.minithumbnail?.data) } }

    private fun face(p: TdApi.ProfilePhoto?): TgFace? = p?.small?.let { s -> faceIds.add(s.id); latest(s)?.let { TgFace(it, p.minithumbnail?.data) } }

    private fun rows(list: TdApi.ChatList): List<TgChatRow> =
        chats.values.mapNotNull { c -> position(c, list)?.let { c to it.order } }.sortedWith(compareByDescending<Pair<TdApi.Chat, Long>> { it.second }.thenByDescending { it.first.id }).map { row(it.first, list) }

    private fun publish() {
        _main.value = rows(TdApi.ChatListMain())
        _archive.value = rows(TdApi.ChatListArchive())
        _drafts.value = (_main.value + _archive.value).filter { it.draft != null }
        _folder.value = if (folderOpen != 0) rows(TdApi.ChatListFolder(folderOpen)) else emptyList()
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
            is TdApi.UpdateNewChat -> { chats[u.chat.id] = u.chat; (u.chat.type as? TdApi.ChatTypePrivate)?.let { ensureUser(it.userId) }; publish(); ruleFor(u.chat) }
            is TdApi.UpdateChatTitle -> chat(u.chatId)?.let { it.title = u.title; publish() }
            is TdApi.UpdateChatLastMessage -> chat(u.chatId)?.let { it.lastMessage = u.lastMessage; it.positions = u.positions; publish() }
            is TdApi.UpdateChatPosition -> chat(u.chatId)?.let { c ->
                c.positions = c.positions.orEmpty().filter { !sameList(it.list, u.position.list) }.let { if (u.position.order != 0L) it + u.position else it }.toTypedArray()
                publish()
            }
            is TdApi.UpdateChatReadInbox -> chat(u.chatId)?.let { it.lastReadInboxMessageId = u.lastReadInboxMessageId; it.unreadCount = u.unreadCount; publish() }
            is TdApi.UpdateChatReadOutbox -> chat(u.chatId)?.let { it.lastReadOutboxMessageId = u.lastReadOutboxMessageId; publish() }
            is TdApi.UpdateChatActionBar -> chat(u.chatId)?.let { it.actionBar = u.actionBar; publish() }
            is TdApi.UpdateChatNotificationSettings -> chat(u.chatId)?.let { it.notificationSettings = u.notificationSettings; publish(); ruleFor(it) }
            is TdApi.UpdateChatIsMarkedAsUnread -> chat(u.chatId)?.let { it.isMarkedAsUnread = u.isMarkedAsUnread; publish() }
            is TdApi.UpdateUnreadChatCount -> when (val l = u.chatList) {
                is TdApi.ChatListMain -> _folderUnread.value = _folderUnread.value + (0 to (u.unreadUnmutedCount + u.markedAsUnreadUnmutedCount))
                is TdApi.ChatListFolder -> _folderUnread.value = _folderUnread.value + (l.chatFolderId to (u.unreadUnmutedCount + u.markedAsUnreadUnmutedCount))
                else -> Unit
            }
            is TdApi.UpdateChatFolders -> {
                _folders.value = TgFolders(u.chatFolders.orEmpty().map { TgFolder(it.id, it.name?.text?.text.orEmpty(), it.icon?.name.orEmpty()) }, u.mainChatListPosition)
                if (folderOpen != 0 && _folders.value.items.none { it.id == folderOpen }) { folderOpen = 0; publish() }
            }
            is TdApi.UpdateChatDraftMessage -> chat(u.chatId)?.let { it.draftMessage = u.draftMessage; if (u.positions != null) it.positions = u.positions; publish() }
            is TdApi.UpdateUser -> { users[u.user.id] = u.user; publish(); if (local.data.value.archiveRule && !u.user.isContact) chats.values.filter { (it.type as? TdApi.ChatTypePrivate)?.userId == u.user.id }.forEach(::ruleFor) }
            is TdApi.UpdateSupergroup -> { supergroups[u.supergroup.id] = u.supergroup; publish() }
            is TdApi.UpdateBasicGroup -> { basicGroups[u.basicGroup.id] = u.basicGroup; publish() }
            is TdApi.UpdateChatPermissions -> chat(u.chatId)?.let { it.permissions = u.permissions; publish() }
            is TdApi.UpdateSecretChat -> { secrets[u.secretChat.id] = u.secretChat; publish() }
            is TdApi.UpdateChatMessageAutoDeleteTime -> chat(u.chatId)?.let { it.messageAutoDeleteTime = u.messageAutoDeleteTime; publish() }
            is TdApi.UpdateChatMessageSender -> chat(u.chatId)?.let { it.messageSenderId = u.messageSenderId; publish() }
            is TdApi.UpdateChatHasProtectedContent -> chat(u.chatId)?.let { it.hasProtectedContent = u.hasProtectedContent; publish() }
            is TdApi.UpdateChatUnreadMentionCount -> chat(u.chatId)?.let { it.unreadMentionCount = u.unreadMentionCount; publish() }
            is TdApi.UpdateMessageMentionRead -> { chat(u.chatId)?.let { it.unreadMentionCount = u.unreadMentionCount }; if (u.chatId == openId) msgs[u.messageId]?.containsUnreadMention = false; publish() }
            is TdApi.UpdateMessageUnreadReactions -> {
                chat(u.chatId)?.let { it.unreadReactionCount = u.unreadReactionCount }
                if (u.chatId == openId) msgs[u.messageId]?.let { it.unreadReactions = u.unreadReactions }
                // A reaction that comes after the message was seen has to be seen again.
                viewedReactions.remove(u.messageId)
                publish()
            }
            is TdApi.UpdateChatUnreadReactionCount -> chat(u.chatId)?.let { it.unreadReactionCount = u.unreadReactionCount; publish() }
            is TdApi.UpdateReactionNotificationSettings -> reactionNotes = u.notificationSettings
            is TdApi.UpdateSuggestedActions -> _suggested.value = (_suggested.value.filter { a -> u.removedActions.orEmpty().none { r -> r.javaClass == a.javaClass && (r as? TdApi.SuggestedActionCustom)?.name == (a as? TdApi.SuggestedActionCustom)?.name } } + u.addedActions.orEmpty()).filter(::suggestible)
            is TdApi.UpdateAutosaveSettings -> autosave?.let { a -> when (val sc = u.scope) {
                is TdApi.AutosaveSettingsScopePrivateChats -> a.privateChatSettings = u.settings
                is TdApi.AutosaveSettingsScopeGroupChats -> a.groupSettings = u.settings
                is TdApi.AutosaveSettingsScopeChannelChats -> a.channelSettings = u.settings
                is TdApi.AutosaveSettingsScopeChat -> a.exceptions = a.exceptions.orEmpty().filter { it.chatId != sc.chatId }.plus(TdApi.AutosaveSettingsException(sc.chatId, u.settings)).toTypedArray()
                else -> Unit
            } }
            is TdApi.UpdateDefaultReactionType -> (u.reactionType as? TdApi.ReactionTypeEmoji)?.let { defaultReaction = it.emoji }
            is TdApi.UpdateChatReplyMarkup -> chat(u.chatId)?.let {
                it.replyMarkupMessageId = u.replyMarkupMessage?.id ?: 0L
                if (u.chatId == openId) keyboardMessage = u.replyMarkupMessage
                publishConv()
            }
            is TdApi.UpdateChatHasScheduledMessages -> chat(u.chatId)?.let { it.hasScheduledMessages = u.hasScheduledMessages; publishConv() }
            is TdApi.UpdateChatAvailableReactions -> chat(u.chatId)?.let { it.availableReactions = u.availableReactions }
            is TdApi.UpdateMessageInteractionInfo -> if (u.chatId == openId) msgs[u.messageId]?.let { it.interactionInfo = u.interactionInfo; publishConv() }
            is TdApi.UpdateMessageIsPinned -> if (u.chatId == openId) { msgs[u.messageId]?.isPinned = u.isPinned; scope.launch { loadPinned() }; publishConv() }
            is TdApi.UpdateFile -> { files[u.file.id] = u.file; maybeKeep(u.file); countFile(u.file); fileDone(u.file); if (u.file.id in galleryFiles) _galleryTick.value++; if (u.file.id in faceIds) publish() else if (openId != 0L && progressWorthDrawing(u.file)) publishConv() }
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
            // A message that waits for its time is not part of the history: it is in the list of the scheduled ones.
            is TdApi.UpdateNewMessage -> {
                track(u.message)
                if (u.message.chatId == openId && inTopic(u.message) && u.message.schedulingState == null) { msgs[u.message.id] = u.message; autoFetch(u.message); publishConv() }
                // A chat that is not open gets its files by the rules of the person too (as the real Telegram does), not only when it is opened.
                else if (u.message.chatId != openId && u.message.schedulingState == null) autoFetch(u.message)
            }
            is TdApi.UpdateMessageContentOpened -> if (u.chatId == openId) msgs[u.messageId]?.let { (it.content as? TdApi.MessageVoiceNote)?.isListened = true; publishConv() }
            is TdApi.UpdateMessageContent -> if (u.chatId == openId) msgs[u.messageId]?.let { it.content = u.newContent; publishConv() }
            is TdApi.UpdateMessageEdited -> if (u.chatId == openId) msgs[u.messageId]?.let { it.editDate = u.editDate; publishConv() }
            is TdApi.UpdateDeleteMessages -> {
                if (u.isPermanent && u.messageIds.count { pending.remove(u.chatId to it) != null } > 0) publishOutbox()
                if (u.chatId == openId && u.isPermanent) { u.messageIds.forEach { msgs.remove(it) }; publishConv() }
            }
            is TdApi.UpdateMessageSendSucceeded -> {
                dropTemp(u.oldMessageId)
                liveExpected.remove(u.message.chatId to u.oldMessageId)?.let { until -> rich.startLive(TgLiveShare(u.message.chatId, u.message.id, until, chats[u.message.chatId]?.title.orEmpty())) }
                if (pending.remove(u.message.chatId to u.oldMessageId) != null) publishOutbox()
                if (u.message.chatId == openId) { msgs.remove(u.oldMessageId); msgs[u.message.id] = u.message; publishConv() }
            }
            is TdApi.UpdateMessageSendFailed -> {
                if (u.message.sendingState !is TdApi.MessageSendingStateFailed) u.message.sendingState = TdApi.MessageSendingStateFailed(u.error, false, false, false, false, 0, 0.0)
                pending.remove(u.message.chatId to u.oldMessageId)
                track(u.message)
                if (u.message.chatId == openId) { msgs.remove(u.oldMessageId); msgs[u.message.id] = u.message; publishConv() }
            }
        }
    }

    // ---- folders, marks, the archive and its rule

    /** Shows the folder [id] (0 for the list of all chats): its first page of chats is asked for. */
    fun selectFolder(id: Int) {
        synchronized(lock) { folderOpen = id; publish() }
        loadFolder()
    }

    /** The next page of the open folder; asked again each time the end of the list is on the screen, like the other lists. */
    fun loadFolder() {
        val id: Int
        val before: Int
        synchronized(lock) {
            id = folderOpen
            if (id == 0 || id in folderDone || folderBusy) return
            folderBusy = true
            before = chats.values.count { position(it, TdApi.ChatListFolder(id)) != null }
        }
        scope.launch {
            val r = call(TdApi.LoadChats(TdApi.ChatListFolder(id), PAGE_CHATS))
            synchronized(lock) {
                folderBusy = false
                if (r is TdApi.Error && r.code == 404 || r is TdApi.Ok && chats.values.count { position(it, TdApi.ChatListFolder(id)) != null } == before) folderDone += id
            }
            _loads.value++
        }
    }

    /** Folders in a new order ([ids] without the list of all chats, which sits at [mainAt]); Telegram sends the new order back as an update. */
    fun reorderFolders(ids: List<Int>, mainAt: Int) { fire(TdApi.ReorderChatFolders(ids.toIntArray(), mainAt.coerceIn(0, ids.size))) }

    /** The archive rule for one chat: a private chat with someone who is not a contact, silenced, in the main list, not pinned, not taken out of the archive by hand, goes to the archive. */
    private fun ruleFor(c: TdApi.Chat) {
        if (!local.data.value.archiveRule || c.id in ruled) return
        val user = (c.type as? TdApi.ChatTypePrivate)?.let { users[it.userId] } ?: return
        val n = c.notificationSettings
        val inMain = c.positions?.firstOrNull { it.list is TdApi.ChatListMain && it.order != 0L }
        if (TgArchive.wants(user.isContact, user.type is TdApi.UserTypeRegular, n != null && !n.useDefaultMuteFor && n.muteFor > 0, inMain != null, inMain?.isPinned == true, isSaved(c), c.id in local.data.value.exempt)) {
            ruled += c.id
            scope.launch { call(TdApi.AddChatToList(c.id, TdApi.ChatListArchive())) }
        }
    }

    /** The rule is looked at again for every chat (the person turned it on). */
    fun applyArchiveRule() { synchronized(lock) { ruled.clear(); chats.values.toList().forEach(::ruleFor) } }

    /** Archives or brings back a chat by hand; bringing back also tells the rule to leave this chat alone. */
    fun archive(chatId: Long, on: Boolean) {
        local.exempt(chatId, !on)
        synchronized(lock) { if (on) ruled += chatId else ruled -= chatId }
        fire(TdApi.AddChatToList(chatId, if (on) TdApi.ChatListArchive() else TdApi.ChatListMain()))
    }

    /** Marks a chat read (every message, with the same read receipt as opening it would give) or unread by hand. A person asks for either: nothing here marks by itself. */
    fun markRead(chatId: Long) {
        val last: Long
        synchronized(lock) { last = chats[chatId]?.lastMessage?.id ?: 0L }
        scope.launch {
            if (last != 0L) fail(call(TdApi.ViewMessages(chatId, longArrayOf(last), null, true)))
            fail(call(TdApi.ToggleChatIsMarkedAsUnread(chatId, false)))
        }
    }

    /** Marks every chat of the archive as read (the ones that are loaded here), one by one as [markRead] does. */
    fun markArchiveRead() { _archive.value.filter { it.unread > 0 || it.markedUnread }.forEach { markRead(it.id) } }

    fun markUnread(chatId: Long) { fire(TdApi.ToggleChatIsMarkedAsUnread(chatId, true)) }

    /** Pins a chat to the top of the list it is in (the list [archive] or main), or takes it off. */
    fun pinChat(chatId: Long, on: Boolean, inArchive: Boolean = false) {
        val list = if (inArchive) TdApi.ChatListArchive() else TdApi.ChatListMain()
        if (!on) { fire(TdApi.ToggleChatIsPinned(list, chatId, false)); return }
        if (waiting()) return
        scope.launch {
            // Telegram allows only so many pinned chats: the number is told before the call, in words, instead of its error.
            val max = (call(TdApi.GetOption(if (inArchive) "pinned_archived_chat_count_max" else "pinned_chat_count_max")) as? TdApi.OptionValueInteger)?.value?.toInt() ?: 0
            val pinned = synchronized(lock) { chats.values.count { c -> c.id != chatId && position(c, list)?.isPinned == true } }
            if (max > 0 && pinned >= max) _notice.value = TgError.PinLimit(max) else fail(call(TdApi.ToggleChatIsPinned(list, chatId, true)), "ToggleChatIsPinned")
        }
    }

    /** Silences a chat for [seconds] (0 to hear it again). */
    fun mute(chatId: Long, seconds: Int) { synchronized(lock) { chats[chatId]?.notificationSettings }.let { old -> fire(TdApi.SetChatNotificationSettings(chatId, muted(old, seconds))) } }

    /** The link of a message (a public name or a private link of a channel or a group), or null when Telegram gives none. */
    suspend fun messageLink(chatId: Long, messageId: Long, inThread: Boolean = false, seconds: Int = 0): String? =
        (call(TdApi.GetMessageLink(chatId, messageId, seconds, 0, "", false, inThread)).also(::fail) as? TdApi.MessageLink)?.link?.takeIf { it.isNotBlank() }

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
        val r = call(TdApi.SearchChatMessages(id, topic(), q, null, 0, 0, 50, null)) as? TdApi.FoundChatMessages ?: return emptyList()
        return synchronized(lock) { r.messages.orEmpty().filterNotNull().map { bubble(it, chats[id]) } }
    }

    // ---- contacts

    suspend fun loadContacts() {
        val ids = (call(TdApi.GetContacts()) as? TdApi.Users)?.userIds ?: return
        val found = coroutineScope {
            ids.map { id -> async { synchronized(lock) { users[id] } ?: call(TdApi.GetUser(id)) as? TdApi.User } }.awaitAll().filterNotNull()
        }
        synchronized(lock) { found.forEach { users[it.id] = it } }
        _contacts.value = synchronized(lock) { found.map { TgContact(it.id, userName(it).ifBlank { it.usernames?.editableUsername.orEmpty() }, it.phoneNumber.orEmpty(), face(it.profilePhoto), seenOf(it.status, now() / 1000)) } }.sortedBy { it.name.lowercase() }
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

    fun open(chatId: Long, topic: TgTopic? = null) {
        synchronized(lock) {
            if (openId == chatId && openTopic == topic) return
            // An answer left for another chat does not wait for ever.
            _external.value?.let { if (it.toChat != chatId && it.chatId != chatId) _external.value = null }
            closeLocked()
            openId = chatId
            openTopic = topic
            atStart = false
            loadingOlder = false
            draftOpened = if (topic == null) (chats[chatId]?.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty() else ""
            ensureGroup(chats[chatId])
            publishConv()
        }
        scope.launch { call(TdApi.OpenChat(chatId)); loadOlder(); if (topic == null) { loadPinned(); loadSponsored() } }
    }

    /** Is [m] in the topic or the thread that is open (every message when none is)? */
    private fun inTopic(m: TdApi.Message): Boolean = when (val t = openTopic) {
        null -> true
        is TgTopic.Thread -> (m.topicId as? TdApi.MessageTopicThread)?.messageThreadId == t.id || m.id == t.id
        is TgTopic.Forum -> (m.topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() == t.id
    }

    private fun topic(): TdApi.MessageTopic? = synchronized(lock) { topicOf() }

    private fun topicOf(): TdApi.MessageTopic? = when (val t = openTopic) {
        null -> null
        is TgTopic.Thread -> TdApi.MessageTopicThread(t.id)
        is TgTopic.Forum -> TdApi.MessageTopicForum(t.id.toInt())
    }

    private fun closeLocked() {
        val id = openId
        if (id == 0L) return
        openId = 0
        openTopic = null
        pinnedMessage = null
        sponsored = emptyList()
        sponsoredSeen.clear()
        msgs.clear()
        viewed.clear()
        viewedReactions.clear()
        _conv.value = null
        scope.launch { call(TdApi.CloseChat(id)) }
    }

    /** The screen of the conversation is gone: the messages leave the memory too. */
    fun close() { synchronized(lock) { closeLocked(); flushUsageLocked() } }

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
            // TDLib may answer with fewer messages than asked (and an empty answer at first) while more exist: the request is repeated, and only a repeated answer
            // with nothing older ends the history. A first answer that does not reach the last message of the chat is partial too: it is not kept, so the list never starts in the past.
            var got = 0
            var dry = 0
            var gaps = 0
            var rounds = 0
            while (got < PAGE_MESSAGES && dry < 2 && rounds++ < MAX_ROUNDS) {
                val (t, from) = synchronized(lock) { if (openId != id) return@launch; openTopic to (if (msgs.isEmpty()) 0L else msgs.firstKey()) }
                val raw = when (t) {
                    null -> call(TdApi.GetChatHistory(id, from, 0, PAGE_MESSAGES, false))
                    is TgTopic.Thread -> call(TdApi.GetMessageThreadHistory(id, t.id, from, 0, PAGE_MESSAGES))
                    is TgTopic.Forum -> call(TdApi.SearchChatMessages(id, TdApi.MessageTopicForum(t.id.toInt()), "", null, from, 0, PAGE_MESSAGES, TdApi.SearchMessagesFilterEmpty()))
                }
                val r = if (raw is TdApi.FoundChatMessages) TdApi.Messages(raw.messages.size, raw.messages) else raw
                synchronized(lock) {
                    if (openId != id || openTopic != t) return@launch
                    if (r !is TdApi.Messages) { loadingOlder = false; fail(r); publishConv(); return@launch }
                    val list = r.messages.orEmpty().filterNotNull().filter { it.chatId == id }
                    val last = if (t == null && from == 0L) chats[id]?.lastMessage?.id ?: 0L else 0L
                    if (list.isNotEmpty() && list.none { it.id >= last } && gaps++ < 2) return@synchronized
                    val before = msgs.size
                    list.forEach { msgs[it.id] = it; autoFetch(it); track(it) }
                    val added = msgs.size - before
                    if (added == 0) dry++ else { dry = 0; got += added }
                }
            }
            synchronized(lock) {
                if (openId == id) {
                    loadingOlder = false
                    if (dry >= 2) atStart = true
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
        val rights = rightsOf(c, statusOf(c), kind == TgChatKind.Channel, kind == TgChatKind.Group)
        val secret = c?.let(::secretOf)?.let { secretStateOf(it) }
        _conv.value = TgConv(
            id, c?.title.orEmpty(), kind, groupAlbums(msgs.values.map { bubble(it, c) }), atStart, loadingOlder, writingNames(id),
            rights.canWrite && secret != TgSecretState.Closed, draftOpened, face(c?.photo), rights, protectedOf(c), pinnedMessage?.let { bubble(it, c) }, c?.unreadMentionCount ?: 0,
            sponsored.map(::sponsoredOf), openTopic, isForum(c), if (c?.type is TdApi.ChatTypeSecret) secret ?: TgSecretState.Pending else null, c?.messageAutoDeleteTime ?: 0,
            isSaved(c), c?.hasScheduledMessages == true,
            c?.replyMarkupMessageId?.takeIf { it != 0L }?.let { msgs[it] ?: keyboardMessage?.takeIf { k -> k.id == it } }?.let { m -> markupOf(m.replyMarkup)?.copy(source = m.id) }?.takeIf { !it.inline },
            ((c?.type as? TdApi.ChatTypePrivate)?.userId ?: 0L).takeIf { it != 0L && users[it]?.type is TdApi.UserTypeBot } ?: 0L,
            c?.messageSenderId != null, (c?.messageSenderId as? TdApi.MessageSenderChat)?.let { chats[it.chatId]?.title.orEmpty() },
            reactions = c?.unreadReactionCount ?: 0,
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

    private fun originTarget(o: TdApi.MessageOrigin?): TgTarget? = when (o) {
        is TdApi.MessageOriginUser -> TgTarget.User(o.senderUserId)
        is TdApi.MessageOriginChat -> TgTarget.Chat(o.senderChatId)
        is TdApi.MessageOriginChannel -> TgTarget.Chat(o.chatId)
        else -> null
    }

    private fun bubble(m: TdApi.Message, c: TdApi.Chat?): TgBubble {
        val preview = previewMsg(m)
        val words = wordsOf(m.content)
        val kind = c?.let(::kindOf)
        val reply = (m.replyTo as? TdApi.MessageReplyToMessage)?.let { r ->
            val target = msgs[r.messageId]
            val quoted = r.quote?.text?.text?.takeIf { it.isNotBlank() }
            val p = previewOf(r.content ?: target?.content)
            TgReply(r.messageId, target?.let { senderName(it.senderId) } ?: origin(r.origin), p.kind, quoted ?: p.text, mediaOf(r.content ?: target?.content, ::latest)?.takeIf { it is TgMedia.Photo || it is TgMedia.Clip })
        }
        val media = mediaOf(m.content, ::latest)?.also { register(m.chatId, it) }
        val send = when {
            m.sendingState is TdApi.MessageSendingStateFailed -> TgSend.Failed
            m.sendingState != null -> TgSend.Sending
            c != null && m.id <= c.lastReadOutboxMessageId -> TgSend.Read
            else -> TgSend.Sent
        }
        return TgBubble(
            m.id, m.date, m.isOutgoing, if (!m.isOutgoing && (kind == TgChatKind.Group)) senderName(m.senderId) else null, preview.kind, words?.text ?: preview.text.takeIf { preview.kind == TgKind.Service }.orEmpty(), spansOf(words),
            reply, origin(m.forwardInfo?.origin), m.editDate > 0, send, media, linkOf(m.content, ::latest), m.mediaAlbumId,
            views = m.interactionInfo?.viewCount ?: 0, signature = m.authorSignature?.takeIf { it.isNotBlank() },
            reactions = m.interactionInfo?.reactions?.reactions.orEmpty().mapNotNull { r ->
                when (val t = r.type) {
                    is TdApi.ReactionTypeEmoji -> TgReaction(t.emoji, r.totalCount, r.isChosen)
                    is TdApi.ReactionTypeCustomEmoji -> TgReaction(customEmojis[t.customEmojiId] ?: "✦".also { wantCustom(t.customEmojiId) }, r.totalCount, r.isChosen, custom = t.customEmojiId)
                    is TdApi.ReactionTypePaid -> TgReaction("⭐", r.totalCount, r.isChosen, paid = true)
                    else -> null
                }
            },
            replies = m.interactionInfo?.replyInfo?.replyCount ?: 0, pinned = m.isPinned, mentioned = m.containsUnreadMention,
            senderId = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0, spoiler = spoilerOf(m.content), scheduled = scheduledOf(m), oneView = oneViewOf(m.content),
            markup = markupOf(m.replyMarkup)?.takeIf { it.inline }, captionAbove = captionAboveOf(m.content), fromTarget = originTarget(m.forwardInfo?.origin),
        )
    }

    // ---- what the person does

    private fun fire(f: TdApi.Function<*>) { if (!waiting()) scope.launch { fail(call(f), f.javaClass.simpleName) } }

    /** The words as Telegram takes them: the signs of the box ([TgMarks]) turned into styles. */
    private fun body(t: String, link: TdApi.LinkPreviewOptions? = null) = TdApi.InputMessageText(TgMarks.parse(t), link, true)

    private fun linkOptions(o: TgLinkOpt): TdApi.LinkPreviewOptions? = when (o) {
        TgLinkOpt.Normal -> null
        TgLinkOpt.Off -> TdApi.LinkPreviewOptions(true, "", false, false, false)
        TgLinkOpt.Above -> TdApi.LinkPreviewOptions(false, "", false, false, true)
        TgLinkOpt.Small -> TdApi.LinkPreviewOptions(false, "", true, false, false)
        TgLinkOpt.Large -> TdApi.LinkPreviewOptions(false, "", false, true, false)
    }

    private fun inputQuote(q: TgQuote) = TdApi.InputTextQuote(TdApi.FormattedText(q.text, emptyArray()), null, q.position)

    private fun replyOf(to: Long, quote: TgQuote?, external: TgExternal?): TdApi.InputMessageReplyTo? = when {
        external != null -> TdApi.InputMessageReplyToExternalMessage(external.chatId, external.messageId, quote?.let(::inputQuote), 0, null)
        to != 0L -> TdApi.InputMessageReplyToMessage(to, quote?.let(::inputQuote), 0, null)
        else -> null
    }

    /**
     * Sends a text to the open chat, as an answer to [replyTo] (all of it, or only the part [quote]) when it is not 0, or to a message of another chat ([external]).
     * It goes without sound for the others when [silent]; at [at] (seconds since 1970) or when the other side is online ([whenOnline]) instead of now; with the preview of its link as [link] says.
     * The message comes back as an update, first still sending (a scheduled one only in the list of the scheduled ones).
     */
    fun send(
        text: String, replyTo: Long = 0, silent: Boolean = false, quote: TgQuote? = null, at: Long = 0, link: TgLinkOpt = TgLinkOpt.Normal, external: TgExternal? = null, whenOnline: Boolean = false,
    ) {
        val t = text.trim().take(MAX_TEXT)
        val id = synchronized(lock) { openId }
        if (t.isEmpty() || id == 0L || TgMarks.parse(t).text.isBlank()) return
        if (at != 0L && !TgWhen.valid(at, now() / 1000)) return
        val when_ = when {
            whenOnline -> TdApi.MessageSchedulingStateSendWhenOnline()
            at != 0L -> TdApi.MessageSchedulingStateSendAtDate(at.toInt(), 0)
            else -> null
        }
        fire(TdApi.SendMessage(id, topic(), replyOf(replyTo, quote, external), options(silent, when_), null, body(t, linkOptions(link))))
    }

    /** The options of a send that are not the plain ones (null when none is): no sound for the people who read it, and the time it waits for. No ghost mode here: nothing hides reading or writing. */
    private fun options(silent: Boolean, scheduling: TdApi.MessageSchedulingState?): TdApi.MessageSendOptions? =
        if (!silent && scheduling == null) null else TdApi.MessageSendOptions(null, silent, false, false, false, 0, false, scheduling, 0, 0, false)

    fun edit(messageId: Long, text: String) {
        val t = text.trim()
        val id = synchronized(lock) { openId }
        if (id == 0L) return
        // The words of a picture, video, music or file are its caption (they may be empty: that takes the caption away).
        if (synchronized(lock) { captionable(msgs[messageId]?.content) }) { fire(TdApi.EditMessageCaption(id, messageId, null, caption(t), false)); return }
        val w = t.take(MAX_TEXT)
        if (w.isNotEmpty() && TgMarks.parse(w).text.isNotBlank()) fire(TdApi.EditMessageText(id, messageId, null, body(w)))
    }

    private fun captionable(c: TdApi.MessageContent?) = c is TdApi.MessagePhoto || c is TdApi.MessageVideo || c is TdApi.MessageAnimation || c is TdApi.MessageAudio || c is TdApi.MessageDocument

    /** True when the media of [messageId] can be put in place of another (Telegram allows it for pictures, videos, music and files, in a message of this account). */
    fun canReplace(messageId: Long): Boolean = synchronized(lock) { msgs[messageId]?.let { it.isOutgoing && captionable(it.content) && !oneViewOf(it.content) } == true }

    /**
     * Puts [item] (a file in the private cache, see [TgOut]) in place of the media of the message [messageId] of this account; the caption stays as it was (with its styles). The file is
     * deleted at once if Telegram refuses; otherwise it stays in the cache until the upload is over and the cleaning of the cache takes it.
     */
    fun replaceMedia(messageId: Long, item: TgOutgoing) {
        val id = synchronized(lock) { openId }
        val old = synchronized(lock) { msgs[messageId]?.content }
        if (id == 0L || !canReplace(messageId)) { TgOut.drop(item.file); return }
        val keep = when (old) {
            is TdApi.MessagePhoto -> old.caption; is TdApi.MessageVideo -> old.caption; is TdApi.MessageAnimation -> old.caption; is TdApi.MessageAudio -> old.caption; is TdApi.MessageDocument -> old.caption
            else -> null
        } ?: TdApi.FormattedText("", emptyArray())
        scope.launch {
            val r = call(TdApi.EditMessageMedia(id, messageId, null, item.hidden(false).content(keep)))
            if (r is TdApi.Error) { fail(r); TgOut.drop(item.file) }
        }
    }

    /** The person looked at a one view picture or video: Telegram starts its self-destruction. */
    fun openContent(chatId: Long, messageId: Long) { fire(TdApi.OpenMessageContent(chatId, messageId)) }

    /** A voice message started to play: the sender sees it as heard, and a mention in it is read. Not in ghost mode. */
    fun heard(chatId: Long, messageId: Long) { if (!ghost()) openContent(chatId, messageId) }

    /** The chat that is open now (0 for none). */
    val openChatId: Long get() = synchronized(lock) { openId }

    /** Ghost mode (set by whoever builds the store): true while nothing may tell the other side that a message was read or a voice message heard. */
    @Volatile var ghost: () -> Boolean = { false }

    fun delete(messageId: Long, forAll: Boolean) = delete(listOf(messageId), forAll)

    /** Removes [ids] of the open chat: for the person only, or for everybody when [forAll] (the screen asks Telegram first whether it may). */
    fun delete(ids: List<Long>, forAll: Boolean) {
        val id = synchronized(lock) { openId }
        if (id != 0L && ids.isNotEmpty()) {
            synchronized(lock) { ids.forEach { dropTemp(it) } }
            fire(TdApi.DeleteMessages(id, ids.toLongArray(), forAll))
        }
    }

    /** True when every one of [ids] can be deleted for everybody (Telegram knows the rules and the time limits). */
    suspend fun canDeleteAll(ids: List<Long>): Boolean = ids.isNotEmpty() && ids.all { properties(it)?.canBeDeletedForAllUsers == true }

    /** What the person may do to a message (delete it for everybody, edit it): asked of Telegram, which knows the rules and the time limits. */
    suspend fun properties(messageId: Long): TdApi.MessageProperties? {
        val id = synchronized(lock) { openId }
        return if (id == 0L) null else call(TdApi.GetMessageProperties(id, messageId)) as? TdApi.MessageProperties
    }

    fun forward(messageId: Long, toChatId: Long) = forward(listOf(messageId), listOf(toChatId), false)

    /**
     * [messageIds] of the open chat to every chat of [to]; with [withoutAuthor] as new messages that do not say where they come from (a copy).
     * Nothing leaves a chat with protected content: the screen does not offer it, and this refuses it as well.
     */
    fun forward(messageIds: List<Long>, to: List<Long>, withoutAuthor: Boolean, removeCaption: Boolean = false) {
        val id: Long
        synchronized(lock) { id = openId; if (id == 0L || protectedOf(chats[id])) return }
        to.forEach { fire(TdApi.ForwardMessages(it, null, id, messageIds.toLongArray(), null, withoutAuthor || removeCaption, removeCaption)) }
    }

    /** The text left in the box of [chatId] is kept by Telegram as its draft (empty: no draft). */
    fun saveDraft(chatId: Long, text: String, replyTo: Long = 0) {
        val t = text.take(MAX_TEXT)
        val draft = if (t.isBlank()) null else TdApi.DraftMessage(
            if (replyTo != 0L) TdApi.InputMessageReplyToMessage(replyTo, null, 0, null) else null, (now() / 1000).toInt(), TdApi.DraftMessageContentText(TdApi.FormattedText(t, emptyArray()), null), 0, null,
        )
        scope.launch { call(TdApi.SetChatDraftMessage(chatId, if (chatId == synchronized(lock) { openId }) topic() else null, draft)) }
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
        // The reactions on the screen are seen, on a message of the other side or of this account (they are what the heart of the chat counts). This tells nothing to anybody: ghost mode keeps it.
        val seen: List<Long>
        synchronized(lock) { seen = if (openId == 0L) emptyList() else ids.filter { msgs[it]?.unreadReactions?.isNotEmpty() == true && viewedReactions.add(it) } }
        if (seen.isNotEmpty()) fire(TdApi.ViewMessages(synchronized(lock) { openId }, seen.toLongArray(), TdApi.MessageSourceChatHistory(), false))
        // Ghost mode: the messages are shown and nothing is said to the other side.
        if (ghost()) return
        val id: Long
        val fresh: List<Long>
        synchronized(lock) {
            if (openId == 0L) return
            id = openId
            val last = chats[id]?.lastReadInboxMessageId ?: 0
            // A message that still holds a mention is told about too when it is older than what was read (read on another phone, or its mention left open): that is what clears the mention.
            fresh = ids.filter { (it > last || msgs[it]?.containsUnreadMention == true) && msgs[it]?.isOutgoing == false && viewed.add(it) }
        }
        if (fresh.isNotEmpty()) fire(TdApi.ViewMessages(id, fresh.toLongArray(), when (synchronized(lock) { openTopic }) { is TgTopic.Thread -> TdApi.MessageSourceMessageThreadHistory(); is TgTopic.Forum -> TdApi.MessageSourceForumTopicHistory(); null -> TdApi.MessageSourceChatHistory() }, false))
    }

    // ---- files

    private fun register(chatId: Long, m: TgMedia) {
        val (f, name) = when (m) {
            is TgMedia.Photo -> m.full()?.file to "photo"
            is TgMedia.Clip -> m.file to m.name.ifEmpty { "video" }
            is TgMedia.Voice -> m.file to "voice"
            is TgMedia.Audio -> m.file to m.name.ifEmpty { m.title.ifEmpty { "audio" } }
            is TgMedia.Doc -> m.file to m.name.ifEmpty { "file" }
            else -> return
        }
        // A voice message is listened to, not a download to keep in the folder of downloads.
        if (f != null) fileInfo[f.id] = FileInfo(chatId, name, f.size, keep = m !is TgMedia.Voice)
    }

    /**
     * Where a file goes when the person downloaded it (a tap, not the rules of the automatic download): the folder "Media MetroGram" in Downloads, written by whoever sets this
     * (name of the file as shown, its path). Never for a chat that forbids saving. Null: nothing is copied.
     */
    @Volatile var saveDownload: ((java.io.File, String) -> Unit)? = null
    private val wanted = HashSet<Int>()
    /** Files the person chose to save with the command of the message: kept even if they are voice messages. */
    private val forced = HashSet<Int>()

    /** A file the person asked for is whole: it is copied to the folder of downloads, once. */
    private fun maybeKeep(f: TdApi.File) {
        val l = f.local ?: return
        if (!l.isDownloadingCompleted || l.path.isNullOrEmpty()) return
        if (f.id in autosaving) autosaved(f.id, l.path)
        keepWhole(f.id, l.path)
    }

    private fun keepWhole(id: Int, path: String) {
        val save = saveDownload ?: return
        val info: FileInfo?
        synchronized(lock) {
            if (!wanted.remove(id)) return
            val force = forced.remove(id)
            info = fileInfo[id]?.takeIf { (it.keep || force) && !protectedOf(chats[it.chatId]) }
        }
        if (info == null) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { save(java.io.File(path), info.name) } }
    }

    /**
     * The command "save to the phone" of a message: any file of it (a voice message too) goes to Downloads/Media MetroGram, downloaded first when it is not on the phone yet.
     * False when the message has no file or the chat forbids saving.
     */
    fun saveToDevice(chatId: Long, m: TgMedia): Boolean {
        val f = when (m) {
            is TgMedia.Photo -> m.full()?.file; is TgMedia.Clip -> m.file; is TgMedia.Voice -> m.file; is TgMedia.Audio -> m.file; is TgMedia.Doc -> m.file; is TgMedia.Sticker -> m.file
            else -> null
        } ?: return false
        if (synchronized(lock) { protectedOf(chats[chatId]) }) return false
        synchronized(lock) { register(chatId, m); forced.add(f.id); wanted.add(f.id) }
        val path = f.path
        if (f.done && path != null) keepWhole(f.id, path) else if (!f.loading) download(f.id, manual = true)
        return true
    }

    /** Starts the download of [fileId] (a tap, or the policy of the user). Only a [manual] one (the button of download) is also copied into the folder of downloads; what is just looked at stays in the private folder of TDLib. The progress comes back as updates of the file. A big file goes through the queue (see [transfers]). */
    fun download(fileId: Int, priority: Int = 16, manual: Boolean = false) {
        if (manual) synchronized(lock) { wanted.add(fileId) }
        val info = synchronized(lock) { fileInfo[fileId] }
        if (info == null || info.size < QUEUE_MIN) { startDownload(fileId, priority); return }
        // What a person touched (or a video that plays while it comes) does not wait in the line behind the ones that came by themselves: it starts now, and the line only shows it.
        if (priority >= 32) { synchronized(lock) { queue.startNow(TgTransfer(fileId, info.chatId, info.name, info.size, priority, TgTState.Running)); _transfers.value = queue.list() }; startDownload(fileId, priority); return }
        synchronized(lock) { queue.add(TgTransfer(fileId, info.chatId, info.name, info.size, priority, TgTState.Waiting)); pump() }
    }

    /** For a video that plays while it comes: how many bytes are down in one piece from [offset] (asks TDLib and waits; for the thread of the player, never the screen). */
    fun downloadedFrom(fileId: Int, offset: Long): Long = runBlocking { (call(TdApi.GetFileDownloadedPrefixSize(fileId, offset)) as? TdApi.FileDownloadedPrefixSize)?.size ?: 0L }

    /** The download of [fileId] goes on from [offset] to the end, first in the line (a jump in a video that plays while it comes). */
    fun downloadFrom(fileId: Int, offset: Long) { scope.launch { call(TdApi.DownloadFile(fileId, 32, offset, 0, false)) } }

    /** Downloads [fileId] again and waits for it: the path of the whole file, or null. For a file that TDLib counts as down but is gone from the disk. */
    suspend fun fetchWhole(fileId: Int): String? {
        val r = call(TdApi.DownloadFile(fileId, 32, 0, 0, true))
        if (r !is TdApi.File) { synchronized(lock) { fail(r) }; return null }
        synchronized(lock) { files[r.id] = r; if (openId != 0L) publishConv() }
        return r.local?.takeIf { it.isDownloadingCompleted }?.path?.takeIf { it.isNotEmpty() }
    }

    private fun startDownload(fileId: Int, priority: Int) {
        scope.launch {
            val r = call(TdApi.DownloadFile(fileId, priority, 0, 0, false))
            synchronized(lock) {
                if (r is TdApi.File) { files[r.id] = r; maybeKeep(r); if (openId != 0L) publishConv() } else if (fail(r)) { queue.fail(fileId); pump() }
            }
        }
    }

    /** Starts what the queue lets start now. Called with the lock held. */
    private fun pump() {
        queue.next(net() == TgNet.Wifi && charging()).forEach { startDownload(it.fileId, it.priority) }
        _transfers.value = queue.list()
    }

    private val _transfers = MutableStateFlow<List<TgTransfer>>(emptyList())

    /** The big downloads: running, waiting, paused, failed and the last few done. */
    val transfers: StateFlow<List<TgTransfer>> = _transfers.asStateFlow()

    /** Looks again at what may start (the phone may have been plugged in or joined a Wi-Fi). The screen calls it every half minute. */
    fun tick() { synchronized(lock) { pump() } }

    fun pauseTransfer(fileId: Int) {
        synchronized(lock) { queue.pause(fileId); pump() }
        scope.launch { call(TdApi.CancelDownloadFile(fileId, false)) }
    }

    fun resumeTransfer(fileId: Int) { synchronized(lock) { queue.resume(fileId); pump() } }

    /** Moves a download up or down the line ([delta] is added to its priority; a running one is told to TDLib again). */
    fun bumpTransfer(fileId: Int, delta: Int) {
        synchronized(lock) {
            queue.bump(fileId, delta)
            val t = queue.get(fileId)
            if (t?.state == TgTState.Running) startDownload(fileId, t.priority)
            pump()
        }
    }

    fun cancelDownload(fileId: Int) {
        synchronized(lock) { queue.remove(fileId); wanted.remove(fileId); forced.remove(fileId); pump() }
        scope.launch { call(TdApi.CancelDownloadFile(fileId, false)) }
    }

    private fun fileDone(f: TdApi.File) {
        val l = f.local ?: return
        val t = queue.get(f.id) ?: return
        queue.progress(f.id, l.downloadedSize)
        if (l.isDownloadingCompleted && t.state == TgTState.Running) { queue.finish(f.id); pump() } else _transfers.value = queue.list()
    }

    private var progressAt = 0L

    /** A file that is moving updates many times a second; the chat is drawn again for it at most every 150 ms, and always when the transfer starts or ends. */
    private fun progressWorthDrawing(f: TdApi.File): Boolean {
        val moving = f.local?.isDownloadingActive == true || f.remote?.isUploadingActive == true
        if (!moving) return true
        val t = now()
        if (t - progressAt < 150) return false
        progressAt = t
        return true
    }

    /** Adds to the counter of a chat what a file moved since the last update (down and up), by the network of the moment. The counter is written every ten seconds, not at each update. */
    private fun countFile(f: TdApi.File) {
        val chat = fileInfo[f.id]?.chatId ?: return
        val down = f.local?.downloadedSize ?: 0
        val up = f.remote?.uploadedSize ?: 0
        val dd = (down - (seenDown[f.id] ?: 0)).coerceAtLeast(0)
        val du = (up - (seenUp[f.id] ?: 0)).coerceAtLeast(0)
        seenDown[f.id] = down; seenUp[f.id] = up
        if (dd == 0L && du == 0L) return
        val n = net().ordinal
        pendingUsage.getOrPut(chat) { LongArray(6) }.also { it[n] += dd; it[3 + n] += du }
        if (now() - usageFlushed > 10_000) flushUsageLocked()
    }

    private fun flushUsageLocked() {
        usageFlushed = now()
        val todo = pendingUsage.toMap()
        pendingUsage.clear()
        todo.forEach { (chat, v) -> (0..2).forEach { n -> if (v[n] != 0L || v[3 + n] != 0L) box.addUsage(chat, TgNet.entries[n], v[n], v[3 + n]) } }
    }

    /** Writes the data counter now (the screen leaves, or a page wants to show it). */
    fun flushUsage() { synchronized(lock) { flushUsageLocked() } }

    /** A message that came in: the files the rules of the user let come down without a tap (never in a message of this phone, never a one view picture). */
    private fun autoFetch(m: TdApi.Message) {
        if (m.isOutgoing) return
        val media = mediaOf(m.content, ::latest) ?: return
        if (oneViewOf(m.content)) return
        val c = chats[m.chatId]
        val kind = c?.let(::kindOf) ?: TgChatKind.Private
        val data = box.data.value
        val limit = autoLimitFor(data, auto(), net(), chatClassOf(kind), media)
        register(m.chatId, media)
        autoFilesFor(media, limit).forEach { download(it.id, 1, manual = false) }
        autosaveOf(m, media, kind)
        // A favorite chat with the smart download on: big files wait in the queue and start when the phone is on Wi-Fi and charging.
        if (data.smart && m.chatId in data.favorites && (media is TgMedia.Clip || media is TgMedia.Doc || media is TgMedia.Audio)) {
            val f = when (media) { is TgMedia.Clip -> media.file; is TgMedia.Doc -> media.file; is TgMedia.Audio -> media.file; else -> null }
            if (f != null && !f.done && !f.loading && f.size in 1..SMART_MAX) {
                register(m.chatId, media)
                queue.add(TgTransfer(f.id, m.chatId, fileInfo[f.id]?.name.orEmpty(), f.size, 1, TgTState.Waiting, smart = true))
                pump()
            }
        }
    }

    /** The rule of the account for this chat: the exception of the chat, else the one of its kind. */
    private fun autosaveRule(chatId: Long, kind: TgChatKind): TdApi.ScopeAutosaveSettings? {
        val a = autosave ?: return null
        return a.exceptions.orEmpty().firstOrNull { it.chatId == chatId }?.settings ?: when (kind) { TgChatKind.Group -> a.groupSettings; TgChatKind.Channel -> a.channelSettings; else -> a.privateChatSettings }
    }

    /** A picture or video that came in and the account wants in the gallery: its big file comes down (a video only up to the size chosen) and is written when whole. */
    private fun autosaveOf(m: TdApi.Message, media: TgMedia, kind: TgChatKind) {
        val rule = autosaveRule(m.chatId, kind) ?: return
        if (protectedOf(chats[m.chatId])) return
        val (f, video) = when {
            media is TgMedia.Photo && rule.autosavePhotos -> media.full()?.file to false
            media is TgMedia.Clip && rule.autosaveVideos && media.kind == ClipKind.Video && (rule.maxVideoFileSize <= 0 || media.file.size <= rule.maxVideoFileSize) -> media.file to true
            else -> return
        }
        if (f == null) return
        autosaving[f.id] = video
        if (f.done && f.path != null) autosaved(f.id, f.path) else if (!f.loading) download(f.id, 1, manual = false)
    }

    private fun autosaved(id: Int, path: String) {
        val video = autosaving.remove(id) ?: return
        val save = saveGallery ?: return
        val name = fileInfo[id]?.name ?: if (video) "video" else "photo"
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { save(java.io.File(path), name, video) } }
    }

    // ---- gallery

    private val galleryFiles = HashSet<Int>()
    private val _galleryTick = MutableStateFlow(0)

    /** Counts up when a file shown in the gallery changes, so that the page draws its tiles again. */
    val galleryTick: StateFlow<Int> = _galleryTick.asStateFlow()

    /** One picture or video of any chat, as the gallery shows it: [message] is kept so that the tile can be drawn again with the latest state of its file ([bubbleOf]). */
    class TgGalleryItem(val message: TdApi.Message, val chatId: Long, val title: String)

    class TgGalleryPage(val items: List<TgGalleryItem>, val next: String)

    /** A page of the pictures and videos of all the chats, newest first ([offset] "" for the first page, then the [TgGalleryPage.next] of the last one). Null when Telegram does not answer. */
    suspend fun gallery(kind: TgGalleryKind, offset: String): TgGalleryPage? {
        val filter: TdApi.SearchMessagesFilter = when (kind) { TgGalleryKind.All -> TdApi.SearchMessagesFilterPhotoAndVideo(); TgGalleryKind.Photos -> TdApi.SearchMessagesFilterPhoto(); TgGalleryKind.Videos -> TdApi.SearchMessagesFilterVideo() }
        val r = call(TdApi.SearchMessages(null, "", offset, GALLERY_PAGE, filter, null, 0, 0))
        if (r !is TdApi.FoundMessages) { fail(r); return null }
        val items = synchronized(lock) {
            r.messages.orEmpty().filterNotNull().filter { !oneViewOf(it.content) && (it.content is TdApi.MessagePhoto || it.content is TdApi.MessageVideo) }.map { m ->
                val b = bubble(m, chats[m.chatId])
                when (val x = b.media) { is TgMedia.Photo -> x.shown()?.file?.id; is TgMedia.Clip -> x.thumb?.file?.id; else -> null }?.let { galleryFiles.add(it) }
                TgGalleryItem(m, m.chatId, chats[m.chatId]?.title.orEmpty())
            }
        }
        return TgGalleryPage(items, r.nextOffset.orEmpty())
    }

    /** The message of a gallery tile as a bubble with the latest state of its files. */
    fun bubbleOf(m: TdApi.Message): TgBubble = synchronized(lock) { bubble(m, chats[m.chatId]) }

    /** Whether the files of the chat may not leave the app (Telegram's protected content). */
    fun protectedChat(chatId: Long): Boolean = synchronized(lock) { protectedOf(chats[chatId]) }

    // ---- sending

    private fun reply(to: Long) = if (to != 0L) TdApi.InputMessageReplyToMessage(to, null, 0, null) else null

    private fun caption(t: String) = TgMarks.parse(t.trim().take(MAX_CAPTION))

    /**
     * Sends [items] (files already in the private cache, see [TgOut]) to the open chat with a [caption] on the first: one message, or an album when there are more.
     * The files are deleted when the send is done, or at once when Telegram refuses it.
     */
    fun sendMedia(items: List<TgOutgoing>, caption: String, replyTo: Long = 0, to: Long = 0, captionAbove: Boolean = false) {
        // [to] is a chat that is not the open one (what another app shared, see [sendShared]); the topic and the answer belong to the open chat, so they do not go there.
        val id = if (to != 0L) to else synchronized(lock) { openId }
        if (id == 0L || items.isEmpty()) { items.forEach { TgOut.drop(it.file) }; return }
        // An album holds pictures and videos together, or files together, never both: two groups, the caption on the first.
        // A picture or video to be seen once, and a round video, go alone (Telegram does not put them in an album).
        val (once, rest) = items.partition { it.viewOnce || it.kind == OutKind.Round }
        val groups = rest.partition { it.kind != OutKind.Doc }.toList().filter { it.isNotEmpty() } + once.map { listOf(it) }
        groups.forEachIndexed { g, group ->
            val contents = group.mapIndexed { i, o -> o.content(caption(if (g == 0 && i == 0) caption else ""), captionAbove) }
            scope.launch {
                val r = if (contents.size == 1) call(TdApi.SendMessage(id, if (to != 0L) null else topic(), if (to != 0L) null else reply(replyTo), null, null, contents[0]))
                else call(TdApi.SendMessageAlbum(id, if (to != 0L) null else topic(), if (to != 0L) null else reply(replyTo), null, contents.toTypedArray()))
                val sent = when (r) { is TdApi.Message -> listOf(r); is TdApi.Messages -> r.messages.orEmpty().filterNotNull(); else -> emptyList() }
                if (sent.isEmpty()) { fail(r); group.forEach { TgOut.drop(it.file) } }
                else synchronized(lock) { sent.forEachIndexed { i, m -> group.getOrNull(i)?.let { temps[m.id] = it.file } } }
            }
        }
    }

    /**
     * Sends what another app shared (idea 47) to [chatId], which need not be the open chat: the text goes as it came (no sign of the box is read in it, so a link with underscores stays a link),
     * as a message of its own; the [items] (files already in the private cache) go after it as media. False when nothing could go (nothing to send, or the connection is not there).
     */
    suspend fun sendShared(chatId: Long, text: String, items: List<TgOutgoing>): Boolean {
        val t = text.take(MAX_TEXT)
        if (waiting() || (t.isBlank() && items.isEmpty())) { items.forEach { TgOut.drop(it.file) }; return false }
        if (t.isNotBlank()) {
            val r = call(TdApi.SendMessage(chatId, null, null, null, null, TdApi.InputMessageText(TdApi.FormattedText(t, emptyArray()), null, true)))
            if (r !is TdApi.Message) { fail(r); items.forEach { TgOut.drop(it.file) }; return false }
        }
        if (items.isNotEmpty()) sendMedia(items, "", to = chatId)
        return true
    }

    private val _voiceDrafts = MutableStateFlow<Map<Long, TgVoice>>(emptyMap())

    /** The voice messages recorded and not sent yet, one for each chat: the person listens to it again, sends it or throws it away. The files are in the private cache. */
    val voiceDrafts: StateFlow<Map<Long, TgVoice>> = _voiceDrafts.asStateFlow()

    /** Keeps [v] as the draft of [chatId] (a draft that was there goes); null takes the draft away and deletes its file. */
    fun setVoiceDraft(chatId: Long, v: TgVoice?) {
        val old = _voiceDrafts.value[chatId]
        if (old != null && old.file != v?.file) TgOut.drop(old.file)
        _voiceDrafts.value = if (v == null) _voiceDrafts.value - chatId else _voiceDrafts.value + (chatId to v)
    }

    /** Sends the draft of the open chat and forgets it. */
    fun sendVoiceDraft() {
        val id = synchronized(lock) { openId }
        val v = _voiceDrafts.value[id] ?: return
        _voiceDrafts.value = _voiceDrafts.value - id
        sendVoice(v.file, v.seconds)
    }

    /** A voice message recorded in the private cache ([seconds] long, OGG with Opus). */
    fun sendVoice(file: java.io.File, seconds: Int) {
        val id = synchronized(lock) { openId }
        if (id == 0L) { TgOut.drop(file); return }
        scope.launch {
            val r = call(TdApi.SendMessage(id, topic(), null, null, null, TdApi.InputMessageVoiceNote(TdApi.InputVoiceNote(TdApi.InputFileLocal(file.path), seconds, ByteArray(0)), caption(""), null)))
            if (r is TdApi.Message) synchronized(lock) { temps[r.id] = file } else { fail(r); TgOut.drop(file) }
        }
    }

    /** Sends prepared content (a poll, a sticker, a GIF) to the open chat as a message, as an answer to [replyTo] when it is not 0. */
    fun sendContent(content: TdApi.InputMessageContent, replyTo: Long = 0, silent: Boolean = false) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.SendMessage(id, topic(), replyOf(replyTo, null, null), options(silent, null), null, content))
    }

    /** The same, but waits for the message that Telegram makes of it (still sending, with a temporary number); null when it was refused or the wait is on. */
    suspend fun sendContentNow(content: TdApi.InputMessageContent): TdApi.Message? {
        val id = synchronized(lock) { openId }
        if (id == 0L || waiting()) return null
        return call(TdApi.SendMessage(id, topic(), null, null, null, content)).also(::fail) as? TdApi.Message
    }

    /** The result of an inline query of a bot goes to the open chat (the name of the bot is shown with it: [hideViaBot] stays false). */
    fun sendInline(queryId: Long, resultId: String, replyTo: Long = 0) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.SendInlineQueryResultMessage(id, topic(), replyOf(replyTo, null, null), null, queryId, resultId, false))
    }

    /** A live location was sent as [messageId] (a temporary number): when Telegram gives it its own, the share is put on the list with its end ([until], seconds since 1970). */
    internal fun expectLive(chatId: Long, messageId: Long, until: Long) { synchronized(lock) { liveExpected[chatId to messageId] = until } }

    /** The latest state of a file TDLib told of. */
    internal fun fileOfTd(f: TdApi.File?): TgFile? = synchronized(lock) { latest(f) }
    internal fun fileNow(id: Int): TgFile? = synchronized(lock) { files[id]?.let(::fileOf) }

    fun sendLocation(lat: Double, lon: Double) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.SendMessage(id, topic(), null, null, null, TdApi.InputMessageLocation(TdApi.Location(lat, lon, 0.0))))
    }

    /** One of the contacts of the account, with the number Telegram gave. */
    fun sendContact(userId: Long) {
        val id = synchronized(lock) { openId }
        val u = synchronized(lock) { users[userId] } ?: return
        if (id != 0L && !u.phoneNumber.isNullOrBlank()) fire(TdApi.SendMessage(id, topic(), null, null, null, TdApi.InputMessageContact(TdApi.Contact(u.phoneNumber, u.firstName.orEmpty(), u.lastName.orEmpty(), "", userId))))
    }

    /** Sends again a message that failed: its file is still in the cache. */
    fun retry(messageId: Long) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.ResendMessages(id, longArrayOf(messageId), null, 0))
    }

    private fun dropTemp(messageId: Long) { temps.remove(messageId)?.let(TgOut::drop) }

    /** A vote on the poll of [messageId]: the numbers of the options (none takes the vote back). */
    /** Adds an option to a poll that lets anybody do so. */
    fun addPollOption(messageId: Long, text: String) {
        val id = synchronized(lock) { openId }
        if (id != 0L && text.isNotBlank()) fire(TdApi.AddPollOption(id, messageId, TdApi.InputPollOption(TdApi.FormattedText(text.trim().take(TgPolls.MAX_OPTION), emptyArray()), null)))
    }

    fun vote(messageId: Long, options: IntArray) {
        val id = synchronized(lock) { openId }
        if (id != 0L) fire(TdApi.SetPollAnswer(id, messageId, options))
    }

    // ---- pinned messages

    private suspend fun loadPinned() {
        val id = synchronized(lock) { openId }
        val m = call(TdApi.GetChatPinnedMessage(id)) as? TdApi.Message
        synchronized(lock) { if (openId == id) { pinnedMessage = m; publishConv() } }
    }

    /** The pinned messages of the open chat, newest first. */
    suspend fun pinnedList(): List<TgBubble> {
        val id = synchronized(lock) { openId }
        if (id == 0L) return emptyList()
        val r = call(TdApi.SearchChatMessages(id, null, "", null, 0, 0, 50, TdApi.SearchMessagesFilterPinned())) as? TdApi.FoundChatMessages ?: return emptyList()
        return TgPins.order(bubblesOf(r.messages.orEmpty().filterNotNull(), id), local.data.value.pinOrder[id].orEmpty())
    }

    /** Puts the pinned message [messageId] one place up or down in the list shown here (Telegram has one order for all; this one is kept on the phone). */
    suspend fun movePinned(messageId: Long, delta: Int) {
        val id = synchronized(lock) { openId }
        if (id == 0L) return
        val now = pinnedList().map { it.id }
        local.setPinOrder(id, TgPins.move(now, messageId, delta))
    }

    /** Pins or unpins a message of the open chat; the bar follows the update that Telegram sends. Only when the rights say so (Telegram checks as well). [onlySelf] pins it for this account only (a private chat). */
    fun pin(messageId: Long, on: Boolean, onlySelf: Boolean = false) {
        val id: Long
        synchronized(lock) { id = openId; if (id == 0L || !rightsIn(id).canPin) return }
        fire(if (on) TdApi.PinChatMessage(id, messageId, false, onlySelf) else TdApi.UnpinChatMessage(id, messageId))
    }

    /** Takes every pinned message of the open chat away (the person is asked first). */
    fun unpinAll() {
        val id: Long
        synchronized(lock) { id = openId; if (id == 0L || !rightsIn(id).canPin) return }
        fire(TdApi.UnpinAllChatMessages(id))
        local.setPinOrder(id, emptyList())
    }

    // ---- reactions

    /** The emoji that can be put on [messageId] of the open chat, in the order Telegram gives them (the ones that need Premium are left out). */
    suspend fun availableReactions(messageId: Long): List<String> {
        val id = synchronized(lock) { openId }
        if (id == 0L) return emptyList()
        val r = call(TdApi.GetMessageAvailableReactions(id, messageId, 8)) as? TdApi.AvailableReactions ?: return emptyList()
        return (r.topReactions.orEmpty().toList() + r.recentReactions.orEmpty().toList() + r.popularReactions.orEmpty().toList()).filterNotNull().filter { !it.needsPremium }.mapNotNull { (it.type as? TdApi.ReactionTypeEmoji)?.emoji }.distinct().take(8)
    }

    /** Puts [emoji] on a message, or takes the one of this account away when it is [mine] already. */
    /** The plain emoji that a custom emoji stands for (asked of Telegram once, the first time a reaction with it is seen). */
    private val customEmojis = HashMap<Long, String>()
    private val customAsked = HashSet<Long>()

    private fun wantCustom(id: Long) {
        if (!customAsked.add(id)) return
        scope.launch {
            val e = (call(TdApi.GetCustomEmojiStickers(longArrayOf(id))) as? TdApi.Stickers)?.stickers?.firstOrNull()?.emoji?.takeIf { it.isNotEmpty() } ?: return@launch
            synchronized(lock) { customEmojis[id] = e; publishConv() }
        }
    }

    fun react(messageId: Long, emoji: String, mine: Boolean, custom: Long = 0) {
        val id = synchronized(lock) { openId }
        if (id == 0L) return
        val type = if (custom != 0L) TdApi.ReactionTypeCustomEmoji(custom) else TdApi.ReactionTypeEmoji(emoji)
        fire(if (mine) TdApi.RemoveMessageReaction(id, messageId, type) else TdApi.AddMessageReaction(id, messageId, type, false, true))
    }

    // ---- sponsored messages (the terms of the API of Telegram: shown in public channels, marked, never hidden or filtered)

    private fun sponsoredOf(m: TdApi.SponsoredMessage): TgSponsored {
        val words = wordsOf(m.content)?.text.orEmpty().ifBlank { previewOf(m.content).text }
        return TgSponsored(m.messageId, m.title.orEmpty(), words, m.buttonText.orEmpty(), m.sponsor?.info.orEmpty(), m.additionalInfo.orEmpty(), m.sponsor?.url.orEmpty(), m.canBeReported, m.isRecommended)
    }

    private suspend fun loadSponsored() {
        val id: Long
        synchronized(lock) { id = openId; if (id == 0L || chats[id]?.let(::kindOf) != TgChatKind.Channel) return }
        val r = call(TdApi.GetChatSponsoredMessages(id)) as? TdApi.SponsoredMessages ?: return
        synchronized(lock) { if (openId == id) { sponsored = r.messages.orEmpty().filterNotNull().toList(); publishConv() } }
    }

    /** The whole text of the sponsored message is on the screen: Telegram is told, once for each. */
    fun sponsoredShown(messageId: Long) {
        val id: Long
        synchronized(lock) { id = openId; if (id == 0L || !sponsoredSeen.add(messageId)) return }
        scope.launch { call(TdApi.ViewMessages(id, longArrayOf(messageId), TdApi.MessageSourceChatHistory(), false)) }
    }

    /** The person opened the sponsored message (confirmed the link): this, and only this, is a click. */
    fun sponsoredClicked(messageId: Long) {
        val id = synchronized(lock) { openId }
        if (id != 0L) scope.launch { call(TdApi.ClickChatSponsoredMessage(id, messageId, false, false)) }
    }

    /** The reasons Telegram offers to report a sponsored message (or what it answers when there are none). Reporting is the person's choice, offered by the API. */
    suspend fun sponsoredReasons(messageId: Long): TdApi.ReportSponsoredResult? {
        val id = synchronized(lock) { openId }
        return if (id == 0L) null else (call(TdApi.ReportChatSponsoredMessage(id, messageId, ByteArray(0))).also(::fail) as? TdApi.ReportSponsoredResult)
    }

    suspend fun sponsoredReport(messageId: Long, option: ByteArray): TdApi.ReportSponsoredResult? {
        val id = synchronized(lock) { openId }
        val r = if (id == 0L) null else call(TdApi.ReportChatSponsoredMessage(id, messageId, option)).also(::fail) as? TdApi.ReportSponsoredResult
        // A report that Telegram took makes it go: the message is gone from the screen, not by a trick of the app.
        if (r is TdApi.ReportSponsoredResultOk || r is TdApi.ReportSponsoredResultAdsHidden) synchronized(lock) { sponsored = sponsored.filter { it.messageId != messageId }; publishConv() }
        return r
    }

    // ---- topics and threads

    /** The topics of the forum [chatId] (the first page, newest activity first), with the line of the last message. */
    suspend fun topics(chatId: Long, query: String = ""): List<TgTopicRow> {
        val r = call(TdApi.GetForumTopics(chatId, query, 0, false, false, 0, 0, 0, 50)).also(::fail) as? TdApi.ForumTopics ?: return emptyList()
        return r.topics.orEmpty().filterNotNull().map { t ->
            TgTopicRow(t.info.forumTopicId, t.info.name.orEmpty(), t.unreadCount, t.info.isClosed, t.isPinned, t.lastMessage?.let { previewOf(it.content) }, t.lastMessage?.date ?: 0, t.notificationSettings?.let { n -> !n.useDefaultMuteFor && n.muteFor > 0 } == true, t.info.isGeneral, t.info.isHidden)
        }
    }

    /** The thread of the replies of [messageId] in [chatId]: where it is (for a post of a channel, the group of the discussion) and its id; null when there is none. */
    suspend fun thread(chatId: Long, messageId: Long): Pair<Long, TgTopic.Thread>? {
        val r = call(TdApi.GetMessageThread(chatId, messageId)).also(::fail) as? TdApi.MessageThreadInfo ?: return null
        return r.chatId to TgTopic.Thread(r.messageThreadId)
    }

    /** The messages of the open chat that mention this account and are not read. */
    suspend fun unreadMentions(): List<TgBubble> {
        val id = synchronized(lock) { openId }
        if (id == 0L) return emptyList()
        val r = call(TdApi.SearchChatMessages(id, null, "", null, 0, 0, 50, TdApi.SearchMessagesFilterUnreadMention())) as? TdApi.FoundChatMessages ?: return emptyList()
        return bubblesOf(r.messages.orEmpty().filterNotNull(), id)
    }

    // ---- messages that wait for their time

    private fun scheduledOf(m: TdApi.Message): Int = when (val x = m.schedulingState) {
        is TdApi.MessageSchedulingStateSendAtDate -> x.sendDate
        is TdApi.MessageSchedulingStateSendWhenOnline -> -1
        else -> 0
    }

    private fun captionAboveOf(c: TdApi.MessageContent?): Boolean = (c as? TdApi.MessagePhoto)?.showCaptionAboveMedia == true || (c as? TdApi.MessageVideo)?.showCaptionAboveMedia == true || (c as? TdApi.MessageAnimation)?.showCaptionAboveMedia == true

    private fun spoilerOf(c: TdApi.MessageContent?): Boolean = (c as? TdApi.MessagePhoto)?.hasSpoiler == true || (c as? TdApi.MessageVideo)?.hasSpoiler == true

    /** The messages of the open chat that wait to be sent, the nearest time first (the ones that wait for the other side to be online last). */
    suspend fun scheduled(): List<TgBubble> {
        val id = synchronized(lock) { openId }
        if (id == 0L) return emptyList()
        val r = call(TdApi.GetChatScheduledMessages(id)).also(::fail) as? TdApi.Messages ?: return emptyList()
        return bubblesOf(r.messages.orEmpty().filterNotNull(), id).sortedBy { if (it.scheduled > 0) it.scheduled else Int.MAX_VALUE }
    }

    /** A new time for a message that waits (the same limits as for a new one); false when the time is not allowed or Telegram refused. */
    suspend fun reschedule(messageId: Long, at: Long): Boolean {
        val id = synchronized(lock) { openId }
        if (id == 0L || !TgWhen.valid(at, now() / 1000) || waiting()) return false
        return !fail(call(TdApi.EditMessageSchedulingState(id, messageId, TdApi.MessageSchedulingStateSendAtDate(at.toInt(), 0))))
    }

    /** A message that waits goes now. */
    suspend fun sendScheduledNow(messageId: Long): Boolean {
        val id = synchronized(lock) { openId }
        if (id == 0L || waiting()) return false
        return !fail(call(TdApi.EditMessageSchedulingState(id, messageId, null)))
    }

    /** A message that waits is taken back (it was never sent, so there is nobody to take it away from). */
    suspend fun cancelScheduled(messageId: Long): Boolean {
        val id = synchronized(lock) { openId }
        return id != 0L && !fail(call(TdApi.DeleteMessages(id, longArrayOf(messageId), false)))
    }

    // ---- saved messages

    /** The chat with oneself (made when it is the first time), or null. */
    suspend fun saved(): Long? {
        val me = meId.takeIf { it != 0L } ?: (call(TdApi.GetMe()) as? TdApi.User)?.also { u -> synchronized(lock) { meId = u.id; users[u.id] = u; publish() } }?.id?.takeIf { it != 0L } ?: return null
        return privateChat(me)
    }

    /** [ids] of the open chat go to the Saved messages (as forwards, so they say where they come from). A chat that lets nothing out does not. */
    suspend fun saveToSaved(ids: List<Long>): Boolean {
        val to = saved() ?: return false
        forward(ids, listOf(to), false)
        return true
    }

    // ---- what is typed: names, tags, commands and emoji

    /** The lines to offer for what is typed ([t]): people of the chat, hashtags used before, the commands of the bots, emoji by name. */
    suspend fun suggest(t: TgTrigger): List<TgSuggest> = when (t.kind) {
        TgTrigger.Kind.Emoji -> TgEmoji.search(t.query).map { TgSuggest(it.second + "  :" + it.first + ":", it.second) }
        TgTrigger.Kind.Hashtag -> (call(TdApi.SearchHashtags(t.query, 8)) as? TdApi.Hashtags)?.hashtags.orEmpty().filterNotNull().map { h -> "#" + h.removePrefix("#") }.map { TgSuggest(it, it) }
        TgTrigger.Kind.Mention -> mentions(t.query)
        TgTrigger.Kind.Command -> commands(t.query)
    }

    private fun mention(u: TdApi.User): TgSuggest {
        val name = userName(u).ifBlank { u.usernames?.editableUsername.orEmpty() }
        val handle = u.usernames?.editableUsername?.takeIf { it.isNotBlank() }
        // A person with no public name is named by a link that Telegram knows how to turn into a mention.
        return if (handle != null) TgSuggest("$name  @$handle", "@$handle") else TgSuggest(name, "[" + name.replace("[", "(").replace("]", ")") + "](tg://user?id=${u.id})")
    }

    private suspend fun mentions(q: String): List<TgSuggest> {
        val id = synchronized(lock) { openId }
        val c = synchronized(lock) { chats[id] } ?: return emptyList()
        val users: List<TdApi.User> = when (val type = c.type) {
            is TdApi.ChatTypePrivate -> listOfNotNull(synchronized(lock) { this.users[type.userId] }).filter { u -> q.isEmpty() || userName(u).contains(q, true) || u.usernames?.editableUsername.orEmpty().startsWith(q, true) }
            is TdApi.ChatTypeSupergroup, is TdApi.ChatTypeBasicGroup -> {
                val found = (call(TdApi.SearchChatMembers(id, q, 8, null)) as? TdApi.ChatMembers)?.members.orEmpty().filterNotNull()
                found.mapNotNull { m -> (m.memberId as? TdApi.MessageSenderUser)?.userId }.mapNotNull { uid -> synchronized(lock) { this.users[uid] } ?: call(TdApi.GetUser(uid)) as? TdApi.User }
            }
            else -> emptyList()
        }
        return users.filter { it.id != meId }.map(::mention)
    }

    /** Every command of the bot (or bots) of the open chat, for the menu of the commands. */
    suspend fun botCommands(): List<TgSuggest> = commands("", 60)

    private suspend fun commands(q: String, limit: Int = 8): List<TgSuggest> {
        val id = synchronized(lock) { openId }
        val c = synchronized(lock) { chats[id] } ?: return emptyList()
        val lists: List<Pair<Long, List<TdApi.BotCommand>>> = when (val type = c.type) {
            is TdApi.ChatTypePrivate -> {
                val info = (call(TdApi.GetUserFullInfo(type.userId)) as? TdApi.UserFullInfo)?.botInfo
                listOf(type.userId to info?.commands.orEmpty().filterNotNull())
            }
            is TdApi.ChatTypeSupergroup -> ((call(TdApi.GetSupergroupFullInfo(type.supergroupId)) as? TdApi.SupergroupFullInfo)?.botCommands).orEmpty().filterNotNull().map { it.botUserId to it.commands.orEmpty().filterNotNull() }
            is TdApi.ChatTypeBasicGroup -> ((call(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) as? TdApi.BasicGroupFullInfo)?.botCommands).orEmpty().filterNotNull().map { it.botUserId to it.commands.orEmpty().filterNotNull() }
            else -> emptyList()
        }
        val inGroup = c.type !is TdApi.ChatTypePrivate
        return lists.flatMap { (bot, list) ->
            val handle = synchronized(lock) { users[bot]?.usernames?.editableUsername }
            list.filter { it.command.startsWith(q.removePrefix("/"), true) }.map { cmd -> TgSuggest("/" + cmd.command + "  " + cmd.description.orEmpty(), "/" + cmd.command + if (inGroup && handle != null) "@$handle" else "") }
        }.take(limit)
    }

    // ---- an answer from another chat

    /** Leaves the group message [b] to be answered in the private chat with its writer: the chat to open, or null when Telegram does not allow it. */
    suspend fun replyInPrivate(b: TgBubble): Long? {
        val from = synchronized(lock) { openId }
        if (from == 0L || b.senderId == 0L) return null
        if (properties(b.id)?.canBeRepliedInAnotherChat != true) return null
        val chat = privateChat(b.senderId) ?: return null
        _external.value = TgExternal(chat, from, b.id, b.sender, b.kind, b.text)
        return chat
    }

    /** The answer from another chat that waits for [chatId] to open (it is given once). */
    fun takeExternal(chatId: Long): TgExternal? = synchronized(lock) { _external.value?.takeIf { it.toChat == chatId }?.also { _external.value = null } }

    // ---- drafts and the outbox

    /** The draft of [chatId] is thrown away (Telegram keeps none any more). */
    fun discardDraft(chatId: Long) { scope.launch { call(TdApi.SetChatDraftMessage(chatId, null, null)) } }

    private fun track(m: TdApi.Message) {
        val key = m.chatId to m.id
        val was = pending.containsKey(key)
        if (m.isOutgoing && m.sendingState != null && m.schedulingState == null) { pending[key] = m; publishOutbox() } else if (pending.remove(key) != null || was) publishOutbox()
    }

    private fun publishOutbox() {
        _outbox.value = pending.values.sortedBy { it.date }.map { m ->
            val w = wordsOf(m.content)
            val state = m.sendingState as? TdApi.MessageSendingStateFailed
            TgOutItem(m.chatId, chats[m.chatId]?.title.orEmpty(), m.id, previewOf(m.content).kind, w?.text.orEmpty(), spansOf(w), m.date, state != null, state?.error?.message?.takeIf { it.isNotBlank() })
        }
    }

    /** A message that did not go is sent again, in the chat it belongs to (not only the open one). */
    fun retry(chatId: Long, messageId: Long) { fire(TdApi.ResendMessages(chatId, longArrayOf(messageId), null, 0)) }

    /** A message that did not go (or has not gone yet) is dropped. */
    fun discardOutgoing(chatId: Long, messageId: Long) {
        synchronized(lock) { pending.remove(chatId to messageId); dropTemp(messageId); publishOutbox() }
        scope.launch { call(TdApi.DeleteMessages(chatId, longArrayOf(messageId), false)) }
    }

    /** A message of words that did not go becomes the draft of its chat again (with its styles as signs), so that it can be changed before it is sent. False for anything but words. */
    suspend fun reopenAsDraft(item: TgOutItem): Boolean {
        if (item.kind != TgKind.Text || item.text.isBlank()) return false
        val text = TgMarks.toMarks(item.text, item.spans)
        val draft = TdApi.DraftMessage(null, (now() / 1000).toInt(), TdApi.DraftMessageContentText(TdApi.FormattedText(text, emptyArray()), null), 0, null)
        if (fail(call(TdApi.SetChatDraftMessage(item.chatId, null, draft)))) return false
        discardOutgoing(item.chatId, item.id)
        return true
    }

    companion object {
        const val MAX_CAPTION = 1024
        const val PAGE_CHATS = 30
        const val PAGE_MESSAGES = 30
        private const val MAX_ROUNDS = 12
        const val MAX_TEXT = 4096
        const val WRITING_MS = 6000L
        const val ACTION_EVERY_MS = 5000L
        const val GALLERY_PAGE = 60

        /** Files from this size go through the queue; smaller ones (previews, voice messages, small pictures) start at once. */
        const val QUEUE_MIN = 1L shl 20

        /** The smart download takes nothing bigger than this. */
        const val SMART_MAX = 200L shl 20
    }
}
