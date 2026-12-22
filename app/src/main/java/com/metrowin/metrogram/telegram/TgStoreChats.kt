package com.metrowin.metrogram.telegram

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The list of chats: updates, order, rows, the pages: part of [TgStore], in its own file (the state stays in the class). */

/** The account is ready: the first pages of the chats and of the archive. */
fun TgStore.start() {
    loadMore(false); loadMore(true)
    scope.launch { (call(TdApi.GetMe()) as? TdApi.User)?.let { u -> synchronized(lock) { meId = u.id; users[u.id] = u; publish() } } }
    scope.launch { (call(TdApi.GetAutosaveSettings()) as? TdApi.AutosaveSettings)?.let { autosave = it } }
}

internal fun TgStore.suggestible(a: TdApi.SuggestedAction) = a is TdApi.SuggestedActionCheckPassword || a is TdApi.SuggestedActionCheckPhoneNumber || a is TdApi.SuggestedActionSetPassword ||
    a is TdApi.SuggestedActionEnableArchiveAndMuteNewChats || a is TdApi.SuggestedActionSetBirthdate || a is TdApi.SuggestedActionSetProfilePhoto || a is TdApi.SuggestedActionSetLoginEmailAddress

internal fun TgStore.isSaved(c: TdApi.Chat?) = meId != 0L && (c?.type as? TdApi.ChatTypePrivate)?.userId == meId

fun TgStore.loadMore(archive: Boolean) {
    val i = if (archive) 1 else 0
    val list: TdApi.ChatList = if (archive) TdApi.ChatListArchive() else TdApi.ChatListMain()
    val before: Int
    synchronized(lock) {
        if (done[i] || busy[i]) return
        busy[i] = true
        before = chats.values.count { position(it, list) != null }
    }
    scope.launch {
        val r = call(TdApi.LoadChats(list, TgStore.PAGE_CHATS))
        synchronized(lock) {
            busy[i] = false
            // 404: no more chats in this list. A page that brought none is the end as well (the updates come before the answer).
            if (r is TdApi.Error && r.code == 404 || r is TdApi.Ok && chats.values.count { position(it, list) != null } == before) done[i] = true
        }
        _loads.value++
    }
}

internal fun TgStore.sameList(a: TdApi.ChatList?, b: TdApi.ChatList): Boolean =
    a != null && a.javaClass == b.javaClass && (a !is TdApi.ChatListFolder || a.chatFolderId == (b as TdApi.ChatListFolder).chatFolderId)

internal fun TgStore.position(c: TdApi.Chat, list: TdApi.ChatList): TdApi.ChatPosition? = c.positions?.firstOrNull { sameList(it.list, list) && it.order != 0L }

internal fun TgStore.userName(u: TdApi.User?): String = listOfNotNull(u?.firstName, u?.lastName).filter { it.isNotBlank() }.joinToString(" ")

internal fun TgStore.ensureUser(id: Long) {
    if (id == 0L || users.containsKey(id) || !askedUsers.add(id)) return
    scope.launch {
        val u = call(TdApi.GetUser(id)) as? TdApi.User ?: return@launch
        synchronized(lock) { users[id] = u; publish() }
    }
}

/** Nothing leaves a chat with protected content, and nothing leaves a secret chat at all: no copy, no forward, no save. */
internal fun TgStore.protectedOf(c: TdApi.Chat?) = c?.hasProtectedContent == true || c?.type is TdApi.ChatTypeSecret

/** The secret chat behind [c], as TDLib last said it, or null. */
internal fun TgStore.secretOf(c: TdApi.Chat): TdApi.SecretChat? = (c.type as? TdApi.ChatTypeSecret)?.let { synchronized(lock) { secrets[it.secretChatId] } }

internal fun TgStore.knowSecret(s: TdApi.SecretChat) { synchronized(lock) { secrets[s.id] = s }; publish() }

internal fun TgStore.kindOf(c: TdApi.Chat): TgChatKind = when (val t = c.type) {
    is TdApi.ChatTypePrivate -> if (users[t.userId]?.type is TdApi.UserTypeBot) TgChatKind.Bot else TgChatKind.Private
    is TdApi.ChatTypeSecret -> TgChatKind.Secret
    is TdApi.ChatTypeSupergroup -> if (t.isChannel) TgChatKind.Channel else TgChatKind.Group
    else -> TgChatKind.Group
}

internal fun TgStore.writingNames(chatId: Long): String? {
    val m = writing[chatId]?.filterValues { it > now() } ?: return null
    if (m.isEmpty()) return null
    val c = chats[chatId]
    return if (c != null && kindOf(c).let { it == TgChatKind.Private || it == TgChatKind.Bot || it == TgChatKind.Secret }) "" else m.keys.mapNotNull { users[it]?.let(::userName)?.takeIf(String::isNotBlank) }.joinToString(", ")
}

/** The line of a service message, or null when [m] is not one that has a line. Called with the lock held. */
internal fun TgStore.serviceLine(m: TdApi.Message): String? {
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

internal fun TgStore.previewMsg(m: TdApi.Message?): TgPreview {
    val p = previewOf(m?.content)
    return if (m != null && p.kind == TgKind.Service) TgPreview(TgKind.Service, serviceLine(m).orEmpty()) else p
}

internal fun TgStore.row(c: TdApi.Chat, list: TdApi.ChatList): TgChatRow {
    val n = c.notificationSettings
    val draft = (c.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text?.takeIf { it.isNotBlank() }
    return TgChatRow(
        c.id, c.title.orEmpty(), kindOf(c), previewMsg(c.lastMessage), c.lastMessage?.date ?: 0, (if (isForum(c)) maxOf(c.unreadCount, forumUnread[c.id] ?: 0) else c.unreadCount).minus(ghostSeen[c.id]?.size ?: 0).coerceAtLeast(0),
        n != null && !n.useDefaultMuteFor && n.muteFor > 0, position(c, list)?.isPinned == true, draft, writingNames(c.id), face(c.photo), c.unreadMentionCount, isSaved(c), c.isMarkedAsUnread,
        requestOf(c), c.unreadReactionCount, c.messageAutoDeleteTime,
        c.lastMessage?.takeIf { it.isOutgoing && !isSaved(c) }?.let { m ->
            when {
                m.sendingState is TdApi.MessageSendingStateFailed -> TgSend.Failed
                m.sendingState != null -> TgSend.Sending
                m.id <= c.lastReadOutboxMessageId -> TgSend.Read
                else -> TgSend.Sent
            }
        },
        // A picture behind a spoiler or seen once shows nothing here either.
        when (val content = c.lastMessage?.content) {
            is TdApi.MessagePhoto -> content.photo?.minithumbnail?.data?.takeUnless { content.hasSpoiler || content.isSecret }
            is TdApi.MessageVideo -> content.video?.minithumbnail?.data?.takeUnless { content.hasSpoiler || content.isSecret }
            else -> null
        },
        (c.type as? TdApi.ChatTypePrivate)?.userId?.let { id -> id != meId && (users[id]?.status as? TdApi.UserStatusOnline)?.let { it.expires > System.currentTimeMillis() / 1000 } == true } == true,
    )
}

/** The user id of a stranger who wrote first (the bar of Telegram offers to report, block or add them, which it stops doing once the person writes back), or 0. Verified accounts, bots and the service are never requests. */
internal fun TgStore.requestOf(c: TdApi.Chat): Long {
    val id = (c.type as? TdApi.ChatTypePrivate)?.userId ?: return 0
    if (id == meId || id == TgScam.SERVICE_ID || id in local.data.value.accepted || c.lastMessage?.isOutgoing == true) return 0
    val u = users[id] ?: return 0
    if (u.isContact || u.type !is TdApi.UserTypeRegular || u.isSupport || u.verificationStatus?.isVerified == true) return 0
    val bar = c.actionBar
    return if (bar is TdApi.ChatActionBarReportSpam || bar is TdApi.ChatActionBarReportAddBlock || bar is TdApi.ChatActionBarAddContact) id else 0
}

/** The person let this stranger be: the chat leaves the box of requests and goes back in the list, for good. */
fun TgStore.acceptRequest(userId: Long) { local.accept(userId); synchronized(lock) { publish() } }

internal fun TgStore.latest(f: TdApi.File?): TgFile? = f?.let { fileOf(files[it.id] ?: it) }

internal fun TgStore.face(p: TdApi.ChatPhotoInfo?): TgFace? = p?.small?.let { s -> faceIds.add(s.id); latest(s)?.let { TgFace(it, p.minithumbnail?.data) } }

internal fun TgStore.face(p: TdApi.ProfilePhoto?): TgFace? = p?.small?.let { s -> faceIds.add(s.id); latest(s)?.let { TgFace(it, p.minithumbnail?.data) } }

internal fun TgStore.rows(list: TdApi.ChatList): List<TgChatRow> =
    chats.values.mapNotNull { c -> position(c, list)?.let { c to it.order } }.sortedWith(compareByDescending<Pair<TdApi.Chat, Long>> { it.second }.thenByDescending { it.first.id }).map { row(it.first, list) }

internal fun TgStore.publish() {
    Perf.publish()
    _main.value = rows(TdApi.ChatListMain())
    _archive.value = rows(TdApi.ChatListArchive())
    _drafts.value = (_main.value + _archive.value).filter { it.draft != null }
    _folder.value = if (folderOpen != 0) rows(TdApi.ChatListFolder(folderOpen)) else emptyList()
    publishConv()
}

/** A chat found by a search or made by a tap on a contact: kept like the ones of the list. */
internal fun TgStore.remember(c: TdApi.Chat) {
    synchronized(lock) {
        if (!chats.containsKey(c.id)) { chats[c.id] = c; (c.type as? TdApi.ChatTypePrivate)?.let { ensureUser(it.userId) }; publish() }
    }
}

fun TgStore.onUpdate(u: TdApi.Object) {
    Perf.update(u)
    synchronized(lock) {
        apply(u)
        forumsTouched(u).forEach(::refreshForum)
    }
}

/** The forums whose unread [u] may have changed (the chat of a forum may not carry the count of its topics, so they are asked). */
private fun TgStore.forumsTouched(u: TdApi.Object): List<Long> = when (u) {
    is TdApi.UpdateChatReadInbox -> listOf(u.chatId)
    is TdApi.UpdateChatLastMessage -> listOf(u.chatId)
    is TdApi.UpdateForumTopic -> listOf(u.chatId)
    is TdApi.UpdateForumTopicInfo -> listOf(u.info.chatId)
    is TdApi.UpdateNewChat -> listOf(u.chat.id)
    // A supergroup that is a forum, seen for the first time: its chat may be known already.
    is TdApi.UpdateSupergroup -> if (u.supergroup.isForum) chats.values.filter { (it.type as? TdApi.ChatTypeSupergroup)?.supergroupId == u.supergroup.id && it.id !in forumUnread }.map { it.id } else emptyList()
    else -> emptyList()
}.filter { isForum(chats[it]) }

/**
 * Asks the topics of the forum [chatId] what they hold unread: the row of the chat shows the sum and the page of the topics asks again.
 * Only one question runs for a forum; a change that comes meanwhile makes one more.
 */
internal fun TgStore.refreshForum(chatId: Long) {
    synchronized(lock) { if (!forumBusy.add(chatId)) { forumAgain.add(chatId); return } }
    scope.launch {
        val r = call(TdApi.GetForumTopics(chatId, "", 0, false, false, 0, 0, 0, 100)) as? TdApi.ForumTopics
        val again = synchronized(lock) {
            forumBusy.remove(chatId)
            if (r != null) { forumUnread[chatId] = r.topics.orEmpty().filterNotNull().sumOf { it.unreadCount }; _topicsTick.value++; publish() }
            forumAgain.remove(chatId)
        }
        if (again) refreshForum(chatId)
    }
}

internal fun TgStore.apply(u: TdApi.Object) {
    fun chat(id: Long) = chats[id]
    when (u) {
        is TdApi.UpdateNewChat -> { chats[u.chat.id] = u.chat; (u.chat.type as? TdApi.ChatTypePrivate)?.let { ensureUser(it.userId) }; publish(); ruleFor(u.chat) }
        is TdApi.UpdateChatTitle -> chat(u.chatId)?.let { it.title = u.title; publish() }
        is TdApi.UpdateChatLastMessage -> chat(u.chatId)?.let { it.lastMessage = u.lastMessage; it.positions = u.positions; publish() }
        is TdApi.UpdateChatPosition -> chat(u.chatId)?.let { c ->
            c.positions = c.positions.orEmpty().filter { !sameList(it.list, u.position.list) }.let { if (u.position.order != 0L) it + u.position else it }.toTypedArray()
            publish()
        }
        is TdApi.UpdateChatReadInbox -> chat(u.chatId)?.let { if (u.lastReadInboxMessageId > it.lastReadInboxMessageId && ghostSeen.remove(u.chatId) != null) saveGhost(); it.lastReadInboxMessageId = u.lastReadInboxMessageId; it.unreadCount = u.unreadCount; publish() }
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
        // Only the person of a chat on screen matters (the id of a private chat is the id of the person).
        is TdApi.UpdateUserStatus -> { users[u.userId]?.let { it.status = u.status; if (u.userId in chats) publish() } }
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
                m[who] = now() + TgStore.WRITING_MS
                scope.launch { delay(TgStore.WRITING_MS + 100); synchronized(lock) { publish() } }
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

/** Keeps what ghost mode saw in the sealed local file, a moment after the last change (a scroll changes it many times). */
internal fun TgStore.saveGhost() {
    if (ghostSaving) return
    ghostSaving = true
    scope.launch {
        delay(2_000)
        val snap = synchronized(lock) { ghostSaving = false; ghostSeen.mapValues { it.value.toSet() } }
        local.update { it.copy(ghostSeen = snap) }
    }
}

/** TEMPORARY drain probe (debug only): counts the updates of TDLib by type and the rebuilds of the lists, one line in the log every 30 s. Remove after the measure. */
internal object Perf {
    private val counts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private val publishes = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var last = 0L
    fun publish() { if (com.metrowin.metrogram.BuildConfig.DEBUG) publishes.incrementAndGet() }
    fun update(u: TdApi.Object) {
        if (!com.metrowin.metrogram.BuildConfig.DEBUG) return
        counts.getOrPut(u.javaClass.simpleName) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
        val now = System.currentTimeMillis()
        if (now - last < 30_000) return
        last = now
        val top = counts.entries.sortedByDescending { it.value.get() }.take(6).joinToString { "${it.key}=${it.value.get()}" }
        android.util.Log.i("MgPerf", "publish=${publishes.get()} total=${counts.values.sumOf { it.get() }} $top")
        counts.clear(); publishes.set(0)
    }
}
