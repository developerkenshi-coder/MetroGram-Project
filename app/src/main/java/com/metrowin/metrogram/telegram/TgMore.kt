package com.metrowin.metrogram.telegram

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject

/** A piece of a chat put on the desk ([board] empty), in a thread ([board] is its name), or as a debt ([cents] not 0: positive is owed to me). */
data class TgPin(val chatId: Long, val messageId: Long, val board: String, val title: String, val text: String, val date: Int, val cents: Long = 0)

/** The list of chats as it was on one day (epoch day) the app was opened. */
data class TgSnap(val day: Long, val chats: List<Pair<Long, String>>)

/** What this phone keeps for the small tools of its own; it lives inside [TgLocalData], so it is sealed and wiped with it. */
data class TgMoreData(
    val pins: List<TgPin> = emptyList(),
    /** Bookmarks of voice messages ("chat:message" to places in thousandths of the length). */
    val marks: Map<String, List<Int>> = emptyMap(),
    /** The offset from UTC of the other person, in minutes. */
    val zones: Map<Long, Int> = emptyMap(),
    /** Minutes a day each chat may take, and the seconds it took on [day]. */
    val budget: Map<Long, Int> = emptyMap(),
    val used: Map<Long, Int> = emptyMap(),
    val day: Long = 0,
    /** When a walkie-talkie turns itself off (milliseconds since 1970). */
    val walkieUntil: Map<Long, Long> = emptyMap(),
    val snaps: List<TgSnap> = emptyList(),
    val tiles: TgTileLayout = TgTileLayout(),
    /** Chats set aside from "waiting for me": the date of the last message seen then, so a newer one brings the chat back. */
    val done: Map<Long, Int> = emptyMap(),
) {
    fun spent(chat: Long, today: Long) = if (day == today) used[chat] ?: 0 else 0
    fun over(chat: Long, today: Long) = budget[chat]?.let { spent(chat, today) >= it * 60 } == true

    fun toJson(): JSONObject = JSONObject().apply {
        put("pins", JSONArray().also { a -> pins.forEach { a.put(JSONArray(listOf(it.chatId, it.messageId, it.board, it.title, it.text, it.date, it.cents))) } })
        put("marks", JSONObject().also { o -> marks.forEach { (k, v) -> o.put(k, JSONArray(v)) } })
        fun map(m: Map<Long, Number>) = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k.toString(), v) } }
        put("zones", map(zones)); put("budget", map(budget)); put("used", map(used)); put("day", day); put("walkieUntil", map(walkieUntil))
        put("tiles", tiles.toJson()); put("done", map(done))
        put("snaps", JSONArray().also { a -> snaps.forEach { s -> a.put(JSONObject().put("d", s.day).put("c", JSONArray().also { c -> s.chats.forEach { c.put(JSONArray(listOf(it.first, it.second))) } })) } })
    }

    companion object {
        fun fromJson(j: JSONObject?): TgMoreData {
            if (j == null) return TgMoreData()
            fun JSONArray?.arrays() = if (this == null) emptyList() else (0 until length()).map { getJSONArray(it) }
            fun <T> map(name: String, f: (JSONObject, String) -> T) = j.optJSONObject(name)?.let { o -> o.keys().asSequence().associate { it to f(o, it) } }.orEmpty()
            fun <T> byId(name: String, f: (JSONObject, String) -> T) = map(name, f).mapKeys { it.key.toLong() }
            val snaps = j.optJSONArray("snaps")
            return TgMoreData(
                pins = j.optJSONArray("pins").arrays().map { TgPin(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3), it.getString(4), it.getInt(5), it.getLong(6)) },
                marks = map("marks") { o, k -> o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getInt(it) } } },
                zones = byId("zones") { o, k -> o.getInt(k) },
                budget = byId("budget") { o, k -> o.getInt(k) },
                used = byId("used") { o, k -> o.getInt(k) },
                day = j.optLong("day"),
                walkieUntil = byId("walkieUntil") { o, k -> o.getLong(k) },
                tiles = TgTileLayout.fromJson(j.optJSONObject("tiles")),
                done = byId("done") { o, k -> o.getInt(k) },
                snaps = if (snaps == null) emptyList() else (0 until snaps.length()).map { i -> snaps.getJSONObject(i).let { s -> TgSnap(s.getLong("d"), s.getJSONArray("c").arrays().map { it.getLong(0) to it.getString(1) }) } },
            )
        }
    }
}

fun TgLocal.more(f: (TgMoreData) -> TgMoreData) = update { it.copy(more = f(it.more)) }

/** A second pin of the same message in the same board takes the place of the first. */
fun TgLocal.pin(p: TgPin) = more { m -> m.copy(pins = (m.pins.filterNot { it.chatId == p.chatId && it.messageId == p.messageId && it.board == p.board } + p).takeLast(300)) }
fun TgLocal.unpin(p: TgPin) = more { it.copy(pins = it.pins - p) }

/** Adds a bookmark at [at] thousandths, or takes away the one that is near. */
fun TgLocal.voiceMark(key: String, at: Int) = more { m ->
    val now = m.marks[key].orEmpty()
    val near = now.firstOrNull { kotlin.math.abs(it - at) <= 40 }
    val next = if (near != null) now - near else (now + at.coerceIn(0, 1000)).sorted().takeLast(20)
    m.copy(marks = if (next.isEmpty()) m.marks - key else m.marks + (key to next))
}

fun TgLocal.addSpent(chat: Long, seconds: Int, today: Long) = more { m ->
    val used = if (m.day == today) m.used else emptyMap()
    m.copy(day = today, used = used + (chat to (used[chat] ?: 0) + seconds))
}

fun TgLocal.snapshot(rows: List<TgChatRow>, today: Long) {
    if (rows.isEmpty() || data.value.more.snaps.lastOrNull()?.day == today) return
    more { m -> m.copy(snaps = (m.snaps + TgSnap(today, rows.filter { it.kind != TgChatKind.Secret }.take(30).map { it.id to it.title.take(60) })).takeLast(60)) }
}

/**
 * Private chats that want a reply (not older than a month, the oldest wait first): the last message is theirs, and it is either still unread or it asks something.
 * A closing word ("ok", "grazie", only emoji), a sticker or a GIF wants none. [done] holds, per chat, the date of the last message the person set aside.
 */
fun waitingForMe(rows: List<TgChatRow>, now: Long, done: Map<Long, Int> = emptyMap()) = rows.filter {
    it.kind == TgChatKind.Private && !it.saved && !it.muted && it.request == 0L && it.sent == null && it.date > now - 30 * 86_400 && it.date > (done[it.id] ?: 0) &&
        wantsReply(it.preview, it.unread > 0 || it.markedUnread)
}.sortedBy { it.date }

private val CLOSERS = ("ok okay okk va bene benissimo grazie mille perfetto certo sì si no ciao buonanotte notte a te dopo domani presto figurati prego ricevuto d accordo top super ottimo " +
    "thanks thank you thx bye good night fine great sure cool np danke gut alles klar tschüss gracias vale genial adiós merci d'accord parfait salut obrigado obrigada beleza tchau valeu").split(' ').toSet()
private val ASKS = words(
    "puoi|potresti|riesci|mi (?:chiami|mandi|dici|scrivi|fai sapere)|fammi sapere|chiamami|scrivimi|rispondimi|" +
        "can you|could you|let me know|call me|text me|please|kannst du|sag (?:mir )?bescheid|ruf mich|" +
        "puedes|avísame|llámame|peux-tu|tu peux|dis-moi|appelle-moi|podes|pode me|me liga|avisa",
)

internal fun wantsReply(p: TgPreview, unread: Boolean): Boolean {
    if (p.kind == TgKind.Service || p.kind == TgKind.Sticker || p.kind == TgKind.Animation) return false
    val text = p.text.trim()
    if (text.any { it == '?' || it == '？' || it == '¿' } && "://" !in text || ASKS.containsMatchIn(text)) return true
    if (!unread) return false
    // Words only: nothing left (emoji, signs) or only closing words is the end of a talk. A picture or a voice message with no caption is still to be seen.
    val said = text.lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }
    return if (p.kind == TgKind.Text) said.any { it !in CLOSERS } else true
}

private fun words(s: String) = Regex("(?<![\\p{L}])(?:$s)(?![\\p{L}])", RegexOption.IGNORE_CASE)

private val PROMISE = words(
    "(?:te|ti|ve|vi) (?:l[oaie] )?(?:mando|invio|porto|do|giro|faccio sapere|richiamo|scrivo)|(?:mando|invio|faccio|chiamo|richiamo)|" +
        "i'?ll (?:send|call|let you know|bring|write|get back)|i will (?:send|call|let you know|bring|write)|" +
        "ich (?:schicke|sende|melde|rufe|bringe|schreibe)|schicke ich|melde ich|" +
        "(?:te|os) (?:lo |la )?(?:mando|envío|envio|llamo|aviso|escribo|digo)|" +
        "je (?:t'|te |vous )?(?:l')?(?:envoie|enverrai|appelle|rappelle|tiens|dirai)|" +
        "(?:te |lhe )?(?:mando|envio|ligo|aviso)",
)
private val TOMORROW = words("domani|tomorrow|morgen|mañana|demain|amanhã")
private val TONIGHT = words("stasera|più tardi|dopo|tonight|later|heute abend|später|esta noche|más tarde|ce soir|plus tard|hoje à noite|mais tarde|logo")
private val NEXT_WEEK = words("settimana prossima|prossima settimana|next week|nächste woche|semana que viene|próxima semana|semaine prochaine")

/** Seconds after which to remind of a promise in [text]; null when it holds none (both a verb and a time are needed). */
fun promiseIn(text: String): Long? = if (!PROMISE.containsMatchIn(text)) null else when {
    TOMORROW.containsMatchIn(text) -> 86_400L
    TONIGHT.containsMatchIn(text) -> 4 * 3600L
    NEXT_WEEK.containsMatchIn(text) -> 7 * 86_400L
    else -> null
}

private val ATTACH = words("allego|allegat[oaie]|in allegato|attached|attachment|im anhang|anbei|angehängt|adjunto|te adjunto|ci-joint|pièce jointe|em anexo|anexo|segue anexo")
fun mentionsAttachment(text: String) = ATTACH.containsMatchIn(text)

private val STOP = mapOf(
    "it" to "che non sono per con una anche come questo ciao grazie quando perché allora domani sì",
    "en" to "the and you are is that this with for have what when thanks hello will not",
    "de" to "der die das und ich ist nicht du mit ein eine auch danke wenn aber",
    "es" to "que los las por una pero como gracias hola cuando porque mañana estoy muy y",
    "fr" to "le les est pas je vous une avec pour merci bonjour mais quand très c'est",
    "pt" to "não você uma com obrigado olá quando porque amanhã estou muito também isso",
).mapValues { it.value.split(' ').toSet() }

/** A rough guess of the language by its small words; null when it is not clear. */
fun languageOf(text: String): String? {
    val w = text.lowercase().split(Regex("[^\\p{L}']+"))
    val scores = STOP.map { (l, set) -> l to w.count { it in set } }.sortedByDescending { it.second }
    return scores[0].first.takeIf { scores[0].second >= 3 && scores[0].second >= scores[1].second * 2 }
}

/** The language of [body] when it is clearly not the one of the chat (its last messages). */
fun wrongLanguage(body: String, bubbles: List<TgBubble>): Boolean {
    val mine = languageOf(body) ?: return false
    val there = languageOf(bubbles.takeLast(40).joinToString(" ") { it.text }) ?: return false
    return mine != there
}

private val CLOCK = Regex("(?<![\\d.,:])(?:[01]?\\d|2[0-3])[.:][0-5]\\d(?![\\d.,:])")

/** The lines that propose a time, ready to be the answers of a poll (at most ten, none twice). */
fun proposedTimes(bubbles: List<TgBubble>): List<String> =
    bubbles.takeLast(30).flatMap { it.text.lines() }.filter { it.length <= 100 && CLOCK.containsMatchIn(it) }.map { it.trim() }.distinctBy { it.lowercase() }.takeLast(10)

/** Questions of others with no answer pointing at them. */
fun unanswered(bubbles: List<TgBubble>): List<TgBubble> {
    val answered = bubbles.mapNotNullTo(HashSet()) { it.reply?.id }
    return bubbles.filter { !it.outgoing && it.id !in answered && it.text.trimEnd().endsWith('?') }
}

/** What arrived after my last message: links, files and questions. */
fun sinceMine(bubbles: List<TgBubble>): List<TgBubble> =
    bubbles.drop(bubbles.indexOfLast { it.outgoing } + 1).filter { it.link != null || "://" in it.text || it.media is TgMedia.Doc || it.media is TgMedia.Poll || it.text.trimEnd().endsWith('?') }

private val COPY = Regex("(?i)([ _-]*(\\(\\d+\\)|v\\d+|final[e]?|copy|copia))+$")
internal fun baseName(name: String): String {
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    return (name.substring(0, dot).replace(COPY, "") + name.substring(dot)).lowercase()
}

/** Files that came more than once under the same name ("report (2).pdf", "report v3.pdf"), oldest first. */
fun fileVersions(bubbles: List<TgBubble>): List<List<TgBubble>> =
    bubbles.filter { it.media is TgMedia.Doc }.groupBy { baseName((it.media as TgMedia.Doc).name) }.values.filter { it.size > 1 }

private val PHONE = Regex("(?<![\\d])\\+?\\d[\\d /.-]{7,}\\d(?![\\d])")

/** What I gave away here: places, contacts and messages with a phone number. */
fun sentPrivate(bubbles: List<TgBubble>): List<TgBubble> =
    bubbles.filter { it.outgoing && (it.media is TgMedia.Place || it.media is TgMedia.Card || PHONE.findAll(it.text).any { m -> m.value.count(Char::isDigit) >= 9 }) }

/** The hour there, for someone [offset] minutes from UTC. */
fun hourThere(offset: Int, nowSeconds: Long) = Math.floorMod(nowSeconds / 60 + offset, 1440L).toInt() / 60
fun nightThere(offset: Int, nowSeconds: Long) = hourThere(offset, nowSeconds).let { it >= 22 || it < 7 }

/** "12,50" or "-3" as cents; 0 when it is not an amount. */
fun cents(text: String): Long = text.trim().replace(',', '.').toBigDecimalOrNull()?.takeIf { it.abs() < 1_000_000_000.toBigDecimal() }?.movePointRight(2)?.toLong() ?: 0

/** Up to [max] last messages of a chat, oldest first, without opening it. */
suspend fun TgStore.history(chatId: Long, max: Int = 400): List<TgBubble> = withContext(Dispatchers.Default) {
    val all = ArrayList<TdApi.Message>()
    var from = 0L
    while (all.size < max) {
        val page = (callTd(TdApi.GetChatHistory(chatId, from, 0, 100, false)) as? TdApi.Messages)?.messages?.filterNotNull().orEmpty()
        if (page.isEmpty()) break
        all += page
        from = page.last().id
    }
    bubblesOf(all.asReversed(), chatId)
}

/** Deletes for everyone only when Telegram says it can: otherwise nothing is touched. */
suspend fun TgStore.takeBack(chatId: Long, id: Long): Boolean {
    val p = callTd(TdApi.GetMessageProperties(chatId, id)) as? TdApi.MessageProperties
    return p?.canBeDeletedForAllUsers == true && !failed(callTd(TdApi.DeleteMessages(chatId, longArrayOf(id), true)))
}
