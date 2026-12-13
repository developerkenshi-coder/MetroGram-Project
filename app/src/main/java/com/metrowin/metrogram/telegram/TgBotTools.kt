package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/**
 * What a button of a bot's keyboard asks the person to choose and give to the bot (lot L18): [chats] false asks for up to [max] people, true for one chat
 * ([channel] a channel or else a group, [created] only one the person made). [bot] says whether the people must be bots (true) or must not (false); null: any.
 * [id] is the number of the button for Telegram.
 */
data class TgAsk(val id: Int, val chats: Boolean, val max: Int = 1, val bot: Boolean? = null, val channel: Boolean = false, val created: Boolean = false)

/** The start parameter of a link `?start=` or `?startgroup=` that Telegram accepts: letters, digits, `_` and `-`, up to 64. */
val START_PARAM = Regex("[A-Za-z0-9_-]{1,64}")

/**
 * The small tools about bots (lot L18, ideas 95-99): throw away every draft of the account, start a bot (also from a link `t.me/bot?start=x`), add one to a group
 * (`?startgroup`), what a bot says in its empty chat, and what a keyboard button asks to share. Telegram checks every call again and says no with a reason.
 */
class TgBotTools(private val store: TgStore) {
    /** Every draft of every chat, here and on the other devices of the account. */
    suspend fun clearDrafts(): Boolean = !store.failed(store.callTd(TdApi.ClearAllDraftMessages(false)))

    fun isBot(userId: Long): Boolean = store.userOf(userId)?.type is TdApi.UserTypeBot

    /** The bot of a private chat, or 0 when the chat is no chat with a bot. */
    fun botOf(chatId: Long): Long = ((store.chatOf(chatId)?.type as? TdApi.ChatTypePrivate)?.userId ?: 0L).takeIf { it != 0L && isBot(it) } ?: 0L

    /** What the bot says to someone who has not written yet ("What can this bot do?"); empty when it says nothing. */
    suspend fun intro(botId: Long): String = ((store.callTd(TdApi.GetUserFullInfo(botId)) as? TdApi.UserFullInfo)?.botInfo?.description).orEmpty()

    /** `/start` with the hidden [param] (may be empty) to the bot in its private chat. */
    suspend fun start(botId: Long, chatId: Long, param: String): Boolean = !store.failed(store.callTd(TdApi.SendBotStartMessage(botId, chatId, param)))

    /** The chats to which the person may add people: groups and channels, where the rights say so. */
    fun groupsToAdd(): List<TgChatRow> = store.main.value.filter { (it.kind == TgChatKind.Group || it.kind == TgChatKind.Channel) && store.rightsIn(it.id).canInvite }

    /** The bot goes into [chatId]; with a [param] it also gets `/start param` there (Telegram adds it if it is not a member yet). */
    suspend fun addToGroup(botId: Long, chatId: Long, param: String): Boolean =
        !store.failed(store.callTd(if (param.isEmpty()) TdApi.AddChatMember(chatId, botId, 0) else TdApi.SendBotStartMessage(botId, chatId, param)))

    /** What the person may choose for [ask]: the people of the chats (never oneself), or the groups or channels. The server still checks the rest (name, topics, rights of the bot). */
    fun choices(ask: TgAsk): List<TgChatRow> = store.main.value.filter { r ->
        if (ask.chats) (r.kind == TgChatKind.Channel) == ask.channel && (r.kind == TgChatKind.Group || r.kind == TgChatKind.Channel) && (!ask.created || store.rightsIn(r.id).role == TgRole.Owner)
        else (r.kind == TgChatKind.Private || r.kind == TgChatKind.Bot) && !r.saved && r.id != store.meId() && (ask.bot == null || isBot(r.id) == ask.bot)
    }

    /** Gives the bot the [picked] people or chat for the button [ask] of the keyboard that sits in message [messageId] of [chatId]. */
    suspend fun share(chatId: Long, messageId: Long, ask: TgAsk, picked: List<Long>): Boolean {
        if (picked.isEmpty()) return false
        val source = TdApi.KeyboardButtonSourceMessage(chatId, messageId)
        val f = if (ask.chats) TdApi.ShareChatWithBot(source, ask.id, picked.first(), false) else TdApi.ShareUsersWithBot(source, ask.id, picked.take(ask.max).toLongArray(), false)
        return !store.failed(store.callTd(f))
    }
}
