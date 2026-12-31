package com.metrowin.metrogram.telegram

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/** What this phone keeps about one member of one group: only the person sees it, nothing is sent. [color] is an accent index (-1: the one of the app). */
data class TgPeer(val muted: Boolean = false, val marked: Boolean = false, val color: Int = -1, val nick: String = "", val warns: Int = 0, val banReason: String = "") {
    val plain get() = !muted && !marked && color < 0 && nick.isBlank() && warns == 0 && banReason.isBlank()
}

/** The choices of this phone for one group. Times are minutes from midnight; -1 is "not set". */
data class TgGroupPref(
    val peers: Map<Long, TgPeer> = emptyMap(),
    val hiddenPins: Set<Long> = emptySet(),
    val hideService: Boolean = false,
    val joinsSeparate: Boolean = false,
    val hideSuspicious: Boolean = false,
    /** Named sets of people to mention at once: name to the text that mentions them. */
    val squads: Map<String, String> = emptyMap(),
    val rota: List<String> = emptyList(),
    val rotaAt: Int = 0,
    val rulesSeen: Boolean = false,
    val adminMentionsOnly: Boolean = false,
    val minUnread: Int = 0,
    val quietFrom: Int = -1,
    val quietTo: Int = -1,
    val noJoinPoll: Boolean = false,
    val digest: Boolean = false,
    val confirmBig: Boolean = false,
    val autoAccent: Boolean = false,
    /** 0 as the app, else [TgAuto] ordinal + 1. */
    val auto: Int = 0,
    val voiceSpeed: Float = 0f,
) {
    fun peer(user: Long) = peers[user] ?: TgPeer()
    fun with(user: Long, p: TgPeer) = copy(peers = if (p.plain) peers - user else peers + (user to p))
    val mutedIds get() = peers.filterValues { it.muted }.keys

    fun toJson(): JSONObject = JSONObject().apply {
        put("p", JSONObject().also { o -> peers.forEach { (k, v) -> o.put(k.toString(), JSONArray(listOf(v.muted, v.marked, v.color, v.nick, v.warns, v.banReason))) } })
        put("hp", JSONArray(hiddenPins.toList())); put("hs", hideService); put("js", joinsSeparate); put("sus", hideSuspicious)
        put("sq", JSONObject().also { o -> squads.forEach { (k, v) -> o.put(k, v) } })
        put("rota", JSONArray(rota)); put("ra", rotaAt); put("rs", rulesSeen); put("am", adminMentionsOnly); put("mu", minUnread)
        put("qf", quietFrom); put("qt", quietTo); put("nj", noJoinPoll); put("dg", digest); put("cb", confirmBig); put("aa", autoAccent)
        put("au", auto); put("vs", voiceSpeed.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject): TgGroupPref = TgGroupPref(
            peers = o.optJSONObject("p")?.let { p -> p.keys().asSequence().associate { k -> val a = p.getJSONArray(k); k.toLong() to TgPeer(a.getBoolean(0), a.getBoolean(1), a.getInt(2), a.getString(3), a.getInt(4), a.getString(5)) } }.orEmpty(),
            hiddenPins = o.optJSONArray("hp")?.let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() }.orEmpty(),
            hideService = o.optBoolean("hs"), joinsSeparate = o.optBoolean("js"), hideSuspicious = o.optBoolean("sus"),
            squads = o.optJSONObject("sq")?.let { s -> s.keys().asSequence().associateWith { s.getString(it) } }.orEmpty(),
            rota = o.optJSONArray("rota")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
            rotaAt = o.optInt("ra"), rulesSeen = o.optBoolean("rs"), adminMentionsOnly = o.optBoolean("am"), minUnread = o.optInt("mu"),
            quietFrom = o.optInt("qf", -1), quietTo = o.optInt("qt", -1), noJoinPoll = o.optBoolean("nj"), digest = o.optBoolean("dg"),
            confirmBig = o.optBoolean("cb"), autoAccent = o.optBoolean("aa"), auto = o.optInt("au"), voiceSpeed = o.optDouble("vs", 0.0).toFloat(),
        )
    }
}

fun TgLocal.groupPref(chat: Long): TgGroupPref = data.value.groups[chat] ?: TgGroupPref()

fun TgLocal.editGroup(chat: Long, f: (TgGroupPref) -> TgGroupPref) = update { d ->
    val next = f(d.groups[chat] ?: TgGroupPref())
    d.copy(groups = if (next == TgGroupPref()) d.groups - chat else d.groups + (chat to next))
}

/** Which messages of a group are shown. */
enum class TgOnly { All, Admins, Replies, Media }

fun onlyOf(bubbles: List<TgBubble>, only: TgOnly, admins: Set<Long>): List<TgBubble> {
    if (only == TgOnly.All) return bubbles
    val mine = if (only == TgOnly.Replies) bubbles.flatMap { b -> if (b.outgoing) listOf(b.id) + b.parts.map { it.id } else emptyList() }.toSet() else emptySet()
    return bubbles.filter { b ->
        when (only) {
            TgOnly.Admins -> b.senderId in admins
            TgOnly.Replies -> !b.outgoing && (b.mentioned || b.reply?.id in mine)
            else -> b.media != null || b.parts.isNotEmpty() || b.link != null || b.spans.any { it.style == TgStyle.Link } || "://" in b.text
        }
    }
}

/** Runs of notices of people coming and going become one line each (the newest id and date are kept). */
fun mergeJoins(bubbles: List<TgBubble>): List<TgBubble> {
    val out = ArrayList<TgBubble>(bubbles.size)
    for (b in bubbles) {
        val last = out.lastOrNull()
        if (b.join && last?.join == true) out[out.lastIndex] = b.copy(text = last.text + " · " + b.text) else out += b
    }
    return out
}

/** The bubbles as the choices of [p] want them: without the notices if asked, the joins in one line. */
fun shownBubbles(bubbles: List<TgBubble>, p: TgGroupPref, only: TgOnly, admins: Set<Long>): List<TgBubble> {
    var out = onlyOf(bubbles, only, admins)
    if (p.hideService) out = out.filter { it.kind != TgKind.Service }
    else if (!p.joinsSeparate) out = mergeJoins(out)
    return out
}

private fun letters(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFKD)
    .map { c -> LOOKALIKE[c] ?: c }.filter { it.isLetterOrDigit() }.joinToString("")

// Letters of other alphabets and digits that read as Latin ones.
private val LOOKALIKE = mapOf('а' to 'a', 'е' to 'e', 'о' to 'o', 'р' to 'p', 'с' to 'c', 'х' to 'x', 'у' to 'y', 'і' to 'i', '0' to 'o', '1' to 'l', '3' to 'e', '5' to 's')

private fun distance(a: String, b: String): Int {
    var row = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val next = IntArray(b.length + 1).also { it[0] = i }
        for (j in 1..b.length) next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        row = next
    }
    return row[b.length]
}

/** The admin whose name [name] imitates (the same or one letter apart once look-alike letters are folded), or null. Short names are left alone. */
fun imitates(name: String, admins: List<String>): String? {
    val n = letters(name)
    if (n.length < 4) return null
    return admins.firstOrNull { a -> val m = letters(a); m.length >= 4 && kotlin.math.abs(m.length - n.length) <= 1 && distance(n, m) <= if (m.length >= 6) 1 else 0 }
}

/** The hour of the day (0..23) with the most messages; null when there are none. */
fun busiestHour(dates: List<Int>, zone: ZoneId = ZoneId.systemDefault()): Int? =
    dates.groupingBy { Instant.ofEpochSecond(it.toLong()).atZone(zone).hour }.eachCount().maxByOrNull { it.value }?.key

/** Whether [minute] of the day is inside the hours from..to (they may pass midnight); false when not set. */
fun inHours(from: Int, to: Int, minute: Int): Boolean =
    from >= 0 && to >= 0 && from != to && if (from < to) minute in from until to else minute >= from || minute < to

/** Who owes what after splitting the amounts in equal parts: [paid] is who to cents; positive is owed to that person. */
fun splitExpenses(paid: List<Pair<String, Long>>): List<Pair<String, Long>> {
    val by = LinkedHashMap<String, Long>()
    paid.forEach { (who, c) -> by[who] = (by[who] ?: 0) + c }
    if (by.isEmpty()) return emptyList()
    val total = by.values.sum()
    val share = total / by.size
    var rest = total - share * by.size
    return by.map { (who, c) -> val mine = share + if (rest > 0) 1 else 0; if (rest > 0) rest--; who to c - mine }
}

private val MONEY = Regex("(?<![\\d.,])(\\d{1,6}(?:[.,]\\d{1,2})?)\\s*(?:€|eur\\b|\\$|£)|(?:€|\\$|£)\\s*(\\d{1,6}(?:[.,]\\d{1,2})?)", RegexOption.IGNORE_CASE)

/** The amounts written with a currency in [text], in cents. */
fun amountsIn(text: String): Long = MONEY.findAll(text).sumOf { m -> cents(m.groupValues[1].ifEmpty { m.groupValues[2] }) }

/** The picked messages as text, one line for each with who wrote it and when. */
fun transcript(bubbles: List<TgBubble>, me: String, time: (Int) -> String): String =
    bubbles.joinToString("\n") { b -> "[${time(b.date)}] ${if (b.outgoing) me else b.sender ?: me}: ${b.text.ifBlank { "📎" }}" }

/** Whether a message calls everybody: an "@all" word, or five people or more. */
fun callsEveryone(text: String): Boolean =
    Regex("(?i)(^|\\s)@(all|everyone|tutti|channel|here)\\b").containsMatchIn(text) ||
        Regex("(?<![\\w.])@\\w{4,}|tg://user\\?id=\\d+").findAll(text).map { it.value.lowercase() }.distinct().count() >= 5

private val DAY = Regex("(?<![\\d/])([0-3]?\\d)/([01]?\\d)(?:/(\\d{4}|\\d{2}))?(?![\\d/])")
private val HOUR = Regex("(?<![\\d.,:])([01]?\\d|2[0-3])[.:]([0-5]\\d)(?![\\d.,:])|(?i)\\b(?:alle|at|um|à|às|a las)\\s+([01]?\\d|2[0-3])\\b(?![.:]\\d)")
private val TOMORROW = Regex("(?i)\\b(domani|tomorrow|morgen|demain|mañana|amanhã)\\b")

/** The day and hour a message names, counted from when it was written ([sent]); null when it names neither. A day with no hour is at noon; an hour already gone is of the next day. */
fun eventTime(text: String, sent: LocalDateTime): LocalDateTime? {
    val d = DAY.find(text)
    val h = HOUR.find(text)
    val tomorrow = TOMORROW.containsMatchIn(text)
    if (d == null && h == null && !tomorrow) return null
    var day = d?.let {
        val y = it.groupValues[3].toIntOrNull()?.let { n -> if (n < 100) 2000 + n else n }
        val at = runCatching { LocalDate.of(y ?: sent.year, it.groupValues[2].toInt(), it.groupValues[1].toInt()) }.getOrNull() ?: return null
        if (y == null && at < sent.toLocalDate()) at.plusYears(1) else at
    } ?: sent.toLocalDate().plusDays(if (tomorrow) 1 else 0)
    val hour = h?.let { it.groupValues[1].ifEmpty { it.groupValues[3] }.toInt() } ?: 12
    val minute = h?.groupValues?.get(2)?.toIntOrNull() ?: 0
    if (d == null && !tomorrow && h != null && day.atTime(hour, minute) < sent) day = day.plusDays(1)
    return day.atTime(hour, minute)
}

/** What a new message of a group does to the phone, by the choices of this group: false keeps it silent and out of sight. */
fun groupNotifies(p: TgGroupPref, minute: Int, unread: Int, mentionsMe: Boolean, fromAdmin: Boolean, fromMuted: Boolean, joinOrPoll: Boolean): Boolean = when {
    fromMuted -> false
    p.adminMentionsOnly && !(mentionsMe && fromAdmin) -> false
    p.noJoinPoll && joinOrPoll -> false
    p.digest -> false
    p.minUnread > 1 && unread < p.minUnread && !mentionsMe -> false
    inHours(p.quietFrom, p.quietTo, minute) -> false
    else -> true
}

/** The history of a group put into drawers: polls, lists of tasks, places, contacts, links by site and files by extension. */
data class TgCollected(
    val polls: List<TgBubble> = emptyList(), val tasks: List<TgBubble> = emptyList(), val places: List<TgBubble> = emptyList(), val contacts: List<TgBubble> = emptyList(),
    val links: Map<String, List<TgBubble>> = emptyMap(), val files: Map<String, List<TgBubble>> = emptyMap(),
)

private val URL = Regex("https?://[^\\s<>\"]+")

fun collect(all: List<TgBubble>): TgCollected {
    val flat = all.flatMap { it.parts.ifEmpty { listOf(it) } }
    fun hosts(b: TgBubble) = (URL.findAll(b.text).map { it.value }.toList() + b.spans.mapNotNull { (it.target as? TgTarget.Url)?.url } + listOfNotNull(b.link?.url))
        .mapNotNull { u -> runCatching { java.net.URI(u.trimEnd('.', ',', ')')).host?.removePrefix("www.") }.getOrNull() }.distinct()
    val links = LinkedHashMap<String, MutableList<TgBubble>>()
    flat.forEach { b -> hosts(b).forEach { links.getOrPut(it) { ArrayList() }.add(b) } }
    return TgCollected(
        polls = flat.filter { (it.media as? TgMedia.Poll)?.closed == false },
        tasks = flat.filter { it.media is TgMedia.Checklist },
        places = flat.filter { it.media is TgMedia.Place },
        contacts = flat.filter { it.kind == TgKind.Contact },
        links = links,
        files = flat.filter { it.media is TgMedia.Doc }.groupBy { (it.media as TgMedia.Doc).name.substringAfterLast('.', "?").lowercase() },
    )
}

/** Messages of others with the most reactions in the last [days], best first. */
fun mostReacted(all: List<TgBubble>, now: Int, days: Int = 7): List<TgBubble> =
    all.filter { it.date >= now - days * 86_400 && it.reactions.isNotEmpty() }.sortedByDescending { b -> b.reactions.sumOf { it.count } }.take(5)

/** Who received how many reactions, best first. */
fun reactionRanking(all: List<TgBubble>, me: String): List<Pair<String, Int>> =
    all.filter { it.reactions.isNotEmpty() && it.kind != TgKind.Service }.groupBy { if (it.outgoing) me else it.sender.orEmpty() }
        .map { (who, l) -> who to l.sumOf { b -> b.reactions.sumOf { it.count } } }.filter { it.first.isNotBlank() }.sortedByDescending { it.second }.take(10)
