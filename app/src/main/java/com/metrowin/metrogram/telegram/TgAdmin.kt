package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.R
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.drinkless.tdlib.TdApi

/** The choices the screens offer, in seconds (0 is "off" or "for good", as said at each use). They are the ones Telegram itself offers: it refuses any other number. */
object TgAdminChoices {
    /** Messages that disappear after a day, a week, a month; 0 keeps them. */
    val autoDelete = listOf(0, 86_400, 7 * 86_400, 31 * 86_400)

    /** The wait between two messages of one member; 0 is slow mode off. */
    val slowMode = listOf(0, 10, 30, 60, 300, 900, 3600)

    /** How long a ban or a restriction lasts; 0 is for good (Telegram counts less than 30 seconds or more than a year as for good, too). */
    val banFor = listOf(3600, 86_400, 7 * 86_400, 30 * 86_400, 0)

    /** After how long a link of invitation stops working; 0 never. */
    val linkExpire = listOf(0, 3600, 86_400, 7 * 86_400)

    /** How many people a link lets in; 0 without a limit. */
    val linkLimit = listOf(0, 1, 10, 100)
}

/** Whether the person may set the time after which the messages of a chat disappear: in a private chat always, in a group or a channel who may change its information. A secret chat has its own timer. */
fun autoDeleteAllowed(kind: TgChatKind, r: TgRights): Boolean = when (kind) {
    TgChatKind.Private, TgChatKind.Bot -> true
    TgChatKind.Group, TgChatKind.Channel -> r.member && r.canChangeInfo
    else -> false
}

/** What a member may do, as the eight switches of the page (several of Telegram's permissions go together: "media" is photos, videos, files, music, voice and round videos). */
data class TgPerms(
    val messages: Boolean = true, val media: Boolean = true, val polls: Boolean = true, val other: Boolean = true, val links: Boolean = true,
    val invite: Boolean = true, val pin: Boolean = true, val info: Boolean = true,
) {
    val all get() = messages && media && polls && other && links && invite && pin && info

    /** The permissions for Telegram: the eight switches, and the rest (reactions, tags, topics) as [base] has it. */
    fun toTd(base: TdApi.ChatPermissions?): TdApi.ChatPermissions = TdApi.ChatPermissions(
        messages, media, media, media, media, media, media, polls, other, links, base?.canReactToMessages ?: true, base?.canEditTag ?: true, info, invite, pin, base?.canCreateTopics ?: true,
    )
}

fun permsOf(p: TdApi.ChatPermissions?): TgPerms = if (p == null) TgPerms() else TgPerms(
    p.canSendBasicMessages, p.canSendPhotos || p.canSendVideos || p.canSendDocuments || p.canSendAudios || p.canSendVoiceNotes || p.canSendVideoNotes, p.canSendPolls, p.canSendOtherMessages,
    p.canAddLinkPreviews, p.canInviteUsers, p.canPinMessages, p.canChangeInfo,
)

/** A person who asked to join a chat and waits for an administrator. */
data class TgJoinRequest(val userId: Long, val name: String, val date: Int, val bio: String, val face: TgFace?)

/** The state of a report: Telegram asks one question at a time (a reason, then perhaps a few words or some messages) until it has what it needs. */
sealed interface TgReport {
    data object Done : TgReport
    class Options(val title: String, val options: List<TgReportOption>) : TgReport
    class Text(val option: ByteArray, val optional: Boolean) : TgReport

    /** Telegram wants the messages the report is about: they are chosen in the conversation, one by one. */
    data object Messages : TgReport
    data object Failed : TgReport
}

class TgReportOption(val id: ByteArray, val text: String)

/** The sort of thing an administrator did, as the log of actions says it. */
enum class TgEventKind {
    Edited, Deleted, Pinned, Unpinned, PollStopped, Joined, JoinedLink, JoinedRequest, Invited, Left, Promoted, Restricted, Title, Description, Username, Photo, Permissions, SlowMode, AutoDelete,
    Protected, Invites, SignMessages, History, LinkEdit, LinkRevoke, LinkDelete, VideoChat, Forum, Other,
}

/** The groups of the filter of the log of actions. */
enum class TgEventGroup { All, Messages, Members, Settings }

/** One line of the log of actions: who did it ([who]), to whom ([subject], a name or a title) and the words involved ([detail], from the action or the message), with [number] for a time. */
data class TgEvent(val id: Long, val date: Int, val who: String, val kind: TgEventKind, val subject: String = "", val detail: String = "", val number: Int = 0)

enum class TgStatKey { Members, MeanViews, MeanShares, MeanReactions, Notifications, Messages, Viewers, Senders }

/** One number of the statistics and how much it grew in the period (null for a number that has no growth). */
data class TgStatNumber(val key: TgStatKey, val value: Double, val growth: Double?)
enum class TgTopKind { Senders, Admins, Inviters }

/** A line of a "top" list: [parts] are its numbers (messages and length for senders; deleted, banned and restricted for administrators; added for inviters). */
data class TgStatTop(val kind: TgTopKind, val name: String, val parts: List<Int>)
data class TgStats(val channel: Boolean, val from: Int, val to: Int, val numbers: List<TgStatNumber>, val top: List<TgStatTop>, val graphs: List<TgGraph> = emptyList())

/** Somebody the person may post as in a chat: himself, the group, a channel he owns. */
data class TgSender(val chat: Boolean, val id: Long, val name: String, val premium: Boolean, val current: Boolean) {
    fun toTd(): TdApi.MessageSender = if (chat) TdApi.MessageSenderChat(id) else TdApi.MessageSenderUser(id)
}

/**
 * What an administrator does beyond the basics: the time after which messages disappear, slow mode, timed bans and permissions of single members, the links of invitation with a limit and
 * the requests to join, the log of actions, the statistics, the reports and the choice of who a message is posted as. Like [TgInfo] it keeps nothing: every ask goes to TDLib through [store],
 * and a refusal shows as the notice of the store. Nothing is logged. Each command first checks the rights, and Telegram checks again.
 */
class TgAdmin(private val store: TgStore, private val now: () -> Long = System::currentTimeMillis) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun ok(f: TdApi.Function<*>): Boolean = !store.failed(call(f))
    private fun seconds() = (now() / 1000).toInt()
    private fun until(forSeconds: Int) = if (forSeconds > 0) seconds() + forSeconds else 0

    private suspend fun person(id: Long): TdApi.User? = store.userOf(id) ?: (call(TdApi.GetUser(id)) as? TdApi.User)?.also(store::knowUser)
    private fun nameOf(u: TdApi.User?) = listOfNotNull(u?.firstName, u?.lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { u?.usernames?.editableUsername.orEmpty() }

    private suspend fun senderName(s: TdApi.MessageSender?): String = when (s) {
        is TdApi.MessageSenderUser -> nameOf(person(s.userId))
        is TdApi.MessageSenderChat -> (store.chatOf(s.chatId) ?: (call(TdApi.GetChat(s.chatId)) as? TdApi.Chat)?.also { store.knowChat(it) })?.title.orEmpty()
        else -> ""
    }

    // ---- idea 27: messages that disappear

    /** Sets the time after which the new messages of [chatId] disappear (0: they stay). Only a value Telegram offers, and only where the person may. */
    suspend fun setAutoDelete(chatId: Long, seconds: Int): Boolean {
        val c = store.chatOf(chatId) ?: return false
        val kind = when (c.type) { is TdApi.ChatTypePrivate -> TgChatKind.Private; is TdApi.ChatTypeSecret -> TgChatKind.Secret; is TdApi.ChatTypeSupergroup -> if ((c.type as TdApi.ChatTypeSupergroup).isChannel) TgChatKind.Channel else TgChatKind.Group; else -> TgChatKind.Group }
        if (seconds !in TgAdminChoices.autoDelete || !autoDeleteAllowed(kind, store.rightsIn(chatId))) return false
        return ok(TdApi.SetChatMessageAutoDeleteTime(chatId, seconds))
    }

    // ---- idea 33: slow mode, permissions of single members, bans for a time

    /** Slow mode of a supergroup: [seconds] between two messages of a member (0: off). Not for a channel or a small group, which have none. */
    suspend fun setSlowMode(chatId: Long, seconds: Int): Boolean {
        val t = store.chatOf(chatId)?.type as? TdApi.ChatTypeSupergroup ?: return false
        if (t.isChannel || seconds !in TgAdminChoices.slowMode || !store.rightsIn(chatId).canRestrict) return false
        return ok(TdApi.SetChatSlowModeDelay(chatId, seconds))
    }

    /** What the member may do now: the permissions of the restriction he has, or those of the group when he has none. Null when Telegram does not say. */
    suspend fun memberPerms(chatId: Long, userId: Long): TgPerms? {
        val m = call(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))) as? TdApi.ChatMember ?: return null
        return (m.status as? TdApi.ChatMemberStatusRestricted)?.let { permsOf(it.permissions) } ?: permsOf(store.chatOf(chatId)?.permissions)
    }

    /** Restricts [userId] to [perms] for [forSeconds] (0: for good). All switches on lifts the restriction. */
    suspend fun setMemberPerms(chatId: Long, userId: Long, perms: TgPerms, forSeconds: Int): Boolean {
        if (!store.rightsIn(chatId).canRestrict) return false
        val status: TdApi.ChatMemberStatus =
            if (perms.all) TdApi.ChatMemberStatusMember(0) else TdApi.ChatMemberStatusRestricted(true, until(forSeconds), perms.toTd(store.chatOf(chatId)?.permissions))
        return ok(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), status))
    }

    /** Bans [userId] for [forSeconds] (0: for good); he may come back with a link when the time is over. */
    suspend fun banFor(chatId: Long, userId: Long, forSeconds: Int): Boolean {
        if (!store.rightsIn(chatId).canRestrict) return false
        return ok(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), TdApi.ChatMemberStatusBanned(until(forSeconds))))
    }

    // ---- idea 32: requests to join and links with a limit

    private fun mayInvite(chatId: Long) = store.rightsIn(chatId).let { it.canInvite && (it.role == TgRole.Admin || it.role == TgRole.Owner) }

    /** A page of the people who wait to join (50 at most), oldest first, after [after] (null: from the start); [link] limits it to one link of invitation. */
    suspend fun requests(chatId: Long, after: TgJoinRequest? = null, link: String = ""): List<TgJoinRequest> {
        if (!mayInvite(chatId)) return emptyList()
        val offset = after?.let { TdApi.ChatJoinRequest(it.userId, it.date, it.bio) }
        val r = call(TdApi.GetChatJoinRequests(chatId, link, "", offset, TgInfo.PAGE)).also(store::failed) as? TdApi.ChatJoinRequests ?: return emptyList()
        val list = r.requests.orEmpty().filterNotNull()
        val users = coroutineScope { list.map { q -> async { q.userId to person(q.userId) } }.awaitAll().toMap() }
        return list.map { TgJoinRequest(it.userId, nameOf(users[it.userId]), it.date, it.bio.orEmpty(), store.faceOf(users[it.userId])) }
    }

    suspend fun answerRequest(chatId: Long, userId: Long, approve: Boolean): Boolean = mayInvite(chatId) && ok(TdApi.ProcessChatJoinRequest(chatId, userId, approve))

    /** Accepts or refuses every request at once (of one [link], or of all when it is empty); the screen asks first. */
    suspend fun answerAll(chatId: Long, approve: Boolean, link: String = ""): Boolean = mayInvite(chatId) && ok(TdApi.ProcessChatJoinRequests(chatId, link, approve))

    /**
     * A new link of invitation: it stops after [expiresIn] seconds (0: never) and lets in [limit] people (0: no limit), or, when [approve], it only makes requests that an administrator answers
     * (Telegram does not mix this with a limit). The link, or null.
     */
    suspend fun createInvite(chatId: Long, name: String, expiresIn: Int, limit: Int, approve: Boolean): String? {
        if (!store.rightsIn(chatId).canLinks) return null
        val n = if (approve) 0 else limit.coerceIn(0, MAX_LIMIT)
        return (call(TdApi.CreateChatInviteLink(chatId, name.trim().take(MAX_LINK_NAME), until(expiresIn.coerceAtLeast(0)), n, approve)).also(store::failed) as? TdApi.ChatInviteLink)?.inviteLink
    }

    /** Changes a link made before (idea 88): its name, its time counted from now, its limit and the approval; the link itself stays. */
    suspend fun editInvite(chatId: Long, link: String, name: String, expiresIn: Int, limit: Int, approve: Boolean): Boolean {
        if (!store.rightsIn(chatId).canLinks) return false
        val n = if (approve) 0 else limit.coerceIn(0, MAX_LIMIT)
        return ok(TdApi.EditChatInviteLink(chatId, link, name.trim().take(MAX_LINK_NAME), until(expiresIn.coerceAtLeast(0)), n, approve))
    }

    /** Who came in through [link] and when (idea 89): the first page, as Telegram gives it. shortcut: no second page, a link rarely brings more than a page and the count is on the link. */
    suspend fun linkMembers(chatId: Long, link: String): List<Pair<String, Int>> {
        if (!store.rightsIn(chatId).canLinks) return emptyList()
        val r = call(TdApi.GetChatInviteLinkMembers(chatId, link, false, null, TgInfo.PAGE)).also(store::failed) as? TdApi.ChatInviteLinkMembers ?: return emptyList()
        return r.members.orEmpty().filterNotNull().map { nameOf(person(it.userId)) to it.joinedChatDate }
    }

    /** Takes away for good the links of this account that were revoked (idea 90). */
    suspend fun deleteRevoked(chatId: Long): Boolean = store.rightsIn(chatId).canLinks && ok(TdApi.DeleteAllRevokedChatInviteLinks(chatId, store.meId()))

    // ---- idea 31: the log of actions

    /**
     * A page of the actions of the administrators of a supergroup or a channel, newest first, from [from] (0: the newest); [group] and [query] narrow it. Only for its owner and administrators.
     * Empty for anybody else (Telegram would refuse), and for a small group, which has no log.
     */
    suspend fun events(chatId: Long, group: TgEventGroup, query: String, from: Long, by: Long = 0): List<TgEvent> {
        val c = store.chatOf(chatId) ?: return emptyList()
        if (c.type !is TdApi.ChatTypeSupergroup || store.rightsIn(chatId).role.let { it != TgRole.Admin && it != TgRole.Owner }) return emptyList()
        val filters = when (group) {
            TgEventGroup.All -> null
            TgEventGroup.Messages -> TdApi.ChatEventLogFilters().apply { messageEdits = true; messageDeletions = true; messagePins = true }
            TgEventGroup.Members -> TdApi.ChatEventLogFilters().apply { memberJoins = true; memberLeaves = true; memberInvites = true; memberPromotions = true; memberRestrictions = true; memberTagChanges = true; subscriptionExtensions = true }
            TgEventGroup.Settings -> TdApi.ChatEventLogFilters().apply { infoChanges = true; settingChanges = true; inviteLinkChanges = true; videoChatChanges = true; forumChanges = true }
        }
        val r = call(TdApi.GetChatEventLog(chatId, query.trim(), from, TgInfo.PAGE, filters, if (by == 0L) LongArray(0) else longArrayOf(by))).also(store::failed) as? TdApi.ChatEvents ?: return emptyList()
        // With a topic open, what concerns its messages.
        val topic = (store.topicOf(chatId) as? TdApi.MessageTopicForum)?.forumTopicId
        fun of(a: TdApi.ChatEventAction?) = when (a) { is TdApi.ChatEventMessageEdited -> a.newMessage; is TdApi.ChatEventMessageDeleted -> a.message; is TdApi.ChatEventMessagePinned -> a.message; is TdApi.ChatEventMessageUnpinned -> a.message; else -> null }
        return r.events.orEmpty().filterNotNull().filter { e -> topic == null || (of(e.action)?.topicId as? TdApi.MessageTopicForum)?.forumTopicId == topic }.map { e -> eventOf(e) }
    }

    private suspend fun eventOf(e: TdApi.ChatEvent): TgEvent {
        val who = senderName(e.memberId)
        fun ev(kind: TgEventKind, subject: String = "", detail: String = "", number: Int = 0) = TgEvent(e.id, e.date, who, kind, subject, detail, number)
        fun text(m: TdApi.Message?) = (m?.content as? TdApi.MessageText)?.text?.text.orEmpty().take(MAX_DETAIL)
        val a = e.action
        return when (a) {
            is TdApi.ChatEventMessageEdited -> ev(TgEventKind.Edited, detail = text(a.newMessage))
            is TdApi.ChatEventMessageDeleted -> ev(TgEventKind.Deleted, subject = senderName(a.message?.senderId), detail = text(a.message))
            is TdApi.ChatEventMessagePinned -> ev(TgEventKind.Pinned, detail = text(a.message))
            is TdApi.ChatEventMessageUnpinned -> ev(TgEventKind.Unpinned, detail = text(a.message))
            is TdApi.ChatEventPollStopped -> ev(TgEventKind.PollStopped)
            is TdApi.ChatEventMemberJoined -> ev(TgEventKind.Joined)
            is TdApi.ChatEventMemberJoinedByInviteLink -> ev(TgEventKind.JoinedLink, detail = a.inviteLink?.inviteLink.orEmpty())
            is TdApi.ChatEventMemberJoinedByRequest -> ev(TgEventKind.JoinedRequest, subject = nameOf(person(a.approverUserId)))
            is TdApi.ChatEventMemberInvited -> ev(TgEventKind.Invited, subject = nameOf(person(a.userId)))
            is TdApi.ChatEventMemberLeft -> ev(TgEventKind.Left)
            is TdApi.ChatEventMemberPromoted -> ev(TgEventKind.Promoted, subject = nameOf(person(a.userId)), number = roleOf(a.newStatus).ordinal)
            is TdApi.ChatEventMemberRestricted -> ev(
                TgEventKind.Restricted, subject = senderName(a.memberId), number = roleOf(a.newStatus).ordinal,
                detail = ((a.newStatus as? TdApi.ChatMemberStatusBanned)?.bannedUntilDate ?: (a.newStatus as? TdApi.ChatMemberStatusRestricted)?.restrictedUntilDate ?: 0).toString(),
            )
            is TdApi.ChatEventTitleChanged -> ev(TgEventKind.Title, detail = a.newTitle.orEmpty())
            is TdApi.ChatEventDescriptionChanged -> ev(TgEventKind.Description, detail = a.newDescription.orEmpty().take(MAX_DETAIL))
            is TdApi.ChatEventUsernameChanged -> ev(TgEventKind.Username, detail = a.newUsername.orEmpty())
            is TdApi.ChatEventActiveUsernamesChanged -> ev(TgEventKind.Username, detail = a.newUsernames.orEmpty().joinToString(" "))
            is TdApi.ChatEventPhotoChanged -> ev(TgEventKind.Photo)
            is TdApi.ChatEventPermissionsChanged -> ev(TgEventKind.Permissions)
            is TdApi.ChatEventSlowModeDelayChanged -> ev(TgEventKind.SlowMode, number = a.newSlowModeDelay)
            is TdApi.ChatEventMessageAutoDeleteTimeChanged -> ev(TgEventKind.AutoDelete, number = a.newMessageAutoDeleteTime)
            is TdApi.ChatEventHasProtectedContentToggled -> ev(TgEventKind.Protected, number = if (a.hasProtectedContent) 1 else 0)
            is TdApi.ChatEventInvitesToggled -> ev(TgEventKind.Invites, number = if (a.canInviteUsers) 1 else 0)
            is TdApi.ChatEventSignMessagesToggled -> ev(TgEventKind.SignMessages, number = if (a.signMessages) 1 else 0)
            is TdApi.ChatEventIsAllHistoryAvailableToggled -> ev(TgEventKind.History, number = if (a.isAllHistoryAvailable) 1 else 0)
            is TdApi.ChatEventInviteLinkEdited -> ev(TgEventKind.LinkEdit, detail = a.newInviteLink?.inviteLink.orEmpty())
            is TdApi.ChatEventInviteLinkRevoked -> ev(TgEventKind.LinkRevoke, detail = a.inviteLink?.inviteLink.orEmpty())
            is TdApi.ChatEventInviteLinkDeleted -> ev(TgEventKind.LinkDelete, detail = a.inviteLink?.inviteLink.orEmpty())
            is TdApi.ChatEventVideoChatCreated, is TdApi.ChatEventVideoChatEnded, is TdApi.ChatEventVideoChatMuteNewParticipantsToggled, is TdApi.ChatEventVideoChatParticipantIsMutedToggled,
            is TdApi.ChatEventVideoChatParticipantVolumeLevelChanged,
            -> ev(TgEventKind.VideoChat)
            is TdApi.ChatEventIsForumToggled, is TdApi.ChatEventForumTopicCreated, is TdApi.ChatEventForumTopicEdited, is TdApi.ChatEventForumTopicToggleIsClosed, is TdApi.ChatEventForumTopicToggleIsHidden,
            is TdApi.ChatEventForumTopicDeleted, is TdApi.ChatEventForumTopicPinned,
            -> ev(TgEventKind.Forum)
            else -> ev(TgEventKind.Other)
        }
    }

    // ---- idea 30: statistics

    /**
     * The statistics of a channel or a supergroup for its administrators: the numbers of the period with their growth, and the top lists.
     * Null when Telegram says no (it keeps them for chats with enough members) and the notice says why.
     */
    suspend fun statistics(chatId: Long): TgStats? {
        val r = call(TdApi.GetChatStatistics(chatId, false)).also(store::failed) as? TdApi.ChatStatistics ?: return null
        fun n(k: TgStatKey, v: TdApi.StatisticalValue?) = v?.let { TgStatNumber(k, it.value, it.growthRatePercentage) }
        return when (r) {
            is TdApi.ChatStatisticsChannel -> TgStats(
                true, r.period?.startDate ?: 0, r.period?.endDate ?: 0,
                listOfNotNull(
                    n(TgStatKey.Members, r.memberCount), n(TgStatKey.MeanViews, r.meanMessageViewCount), n(TgStatKey.MeanShares, r.meanMessageShareCount), n(TgStatKey.MeanReactions, r.meanMessageReactionCount),
                    TgStatNumber(TgStatKey.Notifications, r.enabledNotificationsPercentage, null),
                ),
                emptyList(),
                graphs(chatId, R.string.tg_gr_members to r.memberCountGraph, R.string.tg_gr_joins to r.joinGraph, R.string.tg_gr_hours to r.viewCountByHourGraph),
            )
            is TdApi.ChatStatisticsSupergroup -> TgStats(
                false, r.period?.startDate ?: 0, r.period?.endDate ?: 0,
                listOfNotNull(n(TgStatKey.Members, r.memberCount), n(TgStatKey.Messages, r.messageCount), n(TgStatKey.Viewers, r.viewerCount), n(TgStatKey.Senders, r.senderCount)),
                r.topSenders.orEmpty().filterNotNull().take(TOP).map { TgStatTop(TgTopKind.Senders, nameOf(person(it.userId)), listOf(it.sentMessageCount, it.averageCharacterCount)) } +
                    r.topAdministrators.orEmpty().filterNotNull().take(TOP).map { TgStatTop(TgTopKind.Admins, nameOf(person(it.userId)), listOf(it.deletedMessageCount, it.bannedUserCount, it.restrictedUserCount)) } +
                    r.topInviters.orEmpty().filterNotNull().take(TOP).map { TgStatTop(TgTopKind.Inviters, nameOf(person(it.userId)), listOf(it.addedMemberCount)) },
                graphs(chatId, R.string.tg_gr_members to r.memberCountGraph, R.string.tg_gr_joins to r.joinGraph, R.string.tg_gr_content to r.messageContentGraph),
            )
            else -> null
        }
    }

    /** Each graph comes with the numbers or with a token to ask for them; one that cannot be had is left out. */
    private suspend fun graphs(chatId: Long, vararg of: Pair<Int, TdApi.StatisticalGraph?>): List<TgGraph> = of.mapNotNull { (title, g) ->
        val data = when (g) {
            is TdApi.StatisticalGraphData -> g
            is TdApi.StatisticalGraphAsync -> call(TdApi.GetStatisticalGraph(chatId, g.token, 0)) as? TdApi.StatisticalGraphData
            else -> null
        } ?: return@mapNotNull null
        graphLines(data.jsonData).takeIf { it.isNotEmpty() }?.let { TgGraph(title, it) }
    }

    // ---- idea 34: reports

    /**
     * One step of a report of [chatId] (a chat, or a person through the chat with him), about the messages [messageIds] when there are some. The first call has no [option]; Telegram answers with the
     * reasons to choose from ([TgReport.Options]), then perhaps asks for a few words ([TgReport.Text]) or for messages ([TgReport.Messages]), and at last takes it ([TgReport.Done]).
     */
    suspend fun report(chatId: Long, option: ByteArray = ByteArray(0), messageIds: List<Long> = emptyList(), text: String = ""): TgReport {
        val r = call(TdApi.ReportChat(chatId, option, messageIds.toLongArray(), text.trim().take(MAX_REPORT_TEXT)))
        if (store.failed(r)) return TgReport.Failed
        return when (r) {
            is TdApi.ReportChatResultOk -> TgReport.Done
            is TdApi.ReportChatResultOptionRequired -> TgReport.Options(r.title.orEmpty(), r.options.orEmpty().filterNotNull().map { TgReportOption(it.id, it.text.orEmpty()) })
            is TdApi.ReportChatResultTextRequired -> TgReport.Text(r.optionId, r.isOptional)
            is TdApi.ReportChatResultMessagesRequired -> TgReport.Messages
            else -> TgReport.Failed
        }
    }

    // ---- idea 38: post as a channel or a group

    /** Who the person may post as in [chatId] (empty when the chat has no such choice); [TgSender.current] is the one now. */
    suspend fun senders(chatId: Long): List<TgSender> {
        val r = call(TdApi.GetChatAvailableMessageSenders(chatId)).also(store::failed) as? TdApi.ChatMessageSenders ?: return emptyList()
        val cur = store.chatOf(chatId)?.messageSenderId
        return r.senders.orEmpty().filterNotNull().mapNotNull { s ->
            val id = s.sender ?: return@mapNotNull null
            val chat = id is TdApi.MessageSenderChat
            val n = (id as? TdApi.MessageSenderChat)?.chatId ?: (id as TdApi.MessageSenderUser).userId
            val current = when (cur) { is TdApi.MessageSenderChat -> chat && cur.chatId == n; is TdApi.MessageSenderUser -> !chat && cur.userId == n; else -> false }
            TgSender(chat, n, senderName(id), s.needsPremium, current)
        }
    }

    suspend fun setSender(chatId: Long, sender: TgSender): Boolean = !sender.premium && ok(TdApi.SetChatMessageSender(chatId, sender.toTd()))

    companion object {
        const val MAX_LIMIT = 99_999
        const val MAX_LINK_NAME = 32
        const val MAX_DETAIL = 200
        const val MAX_REPORT_TEXT = 1024
        const val TOP = 10
    }
}
