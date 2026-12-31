package com.metrowin.metrogram.telegram

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import org.drinkless.tdlib.TdApi

/** A made-up Telegram for looking at the screens without an account: only in the debug build, opened with the extra `demo` (see [Telegram]). */
class TgDemo : TdGateway {
    private val queue = Channel<TdApi.Object>(Channel.UNLIMITED)
    override val updates: Flow<TdApi.Object> = queue.receiveAsFlow()
    private val now = (System.currentTimeMillis() / 1000).toInt()

    private val scope = CoroutineScope(Dispatchers.Default)

    // Real files for the media: pictures are drawn here, a video and sounds are pushed by hand into this folder (see docs/telegram.md).
    init { com.metrowin.metrogram.call.Calls.engine = { com.metrowin.metrogram.call.DemoCallEngine } }

    private var call: TdApi.Call? = null

    private fun say(state: TdApi.CallState) { call?.let { queue.trySend(TdApi.UpdateCall(TdApi.Call(it.id, it.uniqueId, it.userId, it.isOutgoing, it.isVideo, state))) } }

    private fun newCall(userId: Long, outgoing: Boolean, video: Boolean) {
        call = TdApi.Call((call?.id ?: 0) + 1, 0, userId, outgoing, video, TdApi.CallStatePending(true, false))
        say(call!!.state)
    }

    private fun connect() = scope.launch {
        say(TdApi.CallStateExchangingKeys())
        delay(500)
        say(TdApi.CallStateReady(TdApi.CallProtocol(true, true, 65, 92, arrayOf("9.0.0")), emptyArray(), "", ByteArray(256), arrayOf("🐧", "🚀", "🎲", "🌵"), true, false, ""))
    }

    private val dir = File("/data/data/com.metrowin.metrogram/files/demo").apply { mkdirs() }
    private val done = HashSet<Int>()

    private fun file(id: Int, size: Long, state: Int = 0, got: Long = 0): TdApi.File {
        val name = demoName(id)
        val path = if (state == 2) File(dir, name).path else ""
        return TdApi.File(id, size, 0, TdApi.LocalFile(path, true, true, state == 1, state == 2, 0, 0, if (state == 2) size else got), TdApi.RemoteFile("r$id", "u$id", false, false, 0))
    }

    private fun demoBirthday(userId: Long): TdApi.Birthdate? = when (userId) {
        1L -> java.time.LocalDate.now().plusDays(3).let { TdApi.Birthdate(it.dayOfMonth, it.monthValue, 1990) }
        5L -> java.time.LocalDate.now().plusDays(12).let { TdApi.Birthdate(it.dayOfMonth, it.monthValue, 0) }
        else -> null
    }

    private fun demoName(id: Int) = when (id) { 201 -> "video.mp4"; 202 -> "thumb.jpg"; 211 -> "voice.m4a"; 221 -> "song.m4a"; 231 -> "report.pdf"; 241 -> "sticker.webp"; 242 -> "tgs.tgs"; 243 -> "anim.webm"; else -> "p$id.jpg" }

    private fun draw(id: Int, f: File) {
        val w = if (id % 2 == 0) 1280 else 320
        val h = w * 3 / 4
        val colors = intArrayOf(Color.rgb(40 + id * 37 % 180, 90 + id * 59 % 140, 160 + id * 13 % 90), Color.rgb(250 - id * 17 % 120, 140 + id * 23 % 100, 40 + id * 41 % 100))
        val bmp = createBitmap(w, h)
        val c = Canvas(bmp)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP) })
        c.drawText("demo $id", w * 0.1f, h * 0.55f, Paint().apply { color = Color.WHITE; textSize = h / 5f; isAntiAlias = true })
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    private fun make(id: Int) {
        val f = File(dir, demoName(id))
        if (f.exists()) return
        if (id == 241) { draw(id, f); return }
        if (id == 243) { javaClass.classLoader?.getResourceAsStream("demo_sticker.webm")?.use { f.writeBytes(it.readBytes()) }; return }
        if (id in 101..160 || id in 301..312) draw(id, f) else if (id == 202) draw(1, f) else if (id == 231) f.writeText("%PDF-1.4 demo")
    }

    private var nextMessage = 1000L
    private var nextFile = 5000

    private fun local(path: String): TdApi.File {
        val n = File(path).length()
        return TdApi.File(nextFile++, n, 0, TdApi.LocalFile(path, false, false, false, true, 0, 0, n), TdApi.RemoteFile("", "", true, false, n / 3))
    }

    /** The message that a send makes: first still sending (with a file half uploaded), a moment later sent. */
    private fun echo(chat: Long, c: TdApi.InputMessageContent, album: Long = 0): TdApi.Message {
        val content: TdApi.MessageContent = when (c) {
            is TdApi.InputMessageText -> TdApi.MessageText(c.text, null, null)
            is TdApi.InputMessagePhoto -> TdApi.MessagePhoto(TdApi.Photo(false, null, arrayOf(TdApi.PhotoSize("x", local((c.photo.photo as TdApi.InputFileLocal).path), c.photo.width, c.photo.height, IntArray(0)))), null, c.caption, false, false, false)
            is TdApi.InputMessageDocument -> (c.document.document as TdApi.InputFileLocal).path.let { TdApi.MessageDocument(TdApi.Document(File(it).name, "", null, null, local(it)), c.caption) }
            is TdApi.InputMessageVoiceNote -> TdApi.MessageVoiceNote(TdApi.VoiceNote(c.voiceNote.duration, ByteArray(0), "audio/ogg", null, local((c.voiceNote.voiceNote as TdApi.InputFileLocal).path)), c.caption, false)
            is TdApi.InputMessageLocation -> TdApi.MessageLocation().apply { location = c.location }
            is TdApi.InputMessageContact -> TdApi.MessageContact(c.contact)
            else -> TdApi.MessageText(TdApi.FormattedText("?", emptyArray()), null, null)
        }
        val m = media(nextMessage++, chat, content, true, 0, album).apply { sendingState = TdApi.MessageSendingStatePending() }
        queue.trySend(TdApi.UpdateNewMessage(m))
        scope.launch {
            delay(4000)
            val sent = media(nextMessage++, chat, content, true, 0, album)
            queue.trySend(TdApi.UpdateMessageSendSucceeded(sent, m.id))
        }
        return m
    }

    private fun pic(small: Int, big: Int, mini: Int) = TdApi.Photo(false, TdApi.Minithumbnail(8, 6, miniBytes(mini)), arrayOf(
        TdApi.PhotoSize("m", file(small, 20_000), 320, 240, IntArray(0)), TdApi.PhotoSize("x", file(big, 900_000), 1280, 960, IntArray(0)),
    ))

    /** A tiny JPEG of two colours, the blurred preview that comes inside a message. */
    private fun miniBytes(seed: Int): ByteArray {
        val bmp = createBitmap(8, 6)
        bmp.eraseColor(Color.rgb(40 + seed * 37 % 180, 90 + seed * 59 % 140, 160 + seed * 13 % 90))
        return java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 50, it) }.toByteArray()
    }

    private fun media(id: Long, chat: Long, content: TdApi.MessageContent, out: Boolean = false, ago: Int = 100, album: Long = 0) = TdApi.Message().apply {
        this.id = id; chatId = chat; isOutgoing = out; date = now - ago; senderId = TdApi.MessageSenderUser(chat); this.content = content; mediaAlbumId = album
    }

    private fun fmt(t: String) = TdApi.FormattedText(t, emptyArray())

    private fun pollOf(id: Long, question: String, vararg texts: String, build: TdApi.Poll.() -> Unit = {}) = TdApi.Poll().apply {
        this.id = id; this.question = fmt(question); type = TdApi.PollTypeRegular(); isAnonymous = true; totalVoterCount = 0
        options = texts.mapIndexed { i, t -> TdApi.PollOption().apply { this.id = "$i"; text = fmt(t) } }.toTypedArray()
        build()
    }

    private fun quiz() = pollOf(78, "Which planet is the closest to the sun?", "Venus", "Mercury", "Mars") {
        type = TdApi.PollTypeQuiz(intArrayOf(1), fmt("Mercury is the closest."), null)
    }

    private fun publicPoll() = pollOf(79, "Pizza on Friday?", "Yes", "No") { isAnonymous = false; canGetVoters = true; totalVoterCount = 2 }

    private fun longPost() = (1..40).joinToString("\n\n") { "Paragraph $it. The long post of the demo goes on and on, so that the reading mode has something to cut into pages: a few lines of calm text, then another few." }

    private fun botUser() = TdApi.User().apply {
        id = 8; firstName = "Demo"; lastName = "Bot"; type = TdApi.UserTypeBot()
        usernames = TdApi.Usernames(arrayOf("demo_bot"), emptyArray(), "demo_bot", emptyArray(), "")
    }

    private fun botHistory(): List<TdApi.Message> {
        val keyboard = text(61, 8, "Pick one:", false, 100, from = 8).apply {
            replyMarkup = TdApi.ReplyMarkupShowKeyboard(arrayOf(arrayOf(TdApi.KeyboardButton("Weather", 0, null, TdApi.KeyboardButtonTypeText()), TdApi.KeyboardButton("News", 0, null, TdApi.KeyboardButtonTypeText()))), false, true, false, false, false, "Say something")
        }
        val inline = text(60, 8, "Hi, I am a demo bot. Try the buttons.", false, 200, from = 8).apply {
            replyMarkup = TdApi.ReplyMarkupInlineKeyboard(arrayOf(
                arrayOf(TdApi.InlineKeyboardButton("Count", 0, null, TdApi.InlineKeyboardButtonTypeCallback("count".toByteArray())), TdApi.InlineKeyboardButton("Site", 0, null, TdApi.InlineKeyboardButtonTypeUrl("https://example.org"))),
                arrayOf(TdApi.InlineKeyboardButton("Mini app", 0, null, TdApi.InlineKeyboardButtonTypeWebApp("https://example.org/app"))),
            ), false)
        }
        return listOf(keyboard, inline)
    }

    private fun demoSticker(id: Int, emoji: String) = TdApi.Sticker(id.toLong(), 7, 512, 512, emoji, TdApi.StickerFormatWebp(), null, null, file(241, 12_000))

    private fun demoGif(id: Int) = TdApi.Animation(3, 320, 240, "demo$id.mp4", "video/mp4", false, null, TdApi.Thumbnail(TdApi.ThumbnailFormatJpeg(), 320, 240, file(301, 20_000)), file(303 + id, 200_000))

    private fun mediaHistory(chat: Long): List<TdApi.Message> {
        val none = TdApi.FormattedText("", emptyArray())
        val link = TdApi.LinkPreview().apply {
            url = "https://example.org/notes"; displayUrl = "example.org/notes"; siteName = "Example Notes"; title = "How to take better notes"
            description = TdApi.FormattedText("Five small habits that make a page of notes worth reading again.", emptyArray()); type = TdApi.LinkPreviewTypeArticle(TdApi.Photo(false, null, arrayOf(TdApi.PhotoSize("x", file(312, 90_000), 800, 450, IntArray(0)))))
        }
        val poll = TdApi.Poll().apply {
            id = 77; question = TdApi.FormattedText("Where do we meet?", emptyArray()); type = TdApi.PollTypeRegular(); isAnonymous = true; totalVoterCount = 0
            options = arrayOf("The lake", "The old mill", "My place").mapIndexed { i, t -> TdApi.PollOption().apply { this.id = "$i"; text = TdApi.FormattedText(t, emptyArray()) } }.toTypedArray()
        }
        val tracked = TdApi.LinkPreview().apply {
            url = "https://shop.example.com/p?id=7&utm_source=tg&fbclid=abc"; displayUrl = "shop.example.com/p"; siteName = "Example Shop"; title = "A lamp"
            description = TdApi.FormattedText("The link carries tracking: the question shows the real site and the clean address.", emptyArray()); type = TdApi.LinkPreviewTypeUnsupported()
        }
        return listOf(
            // L8: a link with tracking, and a program that wears the name of an invoice (it asks before it opens).
            media(48, chat, TdApi.MessageText(TdApi.FormattedText("Offer: https://shop.example.com/p?id=7&utm_source=tg&fbclid=abc", emptyArray()), tracked, null), ago = 2),
            media(48, chat, TdApi.MessageSticker(TdApi.Sticker(3, 1, 128, 128, "🔴", TdApi.StickerFormatWebm(), null, null, file(243, 3_000, 2).also { make(243) }), false), ago = 1).apply { effectId = 1 },
            media(47, chat, TdApi.MessageDocument(TdApi.Document("invoice.pdf.exe", "application/pdf", null, null, file(231, 250_000)), none), ago = 3),
            // L4: a long post (the reader), a place shared live, a quiz of mine that can be closed, and a public poll that shows who voted.
            media(46, chat, TdApi.MessageText(TdApi.FormattedText(longPost(), emptyArray()), null, null), ago = 5),
            media(45, chat, TdApi.MessageLiveLocation(TdApi.LiveLocation(TdApi.Location(45.4641, 9.1919, 0.0), 900, 0, 0), 900), out = true, ago = 8),
            media(44, chat, TdApi.MessagePoll(quiz(), null, null, false), out = true, ago = 10),
            media(43, chat, TdApi.MessagePoll(publicPoll(), null, null, false), ago = 12),
            // A picture to see once (the tile only; it is opened after a question) and a voice message not heard yet (the queue of voice messages starts from it).
            media(42, chat, TdApi.MessageVoiceNote(TdApi.VoiceNote(7, ByteArray(0), "audio/ogg", null, file(211, 14_000)), none, false), ago = 20),
            media(41, chat, TdApi.MessagePhoto(pic(107, 108, 8), null, none, false, false, true), ago = 25),
            media(40, chat, TdApi.MessagePoll(poll, null, null, false), ago = 30),
            media(39, chat, TdApi.MessageContact(TdApi.Contact("+39 333 1234567", "Grace", "Hopper", "", 9)), ago = 60),
            media(38, chat, TdApi.MessageLocation().apply { location = TdApi.Location(45.4641, 9.1919, 0.0) }, ago = 90),
            media(37, chat, TdApi.MessageDocument(TdApi.Document("report.pdf", "application/pdf", null, null, file(231, 250_000)), none), ago = 120),
            media(36, chat, TdApi.MessageAudio(TdApi.Audio(185, "Blue Hour", "The Night Owls", "song.m4a", "audio/mp4", null, null, emptyArray(), file(221, 3_000_000)), none), ago = 150),
            media(35, chat, TdApi.MessageVoiceNote(TdApi.VoiceNote(7, ByteArray(0), "audio/ogg", null, file(211, 14_000)), none, false), ago = 180),
            media(34, chat, TdApi.MessageVideo(TdApi.Video(4, 360, 800, "clip.mp4", "video/mp4", false, true, TdApi.Minithumbnail(4, 8, miniBytes(7)), TdApi.Thumbnail(TdApi.ThumbnailFormatJpeg(), 320, 240, file(202, 8000)), file(201, 5_000_000)), emptyArray(), emptyArray(), null, 0, TdApi.FormattedText("The lake, yesterday", emptyArray()), false, false, false), ago = 210),
            media(33, chat, TdApi.MessagePhoto(pic(105, 106, 5), null, none, false, false, false), ago = 240, album = 8),
            media(32, chat, TdApi.MessagePhoto(pic(103, 104, 3), null, TdApi.FormattedText("Sunrise, from the ridge", emptyArray()), false, false, false), ago = 240, album = 8),
            media(31, chat, TdApi.MessageSticker(TdApi.Sticker(1, 1, 512, 512, "😀", TdApi.StickerFormatWebp(), null, null, file(241, 12_000)), false), ago = 270),
            media(30, chat, TdApi.MessageSticker(TdApi.Sticker(2, 1, 512, 512, "🎉", TdApi.StickerFormatTgs(), null, null, file(242, 12_000)), false), ago = 280),
            media(29, chat, TdApi.MessagePhoto(pic(101, 102, 1), null, TdApi.FormattedText("Look at this", emptyArray()), false, false, false), out = true, ago = 300),
            media(28, chat, TdApi.MessageText(TdApi.FormattedText("Notes: https://example.org/notes", emptyArray()), link, null), ago = 330),
        )
    }

    /** What TDLib sends at the start for every group it knows (the screens read it before a chat is opened). */
    private fun supergroup(n: Int) = TdApi.Supergroup().apply {
        id = n.toLong(); memberCount = 41 + n; isChannel = n == 4; isForum = n == 6
        status = if (n == 3 || n == 6) TdApi.ChatMemberStatusAdministrator(true, TdApi.ChatAdministratorRights().apply { canManageTopics = true; canPinMessages = true; canDeleteMessages = true; canRestrictMembers = true; canInviteUsers = true; canChangeInfo = true; canManageVideoChats = true }) else TdApi.ChatMemberStatusMember(0)
        usernames = TdApi.Usernames(arrayOf("demo_$n"), emptyArray(), "demo_$n", emptyArray(), "")
    }.also { queue.trySend(TdApi.UpdateSupergroup(it)) }

    private fun demoFolder(id: Int, name: String) = TdApi.ChatFolderInfo(id, TdApi.ChatFolderName(TdApi.FormattedText(name, emptyArray()), false), null, 0, false, false)

    private fun demoMembers() = arrayOf(1L, 5L, 6L).mapIndexed { i, u ->
        TdApi.ChatMember().apply { memberId = TdApi.MessageSenderUser(u); status = if (i == 0) TdApi.ChatMemberStatusCreator(false, true) else TdApi.ChatMemberStatusMember(0) }
    }.toTypedArray()

    /** Posts of the made-up group (3) and channel (4): pinned message, reactions, views, signature, comments. */
    private fun groupPosts(chat: Long): List<TdApi.Message> {
        val a = text(31, chat, if (chat == 4L) "Sunrise over the lake: the ridge path opens on Saturday." else "Sunday at 7? Bring water.", false, 700, from = 1)
        val b = text(30, chat, if (chat == 4L) "Winter hours start next week." else "House rules: be kind, no spam.", false, 1200, from = 5)
        if (chat == 4L) {
            a.authorSignature = "Editor"; b.authorSignature = "Editor"
            a.interactionInfo = TdApi.MessageInteractionInfo().apply { viewCount = 1834; replyInfo = TdApi.MessageReplyInfo().apply { replyCount = 12 } }
            b.interactionInfo = TdApi.MessageInteractionInfo().apply { viewCount = 976 }
        } else {
            a.isPinned = true; b.isPinned = true
            a.interactionInfo = TdApi.MessageInteractionInfo().apply { reactions = TdApi.MessageReactions().apply { reactions = arrayOf(TdApi.MessageReaction().apply { type = TdApi.ReactionTypeEmoji("👍"); totalCount = 3; isChosen = false }) } }
        }
        return listOf(a, b)
    }

    private companion object { const val DEMO_ME = 99L }

    init { queue.trySend(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateWaitTdlibParameters())) }

    private fun text(id: Long, chat: Long, t: String, out: Boolean, ago: Int, from: Long = chat) = TdApi.Message().apply {
        this.id = id; chatId = chat; isOutgoing = out; date = now - ago; senderId = TdApi.MessageSenderUser(from)
        content = TdApi.MessageText(TdApi.FormattedText(t, emptyArray()), null, null)
    }

    private fun chat(id: Long, title: String, order: Long, last: TdApi.Message?, unread: Int = 0, pinned: Boolean = false, type: TdApi.ChatType = TdApi.ChatTypePrivate(id)) = TdApi.Chat().apply {
        this.id = id; this.title = title; this.type = type; lastMessage = last; unreadCount = unread
        positions = arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), order, pinned, null))
        notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = if (id == 3L) 3600 else 0 }
        permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true; canSendPhotos = true; canSendVoiceNotes = true; canSendDocuments = true; canPinMessages = true; canInviteUsers = true }
        if (id == 3L) unreadMentionCount = 1
        // The administrator tools: the demo group (3) lets the person post as itself or as a channel and has people who wait to join; every chat can be reported.
        if (id == 3L) { messageSenderId = TdApi.MessageSenderUser(DEMO_ME); pendingJoinRequests = TdApi.ChatJoinRequestsInfo(2, longArrayOf(5, 6)); messageAutoDeleteTime = 0 }
        canBeReported = id != DEMO_ME
        // The folders of the account: Work holds Ada, Family holds the family group; Bob was marked unread by hand.
        if (id == 1L) positions += TdApi.ChatPosition(TdApi.ChatListFolder(3), order, false, null)
        if (id == 2L) positions += TdApi.ChatPosition(TdApi.ChatListFolder(4), order, false, null)
        if (id == 5L) isMarkedAsUnread = true
        if (id == 1L || id == 2L) photo = TdApi.ChatPhotoInfo(file(300 + id.toInt(), 6000), file(310 + id.toInt(), 90_000), TdApi.Minithumbnail(8, 6, miniBytes(id.toInt())), false, false)
    }

    /** Notifications need these two options (see the notifier): when they come, a few made-up messages arrive from Bob (private) and Family (group), one every 25 seconds. A message with the word "deadline" also comes in the muted group (3), for the watched words of focus and alerts. */
    private var incoming: kotlinx.coroutines.Job? = null

    private fun startIncoming() {
        if (incoming != null) return
        incoming = scope.launch {
            delay(5000)
            queue.trySend(TdApi.UpdateNewMessage(text(2100L, 3, "The deadline moved to Friday (demo)", false, 0, from = 6)))
            repeat(4) { n ->
                val bob = n % 2 == 0
                val chat = if (bob) 5L else 2L
                val m = text(2000L + n, chat, if (bob) "Are you free tonight? (demo $n)" else "Mum: who takes the dog out? (demo $n)", false, 0, from = if (bob) 5 else 1)
                queue.trySend(TdApi.UpdateNotificationGroup(if (bob) 105 else 102, TdApi.NotificationGroupTypeMessages(), chat, chat, 1, n / 2 + 1, arrayOf(TdApi.Notification(700 + n, now, false, TdApi.NotificationTypeNewMessage(m, true))), IntArray(0)))
                queue.trySend(TdApi.UpdateUnreadMessageCount(TdApi.ChatListMain(), 17 + n, 4 + n))
                delay(25_000)
            }
        }
    }

    /** A draft left in Bob Stone, a chat that has messages to send later, and one message that did not go (it shows in the list of unsent messages). */
    private fun demoWriting(chats: List<TdApi.Chat>) {
        chats.first { it.id == 5L }.draftMessage = TdApi.DraftMessage(null, now - 600, TdApi.DraftMessageContentText(TdApi.FormattedText("Are you free on Saturday?", emptyArray()), null), 0, null)
        chats.first { it.id == 1L }.hasScheduledMessages = true
        scope.launch {
            delay(1500)
            val failed = text(40, 2, "Who takes the dog out?", true, 30).apply { sendingState = TdApi.MessageSendingStatePending(1) }
            queue.trySend(TdApi.UpdateNewMessage(failed))
            queue.trySend(TdApi.UpdateMessageSendFailed(text(41, 2, "Who takes the dog out?", true, 30).apply { sendingState = TdApi.MessageSendingStateFailed() }, 40, TdApi.Error(500, "Network is down (demo)")))
        }
    }

    private fun demoSecret() = TdApi.SecretChat(3, 7, TdApi.SecretChatStateReady(), true, ByteArray(32) { (it * 7 + 3).toByte() }, 144)

    private val groupCall = com.metrowin.metrogram.call.DemoGroupCall { queue.trySend(it) }

    override suspend fun send(function: TdApi.Function<*>): TdApi.Object = groupCall.answer(function) ?: when (function) {
        is TdApi.GetMessageEffect -> TdApi.MessageEffect(function.effectId, null, "🎉", false, TdApi.MessageEffectTypeEmojiReaction(null, webm()))
        is TdApi.GetInstalledBackgrounds -> TdApi.Backgrounds(arrayOf(demoBackground(1, 0xFF203A60.toInt(), 0xFF0B7A75.toInt()), demoBackground(2, 0xFF5B2A86.toInt(), 0xFFE51400.toInt())))
        is TdApi.SetChatBackground -> TdApi.Ok().also { queue.trySend(TdApi.UpdateChatBackground(function.chatId, TdApi.ChatBackground(demoBackground(1, 0xFF203A60.toInt(), 0xFF0B7A75.toInt()), 0))) }
        is TdApi.SetChatTheme -> TdApi.Ok().also { queue.trySend(TdApi.UpdateChatTheme(function.chatId, (function.theme as? TdApi.InputChatThemeEmoji)?.let { TdApi.ChatThemeEmoji(it.name) })) }
        is TdApi.GetBusinessChatLinks -> TdApi.BusinessChatLinks(arrayOf(TdApi.BusinessChatLink("https://t.me/m/demo", TdApi.FormattedText("Hello", emptyArray()), "Orders", 3)))
        is TdApi.GetBusinessConnectedBot -> TdApi.Error(404, "Not Found")
        is TdApi.LoadQuickReplyShortcuts -> TdApi.Ok().also {
            queue.trySend(TdApi.UpdateQuickReplyShortcut(TdApi.QuickReplyShortcut(1, "hello", TdApi.QuickReplyMessage(1, null, true, 0, 0, 0, TdApi.MessageText(TdApi.FormattedText("Hello! How can I help?", emptyArray()), null, null), null), 1)))
            queue.trySend(TdApi.UpdateQuickReplyShortcuts(intArrayOf(1)))
        }
        is TdApi.GetDefaultEmojiStatuses -> TdApi.EmojiStatusCustomEmojis(longArrayOf(1, 2, 3))
        is TdApi.GetThemedEmojiStatuses -> TdApi.EmojiStatusCustomEmojis(LongArray(0))
        is TdApi.GetRecentEmojiStatuses -> TdApi.EmojiStatuses(emptyArray())
        is TdApi.GetCustomEmojiStickers -> TdApi.Stickers(function.customEmojiIds.map { webm() }.toTypedArray())
        is TdApi.SetOption -> { if (function.name == "notification_group_count_max") startIncoming(); TdApi.Ok() }
        is TdApi.SetTdlibParameters -> { queue.trySend(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady())); TdApi.Ok() }
        is TdApi.GetMe -> TdApi.User().apply { id = DEMO_ME; firstName = "Demo"; lastName = "Account"; phoneNumber = "393330000000"; usernames = TdApi.Usernames(arrayOf("demo_account"), emptyArray(), "demo_account", emptyArray(), "") }
        // Messages to be sent later (chat 1 has one), and who a group message can be answered in private (Hiking club only).
        is TdApi.GetChatScheduledMessages -> if (function.chatId == 1L) TdApi.Messages(1, arrayOf(text(50, 1, "Happy birthday! (scheduled)", true, 0).apply { schedulingState = TdApi.MessageSchedulingStateSendAtDate(now + 86_400, 0) })) else TdApi.Messages(0, emptyArray())
        is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canBeRepliedInAnotherChat = function.chatId == 3L; canBeDeletedForAllUsers = true; canGetLink = function.chatId == 3L || function.chatId == 4L }
        is TdApi.GetMessageLink -> TdApi.MessageLink("https://t.me/demo_${function.chatId}/${function.messageId}", false)
        is TdApi.LoadChats -> {
            if (function.chatList is TdApi.ChatListMain) {
                demoExtras()
                listOf(
                    chat(1, "Ada Lovelace", 60, text(10, 1, "See you at eight, bring the notes", false, 300), unread = 2, pinned = true),
                    chat(2, "Family", 50, text(11, 2, "Mum: dinner is ready", false, 4000), unread = 14, type = TdApi.ChatTypeBasicGroup(2)),
                    chat(3, "Hiking club", 40, text(12, 3, "Sunday at 7?", true, 9000), type = TdApi.ChatTypeSupergroup(3, false)).apply { videoChat = TdApi.VideoChat(77, true, null) },
                    chat(4, "Daily news", 30, TdApi.Message().apply { id = 13; chatId = 4; date = now - 20000; content = TdApi.MessagePhoto(null, null, TdApi.FormattedText("Sunrise over the lake", emptyArray()), false, false, false) }, unread = 1, type = TdApi.ChatTypeSupergroup(4, true)),
                    chat(5, "Bob Stone", 20, text(14, 5, "ok", false, 90000)),
                    chat(6, "Makers forum", 10, text(15, 6, "New rules in Rules", false, 7000, from = 6), type = TdApi.ChatTypeSupergroup(6, false)),
                    chat(7, "Eve Secret", 70, text(16, 7, "Same place, same time", false, 600), type = TdApi.ChatTypeSecret(3, 7)),
                    chat(8, "Demo Bot", 80, text(60, 8, "Hi, I am a demo bot. Try the buttons.", false, 200), type = TdApi.ChatTypePrivate(8)).apply { replyMarkupMessageId = 61 },
                    // L8: a stranger who wrote first with a fraud-like message and a bank-like link (the bar of Telegram offers to report or block); in the box of requests when it is on.
                    chat(9, "Postepay Assistenza", 85, text(70, 9, "Your card is blocked. Verify now: https://postepay-verifica.com/x?utm_source=sms", false, 100, from = 9), unread = 1)
                        .apply { actionBar = TdApi.ChatActionBarReportAddBlock(false, TdApi.AccountInfo(11, 2026, "NG", 0, 0)) },
                    chat(DEMO_ME, "Saved Messages", 5, text(17, DEMO_ME, "The ridge path: start at the old mill", true, 50000, from = DEMO_ME)),
                ).also { demoWriting(it) }.also { queue.trySend(TdApi.UpdateSecretChat(demoSecret())) }.forEach { queue.trySend(TdApi.UpdateNewChat(it)) }
                queue.trySend(TdApi.UpdateUser(botUser()))
                listOf(3, 4, 6).forEach { supergroup(it) }
                queue.trySend(TdApi.UpdateChatFolders(arrayOf(demoFolder(3, "Work"), demoFolder(4, "Family")), 0, false))
            }
            TdApi.Error(404, "Not Found")
        }
        is TdApi.DownloadFile -> {
            val id = function.fileId
            val size = 900_000L
            scope.launch {
                for (step in 1..4) { queue.trySend(TdApi.UpdateFile(file(id, size, 1, size * step / 5))); delay(350) }
                make(id)
                queue.trySend(TdApi.UpdateFile(file(id, size, 2)))
            }
            file(id, size, 1, 0)
        }
        // Writing "ring" or "ring video" in a private chat makes that person call.
        is TdApi.SendMessage -> echo(function.chatId, function.inputMessageContent).also {
            val words = (function.inputMessageContent as? TdApi.InputMessageText)?.text?.text.orEmpty()
            if (words.startsWith("ring") && function.chatId > 0) scope.launch { delay(3_000); newCall(function.chatId, false, "video" in words) }
        }
        is TdApi.SearchCallMessages -> TdApi.FoundMessages(2, listOf(false to TdApi.CallDiscardReasonMissed(), true to TdApi.CallDiscardReasonHungUp()).mapIndexed { i, (out, why) ->
            TdApi.Message().apply { id = 900L + i; chatId = 7L + i; isOutgoing = out; date = (System.currentTimeMillis() / 1000).toInt() - 3600 * (i + 1); content = TdApi.MessageCall(0, i == 1, why, if (out) 75 else 0) }
        }.filter { !function.onlyMissed || !it.isOutgoing }.toTypedArray(), "")
        is TdApi.CreateCall -> TdApi.CallId((call?.id ?: 0) + 1).also {
            scope.launch { delay(300); newCall(function.userId, true, function.isVideo); delay(1_200); say(TdApi.CallStatePending(true, true)); delay(2_500); connect() }
        }
        is TdApi.AcceptCall -> TdApi.Ok().also { connect() }
        is TdApi.DiscardCall -> TdApi.Ok().also {
            val ended = call
            say(TdApi.CallStateDiscarded(TdApi.CallDiscardReasonHungUp(), function.duration > 3, false, false))
            if (ended != null) queue.trySend(TdApi.UpdateNewMessage(TdApi.Message().apply {
                id = nextMessage++ shl 20; chatId = ended.userId; isOutgoing = ended.isOutgoing; date = (System.currentTimeMillis() / 1000).toInt()
                senderId = TdApi.MessageSenderUser(if (ended.isOutgoing) 999 else ended.userId)
                content = TdApi.MessageCall(0, ended.isVideo, if (function.duration > 0 || ended.isOutgoing) TdApi.CallDiscardReasonHungUp() else TdApi.CallDiscardReasonMissed(), function.duration)
            }))
        }
        is TdApi.SendMessageAlbum -> TdApi.Messages(function.inputMessageContents.size, function.inputMessageContents.map { echo(function.chatId, it, 4242) }.toTypedArray())
        is TdApi.CancelDownloadFile -> { queue.trySend(TdApi.UpdateFile(file(function.fileId, 900_000, 0))); TdApi.Ok() }
        is TdApi.GetChatHistory -> if (function.chatId == 9L) TdApi.Messages(1, if (function.fromMessageId != 0L) emptyArray() else arrayOf(text(70, 9, "Your card is blocked. Verify now: https://postepay-verifica.com/x?utm_source=sms", false, 100, from = 9))) else if (function.chatId == 8L) TdApi.Messages(2, if (function.fromMessageId != 0L) emptyArray() else botHistory().toTypedArray()) else if (function.chatId == 3L || function.chatId == 4L) TdApi.Messages(2, if (function.fromMessageId != 0L) emptyArray() else groupPosts(function.chatId).toTypedArray()) else if (function.fromMessageId != 0L) TdApi.Messages(0, emptyArray()) else TdApi.Messages(
            8 + (if (function.chatId == 1L) 17 else 0),
            (if (function.chatId == 1L) mediaHistory(1).toTypedArray() else emptyArray()) + arrayOf(
                // L7: messages of only emoji are drawn large; a link in a message opens in a tab or in the browser, as chosen in "look and gestures".
                text(27, function.chatId, "😀", false, 30),
                text(26, function.chatId, "🎉 👍", true, 45),
                text(25, function.chatId, "The spoiler: the notes end with a surprise.", false, 60).apply {
                    (content as TdApi.MessageText).text = TdApi.FormattedText("The spoiler: the notes end with a surprise.", arrayOf(TdApi.TextEntity(13, 29, TdApi.TextEntityTypeSpoiler())))
                },
                text(24, function.chatId, "Sure, I will bring them. Check https://example.org/notes too.", true, 120).apply {
                    (content as TdApi.MessageText).text = TdApi.FormattedText("Sure, I will bring them. Check https://example.org/notes too.", arrayOf(TdApi.TextEntity(31, 25, TdApi.TextEntityTypeUrl())))
                },
                text(23, function.chatId, "See you at eight, bring the notes", false, 300).apply {
                    replyTo = TdApi.MessageReplyToMessage(function.chatId, 21, null, 0, null, null, 0, TdApi.MessageText(TdApi.FormattedText("What time tomorrow?", emptyArray()), null, null))
                },
                text(22, function.chatId, "Tomorrow, same place as last time.", false, 400),
                text(21, function.chatId, "What time tomorrow?", true, 86500),
                text(20, function.chatId, "Hello!", false, 90000),
            ),
        )
        is TdApi.GetSupergroup -> supergroup(function.supergroupId.toInt())
        is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply {
            description = "A demo place: nothing here is real."; memberCount = 44; canGetMembers = true; canGetStatistics = true
            inviteLink = TdApi.ChatInviteLink().apply { this.inviteLink = "https://t.me/+DemoDemo"; name = ""; isPrimary = true }
        }
        is TdApi.GetBasicGroup -> TdApi.BasicGroup().apply { id = function.basicGroupId; memberCount = 3; status = TdApi.ChatMemberStatusMember(0); isActive = true }
        is TdApi.GetBasicGroupFullInfo -> TdApi.BasicGroupFullInfo().apply {
            description = "Family chat"
            members = demoMembers()
        }
        is TdApi.GetSupergroupMembers -> TdApi.ChatMembers(3, demoMembers())
        is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { canBeCalled = true; supportsVideoCalls = true; bio = TdApi.FormattedText("Maths, engines and notes.", emptyArray()); groupInCommonCount = 1 ; birthdate = demoBirthday(function.userId); if (function.userId == 1L) businessInfo = TdApi.BusinessInfo().apply { location = TdApi.BusinessLocation(null, "12 St James's Square, London"); openingHours = TdApi.BusinessOpeningHours("Europe/London", arrayOf(TdApi.BusinessOpeningHoursInterval(540, 1080))); nextCloseIn = 3600 }; if (function.userId == 8L) botInfo = TdApi.BotInfo().apply { commands = arrayOf(TdApi.BotCommand("start", "Begin", false), TdApi.BotCommand("help", "What I can do", false)); menuButton = TdApi.BotMenuButton("Open", "https://example.org/app") } }
        is TdApi.GetChatPinnedMessage -> if (function.chatId == 3L) groupPosts(3)[1] else TdApi.Error(404, "Not Found")
        is TdApi.SearchChatMessages -> when (function.filter) {
            is TdApi.SearchMessagesFilterPinned -> TdApi.FoundChatMessages(2, groupPosts(3).toTypedArray(), 0)
            // What is shared in a chat: a few made-up pictures, voice messages and files.
            is TdApi.SearchMessagesFilterPhotoAndVideo -> TdApi.FoundChatMessages(4, (1..4).map { media(60L + it, function.chatId, TdApi.MessagePhoto(pic(101, 102, it), null, TdApi.FormattedText("", emptyArray()), false, false, false), ago = it * 60) }.toTypedArray(), 0)
            is TdApi.SearchMessagesFilterVoiceNote -> TdApi.FoundChatMessages(2, (1..2).map { media(70L + it, function.chatId, TdApi.MessageVoiceNote(TdApi.VoiceNote(7, ByteArray(0), "audio/ogg", null, file(if (it == 1) 211 else 212, 160_044, 2)), TdApi.FormattedText("", emptyArray()), false), ago = it * 60) }.toTypedArray(), 0)
            is TdApi.SearchMessagesFilterDocument -> TdApi.FoundChatMessages(1, arrayOf(media(81, function.chatId, TdApi.MessageDocument(TdApi.Document("report.pdf", "application/pdf", null, null, file(231, 250_000)), TdApi.FormattedText("", emptyArray())), ago = 120)), 0)
            is TdApi.SearchMessagesFilterUnreadMention -> TdApi.FoundChatMessages(1, arrayOf(text(9, 3, "hey @demo, are you coming?", false, 800)), 0)
            else -> TdApi.FoundChatMessages(0, emptyArray(), 0)
        }
        is TdApi.GetMessageAvailableReactions -> TdApi.AvailableReactions(arrayOf("👍", "❤", "😂").map { TdApi.AvailableReaction(TdApi.ReactionTypeEmoji(it), false) }.toTypedArray(), emptyArray(), emptyArray(), false, false, null)
        is TdApi.GetChatSponsoredMessages -> if (function.chatId == 4L) TdApi.SponsoredMessages(arrayOf(TdApi.SponsoredMessage().apply {
            messageId = 9001; title = "Lakeside Boats"; buttonText = "Open"; additionalInfo = "Paid by Lakeside Boats Ltd (demo)"; canBeReported = true
            content = TdApi.MessageText(TdApi.FormattedText("Row a boat at sunrise. A made-up advert for the demo.", emptyArray()), null, null)
            sponsor = TdApi.AdvertisementSponsor().apply { url = "https://example.org/boats"; info = "Lakeside Boats Ltd" }
        }), 0) else TdApi.SponsoredMessages(emptyArray(), 0)
        is TdApi.GetForumTopics -> TdApi.ForumTopics(2, arrayOf("General" to 1, "Rules" to 2).map { (n, i) ->
            TdApi.ForumTopic().apply {
                info = TdApi.ForumTopicInfo().apply { forumTopicId = i; name = n }; unreadCount = i - 1
                if (i == 1) notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = 7 * 86_400 }
            }
        }.toTypedArray(), 0, 0, 0)
        // The timeline of Ada: the days of the made-up history; a day and its messages.
        is TdApi.GetChatMessageCalendar -> TdApi.MessageCalendar(2, arrayOf(
            TdApi.MessageCalendarDay(1, text(23, function.chatId, "See you at eight, bring the notes", false, 300)),
            TdApi.MessageCalendarDay(3, text(20, function.chatId, "Hello!", false, 90000)),
        ))
        is TdApi.GetChatMessageByDate -> text(20, function.chatId, "Hello!", false, now - function.date)
        is TdApi.SearchChatMembers -> TdApi.ChatMembers(3, demoMembers())
        is TdApi.GetSecretChat -> demoSecret()
        is TdApi.GetActiveSessions -> TdApi.Sessions(arrayOf(
            TdApi.Session().apply { id = 1; isCurrent = true; applicationName = "MetroGram"; applicationVersion = "0.1.0"; deviceModel = "Pixel"; platform = "Android"; systemVersion = "16"; location = "Italy"; lastActiveDate = now - 10 },
            TdApi.Session().apply { id = 2; applicationName = "Telegram Desktop"; applicationVersion = "6.0"; deviceModel = "PC"; platform = "Linux"; location = "Germany"; lastActiveDate = now - 7200 },
            TdApi.Session().apply { id = 3; isUnconfirmed = true; applicationName = "Telegram Web"; deviceModel = "Chrome"; platform = "Web"; location = "France"; lastActiveDate = now - 60 },
        ), 180)
        is TdApi.GetPasswordState -> TdApi.PasswordState().apply { hasPassword = false }
        is TdApi.GetAccountTtl -> TdApi.AccountTtl(365)
        // The gallery of all the pictures and videos, and the space of each chat: a few made-up ones.
        // The search across all chats (idea 54): a few made-up lines that contain the word; with no word, the pictures as before.
        is TdApi.SearchMessages -> if (function.query.isNotBlank()) listOf(
            text(5100, 5, "Are you free tonight? Dinner at eight", false, 3_600, from = 5), text(5101, 2, "Mum: dinner is on the table", false, 90_000, from = 1),
            text(5102, 3, "The deadline for the dinner budget is Friday", false, 200_000, from = 6),
        ).filter { m -> (m.content as TdApi.MessageText).text.text.contains(function.query, true) }.let { TdApi.FoundMessages(it.size, it.toTypedArray(), "") } else mediaHistory(1).filter { !(it.content as? TdApi.MessagePhoto)?.isSecret.orFalse() && (it.content is TdApi.MessagePhoto || it.content is TdApi.MessageVideo) }.let { TdApi.FoundMessages(it.size, it.toTypedArray(), "") }
        is TdApi.EditMessageCaption -> media(function.messageId, function.chatId, TdApi.MessagePhoto(pic(101, 102, 1), null, function.caption, false, false, false), out = true).also { m -> queue.trySend(TdApi.UpdateMessageContent(m.chatId, m.id, m.content)) }
        is TdApi.GetStorageStatistics -> TdApi.StorageStatistics(60_000_000L, 90, arrayOf(
            TdApi.StorageStatisticsByChat(1, 38_000_000L, 55, emptyArray()), TdApi.StorageStatisticsByChat(2, 22_000_000L, 35, emptyArray()),
        ))
        is TdApi.GetStorageStatisticsFast -> TdApi.StorageStatisticsFast(48_000_000L, 120, 12_000_000L, 0L, 0L)
        // Ideas 35, 36, 49 and 98: the phone book is not matched with anyone, the profile has no more photos, another device is let in, two birthdays are near.
        is TdApi.ImportContacts -> TdApi.ImportedContacts().apply { userIds = LongArray(function.contacts.size); importerCount = IntArray(function.contacts.size) }
        is TdApi.GetUserProfilePhotos -> TdApi.ChatPhotos(3, listOf(301, 302, 311).map { i -> TdApi.ChatPhoto().apply { id = i.toLong(); sizes = arrayOf(TdApi.PhotoSize("x", file(i, 90_000), 640, 640, IntArray(0))) } }.toTypedArray())
        is TdApi.ConfirmQrCodeAuthentication -> TdApi.Session().apply { id = 77; applicationName = "Telegram Desktop"; deviceModel = "Demo PC" }
        is TdApi.GetContacts -> TdApi.Users(3, longArrayOf(1, 5, 6))
        // L4: translation, polls, stickers, GIFs, emoji, bots, mini apps, live location, posts to read offline (everything made up; no network).
        is TdApi.TranslateMessageText -> fmt("[demo translation to ${function.toLanguageCode}] Hello, this is the translated text.")
        is TdApi.StopPoll -> TdApi.Ok()
        is TdApi.GetPollVoters -> TdApi.PollVoters(2, arrayOf(TdApi.PollVoter(TdApi.MessageSenderUser(1), 0), TdApi.PollVoter(TdApi.MessageSenderUser(5), 0)))
        is TdApi.GetInstalledStickerSets -> TdApi.StickerSets(1, arrayOf(TdApi.StickerSetInfo().apply { id = 7; title = "Demo faces"; size = 3; isInstalled = true; covers = arrayOf(demoSticker(1, "😀")) }))
        is TdApi.SearchInstalledStickerSets, is TdApi.SearchStickerSets -> TdApi.StickerSets(0, emptyArray())
        is TdApi.GetStickerSet -> TdApi.StickerSet().apply { id = 7; title = "Demo faces"; isInstalled = true; stickers = arrayOf(demoSticker(1, "😀"), demoSticker(2, "😂"), demoSticker(3, "🎉")) }
        is TdApi.GetRecentStickers -> TdApi.Stickers(arrayOf(demoSticker(1, "😀"), demoSticker(2, "😂")))
        is TdApi.GetFavoriteStickers -> TdApi.Stickers(arrayOf(demoSticker(3, "🎉")))
        is TdApi.SearchStickers -> TdApi.Stickers(arrayOf(demoSticker(1, "😀")))
        is TdApi.GetSavedAnimations -> TdApi.Animations(arrayOf(demoGif(1), demoGif(2)))
        is TdApi.GetOption -> if (function.name == "animation_search_bot_username") TdApi.OptionValueString("gif") else TdApi.OptionValueEmpty()
        is TdApi.SearchPublicChat -> chat(90, function.username, 0, null, type = TdApi.ChatTypePrivate(90)).also { queue.trySend(TdApi.UpdateUser(TdApi.User().apply { id = 90; firstName = function.username; type = TdApi.UserTypeBot() })) }
        is TdApi.GetInlineQueryResults -> TdApi.InlineQueryResults(
            55, null,
            if (function.query.isBlank()) emptyArray() else arrayOf(TdApi.InlineQueryResultAnimation("g1", demoGif(1), "Demo GIF"), TdApi.InlineQueryResultArticle().apply { id = "a1"; title = "Demo answer: ${function.query}"; description = "An article of the demo bot" }),
            "",
        )
        is TdApi.SendInlineQueryResultMessage -> echo(function.chatId, TdApi.InputMessageText(fmt("(demo) result ${function.resultId}"), null, false))
        is TdApi.SearchEmojis -> TdApi.EmojiKeywords(arrayOf(TdApi.EmojiKeyword("🐈", function.text)))
        is TdApi.GetCallbackQueryAnswer -> TdApi.CallbackQueryAnswer("The bot says: pressed (demo)", true, "")
        is TdApi.OpenWebApp -> TdApi.WebAppInfo(500, TdApi.WebAppUrl(function.url, false))
        is TdApi.EditMessageLiveLocation -> TdApi.Message()
        is TdApi.GetMessage -> (groupPosts(function.chatId) + mediaHistory(function.chatId)).firstOrNull { it.id == function.messageId } ?: TdApi.Error(404, "Not Found")
        is TdApi.AddFavoriteSticker, is TdApi.RemoveFavoriteSticker, is TdApi.AddSavedAnimation, is TdApi.RemoveSavedAnimation, is TdApi.ChangeStickerSet, is TdApi.ClearRecentStickers, is TdApi.CloseWebApp -> TdApi.Ok()
        is TdApi.GetUser -> TdApi.User().apply { id = function.userId; firstName = listOf("Ada", "Bob", "Carl")[(function.userId % 3).toInt()]; lastName = "Demo"; type = TdApi.UserTypeRegular() }
        // Idea 27-38 of the administrator tools: a log, statistics, who waits, a report in two steps and who to post as; everything else is Ok.
        is TdApi.GetChatEventLog -> TdApi.ChatEvents(
            arrayOf(
                TdApi.ChatEvent(3, now - 600, TdApi.MessageSenderUser(1), TdApi.ChatEventSlowModeDelayChanged(0, 30)),
                TdApi.ChatEvent(2, now - 3600, TdApi.MessageSenderUser(1), TdApi.ChatEventMessageDeleted(text(31, function.chatId, "Buy cheap watches!", false, 4000, from = 6), false)),
                TdApi.ChatEvent(1, now - 7200, TdApi.MessageSenderUser(1), TdApi.ChatEventMemberRestricted(TdApi.MessageSenderUser(6), TdApi.ChatMemberStatusMember(0), TdApi.ChatMemberStatusBanned(now + 86_400))),
            ).let { if (function.fromEventId != 0L) emptyArray() else it },
        )
        is TdApi.GetChatStatistics -> TdApi.ChatStatisticsSupergroup().apply {
            period = TdApi.DateRange(now - 7 * 86_400, now); memberCount = TdApi.StatisticalValue(44.0, 41.0, 7.3); messageCount = TdApi.StatisticalValue(320.0, 280.0, 14.3)
            viewerCount = TdApi.StatisticalValue(30.0, 30.0, 0.0); senderCount = TdApi.StatisticalValue(12.0, 9.0, 33.3)
            topSenders = arrayOf(TdApi.ChatStatisticsMessageSenderInfo(5, 80, 41)); topAdministrators = arrayOf(TdApi.ChatStatisticsAdministratorActionsInfo(1, 4, 1, 2)); topInviters = arrayOf(TdApi.ChatStatisticsInviterInfo(5, 3))
        }
        is TdApi.GetChatJoinRequests -> TdApi.ChatJoinRequests(2, arrayOf(TdApi.ChatJoinRequest(5, now - 900, "Friend of Ada, from the maths club"), TdApi.ChatJoinRequest(6, now - 300, "")))
        is TdApi.ReportChat -> when {
            function.optionId.isEmpty() -> TdApi.ReportChatResultOptionRequired("What is wrong?", arrayOf(TdApi.ReportOption(byteArrayOf(1), "Spam"), TdApi.ReportOption(byteArrayOf(2), "Something else")))
            function.optionId[0] == 2.toByte() && function.text.isEmpty() -> TdApi.ReportChatResultTextRequired(function.optionId, true)
            else -> TdApi.ReportChatResultOk()
        }
        is TdApi.GetChatAvailableMessageSenders -> TdApi.ChatMessageSenders(arrayOf(TdApi.ChatMessageSender(TdApi.MessageSenderUser(DEMO_ME), false), TdApi.ChatMessageSender(TdApi.MessageSenderChat(4), false)))
        is TdApi.SetChatMessageSender -> { queue.trySend(TdApi.UpdateChatMessageSender(function.chatId, function.messageSenderId)); TdApi.Ok() }
        is TdApi.SetChatMessageAutoDeleteTime -> { queue.trySend(TdApi.UpdateChatMessageAutoDeleteTime(function.chatId, function.messageAutoDeleteTime)); TdApi.Ok() }
        is TdApi.GetChatMember -> TdApi.ChatMember().apply { memberId = function.memberId; status = TdApi.ChatMemberStatusMember(0) }
        is TdApi.GetChatInviteLinks -> TdApi.ChatInviteLinks(2, arrayOf(
            TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+DemoDemo1"; name = "Maths club"; memberCount = 3; memberLimit = 10; expirationDate = now + 86_400 },
            TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+DemoDemo2"; name = "By approval"; createsJoinRequest = true; pendingJoinRequestCount = 2 },
        ))
        else -> TdApi.Ok()
    }

    private fun webm() = TdApi.Sticker(3, 1, 128, 128, "🔴", TdApi.StickerFormatWebm(), null, null, file(243, 3_000, 2).also { make(243) })

    private fun demoBackground(id: Long, top: Int, bottom: Int) =
        TdApi.Background(id, false, false, "demo$id", null, TdApi.BackgroundTypeFill(TdApi.BackgroundFillGradient(top, bottom, 0)))

    /** What Telegram says at the start about effects and chat themes. */
    private fun demoExtras() {
        queue.trySend(TdApi.UpdateAvailableMessageEffects(longArrayOf(1), LongArray(0)))
        val settings = TdApi.ThemeSettings().apply { accentColor = 0xFF00A300.toInt(); background = demoBackground(3, 0xFF0F3D0F.toInt(), 0xFF000000.toInt()) }
        queue.trySend(TdApi.UpdateEmojiChatThemes(arrayOf(TdApi.EmojiChatTheme("🌿", settings, settings))))
    }

    override fun close() { queue.trySend(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateClosed())) }
}

private fun Boolean?.orFalse() = this == true
