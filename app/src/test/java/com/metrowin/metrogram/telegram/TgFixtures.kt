package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** Made-up chats and messages for the tests of the chats, in the shapes TDLib gives them. */
fun ft(text: String, vararg entities: TdApi.TextEntity) = TdApi.FormattedText(text, entities.toList().toTypedArray())

fun textMsg(id: Long, chat: Long, text: String, outgoing: Boolean = false, date: Int = 1_700_000_000, from: Long = chat, entities: Array<TdApi.TextEntity> = emptyArray()) =
    TdApi.Message().apply {
        this.id = id
        chatId = chat
        isOutgoing = outgoing
        this.date = date
        senderId = TdApi.MessageSenderUser(from)
        content = TdApi.MessageText(TdApi.FormattedText(text, entities), null, null)
    }

fun chatOf(
    id: Long, title: String, order: Long = id, unread: Int = 0, pinned: Boolean = false, type: TdApi.ChatType = TdApi.ChatTypePrivate(id),
    last: TdApi.Message? = null, list: TdApi.ChatList = TdApi.ChatListMain(),
) = TdApi.Chat().apply {
    this.id = id
    this.title = title
    this.type = type
    positions = arrayOf(TdApi.ChatPosition(list, order, pinned, null))
    unreadCount = unread
    lastMessage = last
    notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = true }
    permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true; canSendPhotos = true; canSendVoiceNotes = true; canSendDocuments = true }
}

fun userOf(id: Long, first: String, last: String = "") = TdApi.User().apply { this.id = id; firstName = first; lastName = last; type = TdApi.UserTypeRegular() }

fun messages(vararg m: TdApi.Message) = TdApi.Messages(m.size, m)
fun chatsOf(vararg ids: Long) = TdApi.Chats(ids.size, ids)

// ---- media

fun tdFile(id: Int, size: Long = 1000, path: String = "", done: Boolean = false, loading: Boolean = false, got: Long = 0, uploading: Boolean = false, sent: Long = 0) =
    TdApi.File(id, size, 0, TdApi.LocalFile(path, true, true, loading, done, 0, 0, got), TdApi.RemoteFile("r$id", "u$id", uploading, false, sent))

fun size(type: String, file: TdApi.File, w: Int, h: Int) = TdApi.PhotoSize(type, file, w, h, IntArray(0))
fun photo(vararg sizes: TdApi.PhotoSize, mini: ByteArray? = byteArrayOf(1, 2, 3)) = TdApi.Photo(false, mini?.let { TdApi.Minithumbnail(8, 8, it) }, arrayOf(*sizes))

fun media(id: Long, chat: Long, content: TdApi.MessageContent, outgoing: Boolean = false, album: Long = 0, date: Int = 1_700_000_000) = TdApi.Message().apply {
    this.id = id; chatId = chat; isOutgoing = outgoing; this.date = date; mediaAlbumId = album
    senderId = TdApi.MessageSenderUser(chat); this.content = content
}

fun photoContent(p: TdApi.Photo, caption: String = "") = TdApi.MessagePhoto(p, null, ft(caption), false, false, false)

/** A photo message with a small file [small] (320 pixels) and a big one [big]. */
fun photoMsg(id: Long, chat: Long, small: Int = 11, big: Int = 12, album: Long = 0, outgoing: Boolean = false, caption: String = "") =
    media(id, chat, photoContent(photo(size("x", tdFile(small, 20_000), 800, 600), size("x", tdFile(big, 900_000), 1280, 960)), caption), outgoing, album)

fun videoContent(file: TdApi.File, thumb: TdApi.File? = null, duration: Int = 12) =
    TdApi.MessageVideo(TdApi.Video(duration, 640, 480, "clip.mp4", "video/mp4", false, true, TdApi.Minithumbnail(4, 4, byteArrayOf(9)), thumb?.let { TdApi.Thumbnail(TdApi.ThumbnailFormatJpeg(), 320, 240, it) }, file), emptyArray(), emptyArray(), null, 0, ft(""), false, false, false)

fun voiceContent(file: TdApi.File, seconds: Int = 7) = TdApi.MessageVoiceNote(TdApi.VoiceNote(seconds, ByteArray(0), "audio/ogg", null, file), ft(""), false)

fun docContent(file: TdApi.File, name: String = "report.pdf") = TdApi.MessageDocument(TdApi.Document(name, "application/pdf", null, null, file), ft(""))

fun pollContent(vararg options: String, voted: Int = -1, closed: Boolean = false, multiple: Boolean = false, id: Long = 99) = TdApi.MessagePoll(
    TdApi.Poll().apply {
        this.id = id; question = ft("Best day?"); this.options = options.mapIndexed { i, t -> TdApi.PollOption().apply { this.id = "$i"; text = ft(t); voterCount = if (i == voted) 3 else 1; votePercentage = if (i == voted) 75 else 25; isChosen = i == voted } }.toTypedArray()
        totalVoterCount = 4; isClosed = closed; allowsMultipleAnswers = multiple; isAnonymous = true; type = TdApi.PollTypeRegular()
    },
    null, null, false,
)
