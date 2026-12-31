package com.metrowin.metrogram.telegram

import androidx.compose.runtime.Immutable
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
@Immutable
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
    /** What the one who is [typing] does: 0 types, 1 records, 2 photo, 3 video, 4 file, 5 sticker. */
    val action: Int = 0,
    /** How far the own last message got; null when the last one is not of this account. */
    val sent: TgSend? = null,
    /** The tiny picture of the last message, when it is a photo or a video. */
    val thumb: ByteArray? = null,
    /** The person of a private chat is online now. */
    val online: Boolean = false,
)

/** A folder of chats of the account (Telegram keeps them, so they come on every device). */
data class TgFolder(val id: Int, val name: String, /** The name of the icon Telegram gave it ("Work", "Cat"…), empty when none. */ val icon: String = "", /** The colour of its tag, -1 when it has none. */ val color: Int = -1)

/** The folders in the order the account has them; [mainAt] is the place of the list of all chats among them. */
data class TgFolders(val items: List<TgFolder> = emptyList(), val mainAt: Int = 0, /** The chats of the list show the folders they are in. */ val tags: Boolean = false)

/** The photo of a chat or a person: the tiny blurred [mini] first, then the small [file] when it is down. */
@Immutable
data class TgFace(val file: TgFile, val mini: ByteArray?, /** The large copy of the same photo, asked for only where it fills a big space. */ val big: TgFile? = null)

enum class TgSend { Sending, Sent, Read, Failed }

/** The message that a message answers: [who] wrote it (null when it is not at hand), and what it said. */
@Immutable
data class TgReply(val id: Long, val who: String?, val kind: TgKind, val text: String, /** The picture or video it answers (to show which one). */ val media: TgMedia? = null)

@Immutable
data class TgBubble(
    val id: Long, val date: Int, val outgoing: Boolean, val sender: String?, val kind: TgKind, val text: String, val spans: List<TgSpan>,
    val reply: TgReply?, val forwardedFrom: String?, val edited: Boolean, val send: TgSend,
    val media: TgMedia? = null, val link: TgLinkCard? = null, val albumId: Long = 0, val parts: List<TgBubble> = emptyList(),
    /** A post of a channel: how many saw it and who signed it; [replies] is the number of answers (comments) in its thread; [mentioned] is an unread mention of this account. */
    val views: Int = 0, val signature: String? = null, val reactions: List<TgReaction> = emptyList(), val replies: Int = 0, val pinned: Boolean = false, val mentioned: Boolean = false,
    /** The user who wrote it (0 when it is not a person); a photo or video hidden behind a spoiler; the time it is set to go (seconds since 1970; -1 when it waits for the other side to be online; 0 for a message already sent). */
    val senderId: Long = 0, val viaBot: Long = 0, val spoiler: Boolean = false, val scheduled: Int = 0,
    /** The photo of who wrote, in a group. */
    val senderFace: TgFace? = null,
    /** A picture or video to be seen once: it shows no preview and leaves when it has been seen. */
    val oneView: Boolean = false,
    /** The photo of whom a forwarded message comes from. */
    val forwardFace: TgFace? = null,
    /** The buttons a bot put under this message (null when none). */
    val markup: TgMarkup? = null,
    /** The caption is shown over the picture or video (the sender chose so). */
    val captionAbove: Boolean = false,
    /** Where the forwarded original came from, to open (a person's chat or a channel); null when unknown or hidden. */
    val fromTarget: TgTarget? = null,
    /** A call written in the chat. */
    val call: TgCallInfo? = null,
    /** The effect the sender added to the message (0: none). */
    val effect: Long = 0,
    /** A notice of somebody coming or going. */
    val join: Boolean = false,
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
    /** The person writes here as an anonymous admin of the group. */
    val anonymous: Boolean = false,
    /** Messages of the chat that have a reaction not seen yet (the heart button). */
    val reactions: Int = 0,
    /** The last message read when the chat opened, or -1 when nothing waited: the list starts at the first message after it. */
    val unreadFrom: Long = -1,
    /** A message the screen has to bring into view (0: none). */
    val jumpTo: Long = 0,
    /** [draft] is what Telegram keeps: false until the phone has it. */
    val draftKnown: Boolean = true,
)

/** The message of a group that is answered from the private chat with its writer: the place of the answer is [toChat]. */
class TgExternal(val toChat: Long, val chatId: Long, val messageId: Long, val who: String?, val kind: TgKind, val text: String)

/** A message of this account that has not gone yet: still [failed] or sending. */
data class TgOutItem(val chatId: Long, val title: String, val id: Long, val kind: TgKind, val text: String, val spans: List<TgSpan>, val date: Int, val failed: Boolean, val why: String?)

/** A line of the suggestions under the box: [shown] to read, [insert] to put in the text. */
data class TgSuggest(val shown: String, val insert: String, val face: TgFace? = null, /** The name, when the line is a person. */ val who: String? = null)

class TgContact(val id: Long, val name: String, val phone: String = "", val face: TgFace? = null, /** When the person was last seen, in seconds (online now: the time of asking; 0: unknown, hidden). */ val seen: Long = 0)

/**
 * What the screens know of the account: the chats, the open conversation, the contacts, built from what TDLib says ([onUpdate]) and the answers to what is asked.
 * It lives in memory only (the messages stay in the encrypted database of TDLib, nothing is written here) and logs nothing. [call] sends a function to TDLib.
 */
class TgStore(
    internal val scope: CoroutineScope,
    internal val call: suspend (TdApi.Function<*>) -> TdApi.Object,
    internal val now: () -> Long = System::currentTimeMillis,
    /** What the user lets the app download by itself, and whether the phone is on Wi-Fi now. */
    internal val auto: () -> TgAuto = { TgAuto.Tap },
    internal val wifi: () -> Boolean = { false },
    /** What the app keeps on this phone about the organization of chats (notes, labels, read later, rules): sealed, never sent. */
    val local: TgLocal = TgLocal(),
    /** What the app keeps about media on this phone: the rules of download, favorite chats, the data counter (see [TgMediaBox]). */
    val box: TgMediaBox = TgMediaBox(),
    /** The kind of network now, and whether the phone is charging (for the rules by network and the smart download). */
    internal val net: () -> TgNet = { if (wifi()) TgNet.Wifi else TgNet.Mobile },
    internal val charging: () -> Boolean = { false },
    /** What the app keeps about rich contents on this phone: the language of translations, the reading mode, the queue to read offline, the live locations (see [TgRich]). */
    val rich: TgRich = TgRich(),
) {
    internal val lock = Any()
    /** See [TgSession]: nothing of this account goes to what the app holds for all. */
    internal var quiet = false
    internal val chats = HashMap<Long, TdApi.Chat>()
    internal val users = HashMap<Long, TdApi.User>()
    internal val secrets = HashMap<Int, TdApi.SecretChat>()
    internal val askedUsers = HashSet<Long>()
    internal val writing = HashMap<Long, HashMap<Long, Long>>()
    /** Until when someone is writing in a topic, by [topicKey]. */
    internal val topicWriting = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun topicTyping(chatId: Long, topic: Long): Boolean = (topicWriting[topicKey(chatId, topic)] ?: 0) > now()
    internal val files = HashMap<Int, TdApi.File>()
    internal val bubbleCache = TgCache<TgBubble>()
    internal val rowCache = TgCache<TgChatRow>()
    /** Not null while a bubble or a row is built: the files it looked at (see [latest]). */
    internal var reading: HashSet<Int>? = null
    internal val faceIds = HashSet<Int>()
    /** Files that a page shows from an old copy of a message: a change of theirs moves [faceTick] too. */
    internal val followedIds = HashSet<Int>()
    fun follow(fileId: Int) { synchronized(lock) { followedIds.add(fileId) } }
    /** The topic open in [chatId], as TDLib wants it for a search or a count; null for a whole chat. */
    internal fun topicOf(chatId: Long): TdApi.MessageTopic? = synchronized(lock) { if (openId == chatId) topicOf() else null }
    /** Goes up when a file of a face or of a photo of a profile starts, ends or moves place: whoever drew an older copy looks again. */
    internal val faceTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    internal var publishWaiting = false
    internal val temps = HashMap<Long, java.io.File>()
    /** Files already brought back once, see [heal]. */
    internal val healed = HashSet<Int>()
    internal val supergroups = HashMap<Long, TdApi.Supergroup>()
    internal val basicGroups = HashMap<Long, TdApi.BasicGroup>()
    internal val onlineCounts = HashMap<Long, Int>()
    internal val doing = HashMap<Long, Int>()
    internal val askedGroups = HashSet<Long>()
    internal var floodUntil = 0L
    internal var meId = 0L

    /** The reaction of a double tap that Telegram says is the person's quick one (null: the first one offered). */
    @Volatile var defaultReaction: String? = null

    /** What Telegram says about who is told of reactions; null until it says it. */
    @Volatile var reactionNotes: TdApi.ReactionNotificationSettings? = null

    /** What Telegram suggests the person does with the account (a password, a number to check, a photo), as it says it; the ones about a paid plan are left out. */
    internal val _suggested = MutableStateFlow<List<TdApi.SuggestedAction>>(emptyList())
    val suggested: StateFlow<List<TdApi.SuggestedAction>> = _suggested.asStateFlow()

    /** The choices of the account about saving pictures and videos to the gallery by themselves (kept by Telegram on the server). Null until it says. */
    @Volatile var autosave: TdApi.AutosaveSettings? = null

    /** True while nothing should come down by itself (data saver, disk almost full). Set by whoever builds the store. */
    @Volatile var autoBlocked: () -> Boolean = { false }

    /** Writes a picture or video to the gallery: the file, its name, whether it is a video. Set by whoever builds the store; null: nothing is written. */
    @Volatile var saveGallery: ((java.io.File, String, Boolean) -> Unit)? = null
    internal val autosaving = HashMap<Int, Boolean>()
    internal val pending = LinkedHashMap<Pair<Long, Long>, TdApi.Message>()
    internal var keyboardMessage: TdApi.Message? = null
    internal val liveExpected = HashMap<Pair<Long, Long>, Long>()
    /** The last messages that got their own number: chat and temporary number to the final one. */
    internal val sentAs = object : LinkedHashMap<Pair<Long, Long>, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Long, Long>, Long>?) = size > 50
    }
    internal class FileInfo(val chatId: Long, val name: String, val size: Long, val keep: Boolean = true)
    internal val fileInfo = HashMap<Int, FileInfo>()
    internal val queue = TgQueue()
    /** Files asked for by something other than being on the screen, and the ones only the screen wants (with how many places show them). */
    internal val asked = HashSet<Int>()
    internal val onScreen = HashMap<Int, Int>()
    internal val seenDown = HashMap<Int, Long>()
    internal val seenUp = HashMap<Int, Long>()
    internal val pendingUsage = HashMap<Long, LongArray>()
    internal var usageFlushed = 0L

    internal val _main = MutableStateFlow<List<TgChatRow>>(emptyList())
    internal val _archive = MutableStateFlow<List<TgChatRow>>(emptyList())
    val main: StateFlow<List<TgChatRow>> = _main.asStateFlow()
    /** A message that came in while the app is open, for the banner inside it: not kept. */
    internal val arrivals = kotlinx.coroutines.flow.MutableSharedFlow<TdApi.Message>(extraBufferCapacity = 4, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val archive: StateFlow<List<TgChatRow>> = _archive.asStateFlow()

    internal val _folders = MutableStateFlow(TgFolders())

    /** The folders of the account, as Telegram last said. */
    val folders: StateFlow<TgFolders> = _folders.asStateFlow()
    internal val _folderUnread = MutableStateFlow<Map<Int, Int>>(emptyMap())

    /** How many chats with something unread (and not silenced) each folder holds, as Telegram counts them; the key 0 is the list of all chats. */
    val folderUnread: StateFlow<Map<Int, Int>> = _folderUnread.asStateFlow()
    internal var folderOpen = 0
    internal val folderDone = HashSet<Int>()
    internal var folderBusy = false
    internal val _folder = MutableStateFlow<List<TgChatRow>>(emptyList())

    /** The chats of the folder chosen with [selectFolder] (empty when none is). */
    val folder: StateFlow<List<TgChatRow>> = _folder.asStateFlow()
    internal val ruled = HashSet<Long>()

    internal val _drafts = MutableStateFlow<List<TgChatRow>>(emptyList())

    /** The chats that hold a text left unsent (Telegram keeps it as the draft), the newest first. */
    val drafts: StateFlow<List<TgChatRow>> = _drafts.asStateFlow()

    internal val _outbox = MutableStateFlow<List<TgOutItem>>(emptyList())

    /** The messages of this account that are still sending or did not go, in any chat, as seen since the app opened. */
    val outbox: StateFlow<List<TgOutItem>> = _outbox.asStateFlow()

    internal val _external = MutableStateFlow<TgExternal?>(null)
    val external: StateFlow<TgExternal?> = _external.asStateFlow()

    internal val done = booleanArrayOf(false, false)
    internal val busy = booleanArrayOf(false, false)
    internal val _loads = MutableStateFlow(0)

    /** Goes up each time a page of chats came: a list that still shows its end asks for the next page. */
    val loads: StateFlow<Int> = _loads.asStateFlow()

    internal val _notice = MutableStateFlow<TgError?>(null)

    /** The last thing that went wrong, for a line on the page; [clearNotice] takes it away. */
    val notice: StateFlow<TgError?> = _notice.asStateFlow()
    fun clearNotice() { _notice.value = null }

    /** Shows [e] as the notice of the page (for what a tool outside the store could not do). */
    fun setNotice(e: TgError) { _notice.value = e }

    internal val _contacts = MutableStateFlow<List<TgContact>?>(null)
    val contacts: StateFlow<List<TgContact>?> = _contacts.asStateFlow()

    internal var openId = 0L
    internal var openTopic: TgTopic? = null
    /** The last message that was read when the open chat (or topic) came up, when something waited: the list starts after it. Null when nothing waited. */
    internal var openUnread: Long? = null
    /** A message of the open chat the screen has to show (0: none). */
    internal var jumpId = 0L
    /** What the topics of each forum hold unread, as the topics say it (the chat of a forum may not carry it), and the forums being asked now. */
    internal val forumUnread = HashMap<Long, Int>()
    /** What the updates of each forum last said (see forumsTouched). */
    internal val forumSaid = HashMap<String, String>()
    internal val forumBusy = HashSet<Long>()
    internal val forumAgain = HashSet<Long>()
    internal val _topicsTick = MutableStateFlow(0)
    /** Goes up each time something about the topics of a forum changed: the page of the topics asks again. */
    val topicsTick: StateFlow<Int> = _topicsTick.asStateFlow()
    internal var pinnedMessage: TdApi.Message? = null
    internal var sponsored: List<TdApi.SponsoredMessage> = emptyList()
    internal val sponsoredSeen = HashSet<Long>()
    internal val msgs = TreeMap<Long, TdApi.Message>()
    internal var atStart = false
    internal var loadingOlder = false
    internal var draftOpened = ""
    internal var draftKnown = false
    internal val viewed = HashSet<Long>()
    internal val viewedReactions = HashSet<Long>()
    internal var lastAction = 0L
    internal val _conv = MutableStateFlow<TgConv?>(null)
    val conv: StateFlow<TgConv?> = _conv.asStateFlow()

    internal fun fail(r: TdApi.Object, where: String = ""): Boolean {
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
    internal fun waiting(): Boolean {
        val left = floodLeft()
        if (left > 0) _notice.value = TgError.FloodWait(left)
        return left > 0
    }

    internal fun statusOf(c: TdApi.Chat?): TdApi.ChatMemberStatus? = when (val t = c?.type) {
        is TdApi.ChatTypeSupergroup -> supergroups[t.supergroupId]?.status
        is TdApi.ChatTypeBasicGroup -> basicGroups[t.basicGroupId]?.status
        else -> null
    }

    internal fun ensureGroup(c: TdApi.Chat?) {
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

    internal fun isForum(c: TdApi.Chat?): Boolean = (c?.type as? TdApi.ChatTypeSupergroup)?.let { supergroups[it.supergroupId]?.isForum } == true

    /** A chat that is a forum opens on its list of topics. */
    fun isForum(chatId: Long): Boolean = synchronized(lock) { isForum(chats[chatId]) }

    /** A forum opens as its list of topics, unless the person chose to read it as one chat. */
    fun showsTopics(chatId: Long): Boolean = synchronized(lock) { chats[chatId].let { isForum(it) && it?.viewAsTopics == true } }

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
    /** The chats that have stories to show now. */
    internal val stories = MutableStateFlow<Map<Long, TdApi.ChatActiveStories>>(emptyMap())

    internal suspend fun callTd(f: TdApi.Function<*>): TdApi.Object = call(f)
    /** Sent without waiting; a refusal shows as every other. */
    internal fun fireTd(f: TdApi.Function<*>) = fire(f)
    internal fun latestFile(f: TdApi.File): TgFile? = synchronized(lock) { faceIds.add(f.id); latest(f) }

    /** The face of a photo of a profile: the size nearest to 320 pixels, followed so that its file comes down. */
    internal fun faceOfChat(c: TdApi.Chat): TgFace? = synchronized(lock) { face(c.photo) }

    /** A photo of a profile as the viewer wants it: every size, followed like the faces. */
    internal fun photoOf(p: TdApi.ChatPhoto): TgMedia.Photo = synchronized(lock) {
        val sizes = p.sizes.orEmpty().sortedBy { it.width }.mapNotNull { s -> faceIds.add(s.photo.id); latest(s.photo)?.let { TgPic(it, s.width, s.height) } }
        TgMedia.Photo(sizes, p.minithumbnail?.data, p.sizes?.maxOfOrNull { it.width } ?: 0, p.sizes?.maxOfOrNull { it.height } ?: 0)
    }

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
    internal fun knowUser(u: TdApi.User) { synchronized(lock) { users[u.id] = u; forgetBuilt() } }
    internal fun knowGroups(sg: TdApi.Supergroup?, bg: TdApi.BasicGroup?) { synchronized(lock) { sg?.let { supergroups[it.id] = it }; bg?.let { basicGroups[it.id] = it }; publish() } }

    /** The chats [ids] as lines (asked of Telegram when the phone does not know them). */
    internal suspend fun chatRows(ids: LongArray?): List<TgChatRow> = chatsOf(ids)

    /** [messages] as bubbles of the chat [chatId], with no memory of them kept. */
    internal fun bubblesOf(messages: List<TdApi.Message>, chatId: Long): List<TgBubble> = synchronized(lock) { val c = chats[chatId]; messages.map { bubble(it, c) } }

    // ---- the list of chats

    /**
     * What the screens write for a service message (somebody joined, changed the name, pinned a message…): the code of what happened and the names, turned into a line by
     * whoever sets this (the words are in the resources of the app). Until it is set the code and the names are shown as they are.
     */
    @Volatile var serviceText: (String, List<String>) -> String = { code, args -> (listOf(code) + args).joinToString(" ") }

    internal fun userNames(ids: LongArray?): String = (ids ?: LongArray(0)).joinToString(", ") { id -> senderName(TdApi.MessageSenderUser(id)).orEmpty() }.ifBlank { "…" }

    // ---- folders, marks, the archive and its rule

    // ---- searches

    // ---- contacts

    suspend fun loadContacts() {
        val ids = (call(TdApi.GetContacts()) as? TdApi.Users)?.userIds ?: return
        val found = coroutineScope {
            ids.map { id -> async { synchronized(lock) { users[id] } ?: call(TdApi.GetUser(id)) as? TdApi.User } }.awaitAll().filterNotNull()
        }
        synchronized(lock) { found.forEach { users[it.id] = it }; forgetBuilt() }
        _contacts.value = synchronized(lock) { found.map { TgContact(it.id, userName(it).ifBlank { it.usernames?.editableUsername.orEmpty() }, it.phoneNumber.orEmpty(), face(it.profilePhoto), seenOf(it.status, now() / 1000)) } }.sortedBy { it.name.lowercase() }
    }

    // ---- the open conversation

    // ---- what the person does

    /**
     * Sends a text to the open chat, as an answer to [replyTo] (all of it, or only the part [quote]) when it is not 0, or to a message of another chat ([external]).
     * It goes without sound for the others when [silent]; at [at] (seconds since 1970) or when the other side is online ([whenOnline]) instead of now; with the preview of its link as [link] says.
     * The message comes back as an update, first still sending (a scheduled one only in the list of the scheduled ones).
     */
    fun send(
        text: String, replyTo: Long = 0, silent: Boolean = false, quote: TgQuote? = null, at: Long = 0, link: TgLinkOpt = TgLinkOpt.Normal, external: TgExternal? = null, whenOnline: Boolean = false, effect: Long = 0,
        /** Another chat than the open one (0: the open one), for a message that waited or was written from a list. */
        to: Long = 0,
    ) {
        val t = text.trim().take(MAX_TEXT)
        val open = synchronized(lock) { openId }
        val id = if (to != 0L) to else open
        if (t.isEmpty() || id == 0L || TgMarks.parse(t).text.isBlank()) return
        if (at != 0L && !TgWhen.valid(at, now() / 1000)) return
        val when_ = when {
            whenOnline -> TdApi.MessageSchedulingStateSendWhenOnline()
            at != 0L -> TdApi.MessageSchedulingStateSendAtDate(at.toInt(), 0)
            else -> null
        }
        fire(TdApi.SendMessage(id, if (id == open) topic() else null, replyOf(replyTo, quote, external), options(silent, when_, effect), null, body(t, linkOptions(link))))
    }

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

    /** The chat that is open now (0 for none). */
    val openChatId: Long get() = synchronized(lock) { openId }

    fun delete(messageId: Long, forAll: Boolean) = delete(listOf(messageId), forAll)

    /**
     * [messageIds] of the open chat to every chat of [to]; with [withoutAuthor] as new messages that do not say where they come from (a copy).
     * Nothing leaves a chat with protected content: the screen does not offer it, and this refuses it as well.
     */
    fun forward(messageIds: List<Long>, to: List<Long>, withoutAuthor: Boolean, removeCaption: Boolean = false, topics: Map<Long, Long> = emptyMap()) {
        val id: Long
        synchronized(lock) { id = openId; if (id == 0L || protectedOf(chats[id])) return }
        to.forEach { fire(TdApi.ForwardMessages(it, topics[it]?.let { t -> TdApi.MessageTopicForum(t.toInt()) }, id, messageIds.toLongArray(), null, withoutAuthor || removeCaption, removeCaption)) }
    }

    /**
     * The messages [ids] are on the screen and the screen is in front: Telegram is told they were read. Only incoming ones newer than what was read before,
     * each once. Nothing else marks a message as read.
     */
    fun view(ids: List<Long>) {
        // The reactions on the screen are seen, on a message of the other side or of this account (they are what the heart of the chat counts).
        val seen: List<Long>
        synchronized(lock) { seen = if (openId == 0L) emptyList() else ids.filter { msgs[it]?.unreadReactions?.isNotEmpty() == true && viewedReactions.add(it) } }
        if (seen.isNotEmpty()) fire(TdApi.ViewMessages(synchronized(lock) { openId }, seen.toLongArray(), TdApi.MessageSourceChatHistory(), false))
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

    /**
     * Where a file goes when the person downloaded it (a tap, not the rules of the automatic download): the folder "Media MetroGram" in Downloads, written by whoever sets this
     * (name of the file as shown, its path). Never for a chat that forbids saving. Null: nothing is copied.
     */
    @Volatile var saveDownload: ((java.io.File, String) -> Unit)? = null
    internal val wanted = HashSet<Int>()
    /** Files the person chose to save with the command of the message: kept even if they are voice messages. */
    internal val forced = HashSet<Int>()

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

    internal val _transfers = MutableStateFlow<List<TgTransfer>>(emptyList())

    /** The big downloads: running, waiting, paused, failed and the last few done. */
    val transfers: StateFlow<List<TgTransfer>> = _transfers.asStateFlow()

    /** How many times a download that failed was put in the line again. */
    internal val tries = HashMap<Int, Int>()

    /** The files the line started that TDLib last said were not whole: only one of these may be written off when it stops (an update before the start says nothing). */
    internal val moving = HashSet<Int>()

    internal var progressAt = 0L

    // ---- gallery

    internal val galleryFiles = HashSet<Int>()
    internal val _galleryTick = MutableStateFlow(0)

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

    /**
     * Sends [items] (files already in the private cache, see [TgOut]) to the open chat with a [caption] on the first: one message, or an album when there are more.
     * The files are deleted when the send is done, or at once when Telegram refuses it.
     */
    fun sendMedia(items: List<TgOutgoing>, caption: String, replyTo: Long = 0, to: Long = 0, captionAbove: Boolean = false, toTopic: TdApi.MessageTopic? = null) {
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
                val r = if (contents.size == 1) call(TdApi.SendMessage(id, if (to != 0L) toTopic else topic(), if (to != 0L) null else reply(replyTo), null, null, contents[0]))
                else call(TdApi.SendMessageAlbum(id, if (to != 0L) toTopic else topic(), if (to != 0L) null else reply(replyTo), null, contents.toTypedArray()))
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
    suspend fun sendShared(chatId: Long, text: String, items: List<TgOutgoing>, inTopic: Long? = null): Boolean {
        val where = inTopic?.let { TdApi.MessageTopicForum(it.toInt()) }
        val t = text.take(MAX_TEXT)
        if (waiting() || (t.isBlank() && items.isEmpty())) { items.forEach { TgOut.drop(it.file) }; return false }
        if (t.isNotBlank()) {
            val r = call(TdApi.SendMessage(chatId, where, null, null, null, TdApi.InputMessageText(TdApi.FormattedText(t, emptyArray()), null, true)))
            if (r !is TdApi.Message) { fail(r); items.forEach { TgOut.drop(it.file) }; return false }
        }
        if (items.isNotEmpty()) sendMedia(items, "", to = chatId, toTopic = where)
        return true
    }

    internal val _voiceDrafts = MutableStateFlow<Map<Long, TgVoice>>(emptyMap())

    /** The voice messages recorded and not sent yet, one for each chat: the person listens to it again, sends it or throws it away. The files are in the private cache. */
    val voiceDrafts: StateFlow<Map<Long, TgVoice>> = _voiceDrafts.asStateFlow()

    // ---- pinned messages

    // ---- reactions

    /** The emoji that can be put on [messageId] of the open chat, in the order Telegram gives them (the ones that need Premium are left out). */
    /** The custom emoji that can be put on [messageId]: only for Premium accounts. */
    suspend fun customReactions(messageId: Long): List<Long> {
        val id = synchronized(lock) { openId }
        if (id == 0L || !TgPremium.on.value) return emptyList()
        val r = call(TdApi.GetMessageAvailableReactions(id, messageId, 8)) as? TdApi.AvailableReactions ?: return emptyList()
        return (r.recentReactions.orEmpty().toList() + r.topReactions.orEmpty().toList() + r.popularReactions.orEmpty().toList()).filterNotNull().mapNotNull { (it.type as? TdApi.ReactionTypeCustomEmoji)?.customEmojiId }.distinct().take(8)
    }

    suspend fun availableReactions(messageId: Long): List<String> {
        val id = synchronized(lock) { openId }
        if (id == 0L) return emptyList()
        val r = call(TdApi.GetMessageAvailableReactions(id, messageId, 8)) as? TdApi.AvailableReactions ?: return emptyList()
        return (r.recentReactions.orEmpty().toList() + r.topReactions.orEmpty().toList() + r.popularReactions.orEmpty().toList()).filterNotNull().filter { !it.needsPremium }.mapNotNull { (it.type as? TdApi.ReactionTypeEmoji)?.emoji }.distinct().take(8)
    }

    /** Puts [emoji] on a message, or takes the one of this account away when it is [mine] already. */
    /** The plain emoji that a custom emoji stands for (asked of Telegram once, the first time a reaction with it is seen). */
    internal val customEmojis = HashMap<Long, String>()
    internal val customAsked = HashSet<Long>()
    internal val richAsked = HashSet<Pair<Long, Long>>()

    // ---- sponsored messages (the terms of the API of Telegram: shown in public channels, marked, never hidden or filtered)

    internal fun sponsoredOf(m: TdApi.SponsoredMessage): TgSponsored {
        val words = wordsOf(m.content)?.text.orEmpty().ifBlank { previewOf(m.content).text }
        return TgSponsored(m.messageId, m.title.orEmpty(), words, m.buttonText.orEmpty(), m.sponsor?.info.orEmpty(), m.additionalInfo.orEmpty(), m.sponsor?.url.orEmpty(), m.canBeReported, m.isRecommended)
    }

    // ---- topics and threads

    /** The topics of the forum [chatId] (the first page, newest activity first), with the line of the last message. */
    suspend fun topics(chatId: Long, query: String = ""): List<TgTopicRow> {
        val r = call(TdApi.GetForumTopics(chatId, query, 0, false, false, 0, 0, 0, 100)).also(::fail) as? TdApi.ForumTopics ?: return emptyList()
        if (query.isEmpty()) synchronized(lock) { countTopics(chatId, r.topics.orEmpty().filterNotNull().map { topicRow(it) }) }
        return r.topics.orEmpty().filterNotNull().map { topicRow(it) }
    }

    // ---- messages that wait for their time

    internal fun scheduledOf(m: TdApi.Message): Int = when (val x = m.schedulingState) {
        is TdApi.MessageSchedulingStateSendAtDate -> x.sendDate
        is TdApi.MessageSchedulingStateSendWhenOnline -> -1
        else -> 0
    }

    // ---- saved messages

    /** The chat with oneself (made when it is the first time), or null. */
    suspend fun saved(): Long? {
        val me = meId.takeIf { it != 0L } ?: (call(TdApi.GetMe()) as? TdApi.User)?.also { u -> synchronized(lock) { meId = u.id; users[u.id] = u; publish() } }?.id?.takeIf { it != 0L } ?: return null
        return privateChat(me)
    }

    // ---- what is typed: names, tags, commands and emoji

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

    // ---- drafts and the outbox

    /** The draft of [chatId] is thrown away (Telegram keeps none any more). */
    fun discardDraft(chatId: Long) { scope.launch { call(TdApi.SetChatDraftMessage(chatId, null, null)) } }

    companion object {
        /** Longer with Premium: see [TgPremium]. */
        @Volatile var MAX_CAPTION = 1024
        const val PAGE_CHATS = 30
        const val PAGE_MESSAGES = 30
        internal const val MAX_ROUNDS = 12
        @Volatile var MAX_TEXT = 4096
        const val WRITING_MS = 6000L
        const val ACTION_EVERY_MS = 5000L
        const val GALLERY_PAGE = 60

        /** Files from this size go through the queue; smaller ones (previews, voice messages, small pictures) start at once. */
        const val QUEUE_MIN = 1L shl 20

        /** The smart download takes nothing bigger than this. */
        const val SMART_MAX = 200L shl 20
        const val MAX_TRIES = 3
    }
}
