package com.metrowin.metrogram.telegram

import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** What is typed (names, tags, commands, emoji), answers from another chat, drafts and the outbox: part of [TgStore], in its own file. */

/** The lines to offer for what is typed ([t]): people of the chat, hashtags used before, the commands of the bots, emoji by name. */
suspend fun TgStore.suggest(t: TgTrigger): List<TgSuggest> = when (t.kind) {
    TgTrigger.Kind.Emoji -> TgEmoji.search(t.query).map { TgSuggest(it.second + "  :" + it.first + ":", it.second) }
    TgTrigger.Kind.Hashtag -> (call(TdApi.SearchHashtags(t.query, 8)) as? TdApi.Hashtags)?.hashtags.orEmpty().filterNotNull().map { h -> "#" + h.removePrefix("#") }.map { TgSuggest(it, it) }
    TgTrigger.Kind.Mention -> mentions(t.query)
    TgTrigger.Kind.Command -> commands(t.query)
}

internal fun TgStore.mention(u: TdApi.User): TgSuggest {
    val name = userName(u).ifBlank { u.usernames?.editableUsername.orEmpty() }
    val handle = u.usernames?.editableUsername?.takeIf { it.isNotBlank() }
    // A person with no public name is named by a link that Telegram knows how to turn into a mention.
    return if (handle != null) TgSuggest("$name  @$handle", "@$handle", faceOf(u), name) else TgSuggest(name, "[" + name.replace("[", "(").replace("]", ")") + "](tg://user?id=${u.id})", faceOf(u), name)
}

internal suspend fun TgStore.mentions(q: String): List<TgSuggest> {
    val id = synchronized(lock) { openId }
    val c = synchronized(lock) { chats[id] } ?: return emptyList()
    val users: List<TdApi.User> = when (val type = c.type) {
        is TdApi.ChatTypePrivate -> listOfNotNull(synchronized(lock) { this.users[type.userId] }).filter { u -> q.isEmpty() || userName(u).has(q) || u.usernames?.editableUsername.orEmpty().startsWith(q, true) }
        is TdApi.ChatTypeSupergroup, is TdApi.ChatTypeBasicGroup -> {
            val found = (call(TdApi.SearchChatMembers(id, q, 8, null)) as? TdApi.ChatMembers)?.members.orEmpty().filterNotNull()
            found.mapNotNull { m -> (m.memberId as? TdApi.MessageSenderUser)?.userId }.mapNotNull { uid -> synchronized(lock) { this.users[uid] } ?: call(TdApi.GetUser(uid)) as? TdApi.User }
        }
        else -> emptyList()
    }
    return users.filter { it.id != meId }.map(::mention)
}

/** Every command of the bot (or bots) of the open chat, for the menu of the commands. */
suspend fun TgStore.botCommands(): List<TgSuggest> = commands("", 60)

internal suspend fun TgStore.commands(q: String, limit: Int = 8): List<TgSuggest> {
    val id = synchronized(lock) { openId }
    val c = synchronized(lock) { chats[id] } ?: return emptyList()
    val lists: List<Pair<Long, List<TdApi.BotCommand>>> = when (val type = c.type) {
        is TdApi.ChatTypePrivate -> {
            val info = (call(TdApi.GetUserFullInfo(type.userId)) as? TdApi.UserFullInfo)?.botInfo
            listOf(type.userId to info?.commands.orEmpty().filterNotNull())
        }
        is TdApi.ChatTypeSupergroup -> ((call(TdApi.GetSupergroupFullInfo(type.supergroupId)) as? TdApi.SupergroupFullInfo)?.botCommands).orEmpty().filterNotNull().map { it.botUserId to it.commands.orEmpty().filterNotNull() }
        is TdApi.ChatTypeBasicGroup -> ((call(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) as? TdApi.BasicGroupFullInfo)?.botCommands).orEmpty().filterNotNull().map { it.botUserId to it.commands.orEmpty().filterNotNull() }
        else -> emptyList()
    }
    val inGroup = c.type !is TdApi.ChatTypePrivate
    return lists.flatMap { (bot, list) ->
        val handle = synchronized(lock) { users[bot]?.usernames?.editableUsername }
        list.filter { it.command.startsWith(q.removePrefix("/"), true) }.map { cmd -> TgSuggest("/" + cmd.command + "  " + cmd.description.orEmpty(), "/" + cmd.command + if (inGroup && handle != null) "@$handle" else "") }
    }.take(limit)
}

/** The answer from another chat that waits for [chatId] to open (it is given once). */
fun TgStore.takeExternal(chatId: Long): TgExternal? = synchronized(lock) { _external.value?.takeIf { it.toChat == chatId }?.also { _external.value = null } }

internal fun TgStore.track(m: TdApi.Message) {
    val key = m.chatId to m.id
    val was = pending.containsKey(key)
    if (m.isOutgoing && m.sendingState != null && m.schedulingState == null) { pending[key] = m; publishOutbox() } else if (pending.remove(key) != null || was) publishOutbox()
}

internal fun TgStore.publishOutbox() {
    _outbox.value = pending.values.sortedBy { it.date }.map { m ->
        val w = wordsOf(m.content)
        val state = m.sendingState as? TdApi.MessageSendingStateFailed
        TgOutItem(m.chatId, chats[m.chatId]?.title.orEmpty(), m.id, previewOf(m.content).kind, w?.text.orEmpty(), spansOf(w), m.date, state != null, state?.error?.message?.takeIf { it.isNotBlank() })
    }
}

/** A message that did not go is sent again, in the chat it belongs to (not only the open one). */
fun TgStore.retry(chatId: Long, messageId: Long) { fire(TdApi.ResendMessages(chatId, longArrayOf(messageId), null, 0)) }

/** A message that did not go (or has not gone yet) is dropped. */
fun TgStore.discardOutgoing(chatId: Long, messageId: Long) {
    synchronized(lock) { pending.remove(chatId to messageId); dropTemp(messageId); publishOutbox() }
    scope.launch { call(TdApi.DeleteMessages(chatId, longArrayOf(messageId), false)) }
}

/** A message of words that did not go becomes the draft of its chat again (with its styles as signs), so that it can be changed before it is sent. False for anything but words. */
suspend fun TgStore.reopenAsDraft(item: TgOutItem): Boolean {
    if (item.kind != TgKind.Text || item.text.isBlank()) return false
    val text = TgMarks.toMarks(item.text, item.spans)
    val draft = TdApi.DraftMessage(null, (now() / 1000).toInt(), TdApi.DraftMessageContentText(TdApi.FormattedText(text, emptyArray()), null), 0, null)
    if (fail(call(TdApi.SetChatDraftMessage(item.chatId, null, draft)))) return false
    discardOutgoing(item.chatId, item.id)
    return true
}
