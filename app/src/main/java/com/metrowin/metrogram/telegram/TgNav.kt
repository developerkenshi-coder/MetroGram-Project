package com.metrowin.metrogram.telegram

/**
 * A place inside the account, written as text so that it survives a turn of the screen. Only ids: no name, no text of a message is ever kept in it.
 * The stack of places is `;`-joined ([TgRoute.encode]); the back key takes the last one off.
 */
sealed interface TgRoute {
    /** A conversation, or one topic of a forum, or the thread of the answers to a message. */
    data class Chat(val id: Long, val topic: TgTopic? = null) : TgRoute
    /** [topic]: the forum topic the page was opened from (0 none): what is shared shows that topic only. */
    data class Info(val id: Long, val topic: Long = 0) : TgRoute
    data class Members(val id: Long) : TgRoute
    data class Topics(val id: Long) : TgRoute

    /** The page that makes a group or a channel. */
    data object New : TgRoute

    /** The page of the notifications. */
    data object Notify : TgRoute
    data object NotifyMore : TgRoute

    /** Focus and alerts (L9): focus hours, VIP chats, calendar, watched words, quiet for busy chats, the summary of the morning, reading aloud, the mode by battery. */
    data object Calm : TgRoute

    /** The pages of security and of the account (see [com.metrowin.metrogram.lock.SecurityPage] and [TgAccountUi]). */
    data object Security : TgRoute
    data object Sessions : TgRoute
    data object TwoStep : TgRoute
    data object Privacy : TgRoute
    data object Blocked : TgRoute
    data object Proxy : TgRoute
    data object Storage : TgRoute

    /** The list of the drafts, and the one of the messages that have not gone. */
    data object Drafts : TgRoute
    data object Outbox : TgRoute

    /** The organization of the list: swipes, the rule of the archive, and the doors to folders, labels and the things to read later. */
    data object Organize : TgRoute
    data object Folders : TgRoute
    data object Labels : TgRoute
    data object Later : TgRoute

    /** The media door and its pages: rules of download, transfers, the gallery of all media, space by chat, data by chat. */
    data object Media : TgRoute
    data object MediaRules : TgRoute
    data object Transfers : TgRoute
    data object Gallery : TgRoute
    data object Space : TgRoute
    data object Data : TgRoute

    /** The rich contents: translation, reading mode, live locations, the queue to read offline, stickers and GIFs. */
    data object Rich : TgRoute
    data object Offline : TgRoute
    data object Stickers : TgRoute

    /** The look and the gestures (idea 42, 43, 46, 53, 90, 91, 94). */
    data object Look : TgRoute

    /** Safety and fraud (L8): the choices of the privacy screen, links, files, frauds, clipboard, forgetting and the panic key; and the box of message requests. */
    data object Guard : TgRoute
    data object MsgRequests : TgRoute

    /** The own profile, the page that lets another device in by its QR code, and the birthdays of the contacts. */
    data object Profile : TgRoute
    data object LinkDevice : TgRoute
    data object Birthdays : TgRoute

    /** Data and integrations (L10): the hub, and the backup of the choices. */
    data object Tools : TgRoute
    data object Backup : TgRoute
    data class Export(val id: Long) : TgRoute
    data object SearchAll : TgRoute
    data object Activity : TgRoute

    /** The channels together, and the saved posts. */
    data object ChannelFeed : TgRoute
    data object Kept : TgRoute
    data object Diag : TgRoute
    /** What the app keeps on this phone, with its size and a button to delete each kind. */
    data object MyData : TgRoute
    data object Integrations : TgRoute

    /** The bug ticket, the projects of the author and the tip (see [TgBugPage]). */
    data object BugReport : TgRoute
    data object Projects : TgRoute
    data object Tip : TgRoute

    /** What another app shared with the app: the page that asks to which chat it goes. */
    data object Share : TgRoute

    /** The timeline of a chat (days, the same day of other years, a date to go to), and its search by type and by person. */
    data class Timeline(val id: Long, val day: Long = 0) : TgRoute
    data class Find(val id: Long) : TgRoute

    /** The pages of an administrator: who waits to join, the log of actions, the statistics. */
    data class Requests(val id: Long) : TgRoute
    data class EventLog(val id: Long) : TgRoute
    data class Stats(val id: Long) : TgRoute

    /** The page that edits a group or a channel (L16). */
    data class GroupEdit(val id: Long) : TgRoute

    /** Public and idle chats of this account (L17). */
    data object GroupsMine : TgRoute

    /** The desk (waiting, pins, threads, debts, past days) and the look back at one chat. */
    data object Desk : TgRoute
    data class Insight(val id: Long) : TgRoute

    fun encode(): String = when (this) {
        is Chat -> "c:$id:" + when (topic) { null -> "n:0"; is TgTopic.Thread -> "t:${topic.id}"; is TgTopic.Forum -> "f:${topic.id}" }
        is Info -> "i:$id:$topic"
        is Members -> "m:$id"
        is Topics -> "o:$id"
        New -> "n"
        Notify -> "y"
        NotifyMore -> "nm"
        Calm -> "cal"
        Security -> "sec"
        Sessions -> "ses"
        TwoStep -> "two"
        Privacy -> "pri"
        Blocked -> "blk"
        Proxy -> "prx"
        Storage -> "sto"
        Drafts -> "drf"
        Outbox -> "out"
        Organize -> "org"
        Folders -> "fol"
        Labels -> "lab"
        Later -> "lat"
        Media -> "med"
        MediaRules -> "mru"
        Transfers -> "trf"
        Gallery -> "gal"
        Space -> "spc"
        Data -> "dat"
        Rich -> "rch"
        Offline -> "ofl"
        Stickers -> "stk"
        Profile -> "pro"
        LinkDevice -> "lnk"
        Birthdays -> "bdy"
        Look -> "lok"
        Guard -> "gua"
        MsgRequests -> "mrq"
        Tools -> "tls"
        Backup -> "bak"
        is Export -> "xp:$id"
        SearchAll -> "sal"
        Activity -> "act"
        ChannelFeed -> "fed"
        Kept -> "kpt"
        Diag -> "dia"
        MyData -> "myd"
        Integrations -> "int"
        BugReport -> "bug"
        Projects -> "prj"
        Tip -> "tip"
        Share -> "shr"
        is Timeline -> "tl:$id:$day"
        is Find -> "fd:$id"
        is Requests -> "rq:$id"
        is EventLog -> "lg:$id"
        is Stats -> "st:$id"
        is GroupEdit -> "ge:$id"
        GroupsMine -> "gm"
        Desk -> "dsk"
        is Insight -> "ins:$id"
    }

    companion object {
        fun decode(s: String): TgRoute? {
            val p = s.split(':')
            val id = p.getOrNull(1)?.toLongOrNull()
            return when (p.firstOrNull()) {
                "c" -> if (id == null) null else Chat(id, p.getOrNull(3)?.toLongOrNull()?.let { t -> when (p.getOrNull(2)) { "t" -> TgTopic.Thread(t); "f" -> TgTopic.Forum(t); else -> null } })
                "i" -> id?.let { Info(it, p.getOrNull(2)?.toLongOrNull() ?: 0) }
                "m" -> id?.let(::Members)
                "o" -> id?.let(::Topics)
                "n" -> New
                "y" -> Notify
                "nm" -> NotifyMore
                "cal" -> Calm
                "sec" -> Security
                "ses" -> Sessions
                "two" -> TwoStep
                "pri" -> Privacy
                "blk" -> Blocked
                "prx" -> Proxy
                "sto" -> Storage
                "drf" -> Drafts
                "out" -> Outbox
                "org" -> Organize
                "fol" -> Folders
                "lab" -> Labels
                "lat" -> Later
                "med" -> Media
                "mru" -> MediaRules
                "trf" -> Transfers
                "gal" -> Gallery
                "spc" -> Space
                "dat" -> Data
                "rch" -> Rich
                "ofl" -> Offline
                "stk" -> Stickers
                "pro" -> Profile
                "lnk" -> LinkDevice
                "bdy" -> Birthdays
                "lok" -> Look
                "gua" -> Guard
                "mrq" -> MsgRequests
                "gm" -> GroupsMine
                "dsk" -> Desk
                "ins" -> id?.let(::Insight)
                "tls" -> Tools
                "bak" -> Backup
                "xp" -> id?.let(::Export)
                "sal" -> SearchAll
                "act" -> Activity
                "fed" -> ChannelFeed
                "kpt" -> Kept
                "dia" -> Diag
                "myd" -> MyData
                "int" -> Integrations
                "bug" -> BugReport
                "prj" -> Projects
                "tip" -> Tip
                "shr" -> Share
                "tl" -> id?.let { Timeline(it, p.getOrNull(2)?.toLongOrNull() ?: 0) }
                "fd" -> id?.let(::Find)
                "rq" -> id?.let(::Requests)
                "lg" -> id?.let(::EventLog)
                "st" -> id?.let(::Stats)
                "ge" -> id?.let(::GroupEdit)
                else -> null
            }
        }

        fun stackOf(text: String): List<TgRoute> = text.split(';').filter { it.isNotEmpty() }.mapNotNull(::decode)
        fun textOf(stack: List<TgRoute>): String = stack.joinToString(";") { it.encode() }
    }
}
