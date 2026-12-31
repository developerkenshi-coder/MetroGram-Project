package com.metrowin.metrogram.telegram

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.drinkless.tdlib.TdApi

/** The signs that style a text while it is typed (the ones Telegram Desktop takes as well): the box keeps the signs, the message sent has the styles. */
enum class TgMarker(val token: String) { Bold("**"), Italic("__"), Underline("++"), Strike("~~"), Mono("`"), Spoiler("||") }

/** A text with the selection (or the caret, when [start] equals [end]) after an edit. */
data class TgEdit(val text: String, val start: Int, val end: Int)

/** A quoted part of a message: [text] is exactly what stands at [position] (UTF-16 units) in the words of the message, which Telegram checks. */
data class TgQuote(val text: String, val position: Int)

/** How the preview of a link goes with the message: as it comes, none, above the text, small, or large. */
enum class TgLinkOpt { Normal, Off, Above, Small, Large }

object TgMarks {
    private const val ESCAPABLE = "\\*_+~|`[]>"
    private val INLINE = listOf(TgMarker.Bold, TgMarker.Italic, TgMarker.Underline, TgMarker.Strike, TgMarker.Spoiler)

    private class Ent(val start: Int, val end: Int, val type: TdApi.TextEntityType)

    /** The address a `[word](address)` may carry: a web, mail or phone address, or `tg://user?id=` for a person. */
    private fun linkType(url: String): TdApi.TextEntityType? {
        if (url.startsWith("tg://user?id=")) return url.removePrefix("tg://user?id=").toLongOrNull()?.let { TdApi.TextEntityTypeMentionName(it) }
        // A custom emoji of Premium, written as the bots of Telegram do.
        if (url.startsWith("tg://emoji?id=")) return url.removePrefix("tg://emoji?id=").toLongOrNull()?.let { TdApi.TextEntityTypeCustomEmoji(it) }
        val s = safeUrl(url)
        return if (s != null && ':' in url) TdApi.TextEntityTypeTextUrl(s) else null
    }

    /** What the box says as the words and the styles of a message: signs that are not closed, or that hold nothing, stay as typed; `\` before a sign keeps it as a letter. */
    fun parse(src: String): TdApi.FormattedText {
        val n = src.length
        val gone = BooleanArray(n)
        val verbatim = BooleanArray(n)
        val escaped = BooleanArray(n)
        val ents = ArrayList<Ent>()
        var i = 0
        while (i < n) {
            if (src[i] == '\\' && i + 1 < n && src[i + 1] in ESCAPABLE) { gone[i] = true; escaped[i + 1] = true; i += 2 } else i++
        }
        fun free(p: Int) = !gone[p] && !verbatim[p] && !escaped[p]
        fun crosses(a: Int, b: Int) = ents.any { (a < it.start && it.start < b && b < it.end) || (it.start < a && a < it.end && it.end < b) }
        // Code and pre: nothing inside is read as a sign.
        i = 0
        while (i < n) {
            if (!free(i) || src[i] != '`') { i++; continue }
            if (src.startsWith("```", i) && free(i + 1) && free(i + 2)) {
                val j = src.indexOf("```", i + 3)
                if (j > i + 3 && src.substring(i + 3, j).isNotBlank()) {
                    for (k in i until i + 3) gone[k] = true
                    for (k in j until j + 3) gone[k] = true
                    for (k in i + 3 until j) verbatim[k] = true
                    ents += Ent(i + 3, j, TdApi.TextEntityTypePre())
                    i = j + 3
                    continue
                }
            }
            var j = i + 1
            while (j < n && src[j] != '`' && src[j] != '\n') j++
            if (j < n && src[j] == '`' && j > i + 1 && !escaped[j]) {
                gone[i] = true; gone[j] = true
                for (k in i + 1 until j) verbatim[k] = true
                ents += Ent(i + 1, j, TdApi.TextEntityTypeCode())
                i = j + 1
            } else i++
        }
        // Links: [words](address).
        i = 0
        while (i < n) {
            if (free(i) && src[i] == '[') {
                val close = src.indexOf("](", i + 1)
                val end = if (close > i + 1) src.indexOf(')', close + 2) else -1
                if (end > close + 2 && (i + 1 until close).all { !verbatim[it] && src[it] != '\n' }) {
                    val type = linkType(src.substring(close + 2, end))
                    if (type != null) {
                        gone[i] = true
                        for (k in close..end) gone[k] = true
                        ents += Ent(i + 1, close, type)
                        i = end + 1
                        continue
                    }
                }
            }
            i++
        }
        // The signs that open and close: the first with the second, the third with the fourth. A pair with nothing in it, or with a space against a sign, is not a pair.
        for (m in INLINE) {
            val t = m.token
            val at = ArrayList<Int>()
            i = 0
            while (i < n - 1) { if (src.startsWith(t, i) && free(i) && free(i + 1)) { at += i; i += 2 } else i++ }
            var k = 0
            while (k < at.size - 1) {
                val o = at[k]
                val c = at[k + 1]
                val inner = src.substring(o + 2, c)
                if (inner.isNotEmpty() && !inner.first().isWhitespace() && !inner.last().isWhitespace() && !crosses(o + 2, c)) {
                    for (p in o until o + 2) gone[p] = true
                    for (p in c until c + 2) gone[p] = true
                    ents += Ent(o + 2, c, when (m) {
                        TgMarker.Bold -> TdApi.TextEntityTypeBold(); TgMarker.Italic -> TdApi.TextEntityTypeItalic(); TgMarker.Underline -> TdApi.TextEntityTypeUnderline()
                        TgMarker.Strike -> TdApi.TextEntityTypeStrikethrough(); else -> TdApi.TextEntityTypeSpoiler()
                    })
                    k += 2
                } else k++
            }
        }
        // Quote: lines that start with "> ", together.
        var ls = 0
        var qStart = -1
        var qEnd = -1
        fun closeQuote() { if (qStart >= 0) ents += Ent(qStart, qEnd, TdApi.TextEntityTypeBlockQuote()); qStart = -1 }
        while (ls <= n) {
            val le = src.indexOf('\n', ls).let { if (it < 0) n else it }
            if (le - ls >= 2 && src[ls] == '>' && src[ls + 1] == ' ' && free(ls) && !verbatim[ls + 1]) {
                gone[ls] = true; gone[ls + 1] = true
                if (qStart < 0) qStart = ls + 2
                qEnd = le
            } else closeQuote()
            ls = le + 1
        }
        closeQuote()
        val at = IntArray(n + 1)
        val out = StringBuilder()
        for (p in 0 until n) { at[p] = out.length; if (!gone[p]) out.append(src[p]) }
        at[n] = out.length
        val entities = ents.mapNotNull { e ->
            val s = at[e.start]
            val f = at[e.end]
            if (f > s) TdApi.TextEntity(s, f - s, e.type) else null
        }.sortedWith(compareBy<TdApi.TextEntity> { it.offset }.thenByDescending { it.length })
        return TdApi.FormattedText(out.toString(), entities.toTypedArray())
    }

    /** The reverse of [parse]: the words and styles of a message as the box would hold them, so that editing a message keeps what it looked like. */
    fun toMarks(text: String, spans: List<TgSpan>): String {
        val used = spans.filter { s ->
            s.start in 0 until s.end && s.end <= text.length && when (s.style) {
                // A plain address is its own text: nothing to write around it.
                TgStyle.Link -> s.target.let { t -> t is TgTarget.User || (t is TgTarget.Url && text.substring(s.start, s.end) != t.url && "mailto:" + text.substring(s.start, s.end) != t.url) }
                else -> true
            }
        }
        val b = StringBuilder()
        for (p in 0..text.length) {
            used.filter { it.end == p && it.style != TgStyle.Quote }.sortedByDescending { it.start }.forEach { b.append(closeOf(it)) }
            if (p == text.length) break
            if (used.any { it.style == TgStyle.Quote && p >= it.start && p < it.end } && (p == 0 || text[p - 1] == '\n' || used.any { it.style == TgStyle.Quote && it.start == p })) b.append("> ")
            used.filter { it.start == p && it.style != TgStyle.Quote }.sortedByDescending { it.end }.forEach { b.append(openOf(it)) }
            b.append(escapeAt(text, p))
        }
        return b.toString()
    }

    private fun openOf(s: TgSpan) = when (s.style) {
        TgStyle.Bold -> "**"; TgStyle.Italic -> "__"; TgStyle.Underline -> "++"; TgStyle.Strike -> "~~"; TgStyle.Code -> "`"; TgStyle.Pre -> "```"
        TgStyle.Spoiler -> "||"; TgStyle.Link -> "["; TgStyle.Quote -> ""; TgStyle.Emoji -> if (s.target is TgTarget.Emoji) "[" else ""
    }

    private fun closeOf(s: TgSpan) = when (s.style) {
        TgStyle.Emoji -> (s.target as? TgTarget.Emoji)?.let { "](tg://emoji?id=${it.id})" }.orEmpty()
        TgStyle.Link -> "](" + when (val t = s.target) { is TgTarget.User -> "tg://user?id=${t.id}"; is TgTarget.Url -> t.url; else -> "" } + ")"
        else -> openOf(s)
    }

    /** The letter at [p] as the box holds it: with a backslash when it is a sign that would be read as one. */
    private fun escapeAt(text: String, p: Int): String {
        val c = text[p]
        val before = p > 0 && text[p - 1] == c
        val after = p + 1 < text.length && text[p + 1] == c
        return when {
            c == '\\' || c == '`' || c == '[' -> "\\$c"
            c in "*_+~|" && (before || after) -> "\\$c"
            c == '>' && (p == 0 || text[p - 1] == '\n') -> "\\$c"
            else -> c.toString()
        }
    }

    // ---- the buttons over the box

    /** [m] put around the selection; again on a selection that has it takes it off; with no selection the pair is put in and the caret goes between. */
    fun wrap(text: String, start: Int, end: Int, m: TgMarker): TgEdit {
        val a = minOf(start, end).coerceIn(0, text.length)
        val z = maxOf(start, end).coerceIn(0, text.length)
        val t = m.token
        if (a >= t.length && text.startsWith(t, a - t.length) && text.startsWith(t, z)) return TgEdit(text.removeRange(z, z + t.length).removeRange(a - t.length, a), a - t.length, z - t.length)
        return TgEdit(text.substring(0, a) + t + text.substring(a, z) + t + text.substring(z), a + t.length, z + t.length)
    }

    /** "> " before each line of the selection (the line of the caret with none); taken off when every line has it. */
    fun quote(text: String, start: Int, end: Int): TgEdit {
        val a = minOf(start, end).coerceIn(0, text.length)
        val z = maxOf(start, end).coerceIn(0, text.length)
        val from = text.lastIndexOf('\n', a - 1).let { if (it < 0) 0 else it + 1 }
        val to = text.indexOf('\n', z).let { if (it < 0) text.length else it }
        val lines = text.substring(from, to).split('\n')
        val all = lines.all { it.startsWith("> ") }
        val changed = lines.joinToString("\n") { if (all) it.removePrefix("> ") else "> $it" }
        val delta = changed.length - (to - from)
        return TgEdit(text.substring(0, from) + changed + text.substring(to), if (all) maxOf(from, a - 2) else a + 2, z + delta)
    }

    /** `[selection](https://)` with the address selected, ready to be typed over. */
    fun link(text: String, start: Int, end: Int): TgEdit {
        val a = minOf(start, end).coerceIn(0, text.length)
        val z = maxOf(start, end).coerceIn(0, text.length)
        val words = text.substring(a, z)
        val out = text.substring(0, a) + "[" + words + "](https://)" + text.substring(z)
        val urlStart = a + 1 + words.length + 2
        return TgEdit(out, urlStart, urlStart + "https://".length)
    }

    /** True when [text] has an address in it (the preview of a link only matters then). */
    fun hasLink(text: String) = Regex("""(?i)\b(https?://|www\.)\S+""").containsMatchIn(text)

    /** The quote that the selection [start]..[end] of the words [text] makes, or null when it is empty or too long. */
    fun quoteOf(text: String, start: Int, end: Int): TgQuote? {
        val a = minOf(start, end).coerceIn(0, text.length)
        val z = maxOf(start, end).coerceIn(0, text.length)
        val part = text.substring(a, z)
        return if (part.isBlank() || part.length > 1024) null else TgQuote(part, a)
    }
}

/** What the person is typing at the caret: a name (`@`), a hashtag (`#`), a command (`/`) or an emoji by its name (`:`). [from] is where the sign stands. */
data class TgTrigger(val kind: Kind, val query: String, val from: Int) {
    enum class Kind { Mention, Hashtag, Command, Emoji }
}

object TgComplete {
    private fun word(c: Char) = c.isLetterOrDigit() || c == '_'

    /** The word under the caret that asks for suggestions, or null. A sign counts at the start of the text or of a word; `/` only at the start of a line; `:` after two letters. */
    fun trigger(text: String, caret: Int): TgTrigger? {
        val at = caret.coerceIn(0, text.length)
        var i = at
        while (i > 0 && (word(text[i - 1]) || (text.getOrNull(i - 1) == '+' || text.getOrNull(i - 1) == '-') && text.getOrNull(i - 2)?.isLetterOrDigit() != null)) i--
        val sign = text.getOrNull(i - 1) ?: return null
        val from = i - 1
        val startsWord = from == 0 || text[from - 1].isWhitespace()
        if (!startsWord) return null
        val q = text.substring(i, at)
        return when (sign) {
            '@' -> TgTrigger(TgTrigger.Kind.Mention, q, from)
            '#' -> TgTrigger(TgTrigger.Kind.Hashtag, q, from)
            '/' -> if (from == 0 || text[from - 1] == '\n') TgTrigger(TgTrigger.Kind.Command, q, from) else null
            ':' -> if (q.length >= 2 && q.all { word(it) || it == '+' || it == '-' }) TgTrigger(TgTrigger.Kind.Emoji, q, from) else null
            else -> null
        }
    }

    /** The text with the word under the caret replaced by [with] (a space follows names, tags and commands). */
    fun apply(text: String, t: TgTrigger, caret: Int, with: String): TgEdit {
        val tail = if (t.kind == TgTrigger.Kind.Emoji) "" else " "
        val rest = text.substring(caret.coerceIn(0, text.length)).let { if (tail.isNotEmpty() && it.startsWith(" ")) it.drop(1) else it }
        val head = text.substring(0, t.from) + with + tail
        return TgEdit(head + rest, head.length, head.length)
    }
}

/** The emoji that the names after a colon ask for: a small table kept here, so that nothing is asked of a server for it. */
object TgEmoji {
    private val table: List<Pair<String, String>> = (
        "smile 😄|grin 😁|joy 😂|laugh 😆|wink 😉|blush 😊|heart_eyes 😍|kiss 😘|thinking 🤔|cool 😎|cry 😢|sob 😭|angry 😠|scream 😱|sleepy 😴|sweat 😅|" +
            "thumbsup 👍|thumbsdown 👎|clap 👏|pray 🙏|wave 👋|ok 👌|muscle 💪|fist 👊|peace ✌|point_up ☝|eyes 👀|brain 🧠|" +
            "heart ❤|broken_heart 💔|blue_heart 💙|green_heart 💚|yellow_heart 💛|purple_heart 💜|fire 🔥|star ⭐|sparkles ✨|zap ⚡|boom 💥|100 💯|tada 🎉|party 🥳|gift 🎁|birthday 🎂|" +
            "sun ☀|moon 🌙|cloud ☁|rain 🌧|snow ❄|rainbow 🌈|tree 🌳|flower 🌸|rose 🌹|" +
            "dog 🐶|cat 🐱|mouse 🐭|rabbit 🐰|bear 🐻|panda 🐼|lion 🦁|pig 🐷|frog 🐸|monkey 🐵|chicken 🐔|penguin 🐧|bird 🐦|fish 🐟|whale 🐳|butterfly 🦋|" +
            "pizza 🍕|burger 🍔|fries 🍟|coffee ☕|beer 🍺|wine 🍷|cake 🍰|apple 🍎|banana 🍌|cherry 🍒|bread 🍞|cheese 🧀|" +
            "car 🚗|bus 🚌|train 🚆|plane ✈|rocket 🚀|bike 🚲|ship 🚢|house 🏠|" +
            "phone 📱|computer 💻|camera 📷|tv 📺|bulb 💡|book 📖|pencil ✏|mail ✉|lock 🔒|key 🔑|bell 🔔|clock ⏰|money 💰|check ✅|x ❌|warning ⚠|question ❓|" +
            "soccer ⚽|basketball 🏀|trophy 🏆|music 🎵|guitar 🎸|game 🎮|" +
            "ghost 👻|skull 💀|poop 💩|robot 🤖|alien 👽|angel 😇|devil 😈|" +
            "flag_it 🇮🇹|flag_de 🇩🇪|flag_es 🇪🇸|flag_fr 🇫🇷|flag_pt 🇵🇹|flag_gb 🇬🇧|flag_us 🇺🇸"
        ).split('|').map { it.substringBefore(' ') to it.substringAfter(' ') }

    /** The emoji whose name starts with, or else holds, [query] (case does not matter), at most [limit]. */
    fun search(query: String, limit: Int = 8): List<Pair<String, String>> {
        val q = query.lowercase()
        if (q.isEmpty()) return emptyList()
        return (table.filter { it.first.startsWith(q) } + table.filter { it.first.contains(q) && !it.first.startsWith(q) }).take(limit)
    }
}

/** What sending later can be: the time must be at least 15 seconds ahead and no more than a year (Telegram's own limits are 10 seconds and 367 days). */
object TgWhen {
    const val MIN_SECONDS = 15
    const val MAX_DAYS = 366

    fun valid(at: Long, now: Long) = at >= now + MIN_SECONDS && at <= now + MAX_DAYS * 86_400L

    /** Tomorrow's [hour] o'clock in [zone], as seconds since 1970 (the quick choice "tomorrow morning"). */
    fun tomorrowAt(now: Long, hour: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
        ZonedDateTime.ofInstant(Instant.ofEpochSecond(now), zone).plusDays(1).withHour(hour).withMinute(0).withSecond(0).withNano(0).toEpochSecond()

    /** [at] moved by whole [days], [hours] and [minutes] in the calendar of [zone] (so that a change of summer time keeps the hour on the clock). */
    fun shift(at: Long, days: Int = 0, hours: Int = 0, minutes: Int = 0, zone: ZoneId = ZoneId.systemDefault()): Long =
        ZonedDateTime.ofInstant(Instant.ofEpochSecond(at), zone).plusDays(days.toLong()).plusHours(hours.toLong()).plusMinutes(minutes.toLong()).toEpochSecond()
}

/** A phrase kept to be sent again, with places that are filled when it is used: `{nome}` / `{name}` the first name of the chat, `{data}` / `{date}`, `{ora}` / `{time}`. */
data class TgTemplate(val id: Long, val text: String) {
    val title: String get() = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(40)
}

object TgTemplates {
    private val NAME = setOf("nome", "name", "nombre", "nom")
    private val DATE = setOf("data", "date", "fecha", "datum")
    private val TIME = setOf("ora", "time", "hora", "heure", "zeit", "uhrzeit")

    /** [text] with the places filled; a place that is not known stays as it was written. [name] is whatever stands for the other side (a person's first name, a group's title). */
    fun fill(text: String, name: String, date: String, time: String): String =
        Regex("""\{([A-Za-z]+)}""").replace(text) { m ->
            when (m.groupValues[1].lowercase()) {
                in NAME -> name.ifBlank { m.value }
                in DATE -> date
                in TIME -> time
                else -> m.value
            }
        }

    /** The first name of a title ("Ada Lovelace" is "Ada"); a group's title stays whole only when it has one word. */
    fun firstName(title: String) = title.trim().substringBefore(' ')
}
