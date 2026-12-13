package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/**
 * What the page "Edit" of a group or channel shows (lot L16). A switch that is null is not offered: the person has no right to it, or Telegram has no such switch for this kind of chat.
 * [reactions] null: all reactions are allowed; empty: none; else only these emoji.
 */
data class TgGroupEdit(
    val chatId: Long, val title: String, val description: String, val channel: Boolean, val canInfo: Boolean,
    val perms: TgPerms? = null, val sign: Boolean? = null, val hidden: Boolean? = null, val antispam: Boolean? = null, val byRequest: Boolean? = null,
    val joinToSend: Boolean? = null, val locked: Boolean? = null, val history: Boolean? = null, val reactions: List<String>? = null,
    /** The group that holds the comments of a channel (0 none); null when the chat is not a channel the person may change. */
    val discussion: Long? = null,
    /** Topics (a forum) on or off: only for the owner of a group. */
    val forum: Boolean? = null,
    /** The set of stickers the members of the group see first (0 none); null when the chat is no group or the person may not set it. */
    val stickers: Long? = null,
)

/** The reactions a chat may allow from this page: the common ones, as Telegram's own clients list first. */
val GROUP_REACTIONS = listOf("👍", "❤", "🔥", "🥰", "👏", "😁", "🎉", "😢")

/** The words limit of Telegram for a title and for a description. */
const val MAX_GROUP_TITLE = 128
const val MAX_GROUP_DESCRIPTION = 255

/** The reactions of [c] in the form of [TgGroupEdit.reactions]. */
fun reactionsOf(c: TdApi.Chat?): List<String>? = when (val a = c?.availableReactions) {
    is TdApi.ChatAvailableReactionsSome -> a.reactions.orEmpty().mapNotNull { (it as? TdApi.ReactionTypeEmoji)?.emoji }
    else -> null
}

/** The same in the form for Telegram; [max] is how many reactions a message takes. */
fun reactionsToTd(emojis: List<String>?, max: Int): TdApi.ChatAvailableReactions =
    if (emojis == null) TdApi.ChatAvailableReactionsAll(max) else TdApi.ChatAvailableReactionsSome(emojis.map { TdApi.ReactionTypeEmoji(it) }.toTypedArray(), max)

/**
 * The settings of a group or channel that its administrators change (lot L16, ideas 73-85): title, description, photo, what every member may do, the signature of posts, who sees the
 * members, the stricter anti-spam, joining by request, joining to write, protected content, the group of comments, the allowed reactions and the history for new members.
 * Telegram checks every change again and says no with a reason, which the notice line shows.
 */
class TgGroupTools(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)
    private suspend fun ok(f: TdApi.Function<*>): Boolean = !store.failed(call(f))

    /** The page of [chatId]; null when the chat is not a group or a channel, or is not known. */
    suspend fun load(chatId: Long): TgGroupEdit? {
        val c = store.chatOf(chatId) ?: (call(TdApi.GetChat(chatId)) as? TdApi.Chat)?.also(store::knowChat) ?: return null
        val r = store.rightsIn(chatId)
        val owner = r.role == TgRole.Owner
        return when (val t = c.type) {
            is TdApi.ChatTypeBasicGroup -> {
                val full = call(TdApi.GetBasicGroupFullInfo(t.basicGroupId)).also(store::failed) as? TdApi.BasicGroupFullInfo
                TgGroupEdit(
                    chatId, c.title.orEmpty(), full?.description.orEmpty(), channel = false, canInfo = r.canChangeInfo, perms = permsOf(c.permissions).takeIf { r.canRestrict },
                    locked = c.hasProtectedContent.takeIf { owner }, reactions = reactionsOf(c).takeIf { r.canChangeInfo },
                )
            }
            is TdApi.ChatTypeSupergroup -> {
                val sg = call(TdApi.GetSupergroup(t.supergroupId)) as? TdApi.Supergroup ?: return null
                val full = call(TdApi.GetSupergroupFullInfo(t.supergroupId)).also(store::failed) as? TdApi.SupergroupFullInfo
                val admin = r.role == TgRole.Admin || owner
                val isPublic = sg.usernames?.editableUsername.orEmpty().isNotBlank()
                TgGroupEdit(
                    chatId, c.title.orEmpty(), full?.description.orEmpty(), sg.isChannel, r.canChangeInfo,
                    perms = permsOf(c.permissions).takeIf { !sg.isChannel && r.canRestrict },
                    sign = sg.signMessages.takeIf { sg.isChannel && r.canChangeInfo },
                    hidden = (full?.hasHiddenMembers == true).takeIf { full?.canHideMembers == true && !sg.isChannel },
                    antispam = (full?.hasAggressiveAntiSpamEnabled == true).takeIf { full?.canToggleAggressiveAntiSpam == true && !sg.isChannel },
                    byRequest = sg.joinByRequest.takeIf { admin && r.canRestrict },
                    joinToSend = sg.joinToSendMessages.takeIf { admin && r.canRestrict && !sg.isChannel && sg.hasLinkedChat },
                    locked = c.hasProtectedContent.takeIf { owner },
                    history = (full?.isAllHistoryAvailable == true).takeIf { r.canChangeInfo && !sg.isChannel && !isPublic },
                    reactions = reactionsOf(c).takeIf { r.canChangeInfo },
                    discussion = (full?.linkedChatId ?: 0L).takeIf { sg.isChannel && r.canChangeInfo },
                    forum = sg.isForum.takeIf { owner && !sg.isChannel },
                    stickers = (full?.stickerSetId ?: 0L).takeIf { full?.canSetStickerSet == true && !sg.isChannel },
                )
            }
            else -> null
        }
    }

    private fun supergroupId(chatId: Long): Long = (store.chatOf(chatId)?.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: 0L

    suspend fun setTitle(chatId: Long, title: String): Boolean = title.trim().let { it.isNotEmpty() && it.length <= MAX_GROUP_TITLE && ok(TdApi.SetChatTitle(chatId, it)) }
    suspend fun setDescription(chatId: Long, text: String): Boolean = text.trim().let { it.length <= MAX_GROUP_DESCRIPTION && ok(TdApi.SetChatDescription(chatId, it)) }

    /** The picture at [path] as the photo of the chat. */
    suspend fun setPhoto(chatId: Long, path: String): Boolean = ok(TdApi.SetChatPhoto(chatId, TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(path))))

    /** What every member may do; the rest of the permissions (reactions, tags, topics) stay as the chat has them. */
    suspend fun setPerms(chatId: Long, p: TgPerms): Boolean = ok(TdApi.SetChatPermissions(chatId, p.toTd(store.chatOf(chatId)?.permissions)))

    /** Signs the posts of a channel with the name of the one who wrote them; the choice of showing the sender stays. */
    suspend fun setSign(chatId: Long, on: Boolean): Boolean {
        val id = supergroupId(chatId).takeIf { it != 0L } ?: return false
        return ok(TdApi.ToggleSupergroupSignMessages(id, on, store.supergroupOf(id)?.showMessageSender == true))
    }

    /** The set of stickers [setId] (0: none) is the one of the group. */
    suspend fun setStickers(chatId: Long, setId: Long): Boolean = supergroupId(chatId).let { it != 0L && ok(TdApi.SetSupergroupStickerSet(it, setId)) }

    suspend fun setHidden(chatId: Long, on: Boolean): Boolean = supergroupId(chatId).let { it != 0L && ok(TdApi.ToggleSupergroupHasHiddenMembers(it, on)) }
    suspend fun setAntispam(chatId: Long, on: Boolean): Boolean = supergroupId(chatId).let { it != 0L && ok(TdApi.ToggleSupergroupHasAggressiveAntiSpamEnabled(it, on)) }

    /** New members wait for an administrator; the links made before are asked too. */
    suspend fun setByRequest(chatId: Long, on: Boolean): Boolean = supergroupId(chatId).let { it != 0L && ok(TdApi.ToggleSupergroupJoinByRequest(it, on, 0, true)) }
    suspend fun setJoinToSend(chatId: Long, on: Boolean): Boolean = supergroupId(chatId).let { it != 0L && ok(TdApi.ToggleSupergroupJoinToSendMessages(it, on)) }
    suspend fun setHistory(chatId: Long, on: Boolean): Boolean = supergroupId(chatId).let { it != 0L && ok(TdApi.ToggleSupergroupIsAllHistoryAvailable(it, on)) }

    /** Forbids to forward, copy and save what the chat holds (for the whole chat, from here on). */
    suspend fun setLocked(chatId: Long, on: Boolean): Boolean = ok(TdApi.ToggleChatHasProtectedContent(chatId, on))

    /** The allowed reactions: null all, empty none, else the listed. A message keeps the number of reactions it took until now (one if the chat had no choice). */
    suspend fun setReactions(chatId: Long, emojis: List<String>?): Boolean {
        val max = when (val a = store.chatOf(chatId)?.availableReactions) { is TdApi.ChatAvailableReactionsAll -> a.maxReactionCount; is TdApi.ChatAvailableReactionsSome -> a.maxReactionCount; else -> 1 }
        return ok(TdApi.SetChatAvailableReactions(chatId, reactionsToTd(emojis, max.coerceAtLeast(1))))
    }

    /** Topics on or off (idea 94); the tabs and the side list of a forum stay as the group has them. */
    suspend fun setForum(chatId: Long, on: Boolean): Boolean {
        val id = supergroupId(chatId).takeIf { it != 0L } ?: return false
        val sg = store.supergroupOf(id)
        return ok(TdApi.ToggleSupergroupIsForum(id, on, sg?.hasForumTabs == true, sg?.hasForumSidebar == true))
    }

    /** A small group becomes a supergroup (idea 91): its owner only, and it cannot be undone. The new chat, or null. */
    suspend fun upgrade(chatId: Long): Long? {
        if (store.chatOf(chatId)?.type !is TdApi.ChatTypeBasicGroup || store.rightsIn(chatId).role != TgRole.Owner) return null
        return (call(TdApi.UpgradeBasicGroupChatToSupergroupChat(chatId)).also(store::failed) as? TdApi.Chat)?.also(store::knowChat)?.id
    }

    private suspend fun titled(r: TdApi.Object): List<Pair<Long, String>> =
        (r as? TdApi.Chats)?.chatIds?.toList().orEmpty().map { id -> id to ((store.chatOf(id) ?: (call(TdApi.GetChat(id)) as? TdApi.Chat)?.also(store::knowChat))?.title.orEmpty()) }

    /** The groups and channels where this account has been idle the longest (idea 92): the ones to leave when Telegram says the limit is reached. */
    suspend fun inactive(): List<Pair<Long, String>> = titled(call(TdApi.GetInactiveSupergroupChats()).also(store::failed))

    /** The public chats of this account (idea 93): each holds a public name that Telegram counts against a limit. */
    suspend fun publicOnes(): List<Pair<Long, String>> = titled(call(TdApi.GetCreatedPublicChats(TdApi.PublicChatTypeHasUsername())).also(store::failed))

    /** The groups the channel may take for its comments: (chat, title). */
    suspend fun discussionChoices(): List<Pair<Long, String>> = titled(call(TdApi.GetSuitableDiscussionChats()).also(store::failed))

    /** Links the group [groupId] to the channel for its comments; 0 takes the link away. */
    suspend fun setDiscussion(chatId: Long, groupId: Long): Boolean = ok(TdApi.SetChatDiscussionGroup(chatId, groupId))
}
