package com.metrowin.metrogram.telegram

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.json.JSONArray
import org.json.JSONObject

/** One line of a list kept for one chat (a promise, a gift idea, a thing to buy, a bookmark). [color] is an accent index, -1 for none. */
data class TgItem(val text: String, val message: Long = 0, val done: Boolean = false, val color: Int = -1)

/** A day of the year that comes back ([mmdd] as "03-21"). */
data class TgAnniversary(val mmdd: String, val label: String)

/** The choices of this phone for one chat, mostly a chat with a person. Nothing here is ever sent by itself except the [away] answer the person wrote. */
data class TgChatPlus(
    val everyDays: Int = 0,
    val replyHours: Int = 0,
    val delaySec: Int = 0,
    /** The language the person writes in this chat (two letters), "" for the one of the phone. */
    val lang: String = "",
    val react: String = "",
    /** What a double tap does here: 0 as the app, then react, edit, answer, nothing. */
    val doubleTap: Int = 0,
    /** Text size of this chat in per cent, 0 as the app. */
    val scale: Int = 0,
    val flat: Boolean = false,
    val locked: Boolean = false,
    val hidden: Boolean = false,
    val blur: Boolean = false,
    /** The name the notifications of this chat show in place of the real one. */
    val alias: String = "",
    val bigPhoto: Boolean = false,
    /** The notification offers "tonight" and "in an hour" in place of "read" and "mute". */
    val later: Boolean = false,
    /** Voice messages here are recorded with the noise reduction of the phone. */
    val cleanVoice: Boolean = false,
    val keepDays: Int = 0,
    val away: String = "",
    val awayAt: Long = 0,
    val days: List<TgAnniversary> = emptyList(),
    val lists: Map<String, List<TgItem>> = emptyMap(),
    /** Stickers kept for this person (ids Telegram keeps across sessions) with their emoji. */
    val stickers: List<Pair<String, String>> = emptyList(),
    /** Names, usernames and numbers seen, oldest first, as [identityLine] writes them. */
    val seen: List<String> = emptyList(),
    /** What a message of this account said before each edit. */
    val edits: Map<Long, List<String>> = emptyMap(),
) {
    fun list(kind: String) = lists[kind].orEmpty()
    fun withList(kind: String, l: List<TgItem>) = copy(lists = if (l.isEmpty()) lists - kind else lists + (kind to l.takeLast(MAX_LINES)))
    fun add(kind: String, item: TgItem) = withList(kind, list(kind).filterNot { it.text == item.text && it.message == item.message } + item)
    fun edited(message: Long, before: String) = copy(edits = (edits + (message to (edits[message].orEmpty() + before).takeLast(10))).entries.toList().takeLast(100).associate { it.key to it.value })

    fun toJson(): JSONObject = JSONObject().apply {
        put("e", everyDays); put("rh", replyHours); put("ds", delaySec); put("l", lang); put("r", react); put("dt", doubleTap); put("s", scale)
        put("f", flat); put("k", locked); put("h", hidden); put("b", blur); put("al", alias); put("bp", bigPhoto); put("lt", later); put("cv", cleanVoice); put("kd", keepDays); put("aw", away); put("at", awayAt)
        put("d", JSONArray().also { a -> days.forEach { a.put(JSONArray(listOf(it.mmdd, it.label))) } })
        put("li", JSONObject().also { o -> lists.forEach { (k, v) -> o.put(k, JSONArray().also { a -> v.forEach { a.put(JSONArray(listOf(it.text, it.message, it.done, it.color))) } }) } })
        put("st", JSONArray().also { a -> stickers.forEach { a.put(JSONArray(listOf(it.first, it.second))) } })
        put("se", JSONArray(seen))
        put("ed", JSONObject().also { o -> edits.forEach { (k, v) -> o.put(k.toString(), JSONArray(v)) } })
    }

    companion object {
        const val MAX_LINES = 100

        fun fromJson(j: JSONObject): TgChatPlus {
            fun <T> JSONArray?.map(f: (JSONArray, Int) -> T): List<T> = if (this == null) emptyList() else (0 until length()).map { f(this, it) }
            fun <T> JSONObject?.map(f: (JSONObject, String) -> T): Map<String, T> = this?.keys()?.asSequence()?.associateWith { f(this, it) }.orEmpty()
            return TgChatPlus(
                j.optInt("e"), j.optInt("rh"), j.optInt("ds"), j.optString("l"), j.optString("r"), j.optInt("dt"), j.optInt("s"),
                j.optBoolean("f"), j.optBoolean("k"), j.optBoolean("h"), j.optBoolean("b"), j.optString("al"), j.optBoolean("bp"), keepDays = j.optInt("kd"), away = j.optString("aw"), awayAt = j.optLong("at"),
                later = j.optBoolean("lt"),
                cleanVoice = j.optBoolean("cv"),
                days = j.optJSONArray("d").map { a, i -> a.getJSONArray(i).let { TgAnniversary(it.getString(0), it.getString(1)) } },
                lists = j.optJSONObject("li").map { o, k -> o.getJSONArray(k).map { a, i -> a.getJSONArray(i).let { TgItem(it.getString(0), it.getLong(1), it.getBoolean(2), it.getInt(3)) } } },
                stickers = j.optJSONArray("st").map { a, i -> a.getJSONArray(i).let { it.getString(0) to it.getString(1) } },
                seen = j.optJSONArray("se").map { a, i -> a.getString(i) },
                edits = j.optJSONObject("ed").map { o, k -> o.getJSONArray(k).map { a, i -> a.getString(i) } }.mapKeys { it.key.toLong() },
            )
        }
    }
}

fun TgLocal.plus(chat: Long): TgChatPlus = data.value.plus[chat] ?: TgChatPlus()

fun TgLocal.editPlus(chat: Long, f: (TgChatPlus) -> TgChatPlus) = update { d ->
    val next = f(d.plus[chat] ?: TgChatPlus())
    d.copy(plus = if (next == TgChatPlus()) d.plus - chat else d.plus + (chat to next))
}

// ---- pure rules

/** Negative places of the "read later" list: reminders that no message has. */
internal const val KEEP_PLACE = -1L
internal const val ANSWER_PLACE = -2L

/** Whether the automatic answer may go again: at most one every 12 hours. */
fun awayDue(text: String, lastAt: Long, now: Long) = text.isNotEmpty() && now - lastAt >= 12 * 3_600_000L

/** Whole days between the day of [date] and [today]; null with no date. */
fun daysSince(date: Int, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int? =
    if (date <= 0) null else (today.toEpochDay() - Instant.ofEpochSecond(date.toLong()).atZone(zone).toLocalDate().toEpochDay()).toInt()

/** The labels of the days of [days] that fall on [today] (29 February counts on the 28th of a short year). */
fun labelsToday(days: List<TgAnniversary>, today: LocalDate): List<String> {
    val now = "%02d-%02d".format(today.monthValue, today.dayOfMonth)
    return days.filter { it.mmdd == now || (it.mmdd == "02-29" && now == "02-28" && !today.isLeapYear) }.map { it.label }
}

/** "3/9" or "03-09" (day first, as [order] says) to "MM-dd"; null when it is not a day. */
fun parseDay(text: String, dayFirst: Boolean = true): String? {
    val parts = text.trim().split('/', '-', '.').mapNotNull { it.toIntOrNull() }
    if (parts.size != 2) return null
    val (d, m) = if (dayFirst) parts[0] to parts[1] else parts[1] to parts[0]
    return if (runCatching { LocalDate.of(2024, m, d) }.isSuccess) "%02d-%02d".format(m, d) else null
}

/** The next time [mmdd] comes at [hour], in seconds since 1970. */
fun nextDay(mmdd: String, today: LocalDate, hour: Int = 9, zone: ZoneId = ZoneId.systemDefault()): Long {
    val m = mmdd.take(2).toInt()
    val d = mmdd.takeLast(2).toInt()
    fun on(year: Int) = LocalDate.of(year, m, minOf(d, java.time.YearMonth.of(year, m).lengthOfMonth()))
    val day = on(today.year).takeIf { it.isAfter(today) } ?: on(today.year + 1)
    return day.atTime(LocalTime.of(hour, 0)).atZone(zone).toEpochSecond()
}

/** The next [hour]:00 where the offset from UTC is [zoneMinutes], at least a minute away. */
fun morningThere(zoneMinutes: Int, now: Long, hour: Int = 8): Long {
    val there = ZoneOffset.ofTotalSeconds(zoneMinutes * 60)
    val local = Instant.ofEpochSecond(now).atOffset(there)
    var at = local.toLocalDate().atTime(hour, 0).toEpochSecond(there)
    if (at < now + 60) at += 86_400
    return at
}

/** Today at [hour], or tomorrow when that is past. */
fun nextHour(now: Long, hour: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
    val day = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
    val at = day.atTime(hour, 0).atZone(zone).toEpochSecond()
    return if (at > now + 60) at else day.plusDays(1).atTime(hour, 0).atZone(zone).toEpochSecond()
}

private val GREETING = Regex("^\\s*(ciao|hey|ehi|hi|hello|salve|buongiorno|buonasera|hola|salut|bonjour|hallo|oi|olá)[\\s,]+(\\p{L}{2,})", RegexOption.IGNORE_CASE)

/** The name a greeting calls, when it is the first name of another contact and not of the person of this chat. */
fun wrongName(text: String, chatTitle: String, others: List<String>): String? {
    val said = GREETING.find(text)?.groupValues?.get(2) ?: return null
    fun first(n: String) = n.trim().substringBefore(' ')
    if (chatTitle.split(' ').any { it.equals(said, true) }) return null
    return others.map(::first).firstOrNull { it.equals(said, true) }
}

private val IBAN = Regex("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,3})?\\b")

/** The first IBAN of [text] with a good check number (ISO 13616), without spaces. */
fun ibanIn(text: String): String? = IBAN.findAll(text).map { it.value.replace(" ", "") }.firstOrNull { v ->
    v.length in 15..34 && (v.drop(4) + v.take(4)).fold(0) { r, c -> Character.getNumericValue(c).let { n -> (r * (if (n > 9) 100 else 10) + n) % 97 } } == 1
}

private val TRACKING = Regex("\\b(1Z[0-9A-Z]{16}|[A-Z]{2}\\d{9}[A-Z]{2}|JJD\\d{16,20})\\b")
private val TRACK_WORD = Regex("tracking|spedizione|shipment|colis|paquete|envío|sendung|rastreio|encomenda|corriere", RegexOption.IGNORE_CASE)

/** A shipping code: the well known shapes, or a long number in a message that talks of a shipment. */
fun trackingIn(text: String): String? = TRACKING.find(text)?.value ?: if (TRACK_WORD.containsMatchIn(text)) Regex("\\b\\d{10,22}\\b").find(text)?.value else null

private val ADDRESS = Regex("\\b(via|viale|piazza|corso|vicolo|largo|street|road|avenue|rue|calle|avenida|straße|strasse|rua)\\b[^\\n,;]{2,40}[, ]+\\d{1,4}\\b[^\\n;.!?]{0,30}|\\b\\d{1,5} [\\p{L} ]{2,30}\\b(Street|Road|Avenue|Lane|Drive)\\b", RegexOption.IGNORE_CASE)

fun addressIn(text: String): String? = ADDRESS.find(text)?.value?.trim()?.trimEnd(',')

/** Who wrote how much, and how long this account took to answer (median, minutes; answers after more than a day are a new talk). [lines] are (outgoing, date) oldest first. */
data class TgTalk(val mine: Int, val theirs: Int, val answerMinutes: Int?)

fun talkStats(lines: List<Pair<Boolean, Int>>): TgTalk {
    val waits = ArrayList<Int>()
    var asked: Int? = null
    lines.forEach { (out, date) ->
        if (!out) { if (asked == null) asked = date }
        else { asked?.let { if (date - it in 0..86_400) waits += date - it }; asked = null }
    }
    return TgTalk(lines.count { it.first }, lines.count { !it.first }, waits.sorted().getOrNull(waits.size / 2)?.let { it / 60 })
}

/** The emoji used most in [texts], most used first. */
fun topEmoji(texts: List<String>, max: Int = 8): List<String> {
    val count = LinkedHashMap<String, Int>()
    texts.forEach { t ->
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            i += Character.charCount(cp)
            if (cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF) String(Character.toChars(cp)).let { count[it] = (count[it] ?: 0) + 1 }
        }
    }
    return count.entries.sortedByDescending { it.value }.take(max).map { it.key }
}

/** The dice rolled in a chat as (mine total, their total) from (outgoing, value) pairs. */
fun diceScore(rolls: List<Pair<Boolean, Int>>): Pair<Int, Int> = rolls.filter { it.first }.sumOf { it.second } to rolls.filter { !it.first }.sumOf { it.second }

fun identityLine(day: LocalDate, name: String, username: String, phone: String) = listOf(day.toString(), name, username, phone).joinToString("|") { it.replace("|", " ") }

/** [seen] with [line] added when what it says (not the day) differs from the last one. */
fun rememberIdentity(seen: List<String>, line: String): List<String> =
    if (seen.lastOrNull()?.substringAfter('|') == line.substringAfter('|')) seen else (seen + line).takeLast(30)

/** Whether a gap of [hours] or more separates two messages of the same day. */
fun longGap(older: Int?, newer: Int, hours: Int = 6) = older != null && newer - older >= hours * 3600

/** The code of the hidden chats is kept as its fingerprint, not as written. */
fun codeHash(code: String): String = hex(MessageDigest.getInstance("SHA-256").digest(("tg-hidden:" + code.trim()).toByteArray()))
