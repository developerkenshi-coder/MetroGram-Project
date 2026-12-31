package com.metrowin.metrogram.telegram

import android.content.Context
import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import com.metrowin.metrogram.security.KeystoreCrypt
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A post put in the queue to read without a network; [ready] when its message and its pictures are on the phone. */
data class TgRead(val chatId: Long, val messageId: Long, val title: String, val ready: Boolean = false)

/** A live location shared from this phone: the message that shows it (its final id) and when it ends, in seconds since 1970. */
data class TgLiveShare(val chatId: Long, val messageId: Long, val until: Long, val title: String)

/**
 * What the app keeps for the rich contents that Telegram does not keep for it: the language of the translations, the way of the reading mode, the queue of posts to read offline,
 * the emoji used last, and the live locations that are being shared. Only on this phone.
 */
data class TgRichData(
    val translateTo: String = "",
    val readSize: Int = 1,
    val readWidth: Int = 1,
    val readPaged: Boolean = false,
    val offline: List<TgRead> = emptyList(),
    val offlineWifi: Boolean = true,
    val recentEmoji: List<String> = emptyList(),
    val live: List<TgLiveShare> = emptyList(),
    /** Languages the person reads: a message in one of them is not translated by itself. */
    val noTranslate: List<String> = emptyList(),
) {
    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("translateTo", translateTo)
        put("readSize", readSize)
        put("readWidth", readWidth)
        put("readPaged", readPaged)
        put("offline", JSONArray().also { a -> offline.forEach { a.put(JSONObject().put("c", it.chatId).put("m", it.messageId).put("t", it.title).put("r", it.ready)) } })
        put("offlineWifi", offlineWifi)
        put("recentEmoji", JSONArray(recentEmoji))
        put("noTranslate", JSONArray(noTranslate))
        put("live", JSONArray().also { a -> live.forEach { a.put(JSONObject().put("c", it.chatId).put("m", it.messageId).put("u", it.until).put("t", it.title)) } })
    }.toString()

    companion object {
        fun fromJson(text: String): TgRichData = JSONObject(text).let { j ->
            require(j.optInt("v") == 1)
            fun <T> JSONArray?.map(f: (JSONObject) -> T): List<T> = if (this == null) emptyList() else (0 until length()).map { f(getJSONObject(it)) }
            TgRichData(
                translateTo = j.optString("translateTo"),
                readSize = j.optInt("readSize", 1).coerceIn(0, TgReading.SIZES.lastIndex),
                readWidth = j.optInt("readWidth", 1).coerceIn(0, TgReading.WIDTHS.lastIndex),
                readPaged = j.optBoolean("readPaged"),
                offline = j.optJSONArray("offline").map { TgRead(it.getLong("c"), it.getLong("m"), it.getString("t"), it.optBoolean("r")) },
                offlineWifi = j.optBoolean("offlineWifi", true),
                recentEmoji = j.optJSONArray("recentEmoji")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                noTranslate = j.optJSONArray("noTranslate")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                live = j.optJSONArray("live").map { TgLiveShare(it.getLong("c"), it.getLong("m"), it.getLong("u"), it.getString("t")) },
            )
        }
    }
}

/** [TgRichData] kept in a file that the Keystore key seals (like [TgLocal]); wiped with the rest of the local data. Without a [file] (tests, the made-up Telegram) it lives in memory only. */
class TgRich(private val file: File? = null, crypt: Crypt? = null) {
    private val sealed = if (file != null && crypt != null) AtomicEncryptedFile(file, crypt, keepPrevious = true) else null
    private val state = MutableStateFlow(runCatching { TgRichData.fromJson(sealed?.read()!!) }.getOrDefault(TgRichData()))
    val data: StateFlow<TgRichData> = state.asStateFlow()

    @Synchronized
    fun update(f: (TgRichData) -> TgRichData): Boolean {
        val next = f(state.value)
        if (next == state.value) return true
        state.value = next
        return sealed?.write(next.toJson()) ?: true
    }

    @Synchronized
    fun wipe() { state.value = TgRichData(); sealed?.delete() ?: file?.delete() }

    fun setTranslateTo(code: String) = update { it.copy(translateTo = code) }
    fun toggleNoTranslate(code: String) = update { it.copy(noTranslate = if (code in it.noTranslate) it.noTranslate - code else it.noTranslate + code) }
    fun setReading(size: Int, width: Int, paged: Boolean) = update { it.copy(readSize = size.coerceIn(0, TgReading.SIZES.lastIndex), readWidth = width.coerceIn(0, TgReading.WIDTHS.lastIndex), readPaged = paged) }
    fun setOfflineWifi(on: Boolean) = update { it.copy(offlineWifi = on) }

    /** Puts a post in the queue to read offline (once: a second time keeps the first place). False when the queue is full. */
    fun queue(chat: Long, message: Long, title: String): Boolean {
        if (state.value.offline.any { it.chatId == chat && it.messageId == message }) return true
        if (state.value.offline.size >= MAX_QUEUE) return false
        return update { it.copy(offline = it.offline + TgRead(chat, message, title.take(80))) }
    }

    fun unqueue(chat: Long, message: Long) = update { d -> d.copy(offline = d.offline.filterNot { it.chatId == chat && it.messageId == message }) }
    fun ready(chat: Long, message: Long, on: Boolean) = update { d -> d.copy(offline = d.offline.map { if (it.chatId == chat && it.messageId == message) it.copy(ready = on) else it }) }

    /** An emoji just used goes to the front of the last ones (a list of [MAX_RECENT]). */
    fun usedEmoji(e: String) = update { d -> d.copy(recentEmoji = (listOf(e) + d.recentEmoji.filter { it != e }).take(MAX_RECENT)) }

    fun startLive(share: TgLiveShare) = update { d -> d.copy(live = d.live.filterNot { it.chatId == share.chatId && it.messageId == share.messageId } + share) }
    fun endLive(chat: Long, message: Long) = update { d -> d.copy(live = d.live.filterNot { it.chatId == chat && it.messageId == message }) }

    companion object {
        const val MAX_QUEUE = 100
        const val MAX_RECENT = 32
    }
}

/** The one rich store of the app; tests put their own in place (like [TgLocalBook]). */
object TgRichBook {
    @Volatile private var made: TgRich? = null

    @Volatile internal var make: (Context) -> TgRich = { TgRich(TgAccountBook.dataFile(it, FILE), KeystoreCrypt) }

    const val FILE = "rich.dat"

    fun of(context: Context): TgRich = made ?: synchronized(this) { made ?: make(context).also { made = it } }

    internal fun reset(with: ((Context) -> TgRich)? = null) { synchronized(this) { made = null; if (with != null) make = with } }
}

/** The reading mode for long posts: the sizes of the letters, the widths of the column, and the cut of a text into pages. */
object TgReading {
    /** Letter sizes in sp (four steps) and column widths in dp (0 means the whole screen). */
    val SIZES = intArrayOf(15, 18, 22, 27)
    val WIDTHS = intArrayOf(280, 360, 0)

    /** A text this long (letters) offers the reading mode. */
    const val LONG = 500

    fun isLong(text: String) = text.length >= LONG

    /** About how many letters fit on a page of the screen at this size and width (a guess: the real fit depends on the phone). */
    fun perPage(size: Int, width: Int): Int {
        val base = intArrayOf(2200, 1600, 1100, 800)[size.coerceIn(0, 3)]
        val wide = doubleArrayOf(0.75, 1.0, 1.3)[width.coerceIn(0, 2)]
        return (base * wide).toInt()
    }

    /** The text in pages of about [per] letters, cut at the end of a paragraph, else of a sentence, else of a word; no letter is lost or repeated (the cuts take only blank space). */
    fun pages(text: String, per: Int): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        var rest = t
        while (rest.length > per) {
            val window = rest.substring(0, per)
            val cut = listOf(window.lastIndexOf("\n\n"), window.lastIndexOf('\n'), maxOf(window.lastIndexOf(". "), window.lastIndexOf("! "), window.lastIndexOf("? ")) + 1, window.lastIndexOf(' '))
                .firstOrNull { it > per / 3 } ?: per
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }
}

/** The emoji panel: groups of emoji and a search that works without a network; the names Telegram knows in the language of the person come from [TgContent.searchEmoji] first. */
object TgEmojiSet {
    val groups: List<Pair<String, List<String>>> = listOf(
        "smile" to "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😋 😛 😜 🤪 😎 🤓 🥳 😏 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🤭 🤫 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕".split(' '),
        "hand" to "👍 👎 👌 ✌ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝ ✋ 🤚 🖐 🖖 👋 🤝 🙏 👏 🙌 👐 🤲 💪 🦾 ✍ 🤳 💅 👀 👁 🧠 🦷 👂 👃 👄".split(' '),
        "heart" to "❤ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣ 💕 💞 💓 💗 💖 💘 💝 💯 💢 💥 💫 💦 💨 🕳 💬 💭 ✨ ⭐ 🌟 ⚡ 🔥 🎉 🎊 🎈 🎁 ✅ ❌ ⚠ ❓ ❗ ➕ ➖ ➡ ⬅ ⬆ ⬇".split(' '),
        "nature" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🦆 🦉 🐺 🐴 🦄 🐝 🦋 🐌 🐞 🐢 🐍 🐙 🐠 🐬 🐳 🦈 🐘 🦒 🌵 🌲 🌳 🌴 🌸 🌹 🌻 🌼 🍀 🍁 ☀ 🌙 ☁ 🌧 ❄ 🌈".split(' '),
        "food" to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🥑 🥦 🥕 🌽 🥔 🍞 🧀 🍳 🥓 🍔 🍟 🍕 🌭 🌮 🍣 🍜 🍝 🍦 🍩 🍪 🎂 🍰 🍫 🍬 ☕ 🍵 🍺 🍷 🥂 🍸".split(' '),
        "travel" to "🚗 🚕 🚌 🚎 🏎 🚓 🚑 🚒 🚲 🛵 🏍 🚆 🚄 ✈ 🚀 🛸 🚁 ⛵ 🚢 ⚓ 🏠 🏢 🏰 ⛪ 🗽 🗼 🌍 🌋 🏖 🏔 ⛺".split(' '),
        "things" to "⚽ 🏀 🏈 ⚾ 🎾 🏐 🏆 🥇 🎮 🎯 🎲 🎸 🎹 🎵 🎤 📱 💻 ⌚ 📷 📺 💡 🔋 🔌 📖 📚 ✏ 📎 ✂ 🔒 🔑 🔔 ⏰ 💰 💳 ✉ 📦 🔧 🔨 🧲".split(' '),
        "flag" to "🇮🇹 🇩🇪 🇪🇸 🇫🇷 🇵🇹 🇬🇧 🇺🇸 🇪🇺 🇨🇭 🇦🇹 🇳🇱 🇧🇪 🇧🇷 🇦🇷 🇲🇽 🇯🇵 🇨🇳 🇰🇷 🇮🇳 🇺🇦 🏳 🏴 🏁".split(' '),
    )

    /** The emoji whose name (English, from [TgEmoji]) starts with, or else holds, [query]. */
    fun search(query: String, limit: Int = 40): List<String> = TgEmoji.search(query, limit).map { it.second }
}

/** The languages the translation can go to: the codes Telegram takes; the name of each is written in the language itself by the system. */
object TgLanguages {
    val CODES = listOf("en", "it", "de", "es", "fr", "pt", "nl", "pl", "ru", "uk", "tr", "ar", "ja", "zh")

    /** The code after [now] (an empty one, "as the phone", comes first and last). */
    fun next(now: String): String = if (now.isEmpty()) CODES.first() else CODES.getOrNull(CODES.indexOf(now) + 1) ?: ""

    fun name(code: String): String = java.util.Locale.forLanguageTag(code).let { it.getDisplayLanguage(it) }.replaceFirstChar { it.titlecase() }
}
