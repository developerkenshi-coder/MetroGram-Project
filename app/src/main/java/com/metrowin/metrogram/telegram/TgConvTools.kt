package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi

/** Who put [emoji] on a message, and when (seconds since 1970); [sender] is kept to report the reaction. */
class TgReactor(val name: String, val emoji: String, val date: Int, val sender: TdApi.MessageSender?)

/** Somebody who saw a message of this account, and when. */
class TgSeen(val name: String, val date: Int)

/** A post found by a #tag or a $cashtag among the public ones. */
class TgPublicHit(val chatId: Long, val chat: String, val messageId: Long, val text: String, val date: Int)

/** What a card number says: the bank or the network. */
class TgCardInfo(val title: String)

/**
 * The small tools of the conversation that ask Telegram one thing and show the answer: who reacted, who saw, the unread reactions, the cleaning of a group by sender or date, reports,
 * the quick reaction, the first messages, a phone number or card number in the words, a tag among the public posts, the link of a moment of a video. It keeps nothing: every call
 * goes to TDLib through [store], and a refusal shows as the notice of the store.
 */
class TgConvTools(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)

    private suspend fun nameOf(s: TdApi.MessageSender?): String = when (s) {
        is TdApi.MessageSenderUser -> {
            if (store.userOf(s.userId) == null) (call(TdApi.GetUser(s.userId)) as? TdApi.User)?.let(store::knowUser)
            store.nameOf(s.userId)
        }
        is TdApi.MessageSenderChat -> store.chatOf(s.chatId)?.title.orEmpty().ifBlank { (call(TdApi.GetChat(s.chatId)) as? TdApi.Chat)?.also(store::knowChat)?.title.orEmpty() }
        else -> ""
    }

    /** Who put a reaction on [messageId] of [chatId]: only [emoji] when given, else every one (the newest first, up to [limit]). */
    suspend fun reactors(chatId: Long, messageId: Long, emoji: String? = null, limit: Int = 50): List<TgReactor> {
        val type = emoji?.let { TdApi.ReactionTypeEmoji(it) }
        val r = call(TdApi.GetMessageAddedReactions(chatId, messageId, type, "", limit)).also(store::failed) as? TdApi.AddedReactions ?: return emptyList()
        return r.reactions.orEmpty().filterNotNull().mapNotNull { a ->
            val e = (a.type as? TdApi.ReactionTypeEmoji)?.emoji ?: return@mapNotNull null
            TgReactor(nameOf(a.senderId), e, a.date, a.senderId)
        }
    }

    /** Who has seen [messageId] of a small group (Telegram answers only for a recent message of a group that is not big). */
    suspend fun viewers(chatId: Long, messageId: Long): List<TgSeen> {
        val r = call(TdApi.GetMessageViewers(chatId, messageId)).also(store::failed) as? TdApi.MessageViewers ?: return emptyList()
        return r.viewers.orEmpty().filterNotNull().map { TgSeen(nameOf(TdApi.MessageSenderUser(it.userId)), it.viewDate) }
    }

    /** Whether Telegram tells who saw [messageId] (a message of this account in a small group). */
    suspend fun canSeeViewers(messageId: Long): Boolean = store.properties(messageId)?.canGetViewers == true

    /** The messages of [chatId] with a reaction not seen yet. */
    suspend fun unreadReactions(chatId: Long): List<TgBubble> {
        val r = call(TdApi.SearchChatMessages(chatId, store.topicOf(chatId), "", null, 0, 0, 50, TdApi.SearchMessagesFilterUnreadReaction())).also(store::failed) as? TdApi.FoundChatMessages ?: return emptyList()
        return store.bubblesOf(r.messages.orEmpty().filterNotNull(), chatId)
    }

    /** All the mentions of the chat are marked as read. */
    suspend fun readAllMentions(chatId: Long): Boolean = ok(TdApi.ReadAllChatMentions(chatId))

    /** All the reactions of the chat are marked as seen. */
    suspend fun readAllReactions(chatId: Long): Boolean = ok(TdApi.ReadAllChatReactions(chatId))

    /** Deletes every message of [userId] in the supergroup [chatId] (the rights of the administrator are Telegram's to check). */
    suspend fun deleteAllBy(chatId: Long, userId: Long): Boolean = ok(TdApi.DeleteChatMessagesBySender(chatId, TdApi.MessageSenderUser(userId)))

    /** Deletes the messages of [chatId] written from [from] to [to] (seconds since 1970); [forAll] where Telegram allows it. */
    suspend fun deleteByDate(chatId: Long, from: Int, to: Int, forAll: Boolean): Boolean = from < to && ok(TdApi.DeleteChatMessagesByDate(chatId, from, to, forAll))

    /** The messages [ids] of the supergroup of [chatId] are told to Telegram as spam. */
    suspend fun reportSpam(chatId: Long, ids: List<Long>): Boolean {
        val sg = (store.chatOf(chatId)?.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: return false
        return ok(TdApi.ReportSupergroupSpam(sg, ids.toLongArray()))
    }

    /** The reaction of [sender] on a message is told to Telegram as abusive. */
    suspend fun reportReaction(chatId: Long, messageId: Long, sender: TdApi.MessageSender): Boolean = ok(TdApi.ReportMessageReactions(chatId, messageId, sender))

    /** The reaction that a double tap puts on a message: Telegram keeps it for the account. */
    suspend fun setQuickReaction(emoji: String): Boolean = ok(TdApi.SetDefaultReactionType(TdApi.ReactionTypeEmoji(emoji))).also { if (it) store.defaultReaction = emoji }

    /** The first messages of the chat, oldest first (the history from its very beginning). */
    suspend fun firstMessages(chatId: Long, count: Int = 30): List<TgBubble> {
        val page = call(oldestOf(chatId, count)).also(store::failed) as? TdApi.Messages ?: return emptyList()
        return store.bubblesOf(page.messages.orEmpty().filterNotNull().sortedBy { it.id }, chatId)
    }

    /** The chat with the person whose number is [phone], or null when no account has it (or its owner does not let it be found). */
    suspend fun chatOfPhone(phone: String): Long? {
        val u = call(TdApi.SearchUserByPhoneNumber(phone.filter { it.isDigit() }, false)) as? TdApi.User ?: return null
        store.knowUser(u)
        return store.privateChat(u.id)
    }

    /** What Telegram knows of a bank card number: its bank or network; null when it knows nothing. */
    suspend fun cardInfo(number: String): TgCardInfo? =
        (call(TdApi.GetBankCardInfo(number)) as? TdApi.BankCardInfo)?.title?.takeIf { it.isNotBlank() }?.let(::TgCardInfo)

    /** The public posts that carry [tag] (with its # or $), the newest first. */
    suspend fun publicPosts(tag: String): List<TgPublicHit> {
        val r = call(TdApi.SearchPublicMessagesByTag(tag, "", 30)).also(store::failed) as? TdApi.FoundMessages ?: return emptyList()
        return r.messages.orEmpty().filterNotNull().map { m ->
            val title = store.chatOf(m.chatId)?.title ?: (call(TdApi.GetChat(m.chatId)) as? TdApi.Chat)?.also(store::knowChat)?.title.orEmpty()
            TgPublicHit(m.chatId, title, m.id, wordsOf(m.content)?.text?.takeIf { it.isNotBlank() } ?: previewOf(m.content).text, m.date)
        }
    }

    /** Where a post of a channel was shared in public chats (for who administers the channel; Telegram says no to anyone else): the chat and the first words of each. */
    suspend fun forwards(chatId: Long, messageId: Long): List<TgPublicHit> {
        val r = call(TdApi.GetMessagePublicForwards(chatId, messageId, "", 50)).also(store::failed) as? TdApi.PublicForwards ?: return emptyList()
        return r.forwards.orEmpty().filterIsInstance<TdApi.PublicForwardMessage>().mapNotNull { f ->
            val m = f.message ?: return@mapNotNull null
            val title = store.chatOf(m.chatId)?.title ?: (call(TdApi.GetChat(m.chatId)) as? TdApi.Chat)?.also(store::knowChat)?.title.orEmpty()
            TgPublicHit(m.chatId, title, m.id, wordsOf(m.content)?.text?.takeIf { it.isNotBlank() } ?: previewOf(m.content).text, m.date)
        }
    }

    /** The link of [messageId] that opens its video or audio at [seconds]. */
    suspend fun linkAt(chatId: Long, messageId: Long, seconds: Int, inThread: Boolean = false): String? = store.messageLink(chatId, messageId, inThread, seconds.coerceAtLeast(0))

    private suspend fun ok(f: TdApi.Function<*>): Boolean = call(f).let { !store.failed(it) }
}

/** A time written as "1:23" or "1:02:03" (also "83" seconds); null when it is not one. */
fun parseClock(text: String): Int? {
    val parts = text.trim().split(':')
    if (parts.size > 3 || parts.any { it.isEmpty() || !it.all(Char::isDigit) || it.length > 4 }) return null
    val n = parts.map { it.toInt() }
    if (n.size > 1 && n.drop(1).any { it > 59 }) return null
    return n.fold(0) { acc, v -> acc * 60 + v }
}

/** The collapsed look of expandable quotes: each is cut after [keep] characters (at a word) with an ellipsis, and the styles move with the text. */
fun collapseQuotes(text: String, spans: List<TgSpan>, keep: Int = 160): Pair<String, List<TgSpan>> {
    val cuts = spans.filter { it.expandable && it.end - it.start > keep && it.end <= text.length }.sortedBy { it.start }
    if (cuts.isEmpty()) return text to spans
    // Pieces of the old text: [oldStart, oldEnd) is now [newStart, newStart + newLen).
    class Piece(val oldStart: Int, val oldEnd: Int, val newStart: Int, val newLen: Int)
    val out = StringBuilder()
    val pieces = ArrayList<Piece>()
    var at = 0
    cuts.forEach { q ->
        if (q.start < at) return@forEach
        pieces += Piece(at, q.start, out.length, q.start - at); out.append(text, at, q.start)
        val limit = q.start + keep
        val space = text.lastIndexOf(' ', limit).takeIf { it > q.start + keep / 2 } ?: limit
        val shown = text.substring(q.start, space).trimEnd() + "…"
        pieces += Piece(q.start, q.end, out.length, shown.length); out.append(shown)
        at = q.end
    }
    pieces += Piece(at, text.length, out.length, text.length - at); out.append(text, at, text.length)
    fun map(old: Int, isEnd: Boolean): Int {
        val p = pieces.firstOrNull { if (isEnd) old > it.oldStart && old <= it.oldEnd else old >= it.oldStart && old < it.oldEnd } ?: pieces.last()
        return p.newStart + minOf(old - p.oldStart, p.newLen)
    }
    val moved = spans.mapNotNull { s ->
        val a = map(s.start, false)
        val b = map(s.end, true)
        if (b > a) TgSpan(a, b, s.style, s.target, s.expandable) else null
    }
    return out.toString() to moved
}

/** The oldest [count] messages of a chat: from the first id a server message can have, forward in time (a negative offset). A date of 1 would find nothing: there is no message before 1970. */
internal fun oldestOf(chatId: Long, count: Int) = TdApi.GetChatHistory(chatId, 1L shl 20, -(count - 1).coerceAtMost(99), count, false)
