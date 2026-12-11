package com.metrowin.metrogram.notify

import android.content.Context
import java.time.LocalDateTime

/**
 * The choices of the batch "focus and alerts" (ideas 55, 56, 58, 89, 95, 99): numbers and flags only, kept in the preferences `tgcalm`. The people (VIP), the words to watch and the sound of one person are
 * names, so they live in the sealed file of [com.metrowin.metrogram.telegram.TgLocal], never here.
 */
data class CalmOptions(
    /** Focus: in the hours below nothing makes a sound or a vibration, except for the VIP people (the notification still comes, quietly). */
    val focus: Boolean = false,
    /** Bit 0 is Monday, bit 6 Sunday; the day is the one on which the hours begin. */
    val days: Int = CalmRules.ALL_DAYS,
    /** Minutes after midnight. [from] after [to] means a night that goes over midnight; equal means the whole day. */
    val from: Int = 22 * 60,
    val to: Int = 7 * 60,
    /** Quiet while the calendar of the phone says "busy" (needs the permission to read it, asked at the touch). */
    val calendar: Boolean = false,
    /** A chat that writes [smartCount] messages in [smartWindow] minutes goes quiet on this phone for [smartQuiet] minutes (Telegram is not touched). */
    val smart: Boolean = false,
    val smartCount: Int = 20,
    val smartWindow: Int = 5,
    val smartQuiet: Int = 60,
    /** The summary of the morning: one local notification at [morningAt] (minutes after midnight) with the numbers of unread messages and no text. */
    val morning: Boolean = false,
    val morningAt: Int = 8 * 60,
    /** Reading aloud (idea 89): off until the person turns it on; with [voiceHeadset] only when headphones, a Bluetooth audio device or a car are connected. */
    val voice: Boolean = false,
    val voiceHeadset: Boolean = true,
    /** The battery mode (idea 95): the mode chosen in the notifications is the highest one; below [batteryHigh] percent it goes to the periodic one, below [batteryLow] to "only when open". */
    val batteryAuto: Boolean = false,
    val batteryLow: Int = 20,
    val batteryHigh: Int = 50,
)

/** The rules of the batch, pure so that they are tested without a phone. */
object CalmRules {
    const val ALL_DAYS = 127
    const val MAX_KEYWORDS = 30
    const val MAX_KEYWORD = 40
    const val MAX_PERSONAL = 20
    const val HYSTERESIS = 5

    /** True when [now] falls in the hours of the focus. */
    fun inWindow(o: CalmOptions, now: LocalDateTime): Boolean {
        val day = now.dayOfWeek.value - 1
        fun on(d: Int) = o.days and (1 shl ((d + 7) % 7)) != 0
        val m = now.hour * 60 + now.minute
        return when {
            o.from == o.to -> on(day)
            o.from < o.to -> on(day) && m >= o.from && m < o.to
            else -> (m >= o.from && on(day)) || (m < o.to && on(day - 1))
        }
    }

    /** True when a notification of this chat must be quiet: the focus hours or a busy calendar, unless the person is a VIP. */
    fun hush(o: CalmOptions, vip: Boolean, now: LocalDateTime, busy: Boolean): Boolean = !vip && ((o.focus && inWindow(o, now)) || (o.calendar && busy))

    /** A word the person watches, as it is kept: trimmed, one line, in lower case. Blank gives null. */
    fun cleanWord(w: String): String? = w.replace('\n', ' ').trim().lowercase().take(MAX_KEYWORD).ifEmpty { null }

    /** True when [text] holds one of [words] (already in lower case), whatever the case. */
    fun mentions(text: String, words: Collection<String>): Boolean {
        if (words.isEmpty() || text.isEmpty()) return false
        val t = text.lowercase()
        return words.any { it.isNotEmpty() && t.contains(it) }
    }

    /** True when the chat is muted, by its own setting or (when it has none) by the one of its kind of chat. */
    fun mutedChat(useDefault: Boolean, muteFor: Int, scopeMuteFor: Int) = (if (useDefault) scopeMuteFor else muteFor) > 0

    /** One event of the calendar as the app reads it: the times, whether it is marked busy and whether it lasts the whole day. Never the title. */
    data class Slot(val begin: Long, val end: Long, val busy: Boolean, val allDay: Boolean)

    /** Busy now: an event that is under way and marked "busy". A whole-day event (a birthday, a holiday) does not count. */
    fun busyAt(slots: List<Slot>, now: Long) = slots.any { it.busy && !it.allDay && it.begin <= now && now < it.end }

    /** A chat that writes too much, counted by the clock that is given. */
    class Burst(private val limit: Int, private val windowMs: Long, private val quietMs: Long) {
        private val times = HashMap<Long, ArrayDeque<Long>>()
        private val until = HashMap<Long, Long>()

        /** A message came at [t]; true when the chat is quiet now. */
        fun add(chat: Long, t: Long): Boolean {
            val q = times.getOrPut(chat) { ArrayDeque() }
            q.addLast(t)
            while (q.isNotEmpty() && q.first() < t - windowMs) q.removeFirst()
            if (q.size >= limit && (until[chat] ?: 0) <= t) { until[chat] = t + quietMs; q.clear() }
            return hushed(chat, t)
        }

        fun hushed(chat: Long, t: Long) = (until[chat] ?: 0) > t

        /** The chats that are quiet at [t]. */
        fun now(t: Long) = until.filterValues { it > t }.keys

        fun clear() { times.clear(); until.clear() }
    }

    fun burst(o: CalmOptions) = Burst(o.smartCount, o.smartWindow * 60_000L, o.smartQuiet * 60_000L)

    /** The summary of the morning: the chats with unread messages, the most first, and the numbers. */
    data class Unread(val name: String, val count: Int)
    data class Summary(val total: Int, val chats: Int, val top: List<Unread>)

    fun summary(rows: List<Unread>, top: Int = 5): Summary {
        val some = rows.filter { it.count > 0 }.sortedByDescending { it.count }
        return Summary(some.sumOf { it.count }, some.size, some.take(top))
    }

    /** The next time of the summary after [now] (minutes after midnight). */
    fun nextMorning(now: LocalDateTime, at: Int): LocalDateTime = now.toLocalDate().atTime(at / 60, at % 60).let { if (it.isAfter(now)) it else it.plusDays(1) }

    /**
     * The mode to run at this battery level. [ceiling] is the mode the person chose and is never exceeded (so a foreground service is never started unless that was chosen). A phone on a charger gets
     * the ceiling. To go up again the level must pass the threshold by [HYSTERESIS] points, so that a level that hovers at a limit does not make the mode flip.
     */
    fun batteryMode(level: Int, charging: Boolean, o: CalmOptions, ceiling: RecvMode, last: RecvMode?): RecvMode {
        if (charging) return ceiling
        fun target(extra: Int) = when {
            level >= o.batteryHigh + extra -> RecvMode.Realtime
            level >= o.batteryLow + extra -> RecvMode.Periodic
            else -> RecvMode.OpenOnly
        }
        val plain = minOf(target(0), ceiling)
        val firm = minOf(target(HYSTERESIS), ceiling)
        // Going down is at once; going up needs the margin: stay at [last] while the firm target is not above it.
        return if (last != null && plain > last) (if (firm > last) firm else last) else plain
    }

    /** What the person asked (the three modes) with the battery in mind. */
    fun effectiveMode(o: NotifyOptions, c: CalmOptions, level: Int, charging: Boolean, last: RecvMode?): RecvMode =
        if (c.batteryAuto) batteryMode(level, charging, c, o.mode, last) else o.mode

    /** The kinds of audio output that tell the person is in a car or has headphones on: wired, USB, Bluetooth (sound or call). Numbers of [android.media.AudioDeviceInfo]. */
    val HEADSET_TYPES = setOf(3, 4, 11, 22, 7, 8, 26)

    fun routeOk(types: Collection<Int>, car: Boolean) = car || types.any { it in HEADSET_TYPES }

    /**
     * May the app offer to read this message aloud? Never a secret chat, never when the app lock hides the words, never when Telegram or the person want no words in the notification, never in
     * the hours of silence, only for chats of people and groups, and (when asked for) only with headphones or a car.
     */
    fun voiceAllowed(c: CalmOptions, secret: Boolean, detail: Detail, kind: NKind, hushed: Boolean, route: Boolean) =
        c.voice && !secret && detail != Detail.Hidden && (kind == NKind.Private || kind == NKind.Group) && !hushed && (!c.voiceHeadset || route)

    /** The patterns of vibration of one person (off, on, off, on... in milliseconds); 0 is the one of the phone. */
    val PATTERNS: List<LongArray> = listOf(
        longArrayOf(),
        longArrayOf(0, 120),
        longArrayOf(0, 120, 100, 120),
        longArrayOf(0, 500),
        longArrayOf(0, 120, 100, 120, 100, 120),
        longArrayOf(0, 400, 150, 120, 150, 400),
    )

    /** The id of the channel of one person: it holds the sound and the pattern, which Android does not let anyone change afterwards, so a new choice is a new channel. */
    fun personalChannel(chat: Long, sound: String, vib: Int) = "tg_p_${chat}_" + Integer.toHexString((sound + "|" + vib).hashCode())

    fun personalPrefix(chat: Long) = "tg_p_${chat}_"
}

/** The choices of the batch, kept in preferences (numbers and flags only). */
object CalmPrefs {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("tgcalm", Context.MODE_PRIVATE)

    fun load(context: Context): CalmOptions {
        val p = prefs(context)
        val d = CalmOptions()
        return CalmOptions(
            focus = p.getBoolean("focus", d.focus), days = p.getInt("days", d.days) and CalmRules.ALL_DAYS, from = p.getInt("from", d.from).coerceIn(0, 1439), to = p.getInt("to", d.to).coerceIn(0, 1439),
            calendar = p.getBoolean("calendar", d.calendar),
            smart = p.getBoolean("smart", d.smart), smartCount = p.getInt("smartCount", d.smartCount).coerceIn(5, 200), smartWindow = p.getInt("smartWindow", d.smartWindow).coerceIn(1, 60),
            smartQuiet = p.getInt("smartQuiet", d.smartQuiet).coerceIn(5, 1440),
            morning = p.getBoolean("morning", d.morning), morningAt = p.getInt("morningAt", d.morningAt).coerceIn(0, 1439),
            voice = p.getBoolean("voice", d.voice), voiceHeadset = p.getBoolean("voiceHeadset", d.voiceHeadset),
            batteryAuto = p.getBoolean("batteryAuto", d.batteryAuto), batteryLow = p.getInt("batteryLow", d.batteryLow).coerceIn(5, 90), batteryHigh = p.getInt("batteryHigh", d.batteryHigh).coerceIn(10, 95),
        )
    }

    fun save(context: Context, o: CalmOptions) {
        prefs(context).edit().putBoolean("focus", o.focus).putInt("days", o.days).putInt("from", o.from).putInt("to", o.to).putBoolean("calendar", o.calendar)
            .putBoolean("smart", o.smart).putInt("smartCount", o.smartCount).putInt("smartWindow", o.smartWindow).putInt("smartQuiet", o.smartQuiet)
            .putBoolean("morning", o.morning).putInt("morningAt", o.morningAt).putBoolean("voice", o.voice).putBoolean("voiceHeadset", o.voiceHeadset)
            .putBoolean("batteryAuto", o.batteryAuto).putInt("batteryLow", o.batteryLow).putInt("batteryHigh", o.batteryHigh).apply()
    }

    /** The mode the battery rule ran last (to keep the margin of [CalmRules.HYSTERESIS]); -1 when none. */
    fun lastMode(context: Context): RecvMode? = RecvMode.entries.getOrNull(prefs(context).getInt("batteryLast", -1))

    fun setLastMode(context: Context, m: RecvMode?) { prefs(context).edit().putInt("batteryLast", m?.ordinal ?: -1).apply() }
}
