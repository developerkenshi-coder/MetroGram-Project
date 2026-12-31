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

/** What a swipe on a line of the list of chats does; [None] leaves the swipe to the pivot (the page of contacts). */
enum class TgSwipe { None, Archive, Mute, Pin, Read }

/** A colour and a name the person made up to sort chats; [color] is an index of the 21 accents of Windows Phone. */
data class TgLabel(val id: Int, val name: String, val color: Int)

/** A message (or, with [messageId] 0, a whole chat) to read later; [at] is when the reminder comes (seconds since 1970); [title] is the name of the chat when it was put aside. */
data class TgLater(val id: Int, val chatId: Long, val messageId: Long, val at: Long, val title: String)

/** The notification of one chat that differs from the rest: 0 as for every chat, 1 on, 2 off. Telegram's own silence is kept by Telegram. */
data class TgChatPref(val sound: Int = 0, val preview: Int = 0, val vibration: Int = 0) {
    val plain get() = sound == 0 && preview == 0 && vibration == 0
}

/** What one person has of their own in the notifications (idea 93): a sound (the address of a tone, "" for the one of the phone), one of the patterns of vibration, and the name for the channel in the settings of Android. */
data class TgPersonal(val sound: String = "", val vib: Int = 0, val name: String = "") {
    val plain get() = sound.isEmpty() && vib == 0
}

/** What this phone keeps about calling one person: things to say, how often to be reminded of them, whether their calls always ring, how loud they are played. */
data class TgContactCall(val todos: List<String> = emptyList(), val nudgeDays: Int = 0, val emergency: Boolean = false, val gain: Int = 100)

/** The birthday of a contact, as the contact set it: [year] is 0 when it is not given; [name] is the name to say in the reminder. */
data class TgBirthday(val day: Int, val month: Int, val year: Int, val name: String)

/**
 * Everything the app keeps for the organization of the chats that Telegram does not know: private notes, labels, things to read later, the exceptions of notification, the chats the person
 * took out of the archive by hand, the order of the pinned messages as the person likes it, and the choices of the list. Only on this phone.
 */
data class TgLocalData(
    val notes: Map<Long, String> = emptyMap(),
    val labels: List<TgLabel> = emptyList(),
    val chatLabels: Map<Long, Set<Int>> = emptyMap(),
    val later: List<TgLater> = emptyList(),
    val prefs: Map<Long, TgChatPref> = emptyMap(),
    val exempt: Set<Long> = emptySet(),
    /** Chats whose incoming messages are translated as they come (a choice of this phone; Telegram's own flag is Premium only). */
    val autoTranslate: Set<Long> = emptySet(),
    /** Groups used as a walkie-talkie: a big button to talk, and new voice messages play by themselves. */
    val walkie: Set<Long> = emptySet(),
    val pinOrder: Map<Long, List<Long>> = emptyMap(),
    val archiveRule: Boolean = false,
    /** The line of the archive is not in the list until the person pulls the list down (it hides again when they scroll or leave the page). */
    val archiveHidden: Boolean = false,
    /** The folder the list of chats shows when the person comes back to it or to the app (0: all the chats). */
    val favoriteFolder: Int = 0,
    val swipeLeft: TgSwipe = TgSwipe.None,
    val swipeRight: TgSwipe = TgSwipe.None,
    /** The up to six people of the grid of favorites (user ids, in the order shown). */
    val favoritePeople: List<Long> = emptyList(),
    /** The birthdays of the contacts that were seen, and whether the reminder of them is on (off by default: nothing is shown or sent by itself). */
    val birthdays: Map<Long, TgBirthday> = emptyMap(),
    val birthdayRemind: Boolean = false,
    /** The background of a chat that differs from the general one, as [TgBg.encode] writes it. */
    val chatBg: Map<Long, String> = emptyMap(),
    /** The people the person let out of the box of message requests (user ids), so that they stay in the list. */
    val accepted: Set<Long> = emptySet(),
    /** The people who pass the focus (idea 56), the words that give an alert even in a muted chat (57) and the sound and vibration of single people (93): who matters to whom is private, so it is kept sealed. */
    val vips: Set<Long> = emptySet(),
    val keywords: List<String> = emptyList(),
    val personal: Map<Long, TgPersonal> = emptyMap(),
    /** For a person, a question only the real one can answer, shown while they call: against a copied voice. */
    val secrets: Map<Long, String> = emptyMap(),
    val calls: Map<Long, TgContactCall> = emptyMap(),
    val more: TgMoreData = TgMoreData(),
    val topics: Map<String, TgTopicPref> = emptyMap(),
    val topicView: TgTopicView = TgTopicView(),
    val groups: Map<Long, TgGroupPref> = emptyMap(),
    val plus: Map<Long, TgChatPlus> = emptyMap(),
    val channel: TgChannelData = TgChannelData(),
    /** The fingerprint of the code that shows the hidden chats in the search ("" for none). */
    val hideCode: String = "",
) {
    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("notes", JSONObject().also { o -> notes.forEach { (k, v) -> o.put(k.toString(), v) } })
        put("labels", JSONArray().also { a -> labels.forEach { a.put(JSONObject().put("i", it.id).put("n", it.name).put("c", it.color)) } })
        put("chatLabels", JSONObject().also { o -> chatLabels.forEach { (k, v) -> o.put(k.toString(), JSONArray(v.toList())) } })
        put("later", JSONArray().also { a -> later.forEach { a.put(JSONObject().put("i", it.id).put("c", it.chatId).put("m", it.messageId).put("a", it.at).put("t", it.title)) } })
        put("prefs", JSONObject().also { o -> prefs.forEach { (k, v) -> o.put(k.toString(), JSONArray(listOf(v.sound, v.preview, v.vibration))) } })
        put("exempt", JSONArray(exempt.toList()))
        put("autoTranslate", JSONArray(autoTranslate.toList()))
        put("walkie", JSONArray(walkie.toList()))
        put("pinOrder", JSONObject().also { o -> pinOrder.forEach { (k, v) -> o.put(k.toString(), JSONArray(v)) } })
        put("archiveRule", archiveRule)
        put("archiveHidden", archiveHidden)
        put("favoriteFolder", favoriteFolder)
        put("swipeLeft", swipeLeft.name)
        put("swipeRight", swipeRight.name); put("swipeV2", true)
        put("favoritePeople", JSONArray(favoritePeople))
        put("birthdays", JSONObject().also { o -> birthdays.forEach { (k, v) -> o.put(k.toString(), JSONArray(listOf(v.day, v.month, v.year, v.name))) } })
        put("birthdayRemind", birthdayRemind)
        put("chatBg", JSONObject().also { o -> chatBg.forEach { (k, v) -> o.put(k.toString(), v) } })
        put("accepted", JSONArray(accepted.toList()))
        put("vips", JSONArray(vips.toList()))
        put("keywords", JSONArray(keywords))
        put("personal", JSONObject().also { o -> personal.forEach { (k, v) -> o.put(k.toString(), JSONArray(listOf(v.sound, v.vib, v.name))) } })
        put("calls", JSONObject().also { o -> calls.forEach { (k, v) -> o.put(k.toString(), JSONArray(listOf(JSONArray(v.todos), v.nudgeDays, v.emergency, v.gain))) } })
        put("more", more.toJson())
        put("topics", JSONObject().also { o -> topics.forEach { (k, v) -> o.put(k, v.toJson()) } })
        put("topicView", topicView.toJson())
        put("groups", JSONObject().also { o -> groups.forEach { (k, v) -> o.put(k.toString(), v.toJson()) } })
        put("plus", JSONObject().also { o -> plus.forEach { (k, v) -> o.put(k.toString(), v.toJson()) } })
        put("hideCode", hideCode)
        put("channel", channel.toJson())
        put("secrets", JSONObject().also { o -> secrets.forEach { (k, v) -> o.put(k.toString(), v) } })
    }.toString()

    companion object {
        private fun <T> JSONObject.each(name: String, f: (String, Any) -> T): List<T> = optJSONObject(name)?.let { o -> o.keys().asSequence().map { k -> f(k, o.get(k)) }.toList() }.orEmpty()
        private fun JSONArray.longs() = (0 until length()).map { getLong(it) }

        fun fromJson(text: String): TgLocalData = JSONObject(text).let { j ->
            require(j.optInt("v") == 1)
            TgLocalData(
                notes = j.each("notes") { k, v -> k.toLong() to v.toString() }.toMap(),
                labels = j.optJSONArray("labels")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> TgLabel(o.getInt("i"), o.getString("n"), o.getInt("c")) } } }.orEmpty(),
                chatLabels = j.each("chatLabels") { k, v -> k.toLong() to (v as JSONArray).longs().map { it.toInt() }.toSet() }.toMap(),
                later = j.optJSONArray("later")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> TgLater(o.getInt("i"), o.getLong("c"), o.getLong("m"), o.getLong("a"), o.getString("t")) } } }.orEmpty(),
                prefs = j.each("prefs") { k, v -> (v as JSONArray).let { a -> k.toLong() to TgChatPref(a.getInt(0), a.getInt(1), a.getInt(2)) } }.toMap(),
                exempt = j.optJSONArray("exempt")?.longs()?.toSet().orEmpty(),
                autoTranslate = j.optJSONArray("autoTranslate")?.longs()?.toSet().orEmpty(),
                walkie = j.optJSONArray("walkie")?.longs()?.toSet().orEmpty(),
                pinOrder = j.each("pinOrder") { k, v -> k.toLong() to (v as JSONArray).longs() }.toMap(),
                archiveRule = j.optBoolean("archiveRule"),
                archiveHidden = j.optBoolean("archiveHidden"),
                favoriteFolder = j.optInt("favoriteFolder"),
                swipeLeft = TgSwipe.entries.firstOrNull { it.name == j.optString("swipeLeft") } ?: TgSwipe.None,
                // "Read" written before swipeV2 was the old default, not a choice: it kept the sections from turning.
                swipeRight = TgSwipe.entries.firstOrNull { it.name == j.optString("swipeRight") }?.takeIf { j.optBoolean("swipeV2") || it != TgSwipe.Read } ?: TgSwipe.None,
                favoritePeople = j.optJSONArray("favoritePeople")?.longs().orEmpty(),
                birthdays = j.each("birthdays") { k, v -> (v as JSONArray).let { a -> k.toLong() to TgBirthday(a.getInt(0), a.getInt(1), a.getInt(2), a.getString(3)) } }.toMap(),
                birthdayRemind = j.optBoolean("birthdayRemind"),
                chatBg = j.each("chatBg") { k, v -> k.toLong() to v.toString() }.toMap(),
                accepted = j.optJSONArray("accepted")?.longs()?.toSet().orEmpty(),
                vips = j.optJSONArray("vips")?.longs()?.toSet().orEmpty(),
                keywords = j.optJSONArray("keywords")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                personal = j.each("personal") { k, v -> (v as JSONArray).let { a -> k.toLong() to TgPersonal(a.getString(0), a.getInt(1), a.getString(2)) } }.toMap(),
                calls = j.each("calls") { k, v -> (v as JSONArray).let { a -> k.toLong() to TgContactCall(a.getJSONArray(0).let { t -> (0 until t.length()).map { t.getString(it) } }, a.getInt(1), a.getBoolean(2), a.getInt(3)) } }.toMap(),
                secrets = j.each("secrets") { k, v -> k.toLong() to v.toString() }.toMap(),
                more = TgMoreData.fromJson(j.optJSONObject("more")),
                topics = j.each("topics") { k, v -> k to TgTopicPref.fromJson(v as JSONObject) }.toMap(),
                topicView = TgTopicView.fromJson(j.optJSONObject("topicView")),
                groups = j.each("groups") { k, v -> k.toLong() to TgGroupPref.fromJson(v as JSONObject) }.toMap(),
                plus = j.each("plus") { k, v -> k.toLong() to TgChatPlus.fromJson(v as JSONObject) }.toMap(),
                hideCode = j.optString("hideCode"),
                channel = TgChannelData.fromJson(j.optJSONObject("channel")),
            )
        }
    }
}

/**
 * [TgLocalData] kept in a file that the Keystore key seals (like the quick answers of [TgTemplateStore]): never in the database of Telegram, never sent anywhere, wiped with the rest of the
 * local data. A file that cannot be read is as empty data, and the next change starts a new one. Without a [file] (the tests, the made-up Telegram) it lives in memory only.
 */
class TgLocal(private val file: File? = null, crypt: Crypt? = null) {
    private val sealed = if (file != null && crypt != null) AtomicEncryptedFile(file, crypt, keepPrevious = true) else null
    private val state = MutableStateFlow(runCatching { TgLocalData.fromJson(sealed?.read()!!) }.getOrDefault(TgLocalData()))
    val data: StateFlow<TgLocalData> = state.asStateFlow()

    /** Changes the data with [f] and keeps them; false when they could not be kept (they still count until the app closes). */
    @Synchronized
    fun update(f: (TgLocalData) -> TgLocalData): Boolean {
        val next = f(state.value)
        if (next == state.value) return true
        state.value = next
        return sealed?.write(next.toJson()) ?: true
    }

    /** Takes everything away, file included. */
    @Synchronized
    fun wipe() {
        state.value = TgLocalData()
        sealed?.delete() ?: file?.delete()
    }

    /** Lets the person [userId] out of the box of message requests (idea 76). */
    fun accept(userId: Long) = update { it.copy(accepted = it.accepted + userId) }

    // ---- notes

    fun note(id: Long): String = state.value.notes[id].orEmpty()

    /** Keeps [text] as the private note of the chat or person [id] (a blank text takes the note away). */
    fun setNote(id: Long, text: String) = update { d -> val t = text.trim().take(MAX_NOTE); d.copy(notes = if (t.isEmpty()) d.notes - id else d.notes + (id to t)) }

    fun setSecret(id: Long, text: String) = update { d -> val t = text.trim().take(200); d.copy(secrets = if (t.isEmpty()) d.secrets - id else d.secrets + (id to t)) }

    fun editCall(id: Long, f: (TgContactCall) -> TgContactCall) = update { d ->
        val next = f(d.calls[id] ?: TgContactCall())
        d.copy(calls = if (next == TgContactCall()) d.calls - id else d.calls + (id to next))
    }

    fun addTodo(id: Long, line: String) = editCall(id) { c -> val t = line.trim().take(200); if (t.isEmpty() || t in c.todos) c else c.copy(todos = (c.todos + t).takeLast(30)) }

    fun removeTodo(id: Long, line: String) = editCall(id) { it.copy(todos = it.todos - line) }

    // ---- labels

    /** A new label; null when the name is blank or taken. */
    fun addLabel(name: String, color: Int): TgLabel? {
        val n = name.trim().take(24)
        var made: TgLabel? = null
        update { d ->
            if (n.isEmpty() || d.labels.any { it.name.equals(n, ignoreCase = true) } || d.labels.size >= MAX_LABELS) d
            else TgLabel((d.labels.maxOfOrNull { it.id } ?: 0) + 1, n, color.coerceIn(0, 20)).also { made = it }.let { d.copy(labels = d.labels + it) }
        }
        return made
    }

    fun recolorLabel(id: Int, color: Int) = update { d -> d.copy(labels = d.labels.map { if (it.id == id) it.copy(color = color.coerceIn(0, 20)) else it }) }

    fun removeLabel(id: Int) = update { d -> d.copy(labels = d.labels.filter { it.id != id }, chatLabels = d.chatLabels.mapValues { it.value - id }.filterValues { it.isNotEmpty() }) }

    fun toggleLabel(chat: Long, label: Int) = update { d ->
        val now = d.chatLabels[chat].orEmpty()
        val next = if (label in now) now - label else now + label
        d.copy(chatLabels = if (next.isEmpty()) d.chatLabels - chat else d.chatLabels + (chat to next))
    }

    fun labelsOf(chat: Long): List<TgLabel> = state.value.let { d -> d.chatLabels[chat].orEmpty().mapNotNull { id -> d.labels.firstOrNull { it.id == id } } }

    // ---- read later

    /** Puts a message (or the chat, with 0) aside until [at]; a second one for the same place replaces the first. Returns the entry. */
    fun readLater(chat: Long, message: Long, at: Long, title: String): TgLater {
        lateinit var made: TgLater
        update { d ->
            val keep = d.later.filter { !(it.chatId == chat && it.messageId == message) }
            made = TgLater((d.later.maxOfOrNull { it.id } ?: 0) + 1, chat, message, at, title.take(80))
            d.copy(later = (keep + made).sortedBy { it.at })
        }
        return made
    }

    fun doneLater(id: Int) = update { d -> d.copy(later = d.later.filter { it.id != id }) }

    // ---- exceptions of notification

    fun pref(chat: Long): TgChatPref = state.value.prefs[chat] ?: TgChatPref()

    fun setPref(chat: Long, p: TgChatPref) = update { d -> d.copy(prefs = if (p.plain) d.prefs - chat else d.prefs + (chat to p)) }

    // ---- focus and alerts (L9)

    fun isVip(chat: Long) = chat in state.value.vips

    fun setVip(chat: Long, on: Boolean) = update { it.copy(vips = if (on) it.vips + chat else it.vips - chat) }

    /** A word to watch (idea 57); false when it is blank, already there or the list is full. */
    fun addKeyword(word: String): Boolean {
        val w = com.metrowin.metrogram.notify.CalmRules.cleanWord(word) ?: return false
        var ok = false
        update { d -> if (w in d.keywords || d.keywords.size >= com.metrowin.metrogram.notify.CalmRules.MAX_KEYWORDS) d else { ok = true; d.copy(keywords = d.keywords + w) } }
        return ok
    }

    fun removeKeyword(word: String) = update { d -> d.copy(keywords = d.keywords - word) }

    fun personal(chat: Long): TgPersonal = state.value.personal[chat] ?: TgPersonal()

    /** The sound and vibration of one person; false when [chat] has none yet and the phone already has [com.metrowin.metrogram.notify.CalmRules.MAX_PERSONAL] (a channel of Android each). A plain one takes the entry away. */
    fun setPersonal(chat: Long, p: TgPersonal): Boolean {
        var ok = true
        update { d ->
            if (p.plain) d.copy(personal = d.personal - chat)
            else if (chat !in d.personal && d.personal.size >= com.metrowin.metrogram.notify.CalmRules.MAX_PERSONAL) { ok = false; d }
            else d.copy(personal = d.personal + (chat to p))
        }
        return ok
    }

    // ---- backgrounds

    /** The background of [chat] when it has one of its own; null for the general one. */
    fun chatBg(chat: Long): TgBg? = state.value.chatBg[chat]?.let { TgBg.decode(it) }

    /** Gives [chat] a background of its own, or (null) takes it away so that the general one shows again. */
    fun setChatBg(chat: Long, bg: TgBg?) = update { d -> d.copy(chatBg = if (bg == null) d.chatBg - chat else d.chatBg + (chat to bg.encode())) }

    // ---- the list

    fun setArchiveRule(on: Boolean) = update { it.copy(archiveRule = on) }
    fun setArchiveHidden(on: Boolean) = update { it.copy(archiveHidden = on) }

    fun setFavoriteFolder(id: Int) = update { it.copy(favoriteFolder = id) }
    fun setSwipe(left: TgSwipe, right: TgSwipe) = update { it.copy(swipeLeft = left, swipeRight = right) }

    fun walkie(chat: Long, on: Boolean) = update { it.copy(walkie = if (on) it.walkie + chat else it.walkie - chat, more = it.more.copy(walkieUntil = it.more.walkieUntil - chat)) }

    /** The person put [chat] back from the archive by hand: the rule leaves it alone from now on (and takes it again if the person archives it by hand). */
    fun autoTranslate(chat: Long, on: Boolean) = update { d -> d.copy(autoTranslate = if (on) d.autoTranslate + chat else d.autoTranslate - chat) }

    fun exempt(chat: Long, on: Boolean) = update { d -> d.copy(exempt = if (on) d.exempt + chat else d.exempt - chat) }

    fun setPinOrder(chat: Long, ids: List<Long>) = update { d -> d.copy(pinOrder = if (ids.isEmpty()) d.pinOrder - chat else d.pinOrder + (chat to ids)) }

    // ---- people

    /** Puts a person in the grid of favorites (at most [MAX_FAVORITES]) or takes them out; false when the grid is full. */
    fun favoritePerson(id: Long, on: Boolean): Boolean {
        var ok = true
        update { d -> if (on && id !in d.favoritePeople && d.favoritePeople.size >= MAX_FAVORITES) { ok = false; d } else d.copy(favoritePeople = if (on) (d.favoritePeople - id) + id else d.favoritePeople - id) }
        return ok
    }

    /** Keeps what the contacts say of their birthday (a contact without one is taken away): the reminders read it from here, with no call to Telegram. */
    fun setBirthdays(b: Map<Long, TgBirthday>) = update { it.copy(birthdays = b) }
    fun setBirthdayRemind(on: Boolean) = update { it.copy(birthdayRemind = on) }

    companion object {
        const val MAX_FAVORITES = 6
        const val MAX_NOTE = 2000
        const val MAX_LABELS = 20
    }
}

/** The one local store of the app; tests put their own in place (like [TgBook]). */
object TgLocalBook {
    @Volatile private var made: TgLocal? = null

    @Volatile internal var make: (Context) -> TgLocal = { TgLocal(TgAccountBook.dataFile(it, FILE), KeystoreCrypt) }

    const val FILE = "local.dat"

    fun of(context: Context): TgLocal = made ?: synchronized(this) { made ?: make(context).also { made = it } }

    internal fun reset(with: ((Context) -> TgLocal)? = null) { synchronized(this) { made = null; if (with != null) make = with } }
}
