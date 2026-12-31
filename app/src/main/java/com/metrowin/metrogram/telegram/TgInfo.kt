package com.metrowin.metrogram.telegram

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.drinkless.tdlib.TdApi

/** What the page of information of a chat shows. Everything here comes from Telegram as it is: a status or a number that Telegram does not give is [presence] null or 0, never made up. */
data class TgInfoData(
    val chatId: Long, val title: String, val kind: TgChatKind, val face: TgFace?, val description: String, val username: String?, val members: Int, val rights: TgRights,
    val muteFor: Int, val userId: Long = 0, val presence: TgPresence? = null, val phone: String = "", val blocked: Boolean = false, val inCommon: Int = 0, val forum: Boolean = false,
    val protectedContent: Boolean = false, val inviteLink: String? = null, val canSeeMembers: Boolean = false, val linkedChat: Long = 0, val bot: Boolean = false,
    /** What the administrator tools need: the time after which messages go (0: they stay), slow mode, who waits to join, statistics allowed, Telegram takes a report of the chat. */
    val autoDelete: Int = 0, val slowMode: Int = 0, val pendingRequests: Int = 0, val canStats: Boolean = false, val canReport: Boolean = false, val supergroup: Boolean = false,
    /** The card of risk of a person who is not a contact (idea 75); null for contacts, bots, groups and oneself. */
    val risk: TgRisk? = null,
    /** What a bot says of itself (its page of information); null for anything that is not a bot. */
    val about: TgBotAbout? = null,
    /** The photo at its full size, for when the face is touched. */
    val large: TgFile? = null,
)

/** A bot's description, the commands it lists ("/start: begin") and the address of its privacy policy. */
data class TgBotAbout(val description: String, val commands: List<String>, val privacyUrl: String)

/** A member of a group, with the role Telegram gives. */
data class TgMember(val userId: Long, val name: String, val role: TgRole, val tag: String, val face: TgFace?, val online: Boolean = false, val joined: Int = 0, val until: Int = 0, val seen: Int = 0)

/** A link of invitation of a chat. */
data class TgInvite(
    val link: String, val name: String, val members: Int, val revoked: Boolean, val primary: Boolean,
    /** When it stops (seconds since 1970, 0 never), how many people it lets in (0 no limit), whether it only makes requests, and how many wait. */
    val expires: Int = 0, val limit: Int = 0, val request: Boolean = false, val pending: Int = 0,
)

enum class TgShared { Media, Voice, Files, Links, Music, Gif }

/** What can be done to a member (by an administrator who may). */
/** Which members a list of a supergroup or channel shows. */
enum class TgMemberFilter { Recent, Admins, Bots, Contacts, Restricted, Banned }

/** Whether the ownership may pass now, and if not why (Telegram asks for a password set a while ago and a session that is not new). */
enum class TgOwnerCheck { Ok, NoPassword, PasswordFresh, SessionFresh, Failed }

enum class TgMemberAction { Ban, Unban, Restrict, Unrestrict, Promote, Demote }

/**
 * The information of chats, groups and channels, and what is done there: members, shared things, silencing, blocking, links of invitation, creating, joining.
 * It keeps nothing: every ask goes to TDLib through [store], and a refusal shows as the notice of the store (the reason Telegram gives, in plain words, with no content). Nothing is logged.
 */
class TgInfo(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun ok(f: TdApi.Function<*>): Boolean = !store.failed(call(f))

    private fun userName(u: TdApi.User?) = listOfNotNull(u?.firstName, u?.lastName).filter { it.isNotBlank() }.joinToString(" ")

    private suspend fun chat(id: Long): TdApi.Chat? = store.chatOf(id) ?: (call(TdApi.GetChat(id)) as? TdApi.Chat)?.also { store.knowChat(it) }

    suspend fun info(chatId: Long): TgInfoData? {
        val c = chat(chatId) ?: return null
        val n = c.notificationSettings
        val mute = if (n != null && !n.useDefaultMuteFor) n.muteFor else 0
        val kind = when (val t = c.type) {
            is TdApi.ChatTypeSupergroup -> if (t.isChannel) TgChatKind.Channel else TgChatKind.Group
            is TdApi.ChatTypeBasicGroup -> TgChatKind.Group
            is TdApi.ChatTypeSecret -> TgChatKind.Secret
            else -> TgChatKind.Private
        }
        val base = TgInfoData(
            chatId, c.title.orEmpty(), kind, store.faceOfChat(c), "", null, 0, store.rightsIn(chatId), mute, protectedContent = c.hasProtectedContent || c.type is TdApi.ChatTypeSecret,
            autoDelete = c.messageAutoDeleteTime, pendingRequests = c.pendingJoinRequests?.totalCount ?: 0, canReport = c.canBeReported,
        )
        val wide = base.copy(large = c.photo?.big?.let(store::latestFile))
        return when (val t = c.type) {
            is TdApi.ChatTypePrivate -> person(wide, t.userId)
            is TdApi.ChatTypeSecret -> person(wide, t.userId)
            is TdApi.ChatTypeBasicGroup -> {
                val bg = call(TdApi.GetBasicGroup(t.basicGroupId)) as? TdApi.BasicGroup
                val full = call(TdApi.GetBasicGroupFullInfo(t.basicGroupId)).also(store::failed) as? TdApi.BasicGroupFullInfo
                store.knowGroups(null, bg)
                wide.copy(description = full?.description.orEmpty(), members = full?.members?.size ?: bg?.memberCount ?: 0, inviteLink = full?.inviteLink?.inviteLink, canSeeMembers = true, rights = store.rightsIn(chatId))
            }
            is TdApi.ChatTypeSupergroup -> {
                val sg = call(TdApi.GetSupergroup(t.supergroupId)) as? TdApi.Supergroup
                val full = call(TdApi.GetSupergroupFullInfo(t.supergroupId)).also(store::failed) as? TdApi.SupergroupFullInfo
                store.knowGroups(sg, null)
                wide.copy(
                    description = full?.description.orEmpty(), username = sg?.usernames?.editableUsername?.takeIf { it.isNotBlank() }, members = full?.memberCount ?: sg?.memberCount ?: 0,
                    inviteLink = full?.inviteLink?.inviteLink, canSeeMembers = full?.canGetMembers == true, linkedChat = full?.linkedChatId ?: 0, forum = sg?.isForum == true, rights = store.rightsIn(chatId),
                    slowMode = full?.slowModeDelay ?: 0, canStats = full?.canGetStatistics == true, supergroup = true,
                )
            }
            else -> wide
        }
    }

    /** Every photo of the profile of a person, the current one first. */
    suspend fun photos(userId: Long): List<TgMedia.Photo> =
        (call(TdApi.GetUserProfilePhotos(userId, 0, TgProfile.MAX_PHOTOS)) as? TdApi.ChatPhotos)?.photos.orEmpty().map(store::photoOf).filter { it.sizes.isNotEmpty() }

    private suspend fun person(base: TgInfoData, userId: Long): TgInfoData {
        val u = store.userOf(userId) ?: (call(TdApi.GetUser(userId)) as? TdApi.User)?.also(store::knowUser)
        val full = call(TdApi.GetUserFullInfo(userId)) as? TdApi.UserFullInfo
        val bot = u?.type is TdApi.UserTypeBot
        val risk = if (u != null && !bot && !u.isContact && userId != store.meId() && userId != TgScam.SERVICE_ID) riskOf(base.chatId, u, full) else null
        return base.copy(
            userId = userId, description = full?.bio?.text.orEmpty(), username = u?.usernames?.editableUsername?.takeIf { it.isNotBlank() }, presence = if (bot) null else presenceOf(u?.status),
            phone = u?.phoneNumber.orEmpty(), blocked = full?.blockList != null, inCommon = full?.groupInCommonCount ?: 0, bot = bot, face = store.faceOf(u) ?: base.face, large = u?.profilePhoto?.big?.let(store::latestFile) ?: base.large, risk = risk,
            about = full?.botInfo?.takeIf { bot }?.let { b -> TgBotAbout(b.description.orEmpty().ifBlank { b.shortDescription.orEmpty() }, b.commands.orEmpty().filterNotNull().map { "/${it.command}: ${it.description}" }, b.privacyPolicyUrl.orEmpty()) },
        )
    }

    /** What Telegram says of a stranger (its marks, the month the account was made and the country of its number when it offers to report the chat) and the date of the first message here. */
    internal suspend fun riskOf(chatId: Long, u: TdApi.User, full: TdApi.UserFullInfo?): TgRisk {
        val bar = store.chatOf(chatId)?.actionBar
        val info = (bar as? TdApi.ChatActionBarReportAddBlock)?.accountInfo
        val first = (call(oldestOf(chatId, 10)) as? TdApi.Messages)?.messages?.filterNotNull()?.minOfOrNull { it.date } ?: 0
        return TgRisk(
            scam = u.verificationStatus?.isScam == true, fake = u.verificationStatus?.isFake == true, restricted = u.restrictionInfo != null,
            canReport = bar is TdApi.ChatActionBarReportSpam || bar is TdApi.ChatActionBarReportAddBlock, inCommon = full?.groupInCommonCount ?: 0,
            regYear = info?.registrationYear ?: 0, regMonth = info?.registrationMonth ?: 0, country = info?.phoneNumberCountryCode.orEmpty(),
            nameChanged = info?.lastNameChangeDate ?: 0, photoChanged = info?.lastPhotoChangeDate ?: 0, firstMessage = first,
        )
    }

    // ---- members

    /** A page of the members of [chatId] from [offset] (50 at most); [query] searches by name. A basic group comes whole in the first page. */
    suspend fun members(chatId: Long, query: String, offset: Int, which: TgMemberFilter = TgMemberFilter.Recent): List<TgMember> {
        val c = chat(chatId) ?: return emptyList()
        val q = query.trim()
        val list: List<TdApi.ChatMember> = when (val t = c.type) {
            is TdApi.ChatTypeSupergroup -> {
                val filter: TdApi.SupergroupMembersFilter = when {
                    which == TgMemberFilter.Admins -> TdApi.SupergroupMembersFilterAdministrators()
                    which == TgMemberFilter.Bots -> TdApi.SupergroupMembersFilterBots()
                    which == TgMemberFilter.Contacts -> TdApi.SupergroupMembersFilterContacts(q)
                    which == TgMemberFilter.Restricted -> TdApi.SupergroupMembersFilterRestricted(q)
                    which == TgMemberFilter.Banned -> TdApi.SupergroupMembersFilterBanned(q)
                    q.isEmpty() -> TdApi.SupergroupMembersFilterRecent()
                    else -> TdApi.SupergroupMembersFilterSearch(q)
                }
                (call(TdApi.GetSupergroupMembers(t.supergroupId, filter, offset, PAGE)).also(store::failed) as? TdApi.ChatMembers)?.members.orEmpty().filterNotNull()
            }
            is TdApi.ChatTypeBasicGroup -> if (offset > 0) emptyList() else (call(TdApi.GetBasicGroupFullInfo(t.basicGroupId)).also(store::failed) as? TdApi.BasicGroupFullInfo)?.members.orEmpty().filterNotNull()
            else -> emptyList()
        }
        val ids = list.mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
        val users = coroutineScope { ids.map { id -> async { id to (store.userOf(id) ?: (call(TdApi.GetUser(id)) as? TdApi.User)?.also(store::knowUser)) } }.awaitAll().toMap() }
        return list.mapNotNull { m ->
            val id = (m.memberId as? TdApi.MessageSenderUser)?.userId ?: return@mapNotNull null
            TgMember(id, userName(users[id]).ifBlank { users[id]?.usernames?.editableUsername.orEmpty() }, roleOf(m.status), m.tag.orEmpty(), store.faceOf(users[id]), users[id]?.status is TdApi.UserStatusOnline,
                m.joinedChatDate, (m.status as? TdApi.ChatMemberStatusRestricted)?.restrictedUntilDate ?: 0,
                when (val u = users[id]?.status) { is TdApi.UserStatusOnline -> Int.MAX_VALUE; is TdApi.UserStatusOffline -> u.wasOnline; is TdApi.UserStatusRecently -> 3; is TdApi.UserStatusLastWeek -> 2; is TdApi.UserStatusLastMonth -> 1; else -> 0 })
        }.filter { q.isEmpty() || it.name.has(q) }
    }

    /** What the person may do to [userId] in [chatId]: the status of that member (Telegram refuses what the rights do not allow). */
    suspend fun memberRole(chatId: Long, userId: Long): TgRole? = (call(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))) as? TdApi.ChatMember)?.let { roleOf(it.status) }

    suspend fun setMember(chatId: Long, userId: Long, action: TgMemberAction): Boolean {
        if (!store.rightsIn(chatId).let { if (action == TgMemberAction.Promote || action == TgMemberAction.Demote) it.canPromote else it.canRestrict }) return false
        val none = TdApi.ChatPermissions()
        val status: TdApi.ChatMemberStatus = when (action) {
            TgMemberAction.Ban -> TdApi.ChatMemberStatusBanned(0)
            TgMemberAction.Unban -> TdApi.ChatMemberStatusLeft()
            TgMemberAction.Restrict -> TdApi.ChatMemberStatusRestricted(true, 0, none)
            TgMemberAction.Unrestrict, TgMemberAction.Demote -> TdApi.ChatMemberStatusMember(0)
            // The base rights of a helper: tidy up, pin, invite, silence people. Nothing that makes others administrators or changes the group.
            TgMemberAction.Promote -> TdApi.ChatMemberStatusAdministrator(true, TdApi.ChatAdministratorRights(true, false, false, false, true, true, true, true, false, false, false, false, false, false, false, false, false, false))
        }
        return ok(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), status))
    }

    /** Asks Telegram whether the ownership of a chat may pass to someone now. */
    suspend fun canTransfer(): TgOwnerCheck = when (call(TdApi.CanTransferOwnership())) {
        is TdApi.CanTransferOwnershipResultOk -> TgOwnerCheck.Ok
        is TdApi.CanTransferOwnershipResultPasswordNeeded -> TgOwnerCheck.NoPassword
        is TdApi.CanTransferOwnershipResultPasswordTooFresh -> TgOwnerCheck.PasswordFresh
        is TdApi.CanTransferOwnershipResultSessionTooFresh -> TgOwnerCheck.SessionFresh
        else -> TgOwnerCheck.Failed
    }

    /** Gives the ownership of [chatId] to [userId]; the owner stays an administrator. The password of the account is asked by Telegram and checked there. */
    suspend fun transfer(chatId: Long, userId: Long, password: String): Boolean = store.rightsIn(chatId).role == TgRole.Owner && password.isNotEmpty() && ok(TdApi.TransferChatOwnership(chatId, userId, password))

    suspend fun addMembers(chatId: Long, userIds: List<Long>): Boolean {
        if (userIds.isEmpty()) return false
        // A basic group takes one person at a time.
        if (store.chatOf(chatId)?.type is TdApi.ChatTypeBasicGroup) return userIds.map { ok(TdApi.AddChatMember(chatId, it, 0)) }.all { it }
        return ok(TdApi.AddChatMembers(chatId, userIds.toLongArray()))
    }

    // ---- what is shared in a chat

    private fun filterOf(k: TgShared): TdApi.SearchMessagesFilter = when (k) {
        TgShared.Media -> TdApi.SearchMessagesFilterPhotoAndVideo()
        TgShared.Files -> TdApi.SearchMessagesFilterDocument()
        TgShared.Voice -> TdApi.SearchMessagesFilterVoiceNote()
        TgShared.Links -> TdApi.SearchMessagesFilterUrl()
        TgShared.Music -> TdApi.SearchMessagesFilterAudio()
        TgShared.Gif -> TdApi.SearchMessagesFilterAnimation()
    }

    /** A page of the photos and videos, files or links of [chatId], newest first, from the message [from] (0: the newest); [next] is where the following page starts (0: no more). */
    suspend fun shared(chatId: Long, kind: TgShared, from: Long, inTopic: Long? = null, query: String = ""): Pair<List<TgBubble>, Long> {
        val where = inTopic?.let { TdApi.MessageTopicForum(it.toInt()) } ?: store.topicOf(chatId)
        val r = call(TdApi.SearchChatMessages(chatId, where, query, null, from, 0, PAGE, filterOf(kind))).also(store::failed) as? TdApi.FoundChatMessages ?: return emptyList<TgBubble>() to 0L
        // What belongs to another topic is never shown among those of this one.
        val mine = r.messages.orEmpty().filterNotNull().filter { m -> inTopic == null || (m.topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong().let { it == null || it == inTopic } }
        val bubbles = store.bubblesOf(mine, chatId)
        store.follow(bubbles)
        return bubbles to r.nextFromMessageId
    }

    /** How many photos and videos, files and links [chatId] holds (what Telegram counts; a kind it cannot count is left out). */
    suspend fun counts(chatId: Long, inTopic: Long? = null): Map<TgShared, Int> = TgShared.entries.mapNotNull { k ->
        (call(TdApi.GetChatMessageCount(chatId, inTopic?.let { TdApi.MessageTopicForum(it.toInt()) } ?: store.topicOf(chatId), filterOf(k), false)) as? TdApi.Count)?.let { k to it.count }
    }.toMap()

    /** The channels that readers of this channel also read. */
    suspend fun similar(chatId: Long): List<TgChatRow> = store.chatRows((call(TdApi.GetChatSimilarChats(chatId)).also(store::failed) as? TdApi.Chats)?.chatIds)

    /** Channels Telegram suggests to this account. */
    suspend fun recommended(): List<TgChatRow> = store.chatRows((call(TdApi.GetRecommendedChats()).also(store::failed) as? TdApi.Chats)?.chatIds)

    suspend fun inCommon(userId: Long): List<TgChatRow> = store.chatRows((call(TdApi.GetGroupsInCommon(userId, 0, 50)).also(store::failed) as? TdApi.Chats)?.chatIds)

    // ---- what is done to a chat

    suspend fun mute(chatId: Long, seconds: Int): Boolean = ok(TdApi.SetChatNotificationSettings(chatId, muted(store.chatOf(chatId)?.notificationSettings, seconds)))

    suspend fun block(userId: Long, on: Boolean): Boolean = ok(TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(userId), if (on) TdApi.BlockListMain() else null))

    /** Blocks a stranger and takes the chat with them off the list with its history (for this account only); false when the block failed, and then nothing is deleted. */
    suspend fun deleteAndBlock(chatId: Long, userId: Long): Boolean = block(userId, true) && ok(TdApi.DeleteChatHistory(chatId, true, false))

    /** Empties the chat for this account, or for everybody when [forAll] (only where Telegram allows it). */
    suspend fun clear(chatId: Long, forAll: Boolean): Boolean = ok(TdApi.DeleteChatHistory(chatId, false, forAll))

    /** Leaves a group or a channel; a private chat is only taken off the list (the other person keeps theirs). */
    suspend fun leave(chatId: Long): Boolean {
        val private = store.chatOf(chatId)?.type.let { it is TdApi.ChatTypePrivate || it is TdApi.ChatTypeSecret }
        return ok(if (private) TdApi.DeleteChatHistory(chatId, true, false) else TdApi.LeaveChat(chatId))
    }

    suspend fun join(chatId: Long): Boolean {
        if (!ok(TdApi.JoinChat(chatId))) return false
        // A new channel goes to the folder chosen for them.
        val folder = store.local.data.value.channel.autoFolder
        if (folder != 0 && (store.chatOf(chatId)?.type as? TdApi.ChatTypeSupergroup)?.isChannel == true) call(TdApi.AddChatToList(chatId, TdApi.ChatListFolder(folder)))
        return true
    }

    /** The channels of the list of all chats, in its order. */
    suspend fun myChannels(list: TdApi.ChatList = TdApi.ChatListMain()): List<TgChatRow> {
        call(TdApi.LoadChats(list, 500))
        return store.chatRows((call(TdApi.GetChats(list, 500)) as? TdApi.Chats)?.chatIds).filter { it.kind == TgChatKind.Channel }
    }

    // ---- making groups and channels

    /** A group with the people [userIds] (it may be empty: the person is alone in it until others are added); the id of its chat, or null. */
    suspend fun createGroup(title: String, userIds: List<Long>): Long? {
        val t = title.trim().take(MAX_TITLE)
        if (t.isEmpty()) return null
        return (call(TdApi.CreateNewBasicGroupChat(userIds.toLongArray(), t, 0)).also(store::failed) as? TdApi.CreatedBasicGroupChat)?.chatId
    }

    /** Whether the public name [username] is free for a new channel (empty is free: a private channel). */
    suspend fun nameFree(username: String): Boolean = username.isEmpty() || call(TdApi.CheckChatUsername(0, username)) is TdApi.CheckChatUsernameResultOk

    /** A channel: private, or public when [username] is not empty (it must be free). The id of its chat, or null. */
    suspend fun createChannel(title: String, description: String, username: String): Long? {
        val t = title.trim().take(MAX_TITLE)
        if (t.isEmpty()) return null
        val chat = call(TdApi.CreateNewSupergroupChat(t, false, true, description.trim().take(MAX_DESCRIPTION), null, 0, false)).also(store::failed) as? TdApi.Chat ?: return null
        store.knowChat(chat)
        if (username.isNotEmpty()) {
            val id = (chat.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: return chat.id
            // The channel exists even if the name is refused at this step: it stays private and the notice says why.
            ok(TdApi.SetSupergroupUsername(id, username))
        }
        return chat.id
    }

    // ---- links of invitation

    suspend fun invites(chatId: Long): List<TgInvite> {
        val me = (call(TdApi.GetMe()) as? TdApi.User)?.id ?: return emptyList()
        val r = call(TdApi.GetChatInviteLinks(chatId, me, false, 0, "", 20)).also(store::failed) as? TdApi.ChatInviteLinks ?: return emptyList()
        return r.inviteLinks.orEmpty().filterNotNull().map { TgInvite(it.inviteLink, it.name.orEmpty(), it.memberCount, it.isRevoked, it.isPrimary, it.expirationDate, it.memberLimit, it.createsJoinRequest, it.pendingJoinRequestCount) }
    }

    suspend fun createInvite(chatId: Long): String? =
        if (!store.rightsIn(chatId).canLinks) null else (call(TdApi.CreateChatInviteLink(chatId, "", 0, 0, false)).also(store::failed) as? TdApi.ChatInviteLink)?.inviteLink

    suspend fun revokeInvite(chatId: Long, link: String): Boolean = store.rightsIn(chatId).canLinks && ok(TdApi.RevokeChatInviteLink(chatId, link))

    /** What a link of invitation leads to (the group or channel, its size), to show before anything is joined. */
    suspend fun check(link: String): TdApi.ChatInviteLinkInfo? = call(TdApi.CheckChatInviteLink(link)).also(store::failed) as? TdApi.ChatInviteLinkInfo

    /** Joins by the link; the id of the chat, or null. Only after the person said yes to what [check] showed. */
    suspend fun joinByLink(link: String): Long? = (call(TdApi.JoinChatByInviteLink(link)).also(store::failed) as? TdApi.Chat)?.also(store::knowChat)?.id

    companion object {
        const val PAGE = 50
        const val MAX_TITLE = 128
        const val MAX_DESCRIPTION = 255
    }
}
