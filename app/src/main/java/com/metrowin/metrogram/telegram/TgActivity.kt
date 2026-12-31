package com.metrowin.metrogram.telegram

import android.content.Context
import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import com.metrowin.metrogram.security.KeystoreCrypt
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject

/** The counters of the statistics (idea 100): messages per day (received, sent), per hour of the day, and per chat. Numbers only: no text, no name. */
data class TgActivityData(
    val on: Boolean = false,
    /** The first day counted (epoch day), 0 when nothing was. */
    val since: Int = 0,
    val days: Map<Int, IntArray> = emptyMap(),
    val hours: IntArray = IntArray(24),
    val chats: Map<Long, Int> = emptyMap(),
    /** Archived chats are left out of the counting and of the busiest ones. */
    val skipArchived: Boolean = false,
) {
    fun toJson(): String = JSONObject().put("v", 1).put("on", on).put("skipArchived", skipArchived).put("since", since)
        .put("days", JSONObject().also { o -> days.forEach { (d, c) -> o.put(d.toString(), JSONArray(listOf(c[0], c[1]))) } })
        .put("hours", JSONArray(hours.toList()))
        .put("chats", JSONObject().also { o -> chats.forEach { (c, n) -> o.put(c.toString(), n) } }).toString()

    companion object {
        fun fromJson(text: String): TgActivityData = JSONObject(text).let { j ->
            require(j.optInt("v") == 1)
            val d = j.optJSONObject("days")
            val c = j.optJSONObject("chats")
            val h = j.optJSONArray("hours")
            TgActivityData(
                j.optBoolean("on"), j.optInt("since"),
                d?.keys()?.asSequence()?.associate { k -> k.toInt() to d.getJSONArray(k).let { a -> intArrayOf(a.getInt(0), a.getInt(1)) } }.orEmpty(),
                IntArray(24) { h?.optInt(it) ?: 0 },
                c?.keys()?.asSequence()?.associate { k -> k.toLong() to c.getInt(k) }.orEmpty(),
                j.optBoolean("skipArchived"),
            )
        }
    }
}

/** What the statistics say, ready to show: the last days (oldest first), the busiest chats, the busiest hour and the totals. */
data class TgActivitySummary(val days: List<Pair<LocalDate, Int>>, val received: Int, val sent: Int, val topChats: List<Pair<Long, Int>>, val hours: List<Int>, val peakHour: Int)

/**
 * Personal statistics that exist only on this phone (idea 100): how many messages a day, which chats are busiest, which hours. They are off until the person turns them on; once on, every new
 * message adds one to three counters (never the text, never who said what). The counters are sealed in a file like [TgLocal] and wiped with the rest of the local data; nothing is sent. A day
 * older than [KEEP_DAYS] is dropped, and so is the quietest chat when more than [MAX_CHATS] are counted. The file is written at most every [gap] ms, and at once on [flush].
 */
class TgActivity(private val file: File? = null, crypt: Crypt? = null, private val zone: () -> ZoneId = { ZoneId.systemDefault() }, private val clock: () -> Long = System::currentTimeMillis, private val gap: Long = 20_000) {
    private val sealed = if (file != null && crypt != null) AtomicEncryptedFile(file, crypt, keepPrevious = true) else null
    private var data = runCatching { TgActivityData.fromJson(sealed?.read()!!) }.getOrDefault(TgActivityData())
    private var lastWrite = 0L
    private var dirty = false
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    @Synchronized fun data(): TgActivityData = data
    val enabled get() = data.on

    /** Says whether a chat is in the archive; the open session puts it in. */
    @Volatile var archived: (Long) -> Boolean = { false }

    @Synchronized
    fun setSkipArchived(skip: Boolean) { data = data.copy(skipArchived = skip); save(true); listeners.forEach { it() } }

    /** Called after any change, so that the page redraws. */
    fun onChange(f: () -> Unit) { listeners += f }

    @Synchronized
    fun setEnabled(on: Boolean) { data = data.copy(on = on); save(true); listeners.forEach { it() } }

    /** Counts one message of [chatId] written at [date] (seconds since 1970); [outgoing] is true for one the person sent. */
    @Synchronized
    fun record(chatId: Long, date: Int, outgoing: Boolean) {
        if (!data.on) return
        val z = zone()
        val at = Instant.ofEpochSecond(date.toLong()).atZone(z)
        val day = at.toLocalDate().toEpochDay().toInt()
        val today = LocalDate.now(java.time.Clock.fixed(Instant.ofEpochMilli(clock()), z)).toEpochDay().toInt()
        if (day < today - KEEP_DAYS) return
        val one = (data.days[day] ?: IntArray(2)).copyOf().also { it[if (outgoing) 1 else 0]++ }
        val hours = data.hours.copyOf().also { it[at.hour]++ }
        var chats = data.chats + (chatId to (data.chats[chatId] ?: 0) + 1)
        if (chats.size > MAX_CHATS) chats = chats - chats.minBy { it.value }.key
        val days = (data.days + (day to one)).filterKeys { it >= today - KEEP_DAYS }
        data = data.copy(since = if (data.since == 0 || day < data.since) day else data.since, days = days, hours = hours, chats = chats)
        dirty = true
        save(false)
        listeners.forEach { it() }
    }

    /** Hears an update of TDLib: a new message counts. */
    fun onUpdate(u: TdApi.Object) {
        if (u is TdApi.UpdateNewMessage && !(data().skipArchived && archived(u.message.chatId))) record(u.message.chatId, u.message.date, u.message.isOutgoing)
    }

    /** Writes what was counted since the last write. */
    @Synchronized fun flush() { if (dirty) save(true) }

    /** Takes the counters away (the choice to count stays). */
    @Synchronized
    fun erase() { data = TgActivityData(on = data.on, skipArchived = data.skipArchived); save(true); listeners.forEach { it() } }

    /** Takes everything away, file included. */
    @Synchronized
    fun wipe() { data = TgActivityData(); dirty = false; sealed?.delete() ?: file?.delete(); listeners.forEach { it() } }

    private fun save(force: Boolean) {
        val now = clock()
        if (!force && now - lastWrite < gap) return
        lastWrite = now
        dirty = false
        sealed?.write(data.toJson())
    }

    /** The summary at [today]: the last [span] days, the [top] busiest chats and the hours. */
    fun summary(today: LocalDate = LocalDate.now(zone()), span: Int = 14, top: Int = 5): TgActivitySummary = data().let { d ->
        val days = (span - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { day -> day to (d.days[day.toEpochDay().toInt()]?.sum() ?: 0) } }
        TgActivitySummary(
            days, d.days.values.sumOf { it[0] }, d.days.values.sumOf { it[1] },
            d.chats.entries.filterNot { d.skipArchived && archived(it.key) }.sortedWith(compareByDescending<Map.Entry<Long, Int>> { it.value }.thenBy { it.key }).take(top).map { it.key to it.value },
            d.hours.toList(), d.hours.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.index ?: -1,
        )
    }

    companion object {
        const val KEEP_DAYS = 400
        const val MAX_CHATS = 300
    }
}

/** The one store of statistics of the app; tests put their own in place. */
object TgActivityBook {
    @Volatile private var made: TgActivity? = null
    @Volatile internal var make: (Context) -> TgActivity = { TgActivity(TgAccountBook.dataFile(it, FILE), KeystoreCrypt) }
    const val FILE = "activity.dat"

    fun of(context: Context): TgActivity = made ?: synchronized(this) { made ?: make(context).also { made = it } }
    internal fun reset(with: ((Context) -> TgActivity)? = null) { synchronized(this) { made = null; if (with != null) make = with } }
}
