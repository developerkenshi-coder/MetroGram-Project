package com.metrowin.metrogram.telegram

import java.time.Instant
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/** How the posts of a channel are shown. */
enum class TgPostView { Chat, Magazine, Titles }

/** The choices of this phone for one channel. Nothing is sent. [capMinutes] is the reading time of a day after which a line says so (0: none). */
data class TgChannelPref(
    val view: TgPostView = TgPostView.Chat,
    /** Posts that say one of these are not drawn (sponsored messages are a list apart and are never touched). */
    val hide: List<String> = emptyList(),
    /** With words here, a post notifies only when it says one of them. */
    val only: List<String> = emptyList(),
    val capMinutes: Int = 0,
    val instant: Boolean = false,
    val videoQueue: Boolean = false,
    /** What the posts said is kept, to show what was changed after. */
    val track: Boolean = false,
    /** Added at the end of what this account publishes here. */
    val signature: String = "",
    /** A reminder comes this many days after the last publication of this account (0: none). */
    val remindDays: Int = 0,
    val blocked: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().put("v", view.ordinal).put("h", JSONArray(hide)).put("o", JSONArray(only)).put("c", capMinutes).put("i", instant)
        .put("q", videoQueue).put("t", track).put("s", signature).put("r", remindDays).put("b", JSONArray(blocked))

    companion object {
        fun fromJson(j: JSONObject) = TgChannelPref(
            TgPostView.entries.getOrElse(j.optInt("v")) { TgPostView.Chat }, j.strings("h"), j.strings("o"), j.optInt("c"), j.optBoolean("i"),
            j.optBoolean("q"), j.optBoolean("t"), j.optString("s"), j.optInt("r"), j.strings("b"),
        )
    }
}

private fun JSONObject.strings(k: String): List<String> = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

/** A post the person saved: a folder, tags, a note and a sentence of it; [expires] is a day since 1970 after which it leaves (0: never). */
data class TgKeptPost(
    val chatId: Long, val messageId: Long, val title: String, val text: String, val date: Int,
    val folder: String = "", val tags: String = "", val note: String = "", val quote: String = "", val expires: Long = 0,
)

data class TgChannelData(
    val prefs: Map<Long, TgChannelPref> = emptyMap(),
    val kept: List<TgKeptPost> = emptyList(),
    /** The channels of the one feed. */
    val feed: Set<Long> = emptySet(),
    val byInterest: Boolean = false,
    /** Seconds each channel was on the screen, in all and on [day]; and the last day it was. */
    val spent: Map<Long, Int> = emptyMap(),
    val day: Long = 0,
    val today: Map<Long, Int> = emptyMap(),
    val lastOpen: Map<Long, Long> = emptyMap(),
    /** Name and photo each channel had the last time. */
    val faces: Map<Long, String> = emptyMap(),
    /** "chat:message" to the texts seen there, oldest first (only for channels that [TgChannelPref.track]). */
    val edits: Map<String, List<String>> = emptyMap(),
    /** The folder new channels go to by themselves (0: none). */
    val autoFolder: Int = 0,
    /** The day the counting began (0: not yet). */
    val since: Long = 0,
) {
    fun pref(chat: Long) = prefs[chat] ?: TgChannelPref()

    fun toJson(): JSONObject = JSONObject().apply {
        put("p", JSONObject().also { o -> prefs.forEach { (k, v) -> o.put(k.toString(), v.toJson()) } })
        put("k", JSONArray().also { a -> kept.forEach { a.put(JSONArray(listOf(it.chatId, it.messageId, it.title, it.text, it.date, it.folder, it.tags, it.note, it.quote, it.expires))) } })
        put("f", JSONArray(feed.toList())); put("bi", byInterest); put("d", day); put("af", autoFolder); put("fs", since)
        fun <T> map(m: Map<Long, T>) = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k.toString(), v) } }
        put("s", map(spent)); put("t", map(today)); put("lo", map(lastOpen)); put("fa", map(faces))
        put("e", JSONObject().also { o -> edits.forEach { (k, v) -> o.put(k, JSONArray(v)) } })
    }

    companion object {
        fun fromJson(j: JSONObject?): TgChannelData {
            if (j == null) return TgChannelData()
            fun <T> map(k: String, f: (JSONObject, String) -> T): Map<Long, T> = j.optJSONObject(k)?.let { o -> o.keys().asSequence().associate { it.toLong() to f(o, it) } }.orEmpty()
            return TgChannelData(
                map("p") { o, k -> TgChannelPref.fromJson(o.getJSONObject(k)) },
                j.optJSONArray("k")?.let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> TgKeptPost(p.getLong(0), p.getLong(1), p.getString(2), p.getString(3), p.getInt(4), p.getString(5), p.getString(6), p.getString(7), p.getString(8), p.getLong(9)) } } }.orEmpty(),
                j.optJSONArray("f")?.let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() }.orEmpty(),
                j.optBoolean("bi"), map("s") { o, k -> o.getInt(k) }, j.optLong("d"), map("t") { o, k -> o.getInt(k) }, map("lo") { o, k -> o.getLong(k) }, map("fa") { o, k -> o.getString(k) },
                j.optJSONObject("e")?.let { o -> o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } } } }.orEmpty(),
                j.optInt("af"), j.optLong("fs"),
            )
        }
    }
}

fun TgLocal.channels(f: (TgChannelData) -> TgChannelData) = update { it.copy(channel = f(it.channel)) }

fun TgLocal.channelPref(chat: Long) = data.value.channel.pref(chat)

fun TgLocal.editChannel(chat: Long, f: (TgChannelPref) -> TgChannelPref) = channels { c ->
    val next = f(c.pref(chat))
    c.copy(prefs = if (next == TgChannelPref()) c.prefs - chat else c.prefs + (chat to next))
}

/** Keeps [p] (in place of an older one of the same post); the expired ones leave. */
fun keep(list: List<TgKeptPost>, p: TgKeptPost, today: Long): List<TgKeptPost> =
    (list.filterNot { it.chatId == p.chatId && it.messageId == p.messageId } + p).filter { it.expires == 0L || it.expires >= today }.takeLast(500)

fun searchKept(list: List<TgKeptPost>, query: String, today: Long): List<TgKeptPost> = list.filter {
    (it.expires == 0L || it.expires >= today) && (query.isBlank() || listOf(it.title, it.text, it.tags, it.note, it.quote, it.folder).any { s -> s.contains(query.trim(), true) })
}.asReversed()

/** [seconds] more on the screen of [chat] on [today]. */
fun TgChannelData.watched(chat: Long, seconds: Int, today: Long): TgChannelData {
    val now = if (day == today) this.today else emptyMap()
    return copy(day = today, today = now + (chat to (now[chat] ?: 0) + seconds), spent = spent + (chat to (spent[chat] ?: 0) + seconds), lastOpen = lastOpen + (chat to today), since = if (since == 0L) today else since)
}

fun TgChannelData.overCap(chat: Long, today: Long): Boolean = pref(chat).capMinutes.let { it > 0 && day == today && (this.today[chat] ?: 0) >= it * 60 }

/** Of [channels], the ones not opened for [days] days (the never opened count only once something was recorded). */
fun rarelyRead(data: TgChannelData, channels: List<Long>, today: Long, days: Int = 30): List<Long> =
    if (data.since == 0L || today - data.since < days) emptyList()
    else channels.filter { today - (data.lastOpen[it] ?: 0L) >= days }

// ---- pure rules of the posts

private val SPACE = Regex("\\s+")

fun wordCount(text: String) = text.split(SPACE).count { it.isNotBlank() }

/** Minutes to read [text] at 200 words a minute, at least 1. */
fun readingMinutes(text: String) = maxOf(1, (wordCount(text) + 199) / 200)

fun postTitle(text: String): String = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(120)

fun postRest(text: String): String = text.trim().substringAfter('\n', "").trim()

private val SENTENCE = Regex("(?<=[.!?…])\\s+|\\n+")
private val LINK = Regex("https?://[^\\s<>\"]+")

fun linksIn(text: String): List<String> = LINK.findAll(text).map { it.value.trimEnd('.', ',', ')', ';', ':') }.distinct().toList()

/** A summary made on the phone: the first sentences and the links. */
fun summaryOf(text: String, sentences: Int = 2): String =
    (text.split(SENTENCE).map { it.trim() }.filter { it.isNotEmpty() }.take(sentences).joinToString(" ") + "\n" + linksIn(text).joinToString("\n")).trim()

fun saysOne(text: String, words: List<String>): Boolean = words.any { it.isNotBlank() && text.contains(it, true) }

/** [bubbles] without the posts that say a hidden word; an album goes as a whole. */
fun shownPosts(bubbles: List<TgBubble>, hide: List<String>): List<TgBubble> =
    if (hide.isEmpty()) bubbles else bubbles.filterNot { b -> saysOne(b.text, hide) || b.parts.any { saysOne(it.text, hide) } }

/** What makes two posts the same one forwarded around: their letters, when there are enough of them. */
fun sameKey(text: String): String? = text.filter { it.isLetterOrDigit() }.lowercase().takeIf { it.length >= 40 }?.take(400)

/** [posts] (newest first) with the copies of an older one taken into it: each with how many copies it had. */
fun <T> withoutCopies(posts: List<T>, text: (T) -> String): List<Pair<T, Int>> {
    val groups = LinkedHashMap<Any, MutableList<T>>()
    posts.forEachIndexed { i, p -> groups.getOrPut(sameKey(text(p)) ?: i) { mutableListOf() }.add(p) }
    return groups.values.map { it.last() to it.size - 1 }
}

/** Posts a week, from the dates of the last ones; 0 with less than two. */
fun perWeek(dates: List<Int>): Double = if (dates.size < 2) 0.0 else (dates.size - 1) * 7 * 86_400.0 / maxOf(3600, dates.max() - dates.min())

/** Edits seen: [before] with the texts of [posts] (key to text) added where they differ from the last one. */
fun noteEdits(before: Map<String, List<String>>, posts: List<Pair<String, String>>): Map<String, List<String>> {
    var out = before
    posts.forEach { (k, t) -> if (t.isNotBlank() && out[k]?.lastOrNull() != t) out = out - k + (k to (out[k].orEmpty() + t).takeLast(5)) }
    return if (out.size > 300) out.entries.toList().takeLast(300).associate { it.key to it.value } else out
}

/** The index of the hour with most views in a graph by hour, or null. */
fun bestIndex(values: List<Float>): Int? = values.indices.maxByOrNull { values[it] }?.takeIf { values[it] > 0 }

/** The last 7 values against the 7 before; null with less than 14. */
fun weekOverWeek(values: List<Float>): Pair<Float, Float>? = if (values.size < 14) null else values.takeLast(7).sum() to values.dropLast(7).takeLast(7).sum()

private fun cell(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else if (s.firstOrNull() in listOf('=', '+', '@')) "'$s" else s

fun csv(rows: List<List<String>>): String = rows.joinToString("\n") { r -> r.joinToString(",", transform = ::cell) } + "\n"

private val TAG = Regex("(?<![\\p{L}\\p{N}_])#[\\p{L}\\p{N}_]{2,}")

fun topTags(texts: List<String>, max: Int = 10): List<String> =
    texts.flatMap { t -> TAG.findAll(t).map { it.value } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(max).map { it.key }

/** The next "[name] #n" of a numbered series seen in [texts]. */
fun nextInSeries(texts: List<String>, name: String): String {
    val re = Regex(Regex.escape(name.trim()) + "\\s*#(\\d{1,6})", RegexOption.IGNORE_CASE)
    val last = texts.flatMap { t -> re.findAll(t).map { it.groupValues[1].toInt() } }.maxOrNull() ?: 0
    return "${name.trim()} #${last + 1}"
}

/** A piece of formatting: where it starts and how long it is. */
data class TgPiece(val offset: Int, val length: Int)

/** [text] with every [old] made [new], and each of [pieces] moved and stretched with it. */
fun replaceWithPieces(text: String, pieces: List<TgPiece>, old: String, new: String): Pair<String, List<TgPiece>> {
    if (old.isEmpty()) return text to pieces
    val hits = generateSequence(text.indexOf(old)) { i -> text.indexOf(old, i + old.length).takeIf { it >= 0 } }.takeWhile { it >= 0 }.toList()
    fun moved(at: Int): Int {
        var shift = 0
        for (h in hits) {
            if (at <= h) break
            if (at < h + old.length) return h + shift + minOf(at - h, new.length)
            shift += new.length - old.length
        }
        return at + shift
    }
    return text.replace(old, new) to pieces.map { p -> moved(p.offset).let { s -> TgPiece(s, moved(p.offset + p.length) - s) } }
}

/** A scheduled time moved by [days] days, at the same hour of the clock. */
fun movedDays(at: Int, days: Int, zone: ZoneId = ZoneId.systemDefault()): Int = Instant.ofEpochSecond(at.toLong()).atZone(zone).plusDays(days.toLong()).toEpochSecond().toInt()

private fun html(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** The words of a post with their styles as HTML, for the clipboard. */
fun htmlOf(text: String, spans: List<TgSpan>): String {
    fun tags(s: TgSpan): Pair<String, String>? = when (s.style) {
        TgStyle.Bold -> "<b>" to "</b>"
        TgStyle.Italic -> "<i>" to "</i>"
        TgStyle.Underline -> "<u>" to "</u>"
        TgStyle.Strike -> "<s>" to "</s>"
        TgStyle.Code, TgStyle.Pre -> "<code>" to "</code>"
        else -> (s.target as? TgTarget.Url)?.let { "<a href=\"${html(it.url)}\">" to "</a>" }
    }
    val cuts = (spans.flatMap { listOf(it.start, it.end) } + 0 + text.length).filter { it in 0..text.length }.distinct().sorted()
    return cuts.zipWithNext().joinToString("") { (a, b) ->
        val here = spans.filter { it.start <= a && it.end >= b }.mapNotNull(::tags)
        here.joinToString("") { it.first } + html(text.substring(a, b)).replace("\n", "<br>") + here.asReversed().joinToString("") { it.second }
    }
}
