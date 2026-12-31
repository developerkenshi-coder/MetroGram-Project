package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** What a person is in a group or a channel, from the status Telegram gives. */
enum class TgRole { Owner, Admin, Member, Restricted, Banned, Left }

fun roleOf(s: TdApi.ChatMemberStatus?): TgRole = when (s) {
    is TdApi.ChatMemberStatusCreator -> TgRole.Owner
    is TdApi.ChatMemberStatusAdministrator -> TgRole.Admin
    is TdApi.ChatMemberStatusRestricted -> TgRole.Restricted
    is TdApi.ChatMemberStatusBanned -> TgRole.Banned
    is TdApi.ChatMemberStatusLeft -> TgRole.Left
    else -> TgRole.Member
}

/**
 * What the person may do in a chat: the commands are shown only when this says yes (Telegram checks again and says no with a reason when it is not so).
 * [member] is false for a channel or a group that was left or never joined: the screen then offers "join".
 */
data class TgRights(
    val member: Boolean = true, val canWrite: Boolean = true, val canMedia: Boolean = true, val canPin: Boolean = false, val canDelete: Boolean = false,
    val canRestrict: Boolean = false, val canInvite: Boolean = false, val canPromote: Boolean = false, val canChangeInfo: Boolean = false, val role: TgRole = TgRole.Member,
    /** May make, rename and close the topics of a forum. */
    val canTopics: Boolean = false,
) {
    /** Invitation links are made and revoked by administrators only (a member may add people, but the links are not his to manage). */
    val canLinks get() = canInvite && (role == TgRole.Admin || role == TgRole.Owner)
}

private fun media(p: TdApi.ChatPermissions) = p.canSendPhotos || p.canSendVideos || p.canSendDocuments || p.canSendAudios || p.canSendVoiceNotes || p.canSendOtherMessages

/**
 * The rights in [chat] of someone whose status is [status] (null: not known yet). In a private chat the permissions of the chat say it all; in a channel only the
 * administrators post; an unknown status in a group counts as a plain member, which is the safe side: Telegram refuses what the person may not do.
 */
fun rightsOf(chat: TdApi.Chat?, status: TdApi.ChatMemberStatus?, channel: Boolean, group: Boolean): TgRights {
    val perms = chat?.permissions
    // In a private chat both sides may pin (for both or for oneself); a secret chat has no pinned messages.
    if (!group && !channel) return TgRights(canWrite = perms?.canSendBasicMessages != false, canMedia = perms == null || media(perms), canPin = chat?.type is TdApi.ChatTypePrivate)
    if (status == null && channel) return TgRights(member = false, canWrite = false, canMedia = false)
    return when (status) {
        is TdApi.ChatMemberStatusCreator -> TgRights(status.isMember, true, true, true, true, true, true, true, true, TgRole.Owner, true)
        is TdApi.ChatMemberStatusAdministrator -> status.rights.let {
            TgRights(true, !channel || it.canPostMessages, true, it.canPinMessages || channel && it.canEditMessages, it.canDeleteMessages, it.canRestrictMembers, it.canInviteUsers, it.canPromoteMembers, it.canChangeInfo, TgRole.Admin, it.canManageTopics)
        }
        is TdApi.ChatMemberStatusRestricted -> status.permissions.let {
            TgRights(status.isMember, status.isMember && it.canSendBasicMessages, status.isMember && media(it), it.canPinMessages, false, false, it.canInviteUsers, false, it.canChangeInfo, TgRole.Restricted)
        }
        is TdApi.ChatMemberStatusBanned -> TgRights(false, false, false, role = TgRole.Banned)
        is TdApi.ChatMemberStatusLeft -> TgRights(false, false, false, role = TgRole.Left)
        else -> TgRights(
            true, !channel && perms?.canSendBasicMessages != false, !channel && (perms == null || media(perms)), perms?.canPinMessages == true, false, false, !channel && perms?.canInviteUsers == true, false,
            perms?.canChangeInfo == true,
        )
    }
}

/** How long a chat is silenced, in seconds: an hour, 8 hours, 2 days, a week, and for good (Telegram counts more than a year as for good). 0 takes the silence away. */
object TgMute {
    const val FOREVER = 400 * 86_400
    val choices = listOf(3600, 8 * 3600, 2 * 86_400, 7 * 86_400, FOREVER)
}

/** The notification settings of [old] with the silence set to [seconds] (0: sound again); every other choice of the person is kept. */
fun muted(old: TdApi.ChatNotificationSettings?, seconds: Int): TdApi.ChatNotificationSettings =
    (old ?: TdApi.ChatNotificationSettings()).let { n ->
        TdApi.ChatNotificationSettings(
            false, seconds, n.useDefaultSound, n.soundId, n.useDefaultShowPreview, n.showPreview, n.useDefaultMuteStories, n.muteStories, n.useDefaultStorySound, n.storySoundId,
            n.useDefaultShowStoryPoster, n.showStoryPoster, n.useDefaultDisablePinnedMessageNotifications, n.disablePinnedMessageNotifications, n.useDefaultDisableMentionNotifications, n.disableMentionNotifications,
        )
    }

/** Whether the person is online: what Telegram says and nothing more (the "recently" and "last week" of a hidden status are shown as such, never turned into a time). */
sealed interface TgPresence {
    data object Online : TgPresence
    data class Seen(val date: Int) : TgPresence
    data object Recently : TgPresence
    data object LastWeek : TgPresence
    data object LastMonth : TgPresence

    /** No status at all (a bot, a deleted account, or no right to see it). */
    data object Unknown : TgPresence
}

fun presenceOf(s: TdApi.UserStatus?, now: Int = (System.currentTimeMillis() / 1000).toInt()): TgPresence = when (s) {
    is TdApi.UserStatusOnline -> if (s.expires > now) TgPresence.Online else TgPresence.Seen(s.expires)
    is TdApi.UserStatusOffline -> TgPresence.Seen(s.wasOnline)
    is TdApi.UserStatusRecently -> TgPresence.Recently
    is TdApi.UserStatusLastWeek -> TgPresence.LastWeek
    is TdApi.UserStatusLastMonth -> TgPresence.LastMonth
    else -> TgPresence.Unknown
}

/** A `t.me` link the app can follow, after the person says yes. */
sealed interface TgTme {
    /** A link of invitation to a private group or channel, as `https://t.me/+hash`. */
    data class Invite(val link: String) : TgTme

    /**
     * The public name of a user, a bot, a group or a channel (without the @). [start]: the link asks to send `/start start` to the bot; [startGroup]: it asks to add the bot to a group
     * of the person's choice (empty: without a parameter). Null: not asked.
     */
    data class Name(val name: String, val start: String? = null, val startGroup: String? = null) : TgTme

    /** A link that adds a shared folder of chats, as `https://t.me/addlist/slug`. */
    data class Folder(val link: String) : TgTme

    /**
     * A link that is no chat but something the app can do after a yes: a set of stickers or emoji, a proxy, the chat with a phone number. [link] is what TDLib is asked to read
     * (`GetInternalLinkType`); the answer, not this text, decides what is offered.
     */
    data class Internal(val link: String) : TgTme
}

private val reserved = setOf(
    "addstickers", "addemoji", "addtheme", "addlist", "share", "proxy", "socks", "login", "setlanguage", "confirmphone", "bg", "invoice", "giftcode", "boost", "c", "m", "iv", "joinchat",
    "contact", "msg", "web", "k", "a", "s", "telegrampassport", "auth", "wallet", "nft", "story", "stickers", "emoji", "settings",
)
private val name = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")
private val hash = Regex("[A-Za-z0-9_-]{8,64}")

/**
 * The link of Telegram in [raw], or null: only `https://t.me/...` (and `telegram.me`, `telegram.dog`), `tg://join?invite=` and `tg://resolve?domain=`.
 * Pages of the site that are no chat (stickers, themes, proxies, logins), links of single messages and links of private chats by number are left to the browser.
 */
fun tmeOf(raw: String): TgTme? {
    val t = raw.trim()
    Regex("""^tg://join\?invite=([A-Za-z0-9_-]+)$""").find(t)?.let { return if (hash.matches(it.groupValues[1])) TgTme.Invite("https://t.me/+${it.groupValues[1]}") else null }
    Regex("""^tg://(addstickers|addemoji)\?set=([A-Za-z0-9_]{1,64})$""").find(t)?.let { return TgTme.Internal("https://t.me/${it.groupValues[1]}/${it.groupValues[2]}") }
    Regex("""^tg://resolve\?phone=([0-9]{7,15})$""").find(t)?.let { return TgTme.Internal("https://t.me/+${it.groupValues[1]}") }
    Regex("""^tg://addtheme\?slug=([A-Za-z0-9_-]{1,64})$""").find(t)?.let { return TgTme.Internal("https://t.me/addtheme/${it.groupValues[1]}") }
    if (Regex("""^tg://(proxy|socks)\?""").containsMatchIn(t)) return if (TgProxyLink.parse(t) != null) TgTme.Internal(t) else null
    Regex("""^tg://addlist\?slug=([A-Za-z0-9_-]+)$""").find(t)?.let { return if (hash.matches(it.groupValues[1])) TgTme.Folder("https://t.me/addlist/${it.groupValues[1]}") else null }
    Regex("""^tg://resolve\?([^#]*)$""").find(t)?.let { m ->
        val q = queryOf(m.groupValues[1])
        val n = q["domain"] ?: return null
        if (name.matches(n) && q.keys.all { it in APP_KEYS } && q.keys.any { it in APP_ONLY }) return TgTme.Internal(t)
        return if (name.matches(n) && q.keys.all { it in RESOLVE_KEYS }) nameLink(n, q) else null
    }
    val m = Regex("""^https://(?:www\.)?(?:t\.me|telegram\.me|telegram\.dog)/([^/?#]+)(?:/([^/?#]*))?(?:\?([^#]*))?(?:#.*)?$""", RegexOption.IGNORE_CASE).find(t) ?: return null
    val first = m.groupValues[1]
    val rest = m.groupValues[2]
    return when {
        // An invoice as a link: t.me/$name or t.me/invoice/name.
        first.startsWith("$") -> first.drop(1).takeIf(hash::matches)?.let { TgTme.Internal("https://t.me/$first") }
        first.equals("invoice", true) -> rest.takeIf(hash::matches)?.let { TgTme.Internal("https://t.me/invoice/$it") }
        first.startsWith("+") && Regex("[0-9]{7,15}").matches(first.drop(1)) -> TgTme.Internal("https://t.me/$first")
        first.lowercase() in setOf("addstickers", "addemoji") -> rest.takeIf { Regex("[A-Za-z0-9_]{1,64}").matches(it) }?.let { TgTme.Internal("https://t.me/${first.lowercase()}/$it") }
        first.equals("addtheme", true) -> rest.takeIf { Regex("[A-Za-z0-9_-]{1,64}").matches(it) }?.let { TgTme.Internal("https://t.me/addtheme/$it") }
        first.lowercase() in setOf("proxy", "socks") && rest.isEmpty() -> if (TgProxyLink.parse(t) != null) TgTme.Internal(t) else null
        first.startsWith("+") -> first.drop(1).takeIf(hash::matches)?.let { TgTme.Invite("https://t.me/+$it") }
        first.equals("addlist", true) -> rest.takeIf(hash::matches)?.let { TgTme.Folder("https://t.me/addlist/$it") }
        first.equals("joinchat", true) -> rest.takeIf(hash::matches)?.let { TgTme.Invite("https://t.me/+$it") }
        first.lowercase() in reserved || !name.matches(first) -> null
        rest.isEmpty() && queryOf(m.groupValues[3]).keys.any { it in APP_ONLY } -> TgTme.Internal(t)
        rest.isEmpty() -> nameLink(first, queryOf(m.groupValues[3]))
        // t.me/bot/app is a mini app; a number there is a message of a chat.
        appName.matches(rest) -> TgTme.Internal(t)
        else -> null
    }
}

private val RESOLVE_KEYS = setOf("domain", "start", "startgroup")
private val APP_ONLY = setOf("appname", "startapp", "game")
private val APP_KEYS = APP_ONLY + setOf("domain", "mode")
private val appName = Regex("(?=[0-9_]*[A-Za-z])[A-Za-z0-9_]{3,64}")

private fun queryOf(q: String): Map<String, String> = q.split('&').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to it.substringAfter('=', "") }

/** The name with what `start` and `startgroup` ask; null when a parameter is not one that Telegram accepts (the link is then left to the browser). */
private fun nameLink(n: String, q: Map<String, String>): TgTme? {
    val start = q["start"]?.takeIf { it.isNotEmpty() }
    val group = q["startgroup"]
    if (listOfNotNull(start, group?.takeIf { it.isNotEmpty() }).any { !START_PARAM.matches(it) }) return null
    return TgTme.Name(n, start, group)
}

/** A reaction under a message: the emoji, how many people chose it, and whether this account did. */
data class TgReaction(
    val emoji: String, val count: Int, val mine: Boolean,
    /** A custom emoji reaction: its id ([emoji] is the plain emoji it stands for, "✦" until that is known). */
    val custom: Long = 0,
    /** A reaction of Stars: shown, but not toggled from here (payments are not part of this app). */
    val paid: Boolean = false,
)

/** What a sponsored message shows. The words are the ones Telegram sent; [why] is the information about the sponsor that the person may read. */
data class TgSponsored(
    val id: Long, val title: String, val text: String, val button: String, val sponsor: String, val why: String, val url: String, val canReport: Boolean, val recommended: Boolean,
)

/** One topic of a forum, or the thread of the replies of a message: what a conversation is limited to. */
sealed interface TgTopic {
    val id: Long
    data class Thread(override val id: Long) : TgTopic
    data class Forum(override val id: Long) : TgTopic
}

/** A topic of a forum as a line of the list. */
data class TgTopicRow(val id: Int, val name: String, val unread: Int, val closed: Boolean, val pinned: Boolean, val preview: TgPreview?, val date: Int, val muted: Boolean = false, val general: Boolean = false, val hidden: Boolean = false,
    val color: Int = 0, val iconId: Long = 0, val mentions: Int = 0, val reactions: Int = 0, val sender: String? = null, val mini: ByteArray? = null, val draft: String = "",
    val outgoing: Boolean = false, val read: Boolean = false, val lastId: Long = 0, val mutedFor: Int = 0, val custom: Boolean = false, val mentionsOnly: Boolean = false)
