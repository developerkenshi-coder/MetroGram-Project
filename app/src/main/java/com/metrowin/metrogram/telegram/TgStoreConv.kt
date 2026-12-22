package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The open conversation: opening, paging, publishing the bubbles: part of [TgStore], in its own file. */

fun TgStore.open(chatId: Long, topic: TgTopic? = null) {
    synchronized(lock) {
        if (openId == chatId && openTopic == topic) return
        // An answer left for another chat does not wait for ever.
        _external.value?.let { if (it.toChat != chatId && it.chatId != chatId) _external.value = null }
        closeLocked()
        openId = chatId
        openTopic = topic
        // In ghost mode what was seen before still counts as read here (when it was all seen, nothing waits); else the list starts after what Telegram says was read.
        openUnread = if (topic == null) chats[chatId]?.takeIf { it.unreadCount - (ghostSeen[chatId]?.size ?: 0) > 0 }?.lastReadInboxMessageId else null
        atStart = false
        loadingOlder = false
        draftOpened = if (topic == null) (chats[chatId]?.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty() else ""
        ensureGroup(chats[chatId])
        publishConv()
    }
    scope.launch {
        call(TdApi.OpenChat(chatId))
        // A topic of a forum has its own mark of what was read.
        if (topic is TgTopic.Forum) (call(TdApi.GetForumTopic(chatId, topic.id.toInt())) as? TdApi.ForumTopic)?.takeIf { it.unreadCount > 0 }?.let { t ->
            synchronized(lock) { if (openId == chatId && openTopic == topic) openUnread = t.lastReadInboxMessageId }
        }
        loadOlder()
        if (topic == null) { loadPinned(); loadSponsored() }
    }
}

/** Is [m] in the topic or the thread that is open (every message when none is)? */
internal fun TgStore.inTopic(m: TdApi.Message): Boolean = when (val t = openTopic) {
    null -> true
    is TgTopic.Thread -> (m.topicId as? TdApi.MessageTopicThread)?.messageThreadId == t.id || m.id == t.id
    is TgTopic.Forum -> (m.topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() == t.id
}

internal fun TgStore.topic(): TdApi.MessageTopic? = synchronized(lock) { topicOf() }

internal fun TgStore.topicOf(): TdApi.MessageTopic? = when (val t = openTopic) {
    null -> null
    is TgTopic.Thread -> TdApi.MessageTopicThread(t.id)
    is TgTopic.Forum -> TdApi.MessageTopicForum(t.id.toInt())
}

internal fun TgStore.closeLocked() {
    val id = openId
    if (id == 0L) return
    val left = openTopic
    openId = 0
    openTopic = null
    openUnread = null
    pinnedMessage = null
    sponsored = emptyList()
    sponsoredSeen.clear()
    msgs.clear()
    viewed.clear()
    viewedReactions.clear()
    _conv.value = null
    scope.launch { call(TdApi.CloseChat(id)) }
    // What was read in a topic changes what the forum says is unread.
    if (left is TgTopic.Forum) refreshForum(id)
}

/** The screen of the conversation is gone: the messages leave the memory too. */
fun TgStore.close() { synchronized(lock) { closeLocked(); flushUsageLocked() } }

/** The next page of the history, from the oldest message here; none is new when the first one of the chat is reached. */
fun TgStore.loadOlder() {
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
        // When messages waited, the pages go on (up to MAX_ROUNDS of them) until the last one that was read is in the list: the list starts after it.
        fun wantsMore() = synchronized(lock) { val u = openUnread; u != null && msgs.isNotEmpty() && msgs.firstKey() > u }
        while ((got < TgStore.PAGE_MESSAGES || wantsMore()) && dry < 2 && rounds++ < TgStore.MAX_ROUNDS) {
            val (t, from) = synchronized(lock) { if (openId != id) return@launch; openTopic to (if (msgs.isEmpty()) 0L else msgs.firstKey()) }
            val raw = when (t) {
                null -> call(TdApi.GetChatHistory(id, from, 0, TgStore.PAGE_MESSAGES, false))
                is TgTopic.Thread -> call(TdApi.GetMessageThreadHistory(id, t.id, from, 0, TgStore.PAGE_MESSAGES))
                is TgTopic.Forum -> call(TdApi.SearchChatMessages(id, TdApi.MessageTopicForum(t.id.toInt()), "", null, from, 0, TgStore.PAGE_MESSAGES, TdApi.SearchMessagesFilterEmpty()))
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

internal fun TgStore.publishConv() {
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
        reactions = c?.unreadReactionCount ?: 0, unreadFrom = openUnread ?: -1,
    )
}

internal fun TgStore.senderName(s: TdApi.MessageSender?): String? = when (s) {
    is TdApi.MessageSenderUser -> users[s.userId]?.let(::userName)?.takeIf { it.isNotBlank() }.also { if (it == null) ensureUser(s.userId) }
    is TdApi.MessageSenderChat -> chats[s.chatId]?.title
    else -> null
}

internal fun TgStore.origin(o: TdApi.MessageOrigin?): String? = when (o) {
    is TdApi.MessageOriginUser -> senderName(TdApi.MessageSenderUser(o.senderUserId))
    is TdApi.MessageOriginHiddenUser -> o.senderName
    is TdApi.MessageOriginChat -> chats[o.senderChatId]?.title
    is TdApi.MessageOriginChannel -> chats[o.chatId]?.title
    else -> null
}

internal fun TgStore.originTarget(o: TdApi.MessageOrigin?): TgTarget? = when (o) {
    is TdApi.MessageOriginUser -> TgTarget.User(o.senderUserId)
    is TdApi.MessageOriginChat -> TgTarget.Chat(o.senderChatId)
    is TdApi.MessageOriginChannel -> TgTarget.Chat(o.chatId)
    else -> null
}

internal fun TgStore.bubble(m: TdApi.Message, c: TdApi.Chat?): TgBubble {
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
        senderFace = if (!m.isOutgoing && kind == TgChatKind.Group) (m.senderId as? TdApi.MessageSenderUser)?.userId?.let { face(users[it]?.profilePhoto) } else null,
        senderId = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0, spoiler = spoilerOf(m.content), scheduled = scheduledOf(m), oneView = oneViewOf(m.content),
        markup = markupOf(m.replyMarkup)?.takeIf { it.inline }, captionAbove = captionAboveOf(m.content), fromTarget = originTarget(m.forwardInfo?.origin), call = callInfoOf(m.content),
    )
}
