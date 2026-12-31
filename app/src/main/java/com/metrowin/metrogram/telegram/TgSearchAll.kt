package com.metrowin.metrogram.telegram

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

/** How far back a search goes; [days] is 0 for no limit. */
enum class TgSince(val days: Int) { Any(0), Today(1), Week(7), Month(30), Year(365) }

/** What a search in all chats looks for: words, a kind of content, a person (a part of a name: of the writer or of the chat) and how far back. */
data class TgSearchFilter(val query: String = "", val kind: TgFind = TgFind.All, val person: String = "", val since: TgSince = TgSince.Any,
    /** Where to look: 0 all the chats, -1 the archive, or the number of a folder. */
    val where: Int = 0,
) {
    /** TDLib does not search for nothing: some words or a kind of content are needed. */
    val ready get() = TgQuery.parse(query).let { it.words.isNotEmpty() || it.kind != null } || kind != TgFind.All
}

/** A found message and the chat it is in. */
data class TgHit(val chatId: Long, val chat: String, val bubble: TgBubble)

/** One page of hits, newest first; [next] is where the following one starts (empty: no more); [local] says the page came from this phone alone (no connection, or Telegram did not answer in time). */
data class TgHits(val hits: List<TgHit>, val next: String, val local: Boolean)

/**
 * One search through all the chats (idea 54). With a connection it is a single question to TDLib for the whole main list (words, kind, dates). Without one, or when Telegram does not answer in
 * [timeoutMs], it goes through the chats the phone knows one by one and asks each for what its database holds: what comes back is what TDLib has stored here, which is not always all the
 * history (the page says so). The person is a part of a name and is matched here, on the writer and on the chat. Nothing is kept: no result, no query.
 */
class TgSearchAll(private val store: TgStore, private val timeoutMs: Long = 6_000, private val perChat: Int = 5, private val maxChats: Int = 80) {
    suspend fun search(f: TgSearchFilter, offset: String = "", offline: Boolean = false, now: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): TgHits {
        val typed = TgQuery.parse(f.query)
        @Suppress("NAME_SHADOWING") val f = f.copy(query = typed.words, kind = typed.kind ?: f.kind, person = typed.person ?: f.person)
        if (!f.ready) return TgHits(emptyList(), "", false)
        val since = if (f.since == TgSince.Any) 0 else TgDays.startOf(now.minusDays(f.since.days.toLong() - 1), zone).toInt()
        val min = maxOf(since, typed.after?.let { TgDays.startOf(it, zone).toInt() } ?: 0)
        // "before" leaves that day out.
        val max = typed.before?.let { TgDays.startOf(it, zone).toInt() - 1 } ?: 0
        val q = f.query.trim()
        val global = if (offline) null else withTimeoutOrNull(timeoutMs) { store.callTd(TdApi.SearchMessages(when { f.where == -1 -> TdApi.ChatListArchive(); f.where > 0 -> null; else -> TdApi.ChatListMain() }, q, offset, PAGE, f.kind.filter(), null, min, max)) as? TdApi.FoundMessages }
        val (messages, next, local) = when {
            global != null -> Triple(global.messages.orEmpty().filterNotNull(), global.nextOffset.orEmpty(), false)
            // The next page of a search that went local is the same search again from the start: there is no "next" for it.
            offset.isNotEmpty() -> Triple(emptyList(), "", true)
            else -> Triple(scan(q, f.kind, min, f.where).filter { max == 0 || it.date <= max }, "", true)
        }
        // TDLib searches the main list and the archive only: a folder asks everywhere and keeps the chats of the folder.
        val inFolder = if (f.where > 0 && global != null) store.chatsInFolder(f.where) else null
        val hits = messages.filter { inFolder == null || it.chatId in inFolder }.groupBy { it.chatId }.flatMap { (id, ms) ->
            val title = titleOf(id)
            store.bubblesOf(ms, id).map { TgHit(id, title, it) }
        }.sortedByDescending { it.bubble.date }
        val p = f.person.trim()
        return TgHits(if (p.isEmpty()) hits else hits.filter { it.chat.has(p) || (it.bubble.sender ?: "").has(p) }, next, local)
    }

    private suspend fun scan(query: String, kind: TgFind, min: Int, where: Int = 0): List<TdApi.Message> {
        // Without a connection the phone does not know which chats are in a folder: a folder goes through all the chats it knows.
        val folder = if (where > 0) store.chatsInFolder(where).takeIf { it.isNotEmpty() } else null
        val rows = (if (where == -1) store.archive.value else store.main.value + store.archive.value).filter { folder == null || it.id in folder }.distinctBy { it.id }.sortedByDescending { it.date }.take(maxChats)
        return coroutineScope {
            rows.map { r -> async { withTimeoutOrNull(3_000) { (store.callTd(TdApi.SearchChatMessages(r.id, null, query, null, 0, 0, perChat, kind.filter())) as? TdApi.FoundChatMessages)?.messages.orEmpty().filterNotNull() }.orEmpty() } }.awaitAll()
        }.flatten().filter { it.date >= min }
    }

    private suspend fun titleOf(id: Long): String = store.chatOf(id)?.title ?: (store.callTd(TdApi.GetChat(id)) as? TdApi.Chat)?.title.orEmpty()

    companion object { const val PAGE = 40 }
}
