package com.metrowin.metrogram.telegram

import androidx.core.content.edit
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.ui.MetroAccents
import java.io.File

/** What fills the page behind the bubbles: the page of the theme, a faint tint of the accent, a faint tint of one of the 21 colours, or the picture the person chose. */
enum class TgBgKind { Theme, Accent, Solid, Picture, Pattern, Gradient }

/** A background: the kind and, for [TgBgKind.Solid], the index of the colour among [MetroAccents]. Written as text ("t", "a", "s7", "p") so that it can be kept with the chats. */
data class TgBg(val kind: TgBgKind = TgBgKind.Theme, val color: Int = 0) {
    fun encode(): String = when (kind) { TgBgKind.Theme -> "t"; TgBgKind.Accent -> "a"; TgBgKind.Solid -> "s$color"; TgBgKind.Picture -> if (color == 1) "p1" else "p"; TgBgKind.Pattern -> "d$color"; TgBgKind.Gradient -> "g$color" }

    /** The tint over the page colour [page], or null when the page is left as it is (the theme, or the picture, which has its own drawing). The tint is faint on purpose: the ink of the theme keeps its contrast. */
    fun tint(page: Color, accent: Color): Color? = when (kind) {
        TgBgKind.Accent -> lerp(page, accent, ACCENT_TINT)
        TgBgKind.Solid -> lerp(page, MetroAccents[color.coerceIn(MetroAccents.indices)], SOLID_TINT)
        else -> null
    }

    companion object {
        const val ACCENT_TINT = 0.14f
        const val SOLID_TINT = 0.28f

        fun decode(text: String?): TgBg = when {
            text == "a" -> TgBg(TgBgKind.Accent)
            text == "p" -> TgBg(TgBgKind.Picture)
            text == "p1" -> TgBg(TgBgKind.Picture, 1)
            text != null && text.startsWith("d") -> TgBg(TgBgKind.Pattern, (text.drop(1).toIntOrNull() ?: 0).coerceIn(0, 2))
            text != null && text.startsWith("g") -> TgBg(TgBgKind.Gradient, (text.drop(1).toIntOrNull() ?: 0).coerceAtLeast(0))
            text != null && text.startsWith("s") -> text.drop(1).toIntOrNull()?.takeIf { it in MetroAccents.indices }?.let { TgBg(TgBgKind.Solid, it) } ?: TgBg()
            else -> TgBg()
        }
    }
}

/** How round the corners of a bubble are: square, as Windows Phone draws them, a little round, or round. */
enum class TgCorners(val radius: Dp) { Square(0.dp), Soft(8.dp), Round(18.dp) }

/** What a message that is only a few emoji looks like, and the sizes of text. Pure, so that it is tried without a screen. */
object TgBigEmoji {
    /** How many emoji a message is made of when it is only emoji (with spaces between them): 1 to 3 are drawn large; 0 for a message with any other character or with more than [MAX_BIG]. */
    fun onlyEmoji(text: String): Int {
        var count = 0
        var joined = false
        var i = 0
        var previousRegional = false
        var any = false
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == 0x20 || cp == 0xA0 || cp == 0x0A -> { joined = false; previousRegional = false }
                cp == 0x200D -> joined = true
                cp == 0xFE0F || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF -> if (!any) return 0
                cp in 0x1F1E6..0x1F1FF -> {
                    // Two regional indicators are one flag.
                    if (previousRegional) previousRegional = false else { count++; previousRegional = true }
                    any = true
                    joined = false
                }
                isPictograph(cp) -> {
                    if (!joined) count++
                    joined = false
                    previousRegional = false
                    any = true
                }
                // A digit, # or * followed by the keycap sign is one emoji (the sign itself is skipped above).
                (cp in '0'.code..'9'.code || cp == '#'.code || cp == '*'.code) && (text.startsWith("\uFE0F\u20E3", i) || text.startsWith("\u20E3", i)) -> { count++; any = true; joined = false }
                else -> return 0
            }
        }
        return if (any && count in 1..MAX_BIG) count else 0
    }

    const val MAX_BIG = 3

    private fun isPictograph(cp: Int): Boolean = cp in 0x1F300..0x1FAFF || cp in 0x1F000..0x1F2FF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
        cp in 0x2190..0x21FF || cp in 0x2300..0x23FF || cp == 0xA9 || cp == 0xAE || cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp == 0x2139 || cp in 0x25A0..0x25FF || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299

    /** The size of the text of a message in sp: [base] times the choice of the person; an emoji-only message is drawn larger when [big] is on (the fewer, the larger). */
    fun size(base: Float, percent: Int, emoji: Int, big: Boolean): Float = base * percent / 100f * if (big && emoji > 0) (if (emoji == 1) 2.6f else 2.0f) else 1f
}

/**
 * The choices of look of the chats, in preferences: the background (and its picture), the size of the text, the corners of the bubbles, the large emoji, how links open, and the
 * gestures. Nothing private is kept here; the backgrounds of single chats are kept with the other local data of the chats ([TgLocal.setChatBg]).
 */
object TgLook {
    val TEXT_SCALES = listOf(85, 100, 120, 140, 170)

    var textScale by mutableIntStateOf(100)
        private set
    private var pickedCorners by mutableStateOf<TgCorners?>(null)
    /** Until one is chosen, each look has its own: square for Windows Phone, round for the others. */
    val corners: TgCorners get() = pickedCorners ?: if (com.metrowin.metrogram.ui.Look.style == com.metrowin.metrogram.ui.ThemeStyle.Classic) TgCorners.Square else TgCorners.Round
    /** The corners of the pictures of people and chats, in per cent: 50 is a circle, 0 a square tile. */
    var avatar by mutableStateOf(50)
    /** A tighter list of chats: one line of preview and smaller pictures. */
    var compact by mutableStateOf(false)
        private set
    var bigEmoji by mutableStateOf(true)
        private set
    var background by mutableStateOf(TgBg())
        private set
    /** How much of the page covers a picture of one's own (never less than the reading needs), and how blurred it is, in dp. */
    var veil by mutableStateOf(VEIL)
        private set
    var blur by mutableIntStateOf(0)
        private set
    /** Whether the last bubble of a run points at who wrote, and whether the list of chats is airy. */
    var tail by mutableStateOf(true)
        private set
    var wide by mutableStateOf(false)
        private set
    var tiles by mutableStateOf(true)
        private set
    var backArrow by mutableStateOf(true)
        private set
    /** "Saved messages" stays on top of the other folders too, as on all chats. */
    var savedEverywhere by mutableStateOf(false)
        private set
    /** What the open search box shows before anything is typed: the chats found before and the people written to most. */
    var recentSearch by mutableStateOf(true)
        private set
    var topPeople by mutableStateOf(true)
        private set
    fun chooseSavedEverywhere(context: Context, on: Boolean) { savedEverywhere = on; put(context) { putBoolean("savedEverywhere", on) } }
    fun chooseRecentSearch(context: Context, on: Boolean) { recentSearch = on; put(context) { putBoolean("recentSearch", on) } }
    fun chooseTopPeople(context: Context, on: Boolean) { topPeople = on; put(context) { putBoolean("topPeople", on) } }
    fun chooseBackArrow(context: Context, on: Boolean) { backArrow = on; put(context) { putBoolean("backArrow", on) } }
    fun chooseTiles(context: Context, on: Boolean) { tiles = on; put(context) { putBoolean("tiles", on) } }
    /** The colour of the chats that have one of their own. */
    val chatAccents = androidx.compose.runtime.mutableStateMapOf<Long, Int>()
    fun chooseVeil(context: Context, v: Float) { veil = v.coerceIn(VEIL, 0.92f); put(context) { putFloat("veil", veil) } }
    fun chooseBlur(context: Context, dp: Int) { blur = dp; put(context) { putInt("blur", dp) } }
    fun chooseTail(context: Context, on: Boolean) { tail = on; put(context) { putBoolean("tail", on) } }
    fun chooseWide(context: Context, on: Boolean) { wide = on; put(context) { putBoolean("wide", on) } }
    fun chooseChatAccent(context: Context, chat: Long, index: Int?) {
        if (index == null) chatAccents.remove(chat) else chatAccents[chat] = index
        put(context) { putString("chataccents", chatAccents.entries.joinToString(",") { "${it.key}:${it.value}" }) }
    }
    /** Links open in a tab of the browser inside this window (Custom Tabs) when true, or in the browser itself. Either way: never in a view of this app. */
    var linksInTab by mutableStateOf(false)
        private set
    var shake by mutableStateOf(false)
        private set
    var doubleTap by mutableStateOf(false)
        private set
    var volumeScroll by mutableStateOf(false)
        private set
    /** A short sound when a message is sent and when one comes in the chat that is open (the sound of the touch of the system), off by default. */
    var chatSounds by mutableStateOf(false)
        private set
    /** A short buzz when a message is sent or when a message is held down (follows the system's setting of touch feedback), off by default. */
    var touchBuzz by mutableStateOf(false)
        private set
    var keyboard by mutableStateOf(true)
        private set
    /** Counts the changes of the picture, so that a screen that shows it draws it again. */
    var pictureVersion by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        val p = prefs(context)
        avatar = p.getInt("avatar", 50).takeIf { it in AVATARS } ?: 50
        compact = p.getBoolean("compact", false)
        veil = p.getFloat("veil", VEIL).coerceIn(VEIL, 0.92f)
        blur = p.getInt("blur", 0).coerceIn(0, 24)
        tail = p.getBoolean("tail", true)
        wide = p.getBoolean("wide", false)
        tiles = p.getBoolean("tiles", true)
        savedEverywhere = p.getBoolean("savedEverywhere", false)
        recentSearch = p.getBoolean("recentSearch", true)
        topPeople = p.getBoolean("topPeople", true)
        backArrow = p.getBoolean("backArrow", true)
        TgWp.all.forEach { it.load(p) }
        chatAccents.clear()
        p.getString("chataccents", null)?.split(',')?.forEach { e -> val (c, i) = e.split(':').takeIf { it.size == 2 } ?: return@forEach; val chat = c.toLongOrNull(); val index = i.toIntOrNull(); if (chat != null && index != null && index in MetroAccents.indices) chatAccents[chat] = index }
        textScale = p.getInt("text", 100).takeIf { it in TEXT_SCALES } ?: 100
        pickedCorners = TgCorners.entries.getOrNull(p.getInt("corners", -1))
        bigEmoji = p.getBoolean("bigEmoji", true)
        background = TgBg.decode(p.getString("bg", null)).let { if (it.kind == TgBgKind.Picture && !pictureFile(context).exists()) TgBg() else it }
        linksInTab = p.getBoolean("tab", false)
        shake = p.getBoolean("shake", false)
        doubleTap = p.getBoolean("double", false)
        volumeScroll = p.getBoolean("volume", false)
        chatSounds = p.getBoolean("sounds", false)
        touchBuzz = p.getBoolean("buzz", false)
        keyboard = p.getBoolean("keys", true)
    }

    private fun put(context: Context, f: android.content.SharedPreferences.Editor.() -> Unit) = prefs(context).edit { f() }

    /** The switches, sizes and shapes as on the first day; the background and the theme are not touched. */
    fun restore(context: Context) {
        chooseText(context, 100); chooseAvatar(context, 50); chooseCompact(context, false); chooseWide(context, false); pickedCorners = null; put(context) { remove("corners") }
        chooseTiles(context, true); chooseBackArrow(context, true); chooseTail(context, true); chooseBigEmoji(context, true)
    }
    fun chooseText(context: Context, percent: Int) { if (percent in TEXT_SCALES) { textScale = percent; put(context) { putInt("text", percent) } } }
    val AVATARS = listOf(50, 20, 0)
    fun chooseAvatar(context: Context, percent: Int) { if (percent in AVATARS) { avatar = percent; put(context) { putInt("avatar", percent) } } }
    fun chooseCompact(context: Context, on: Boolean) { compact = on; put(context) { putBoolean("compact", on) } }
    fun chooseCorners(context: Context, c: TgCorners) { pickedCorners = c; put(context) { putInt("corners", c.ordinal) } }
    fun chooseBigEmoji(context: Context, on: Boolean) { bigEmoji = on; put(context) { putBoolean("bigEmoji", on) } }
    fun chooseBackground(context: Context, bg: TgBg) { background = bg; put(context) { putString("bg", bg.encode()) } }
    fun chooseLinksInTab(context: Context, on: Boolean) { linksInTab = on; put(context) { putBoolean("tab", on) } }
    fun chooseShake(context: Context, on: Boolean) { shake = on; put(context) { putBoolean("shake", on) } }
    fun chooseDoubleTap(context: Context, on: Boolean) { doubleTap = on; put(context) { putBoolean("double", on) } }
    fun chooseVolumeScroll(context: Context, on: Boolean) { volumeScroll = on; put(context) { putBoolean("volume", on) } }
    fun chooseChatSounds(context: Context, on: Boolean) { chatSounds = on; put(context) { putBoolean("sounds", on) } }
    fun chooseTouchBuzz(context: Context, on: Boolean) { touchBuzz = on; put(context) { putBoolean("buzz", on) } }
    fun chooseKeyboard(context: Context, on: Boolean) { keyboard = on; put(context) { putBoolean("keys", on) } }

    // ---- the picture

    private fun pictureFile(context: Context) = File(context.applicationContext.noBackupFilesDir, PICTURE)

    fun hasPicture(context: Context): Boolean = pictureFile(context).exists()

    /** The picture of the background, as the person chose it (cut down to [MAX_SIDE] pixels); null when there is none. */
    fun picture(context: Context): Bitmap? = runCatching { pictureFile(context).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) } }.getOrNull()

    /** Takes the picture at [uri] (the picker of the system gives it, no permission is asked), cuts it down and keeps a copy in the private folder of the app. False when it cannot be read. */
    fun savePicture(context: Context, uri: Uri): Boolean = runCatching {
        val resolver = context.applicationContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sample = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE)
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return false
        File(pictureFile(context).path + ".tmp").let { tmp ->
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (!tmp.renameTo(pictureFile(context))) return false
        }
        pictureVersion++
        true
    }.getOrDefault(false)

    private fun chatFile(context: Context, chat: Long) = File(context.applicationContext.noBackupFilesDir, "chatbg_$chat.jpg")

    /** The picture of one chat, taken from the file at [path]. */
    fun saveChatPicture(context: Context, path: String, chat: Long): Boolean = runCatching { File(path).copyTo(chatFile(context, chat), overwrite = true); pictureVersion++; true }.getOrDefault(false)

    fun chatPicture(context: Context, chat: Long): Bitmap? = runCatching {
        val file = chatFile(context, chat).takeIf { it.exists() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE) })
    }.getOrNull()

    /** Takes the picture away; the background goes back to the page of the theme if it was the picture. */
    fun removePicture(context: Context) {
        pictureFile(context).delete()
        pictureVersion++
        if (background.kind == TgBgKind.Picture) chooseBackground(context, TgBg())
    }

    /** Takes every choice away (the data of the app are wiped), the picture too. */
    fun wipe(context: Context) {
        prefs(context).edit { clear() }
        pictureFile(context).delete()
        TgThemes.wipe(context)
        pictureVersion++
        load(context)
    }

    /** The power of two that cuts a picture of [w] by [h] down to at most [max] pixels on the long side (1 when it is small already or its size is not known). */
    fun sampleSize(w: Int, h: Int, max: Int): Int {
        var n = 1
        var side = maxOf(w, h)
        if (side <= 0) return 1
        while (side / 2 >= max) { side /= 2; n *= 2 }
        return n
    }

    const val PREFS = "tglook"
    const val PICTURE = "chatbg.jpg"
    const val MAX_SIDE = 1280
}
