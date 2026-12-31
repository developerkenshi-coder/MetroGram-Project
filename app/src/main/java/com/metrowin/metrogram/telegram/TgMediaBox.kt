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

/** The kind of network the phone is on: the three profiles of the rules of download. */
enum class TgNet { Wifi, Mobile, Roaming }

/** The kind of chat a rule of download is about. */
enum class TgChatClass { Private, Group, Channel }

/** The kind of media a rule of download is about (a sticker counts as a picture, a round video as a video, music and documents as files). */
enum class TgMediaClass { Photo, Voice, Video, File }

/** The sizes a rule cycles through, in bytes: 0 is "never by itself", the last is "whatever the size" (Telegram's own limit is 2 GB). */
val SIZE_STEPS = longArrayOf(0, 1L shl 20, 3L shl 20, 10L shl 20, 50L shl 20, 200L shl 20, 2000L shl 20)

/** The size after [current] in [SIZE_STEPS], and round again; a value that is not a step goes to the first step above it. */
fun nextStep(current: Long): Long = SIZE_STEPS.firstOrNull { it > current } ?: SIZE_STEPS.first()

fun chatClassOf(kind: TgChatKind): TgChatClass = when (kind) {
    TgChatKind.Group -> TgChatClass.Group
    TgChatKind.Channel -> TgChatClass.Channel
    else -> TgChatClass.Private
}

fun classOf(m: TgMedia): TgMediaClass? = when (m) {
    is TgMedia.Photo, is TgMedia.Sticker -> TgMediaClass.Photo
    is TgMedia.Voice -> TgMediaClass.Voice
    is TgMedia.Clip -> TgMediaClass.Video
    is TgMedia.Audio, is TgMedia.Doc -> TgMediaClass.File
    else -> null
}

fun ruleKey(net: TgNet, chat: TgChatClass, cls: TgMediaClass) = "${net.ordinal}${chat.ordinal}${cls.ordinal}"

/**
 * The biggest size that comes down without a tap for [m]: the rule of the person for this network, kind of chat and kind of media when there is one; else the old
 * three-way choice ([legacy], by network) with its fixed limits, so that nobody who never opened the rules sees a change.
 */
fun autoLimitFor(data: TgMediaData, legacy: TgAuto, net: TgNet, chat: TgChatClass, m: TgMedia): Long {
    val cls = classOf(m) ?: return 0
    data.rules[ruleKey(net, chat, cls)]?.let { return it }
    return if (presetOn(legacy, net, cls)) autoLimit(m) else 0
}

private fun presetOn(legacy: TgAuto, net: TgNet, cls: TgMediaClass) =
    when (legacy) { TgAuto.Tap -> false; TgAuto.Wifi -> net == TgNet.Wifi; TgAuto.Always -> true; TgAuto.Photos -> cls == TgMediaClass.Photo }

/** What a box of the rules page shows: its own rule, else what the choice above means for this kind of media (the limits of [autoLimit]). */
fun ruleLimit(data: TgMediaData, legacy: TgAuto, net: TgNet, chat: TgChatClass, cls: TgMediaClass): Long = data.rules[ruleKey(net, chat, cls)]
    ?: if (!presetOn(legacy, net, cls)) 0L else when (cls) { TgMediaClass.Photo, TgMediaClass.Voice -> 10L shl 20; TgMediaClass.Video -> 30L shl 20; TgMediaClass.File -> 3L shl 20 }

/** The files of [m] that a [limit] lets come down by themselves (a photo: the size of the bubble, never the big one). */
fun autoFilesFor(m: TgMedia, limit: Long): List<TgFile> {
    if (limit <= 0) return emptyList()
    val files = when (m) {
        is TgMedia.Photo -> listOfNotNull(m.shown()?.file)
        is TgMedia.Sticker -> listOf(m.file)
        is TgMedia.Voice -> listOf(m.file)
        is TgMedia.Clip -> listOf(m.file)
        is TgMedia.Audio -> listOf(m.file)
        is TgMedia.Doc -> listOf(m.file)
        else -> emptyList()
    }
    return files.filter { !it.done && !it.loading && (it.size <= 0 || it.size <= limit) }
}

/** Bytes of one chat on this phone's counter: down and up, for each of the three networks. */
data class TgUsage(val down: List<Long> = List(3) { 0 }, val up: List<Long> = List(3) { 0 }) {
    val total get() = down.sum() + up.sum()
    fun plus(net: TgNet, d: Long, u: Long) = TgUsage(
        down.mapIndexed { i, v -> if (i == net.ordinal) v + d else v }, up.mapIndexed { i, v -> if (i == net.ordinal) v + u else v },
    )
}

/**
 * Everything the app keeps about media on this phone, outside the database of Telegram: the rules of download by network, chat and kind, the favorite chats, the smart download,
 * the data counter of each chat, where each video was left, the rule of the automatic cleaning of the space. Only on this phone, in one sealed file.
 */
data class TgMediaData(
    val rules: Map<String, Long> = emptyMap(),
    val favorites: Set<Long> = emptySet(),
    val smart: Boolean = false,
    val usage: Map<Long, TgUsage> = emptyMap(),
    val positions: List<Pair<Int, Int>> = emptyList(),
    val spaceDays: Int = 0,
    val keepFavorites: Boolean = true,
    val spaceRun: Long = 0,
    /** The most room the cache may take, in gigabytes; 0 for no limit. */
    val spaceGb: Int = 0,
) {
    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("rules", JSONObject().also { o -> rules.forEach { (k, v) -> o.put(k, v) } })
        put("favorites", JSONArray(favorites.toList()))
        put("smart", smart)
        put("usage", JSONObject().also { o -> usage.forEach { (k, v) -> o.put(k.toString(), JSONArray(v.down + v.up)) } })
        put("positions", JSONArray().also { a -> positions.forEach { a.put(JSONArray(listOf(it.first, it.second))) } })
        put("spaceDays", spaceDays)
        put("keepFavorites", keepFavorites)
        put("spaceRun", spaceRun)
        put("spaceGb", spaceGb)
    }.toString()

    companion object {
        fun fromJson(text: String): TgMediaData = JSONObject(text).let { j ->
            require(j.optInt("v") == 1)
            fun longs(a: JSONArray) = (0 until a.length()).map { a.getLong(it) }
            TgMediaData(
                rules = j.optJSONObject("rules")?.let { o -> o.keys().asSequence().associateWith { o.getLong(it) } }.orEmpty(),
                favorites = j.optJSONArray("favorites")?.let(::longs)?.toSet().orEmpty(),
                smart = j.optBoolean("smart"),
                usage = j.optJSONObject("usage")?.let { o -> o.keys().asSequence().associate { k -> longs(o.getJSONArray(k)).let { l -> k.toLong() to TgUsage(l.take(3), l.drop(3).take(3)) } } }.orEmpty(),
                positions = j.optJSONArray("positions")?.let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getInt(0) to p.getInt(1) } } }.orEmpty(),
                spaceDays = j.optInt("spaceDays"),
                keepFavorites = j.optBoolean("keepFavorites", true),
                spaceRun = j.optLong("spaceRun"),
                spaceGb = j.optInt("spaceGb"),
            )
        }
    }
}

/** [TgMediaData] sealed in a file by the Keystore key (like [TgLocal]); without a file (tests, the made-up Telegram) it lives in memory only. */
class TgMediaBox(private val file: File? = null, crypt: Crypt? = null) {
    private val sealed = if (file != null && crypt != null) AtomicEncryptedFile(file, crypt, keepPrevious = true) else null
    private val state = MutableStateFlow(runCatching { TgMediaData.fromJson(sealed?.read()!!) }.getOrDefault(TgMediaData()))
    val data: StateFlow<TgMediaData> = state.asStateFlow()

    @Synchronized
    fun update(f: (TgMediaData) -> TgMediaData): Boolean {
        val next = f(state.value)
        if (next == state.value) return true
        state.value = next
        return sealed?.write(next.toJson()) ?: true
    }

    @Synchronized
    fun wipe() { state.value = TgMediaData(); sealed?.delete() ?: file?.delete() }

    fun setRule(net: TgNet, chat: TgChatClass, cls: TgMediaClass, bytes: Long) = update { it.copy(rules = it.rules + (ruleKey(net, chat, cls) to bytes)) }

    fun favorite(chat: Long, on: Boolean) = update { it.copy(favorites = if (on) it.favorites + chat else it.favorites - chat) }
    fun setSmart(on: Boolean) = update { it.copy(smart = on) }
    fun setSpace(days: Int, keepFavorites: Boolean) = update { it.copy(spaceDays = days.coerceIn(0, 365), keepFavorites = keepFavorites) }
    /** A new limit counts at the next look, not tomorrow. */
    fun setSpaceGb(gb: Int) = update { it.copy(spaceGb = gb.coerceIn(0, 1000), spaceRun = 0) }
    fun spaceRan(at: Long) = update { it.copy(spaceRun = at) }

    /** Adds bytes to the counter of [chat] on [net] (a counter per chat; at most [MAX_CHATS], the one with the least data goes first). */
    fun addUsage(chat: Long, net: TgNet, down: Long, up: Long) = update { d ->
        val next = d.usage + (chat to (d.usage[chat] ?: TgUsage()).plus(net, down, up))
        d.copy(usage = if (next.size > MAX_CHATS) next.entries.sortedByDescending { it.value.total }.take(MAX_CHATS).associate { it.key to it.value } else next)
    }

    fun clearUsage() = update { it.copy(usage = emptyMap()) }

    /** Where the video [fileId] was left, in milliseconds (0: not kept). */
    fun position(fileId: Int): Int = state.value.positions.firstOrNull { it.first == fileId }?.second ?: 0

    /** Keeps the place of a video; one near the start or the end is not kept (nobody wants to resume there); at most [MAX_POSITIONS], the oldest go. */
    fun setPosition(fileId: Int, ms: Int, length: Int) = update { d ->
        val rest = d.positions.filter { it.first != fileId }
        val keep = ms > 5_000 && (length <= 0 || ms < length - 5_000)
        d.copy(positions = (if (keep) rest + (fileId to ms) else rest).takeLast(MAX_POSITIONS))
    }

    companion object {
        const val MAX_CHATS = 500
        const val MAX_POSITIONS = 60
    }
}

/** The one media store of the app; tests put their own in place (like [TgLocalBook]). */
object TgMediaBoxBook {
    @Volatile private var made: TgMediaBox? = null

    @Volatile internal var make: (Context) -> TgMediaBox = { TgMediaBox(TgAccountBook.dataFile(it, FILE), KeystoreCrypt) }

    const val FILE = "media.dat"

    fun of(context: Context): TgMediaBox = made ?: synchronized(this) { made ?: make(context).also { made = it } }

    internal fun reset(with: ((Context) -> TgMediaBox)? = null) { synchronized(this) { made = null; if (with != null) make = with } }
}
