package com.metrowin.metrogram.telegram

import kotlinx.coroutines.flow.update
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
        openUnread = if (topic == null) chats[chatId]?.takeIf { it.unreadCount > 0 }?.lastReadInboxMessageId else null
        atStart = false
        loadingOlder = false
        draftOpened = ""
        // Not before the draft Telegram keeps is at hand: after a process death the chat may not be known yet, and an empty box would erase the draft.
        draftKnown = false
        if (topic == null) chats[chatId]?.let(::draftFrom)
        if (topic is TgTopic.Thread) draftKnown = true
        ensureGroup(chats[chatId])
        publishConv()
    }
    scope.launch {
        if (!knows(chatId)) (call(TdApi.GetChat(chatId)) as? TdApi.Chat)?.let { c ->
            remember(c)
            synchronized(lock) { if (openId == chatId && topic == null && !draftKnown) { draftFrom(chats.getValue(chatId)); publishConv(NONE) } }
        }
        call(TdApi.OpenChat(chatId))
        // A topic of a forum has its own mark of what was read.
        if (topic is TgTopic.Forum) {
            val t = call(TdApi.GetForumTopic(chatId, topic.id.toInt())) as? TdApi.ForumTopic
            synchronized(lock) {
                if (openId == chatId && openTopic == topic) {
                    if (t != null && t.unreadCount > 0) openUnread = t.lastReadInboxMessageId
                    draftOpened = (t?.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()
                    draftKnown = true
                    publishConv(NONE)
                }
            }
        }
        loadOlder()
        loadPinned()
        if (topic == null) loadSponsored()
    }
}

/** Is [m] in the topic or the thread that is open (every message when none is)? */
internal fun TgStore.inTopic(m: TdApi.Message): Boolean = when (val t = openTopic) {
    null -> true
    is TgTopic.Thread -> (m.topicId as? TdApi.MessageTopicThread)?.messageThreadId == t.id || m.id == t.id
    is TgTopic.Forum -> (m.topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() == t.id
}

internal fun TgStore.draftFrom(c: TdApi.Chat) {
    if (openTopic != null) return
    draftOpened = (c.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()
    draftKnown = true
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
    jumpId = 0
    pinnedMessage = null
    sponsored = emptyList()
    sponsoredSeen.clear()
    msgs.clear()
    bubbleCache.clear()
    viewed.clear()
    viewedReactions.clear()
    _conv.value = null
    scope.launch { call(TdApi.CloseChat(id)) }
    // What was read in a topic changes what the forum says is unread.
    if (left is TgTopic.Forum) refreshForum(id)
}

/** Brings the message [messageId] of the open chat on screen, reading older pages until it is there. */
fun TgStore.jumpTo(messageId: Long) {
    val chat = synchronized(lock) { jumpId = messageId; publishConv(NONE); openId }
    // shortcut: pages from the newest one, at most 100; a list that starts in the middle of the history would be needed for older ones.
    scope.launch {
        var pages = 0
        while (pages++ < 100 && synchronized(lock) { openId == chat && jumpId == messageId && !atStart && !msgs.containsKey(messageId) && (msgs.isEmpty() || msgs.firstKey() > messageId) }) {
            loadOlder()
            while (synchronized(lock) { loadingOlder && openId == chat }) kotlinx.coroutines.delay(50)
        }
    }
}

/** [jumpTo] for a chat that is only now being opened. */
fun TgStore.jumpWhenOpen(chatId: Long, messageId: Long) {
    scope.launch {
        var tries = 0
        while (tries++ < 100 && openChatId() != chatId) kotlinx.coroutines.delay(50)
        if (openChatId() == chatId) jumpTo(messageId)
    }
}

fun TgStore.jumpShown() { synchronized(lock) { jumpId = 0; publishConv(NONE) } }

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
        // Only the dots change: this runs on the screen's thread, so the bubbles are not built again for it.
        _conv.update { it?.copy(loading = true) }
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
        // A chat just opened shows what the phone already holds, without waiting for the network. Not when messages wait: the list has to reach the first of them.
        if (from == 0L && synchronized(lock) { openId == id && openTopic == null && openUnread == null }) {
            val here = call(TdApi.GetChatHistory(id, 0, 0, TgStore.PAGE_MESSAGES, true)) as? TdApi.Messages
            synchronized(lock) {
                if (openId != id || openTopic != null) return@launch
                val list = here?.messages.orEmpty().filterNotNull().filter { it.chatId == id }
                // Only when it reaches the last message of the chat: the list never starts in the past.
                if (list.isNotEmpty() && list.any { it.id >= (chats[id]?.lastMessage?.id ?: 0L) }) {
                    list.forEach { msgs[it.id] = it; autoFetch(it); track(it) }
                    got = msgs.size
                    publishConv(NONE)
                }
            }
        }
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
                if (r !is TdApi.Messages) { loadingOlder = false; fail(r); publishConv(NONE); return@launch }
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
                publishConv(NONE)
            }
        }
    }
}

/** [bubble] from the cache; how far an own message got moves without a new build. */
private fun TgStore.cachedBubble(m: TdApi.Message, c: TdApi.Chat?): TgBubble {
    val replyTo = (m.replyTo as? TdApi.MessageReplyToMessage)?.messageId ?: 0L
    val target = if (replyTo == 0L) null else msgs[replyTo]
    val hit = bubbleCache.get(m.id, m, target)
    if (hit == null) {
        val read = HashSet<Int>().also { reading = it }
        val built = try { bubble(m, c) } finally { reading = null }
        bubbleCache.put(m.id, TgCache.Entry(built, m, target, read, replyTo))
        return built
    }
    val send = sendOf(m, c)
    return if (hit.send == send) hit else hit.copy(send = send)
}

private fun sendOf(m: TdApi.Message, c: TdApi.Chat?) = when {
    m.sendingState is TdApi.MessageSendingStateFailed -> TgSend.Failed
    m.sendingState != null -> TgSend.Sending
    c != null && m.id <= c.lastReadOutboxMessageId -> TgSend.Read
    else -> TgSend.Sent
}

/** Builds the open chat again. [dirty] is the one message that changed ([NONE]: none of those here); [ALL] when names or anything shared may have. */
internal fun TgStore.publishConv(dirty: Long = ALL) {
    if (dirty == ALL) bubbleCache.clear() else if (dirty != NONE) bubbleCache.drop(dirty)
    val id = openId
    if (id == 0L) return
    val c = chats[id]
    val kind = c?.let(::kindOf) ?: TgChatKind.Private
    val rights = rightsOf(c, statusOf(c), kind == TgChatKind.Channel, kind == TgChatKind.Group)
    val secret = c?.let(::secretOf)?.let { secretStateOf(it) }
    _conv.value = TgConv(
        id, c?.title.orEmpty(), kind, groupAlbums(msgs.values.map { cachedBubble(it, c) }), atStart, loadingOlder, writingNames(id),
        rights.canWrite && secret != TgSecretState.Closed, draftOpened, face(c?.photo), rights, protectedOf(c), pinnedMessage?.let { bubble(it, c) }, c?.unreadMentionCount ?: 0,
        sponsored.map(::sponsoredOf), openTopic, isForum(c), if (c?.type is TdApi.ChatTypeSecret) secret ?: TgSecretState.Pending else null, c?.messageAutoDeleteTime ?: 0,
        isSaved(c), c?.hasScheduledMessages == true,
        c?.replyMarkupMessageId?.takeIf { it != 0L }?.let { msgs[it] ?: keyboardMessage?.takeIf { k -> k.id == it } }?.let { m -> markupOf(m.replyMarkup)?.copy(source = m.id) }?.takeIf { !it.inline },
        ((c?.type as? TdApi.ChatTypePrivate)?.userId ?: 0L).takeIf { it != 0L && users[it]?.type is TdApi.UserTypeBot } ?: 0L,
        c?.messageSenderId != null, (c?.messageSenderId as? TdApi.MessageSenderChat)?.let { chats[it.chatId]?.title.orEmpty() },
        anonymous = statusOf(c).let { (it as? TdApi.ChatMemberStatusCreator)?.isAnonymous == true || (it as? TdApi.ChatMemberStatusAdministrator)?.rights?.isAnonymous == true },
        reactions = c?.unreadReactionCount ?: 0, unreadFrom = openUnread ?: -1, jumpTo = jumpId, draftKnown = draftKnown,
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
    val rich = richBlocks(m.content)
    if ((m.content as? TdApi.MessageRichMessage)?.message?.isFull == false) wantRich(m.chatId, m.id)
    val media = mediaOf(m.content, ::latest)?.also { register(m.chatId, it) }
    val send = sendOf(m, c)
    return TgBubble(
        m.id, m.date, m.isOutgoing, if (!m.isOutgoing && (kind == TgChatKind.Group)) senderName(m.senderId) else null, preview.kind, words?.text ?: preview.text.takeIf { preview.kind == TgKind.Service }.orEmpty(), if (rich.isEmpty()) spansOf(words) else richText(rich).second,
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
        senderId = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0, viaBot = m.viaBotUserId, spoiler = spoilerOf(m.content), scheduled = scheduledOf(m), oneView = oneViewOf(m.content) || m.content is TdApi.MessageVoiceNote && m.selfDestructType is TdApi.MessageSelfDestructTypeImmediately,
        markup = (markupOf(m.replyMarkup) ?: richButtons(rich).takeIf { it.isNotEmpty() }?.let { markupOf(TdApi.ReplyMarkupInlineKeyboard(it, false)) })?.takeIf { it.inline }, captionAbove = captionAboveOf(m.content), fromTarget = originTarget(m.forwardInfo?.origin), call = callInfoOf(m.content), effect = m.effectId,
        forwardFace = when (val o = m.forwardInfo?.origin) { is TdApi.MessageOriginUser -> face(users[o.senderUserId]?.profilePhoto); is TdApi.MessageOriginChat -> face(chats[o.senderChatId]?.photo); is TdApi.MessageOriginChannel -> face(chats[o.chatId]?.photo); else -> null },
        join = m.content is TdApi.MessageChatAddMembers || m.content is TdApi.MessageChatJoinByLink || m.content is TdApi.MessageChatJoinByRequest || m.content is TdApi.MessageChatDeleteMember,
    )
}
