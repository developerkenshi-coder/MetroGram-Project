package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

private fun LongArray?.list(): List<Long> = this?.toList().orEmpty()

/** The longest name Telegram gives a folder. */
const val FOLDER_NAME_MAX = 12

/**
 * A folder of the account as the person edits it: its [name], the chats it holds ([included], [pinned] among them), the chats it never holds ([excluded]),
 * the kinds of chat it holds by themselves and what it leaves out. [icon] is the name Telegram gave it; empty lets Telegram choose.
 */
data class TgFolderDraft(
    val name: String = "",
    val icon: String = "",
    val included: List<Long> = emptyList(),
    val excluded: List<Long> = emptyList(),
    val pinned: List<Long> = emptyList(),
    val contacts: Boolean = false,
    val nonContacts: Boolean = false,
    val bots: Boolean = false,
    val groups: Boolean = false,
    val channels: Boolean = false,
    val excludeMuted: Boolean = false,
    val excludeRead: Boolean = false,
    val excludeArchived: Boolean = false,
    val shareable: Boolean = false,
    /** The colour of the tag of the folder, -1 for none: Premium. */
    val color: Int = -1,
) {
    /** A folder with no name or nothing in it is refused by Telegram: the editor does not offer to keep it. */
    val valid: Boolean get() = name.isNotBlank() && (included.isNotEmpty() || contacts || nonContacts || bots || groups || channels)

    /** A link to share a folder needs a folder of chosen chats only: no kinds, nothing left out. */
    val canShare: Boolean get() = included.isNotEmpty() && !contacts && !nonContacts && !bots && !groups && !channels && excluded.isEmpty() && !excludeMuted && !excludeRead && !excludeArchived

    fun toTd() = TdApi.ChatFolder(
        TdApi.ChatFolderName(TdApi.FormattedText(name.trim().take(FOLDER_NAME_MAX), emptyArray()), false),
        icon.takeIf { it.isNotEmpty() }?.let(TdApi::ChatFolderIcon), color, shareable, pinned.filter { it in included }.toLongArray(), included.toLongArray(), excluded.toLongArray(),
        excludeMuted, excludeRead, excludeArchived, contacts, nonContacts, bots, groups, channels,
    )

    companion object {
        fun of(f: TdApi.ChatFolder) = TgFolderDraft(
            f.name?.text?.text.orEmpty(), f.icon?.name.orEmpty(), f.includedChatIds.list(), f.excludedChatIds.list(), f.pinnedChatIds.list(),
            f.includeContacts, f.includeNonContacts, f.includeBots, f.includeGroups, f.includeChannels, f.excludeMuted, f.excludeRead, f.excludeArchived, f.isShareable, f.colorId,
        )
    }
}

/** A folder Telegram suggests, with its [why]. */
data class TgFolderIdea(val draft: TgFolderDraft, val why: String)

/** A link that gives a folder to whoever follows it: the [chats] it adds. */
data class TgFolderLink(val link: String, val name: String, val chats: List<Long>)

/** What a link to a folder leads to: its [name], the chats the person is not in yet ([missing]) and the ones already there ([present]). */
data class TgFolderInvite(val name: String, val missing: List<TgChatRow>, val present: Int)

/**
 * The folders of the account (lot L20): made, edited and taken away, suggested ones, and links that share a folder. It keeps nothing:
 * every call goes to TDLib through [store], and a refusal shows as the notice of the store.
 */
class TgFolderTools(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)

    suspend fun load(id: Int): TgFolderDraft? = (call(TdApi.GetChatFolder(id)).also(store::failed) as? TdApi.ChatFolder)?.let(TgFolderDraft::of)

    /** Makes the folder ([id] 0) or changes it; true when Telegram took it. */
    suspend fun save(id: Int, d: TgFolderDraft): Boolean = !store.failed(call(if (id == 0) TdApi.CreateChatFolder(d.toTd()) else TdApi.EditChatFolder(id, d.toTd())))

    /** The chats of folder [id] that only this folder keeps in the list: the ones the person may leave while taking the folder away. */
    suspend fun showTags(on: Boolean): Boolean = !store.failed(call(TdApi.ToggleChatFolderTags(on)))

    suspend fun toLeave(id: Int): List<TgChatRow> = store.chatRows((call(TdApi.GetChatFolderChatsToLeave(id)) as? TdApi.Chats)?.chatIds)

    /** Takes folder [id] away (its chats stay in the list of all chats) and leaves the chats in [leave]. */
    suspend fun delete(id: Int, leave: List<Long> = emptyList()): Boolean = !store.failed(call(TdApi.DeleteChatFolder(id, leave.toLongArray())))

    suspend fun ideas(): List<TgFolderIdea> =
        (call(TdApi.GetRecommendedChatFolders()).also(store::failed) as? TdApi.RecommendedChatFolders)?.chatFolders.orEmpty().map { TgFolderIdea(TgFolderDraft.of(it.folder), it.description.orEmpty()) }

    suspend fun links(id: Int): List<TgFolderLink> =
        (call(TdApi.GetChatFolderInviteLinks(id)).also(store::failed) as? TdApi.ChatFolderInviteLinks)?.inviteLinks.orEmpty().map { TgFolderLink(it.inviteLink, it.name.orEmpty(), it.chatIds.list()) }

    /** A new link that adds [chats] of folder [id]; null when Telegram refuses (for example a chat the person may not share). */
    suspend fun share(id: Int, name: String, chats: List<Long>): TgFolderLink? =
        (call(TdApi.CreateChatFolderInviteLink(id, name, chats.toLongArray())).also(store::failed) as? TdApi.ChatFolderInviteLink)?.let { TgFolderLink(it.inviteLink, it.name.orEmpty(), it.chatIds.list()) }

    suspend fun unshare(id: Int, link: String): Boolean = !store.failed(call(TdApi.DeleteChatFolderInviteLink(id, link)))

    /** What [link] would add; nothing is added by looking. */
    suspend fun check(link: String): TgFolderInvite? = (call(TdApi.CheckChatFolderInviteLink(link)).also(store::failed) as? TdApi.ChatFolderInviteLinkInfo)?.let {
        TgFolderInvite(it.chatFolderInfo?.name?.text?.text.orEmpty(), store.chatRows(it.missingChatIds), it.addedChatIds.list().size)
    }

    /** Adds the folder of [link] with the chats in [chats] (the ones the person ticked). */
    suspend fun join(link: String, chats: List<Long>): Boolean = !store.failed(call(TdApi.AddChatFolderByInviteLink(link, chats.toLongArray())))
}
