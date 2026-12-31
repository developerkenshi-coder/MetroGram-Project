package com.metrowin.metrogram.telegram

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.drinkless.tdlib.TdApi

/** The rule that archives by itself: only what the person asked for, and never what the person took out of the archive. */
object TgArchive {
    /** A private chat with a regular user who is not a contact, silenced, in the main list and not pinned, which is not the Saved messages and which the person did not bring back by hand. */
    fun wants(contact: Boolean, regular: Boolean, silenced: Boolean, inMain: Boolean, pinned: Boolean, saved: Boolean, exempt: Boolean) =
        !contact && regular && silenced && inMain && !pinned && !saved && !exempt
}

/** The order of the pinned messages kept on the phone: the ones the person placed come first in that order, the rest follow as Telegram gave them (newest first). */
object TgPins {
    fun order(list: List<TgBubble>, saved: List<Long>): List<TgBubble> {
        if (saved.isEmpty()) return list
        val rank = saved.withIndex().associate { it.value to it.index }
        return list.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }

    /** [ids] with [id] moved [delta] places (negative: up), kept inside the list. */
    fun move(ids: List<Long>, id: Long, delta: Int): List<Long> {
        val from = ids.indexOf(id)
        if (from < 0) return ids
        val to = (from + delta).coerceIn(0, ids.size - 1)
        return ids.toMutableList().also { it.removeAt(from); it.add(to, id) }
    }
}

/** Days as the timeline needs them. */
object TgDays {
    fun startOf(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long = date.atStartOfDay(zone).toEpochSecond()
    fun endOf(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Long = date.plusDays(1).atStartOfDay(zone).toEpochSecond() - 1
    fun dayOf(seconds: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = java.time.Instant.ofEpochSecond(seconds).atZone(zone).toLocalDate()

    /** The same day and month [years] years ago (29 February becomes 28 February where there is none). */
    fun yearsBack(today: LocalDate, years: Int): LocalDate = today.minusYears(years.toLong())
}

/** What the search of a chat can be limited to; [filter] is what TDLib calls it. */
enum class TgFind(val filter: () -> TdApi.SearchMessagesFilter) {
    All({ TdApi.SearchMessagesFilterEmpty() }),
    Photo({ TdApi.SearchMessagesFilterPhoto() }),
    Video({ TdApi.SearchMessagesFilterVideo() }),
    Document({ TdApi.SearchMessagesFilterDocument() }),
    Audio({ TdApi.SearchMessagesFilterAudio() }),
    Voice({ TdApi.SearchMessagesFilterVoiceNote() }),
    Link({ TdApi.SearchMessagesFilterUrl() }),
    Animation({ TdApi.SearchMessagesFilterAnimation() }),
}

/** One day of the timeline: [day] with [count] messages, [first] the id of one of them (the newest the calendar gives). */
data class TgDay(val day: LocalDate, val count: Int, val messageId: Long, val thumb: ByteArray? = null)

/** A page of days, newest first; [next] is where the following page starts (0: there is none). */
data class TgCalendar(val days: List<TgDay>, val next: Long)

/** The same day of an earlier year: [year] and how many messages [bubbles] were written then (the first ones). */
data class TgThatDay(val year: Int, val date: LocalDate, val bubbles: List<TgBubble>)

/** A page of found messages, newest first, and where the next one starts (0: no more). */
data class TgFound(val bubbles: List<TgBubble>, val next: Long)

/** A person of a chat, for the choice "from whom". */
data class TgPerson(val userId: Long, val name: String)

/**
 * The tools that go through the history of a chat: the timeline by days, the same day of other years, search by type of content and by person, and the topics of a forum.
 * It keeps nothing: every call goes to TDLib through [store] (which keeps no message either once the page is closed) and a refusal shows as the notice of the store.
 */
class TgOrganize(private val store: TgStore) {
    private suspend fun call(f: TdApi.Function<*>) = store.callTd(f)

    /** The days of [chatId] that have messages of [kind], from [from] (0: the newest) back in time. TDLib has no calendar of all messages, so [TgFind.All] counts as photos; a secret chat has none. */
    suspend fun calendar(chatId: Long, from: Long = 0, zone: ZoneId = ZoneId.systemDefault(), kind: TgFind = TgFind.Photo): TgCalendar {
        if (store.chatOf(chatId)?.type is TdApi.ChatTypeSecret) return TgCalendar(emptyList(), 0)
        val filter = (if (kind == TgFind.All) TgFind.Photo else kind).filter()
        val r = call(TdApi.GetChatMessageCalendar(chatId, null, filter, from)).also(store::failed) as? TdApi.MessageCalendar ?: return TgCalendar(emptyList(), 0)
        val days = r.days.orEmpty().filterNotNull().mapNotNull { d -> d.message?.let { TgDay(TgDays.dayOf(it.date.toLong(), zone), d.totalCount, it.id, smallOf(it.content)) } }
        return TgCalendar(days, if (days.isEmpty()) 0 else days.last().messageId)
    }

    private fun smallOf(c: TdApi.MessageContent?): ByteArray? = when (c) {
        is TdApi.MessagePhoto -> c.photo?.minithumbnail?.data
        is TdApi.MessageVideo -> c.video?.minithumbnail?.data
        is TdApi.MessageAnimation -> c.animation?.minithumbnail?.data
        is TdApi.MessageDocument -> c.document?.minithumbnail?.data
        else -> null
    }

    /** The messages of one [day], oldest first (up to 100). */
    suspend fun day(chatId: Long, day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<TgBubble> {
        val start = TgDays.startOf(day, zone)
        val end = TgDays.endOf(day, zone)
        // The last message written up to the end of the day is where the page starts; the page goes back in time from there.
        val last = call(TdApi.GetChatMessageByDate(chatId, end.toInt())) as? TdApi.Message ?: return emptyList()
        if (last.date < start) return emptyList()
        // In a topic the page is its own: the history of the whole forum would be mostly of the others.
        val topic = store.topicOf(chatId)
        val page = if (topic == null) (call(TdApi.GetChatHistory(chatId, last.id, 0, 100, false)) as? TdApi.Messages)?.messages ?: return emptyList()
            else (call(TdApi.SearchChatMessages(chatId, topic, "", null, last.id, -1, 100, TdApi.SearchMessagesFilterEmpty())) as? TdApi.FoundChatMessages)?.messages ?: return emptyList()
        return store.bubblesOf(page.orEmpty().filterNotNull().filter { it.date in start..end }.sortedBy { it.id }, chatId)
    }

    /** What was written on this day and month in each of the last [years] years, only the years that have something. */
    suspend fun thatDay(chatId: Long, today: LocalDate, years: Int = 10, zone: ZoneId = ZoneId.systemDefault()): List<TgThatDay> = coroutineScope {
        (1..years).map { y -> async { TgDays.yearsBack(today, y).let { d -> day(chatId, d, zone).takeIf { it.isNotEmpty() }?.let { TgThatDay(d.year, d, it) } } } }.awaitAll().filterNotNull()
    }

    /** The messages of [chatId] that say [query] (may be empty), of one [kind] and written by [from] (0: anyone), from [fromMessage] back in time. */
    suspend fun find(chatId: Long, query: String, kind: TgFind, from: Long = 0, fromMessage: Long = 0, since: Long = 0, until: Long = 0): TgFound {
        // TDLib cannot search between two dates: start from the last message of the end day and stop before the first day.
        var start = fromMessage
        if (start == 0L && until != 0L) start = ((call(TdApi.GetChatMessageByDate(chatId, until.toInt())) as? TdApi.Message)?.id ?: return TgFound(emptyList(), 0)) + 1
        val sender = if (from != 0L) TdApi.MessageSenderUser(from) else null
        val r = store.searchMessagesOf(chatId, null, query.trim(), sender, start, 30, kind.filter()).also(store::failed)
        val found = (r as? TdApi.FoundChatMessages)?.messages ?: (r as? TdApi.FoundMessages)?.messages ?: return TgFound(emptyList(), 0)
        val inside = found.filterNotNull().filter { it.date >= since }
        return TgFound(store.bubblesOf(inside, chatId), if (inside.size < found.filterNotNull().size) 0 else (r as? TdApi.FoundChatMessages)?.nextFromMessageId ?: 0)
    }

    /** The people of a chat whose name has [query]: both sides of a private chat, the members of a group. A channel has none to choose (its posts are by the channel). */
    suspend fun people(chatId: Long, query: String): List<TgPerson> {
        val c = store.chatOf(chatId) ?: return emptyList()
        val q = query.trim()
        return when (val t = c.type) {
            is TdApi.ChatTypePrivate, is TdApi.ChatTypeSecret -> {
                val other = (c.type as? TdApi.ChatTypePrivate)?.userId ?: (c.type as TdApi.ChatTypeSecret).userId
                listOf(TgPerson(store.meId(), ""), TgPerson(other, c.title.orEmpty())).filter { it.userId != 0L }
            }
            is TdApi.ChatTypeSupergroup -> if (t.isChannel) emptyList() else members(chatId, q)
            else -> members(chatId, q)
        }
    }

    private suspend fun members(chatId: Long, query: String): List<TgPerson> {
        val r = call(TdApi.SearchChatMembers(chatId, query, 20, null)) as? TdApi.ChatMembers ?: return emptyList()
        return r.members.orEmpty().filterNotNull().mapNotNull { m -> (m.memberId as? TdApi.MessageSenderUser)?.userId?.let { TgPerson(it, store.nameOf(it)) } }
    }

    /** A message as a bubble (null when it is gone or cannot be read now): for the list of the things to read later. */
    suspend fun preview(chatId: Long, messageId: Long): TgBubble? {
        val m = call(TdApi.GetMessage(chatId, messageId)) as? TdApi.Message ?: return null
        return store.bubblesOf(listOf(m), chatId).firstOrNull()
    }

    // ---- the topics of a forum

    /** Makes a topic; false when Telegram refuses (the notice says why). */
    suspend fun createTopic(chatId: Long, name: String, color: Int = TOPIC_COLOR): Boolean {
        val n = name.trim().take(128)
        return n.isNotEmpty() && call(TdApi.CreateForumTopic(chatId, n, false, TdApi.ForumTopicIcon(color.takeIf { it in TOPIC_COLORS } ?: TOPIC_COLOR, 0))).let { !store.failed(it) }
    }

    /** Shows or hides the General topic of a forum (the one every forum has). */
    suspend fun hideGeneral(chatId: Long, hidden: Boolean): Boolean = !store.failed(call(TdApi.ToggleGeneralForumTopicIsHidden(chatId, hidden)))

    suspend fun renameTopic(chatId: Long, topic: Int, name: String): Boolean {
        val n = name.trim().take(128)
        return n.isNotEmpty() && !store.failed(call(TdApi.EditForumTopic(chatId, topic, n, false, 0)))
    }

    suspend fun closeTopic(chatId: Long, topic: Int, closed: Boolean): Boolean = !store.failed(call(TdApi.ToggleForumTopicIsClosed(chatId, topic, closed)))

    /** Deletes a topic with all its messages (idea 86); it cannot be undone. */
    suspend fun deleteTopic(chatId: Long, topic: Int): Boolean = !store.failed(call(TdApi.DeleteForumTopic(chatId, topic)))

    /** Pins a topic at the top of the list, or lets it go (idea 87). */
    suspend fun pinTopic(chatId: Long, topic: Int, on: Boolean): Boolean = !store.failed(call(TdApi.ToggleForumTopicIsPinned(chatId, topic, on)))

    /** Moves a pinned topic one place up or down among the pinned ones (idea 87). */
    suspend fun movePinned(chatId: Long, topics: List<TgTopicRow>, topic: Int, up: Boolean): Boolean {
        val ids = pinnedMoved(topics, topic, up) ?: return false
        return !store.failed(call(TdApi.SetPinnedForumTopics(chatId, ids.toIntArray())))
    }

    /** Silences one topic (for good) or lets it sound again; the other topics keep their own choice. */
    suspend fun muteTopic(chatId: Long, topic: Int, on: Boolean): Boolean =
        !store.failed(call(TdApi.SetForumTopicNotificationSettings(chatId, topic, muted(defaults(), if (on) TgMute.FOREVER else 0))))

    /** May this account make topics here: an administrator who manages them, or anyone when the group lets members. */
    fun canCreateTopic(chatId: Long): Boolean = store.rightsIn(chatId).canTopics || store.chatOf(chatId)?.permissions?.canCreateTopics == true

    private fun defaults() = TdApi.ChatNotificationSettings(true, 0, true, 0, true, false, true, false, true, 0, true, false, true, false, true, false)

    companion object {
        /** One of the six colours Telegram allows for the round mark of a topic. */
        const val TOPIC_COLOR = 0x6FB9F0

        /** The six colours Telegram lets a topic have. */
        val TOPIC_COLORS = listOf(0x6FB9F0, 0xFFD67E, 0xCB86DB, 0x8EEE98, 0xFF93B2, 0xFB6F5F)
    }
}

/** The pinned topics of [topics] (in the order shown) with [id] one place up or down; null when it is not pinned or already at that end. */
fun pinnedMoved(topics: List<TgTopicRow>, id: Int, up: Boolean): List<Int>? {
    val pins = topics.filter { it.pinned }.map { it.id }
    val i = pins.indexOf(id)
    val j = if (up) i - 1 else i + 1
    if (i < 0 || j !in pins.indices) return null
    return pins.toMutableList().also { it[i] = pins[j]; it[j] = pins[i] }
}
