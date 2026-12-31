package com.metrowin.metrogram.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp

/** A theme file of Telegram for Android: its colours by the names of Telegram, and the picture of the chats if it carries one. */
class AttTheme(val colors: Map<String, Int>, val wallpaper: ByteArray? = null) {
    /** The colours alone, in the format of the file (what is kept in the preferences). */
    fun encodeColors(): String = colors.entries.joinToString("\n") { "${it.key}=${it.value}" }
}

/** The colours of the app made from a theme: every ink is checked against what is under it. */
class AttPalette(
    val dark: Boolean, val background: Color, val foreground: Color, val subtle: Color, val surface: Color,
    val accent: Color, val onAccent: Color,
    val inBubble: Color, val inText: Color, val inTime: Color,
    val outBubble: Color, val outText: Color, val outTime: Color,
    /** The colour of the page of a chat (top and bottom), when the theme has one. */
    val wallTop: Color?, val wallBottom: Color?,
)

const val ATT_MAX_BYTES = 4 * 1024 * 1024
private const val ATT_MAX_TEXT = 256 * 1024
private const val ATT_MAX_LINE = 160
private const val ATT_MAX_KEYS = 3000
private val attKey = Regex("[A-Za-z0-9_]{1,80}")

private fun ByteArray.indexOf(what: String, from: Int = 0): Int {
    outer@ for (i in from..size - what.length) {
        for (j in what.indices) if (this[i + j] != what[j].code.toByte()) continue@outer
        return i
    }
    return -1
}

private fun attColor(v: String): Int? =
    if (v.startsWith("#")) v.drop(1).takeIf { it.length == 6 || it.length == 8 }?.toLongOrNull(16)?.let { if (v.length == 7) (it or 0xFF000000L).toInt() else it.toInt() }
    else v.toIntOrNull()

/** The file is untrusted: too big is refused, a bad line is skipped; null when there is no colour of the app in it. */
fun parseAttheme(bytes: ByteArray): AttTheme? {
    if (bytes.size > ATT_MAX_BYTES) return null
    val start = if (bytes.indexOf("WPS\n") == 0) 0 else bytes.indexOf("\nWPS\n").let { if (it < 0) -1 else it + 1 }
    val textEnd = if (start < 0) bytes.size else start
    if (textEnd > ATT_MAX_TEXT) return null
    val map = LinkedHashMap<String, Int>()
    for (line in String(bytes, 0, textEnd, Charsets.UTF_8).lineSequence()) {
        if (line.length > ATT_MAX_LINE || map.size >= ATT_MAX_KEYS) continue
        val eq = line.indexOf('=')
        if (eq <= 0) continue
        val key = line.substring(0, eq).trim()
        if (!attKey.matches(key)) continue
        map[key] = attColor(line.substring(eq + 1).trim()) ?: continue
    }
    if (map.keys.none { it.startsWith("windowBackground") || it.startsWith("chat") || it.startsWith("actionBar") }) return null
    val wallpaper = if (start < 0) null else {
        val from = start + 4
        var end = bytes.size - 3
        while (end >= from && !(bytes[end] == 'W'.code.toByte() && bytes[end + 1] == 'P'.code.toByte() && bytes[end + 2] == 'E'.code.toByte())) end--
        if (end > from) bytes.copyOfRange(from, end) else null
    }
    return AttTheme(map, wallpaper)
}

/** [page] drawn towards [background] just far enough for the words of the page to read over it. */
private fun veiled(page: Color, background: Color, foreground: Color, subtle: Color): Color {
    for (step in 0..20) {
        val c = lerp(page, background, step * 0.05f)
        if (contrast(foreground, c) >= 4.5f && contrast(subtle, c) >= 3f) return c
    }
    return background
}

fun attPalette(theme: AttTheme): AttPalette {
    fun raw(vararg names: String): Color? = names.firstNotNullOfOrNull { theme.colors[it] }?.let { Color(it) }
    // No page colour in the file: light, as the base theme of Telegram.
    val background = raw("windowBackgroundWhite")?.compositeOver(Color.White) ?: Color.White
    val dark = contrast(Color.White, background) > contrast(Color.Black, background)
    val base = if (dark) DarkColors else LightColors
    fun c(under: Color, vararg names: String): Color? = raw(*names)?.compositeOver(under)

    val foreground = readableOn(c(background, "windowBackgroundWhiteBlackText", "chats_name") ?: base.foreground, background, 4.5f)
    var surface = c(background, "windowBackgroundGray", "chat_messagePanelBackground", "actionBarDefault") ?: lerp(background, foreground, 0.1f)
    if (contrast(foreground, surface) < 4.5f) surface = lerp(background, foreground, 0.06f)
    if (contrast(foreground, surface) < 4.5f) surface = background
    var subtle = readableOn(c(background, "windowBackgroundWhiteGrayText", "windowBackgroundWhiteGrayText2", "chats_message", "chats_date") ?: base.subtle, background, 4.5f)
    subtle = readableOn(subtle, surface, 3f)
    val accentRaw = c(background, "featuredStickers_addButton", "chats_actionBackground", "windowBackgroundWhiteBlueText", "chats_unreadCounter", "actionBarDefault") ?: MetroAccents[DEFAULT_ACCENT]
    val accent = readableOn(accentRaw, background, 3f)
    val onAccent = readableOn(c(accent, "featuredStickers_buttonText", "chats_actionIcon") ?: Color.White, accent, 3f)

    val top = c(background, "chat_wallpaper")
    val bottom = top?.let { c(background, "chat_wallpaper_gradient_to") ?: it }
    val chatPage = top?.let { veiled(it, background, foreground, subtle) }
    // A bubble of the very colour of the chat would not be seen.
    fun bubble(color: Color, ink: Color) = if (contrast(color, chatPage ?: background) < 1.05f) lerp(color, ink, 0.07f) else color
    val inBubble = bubble(c(background, "chat_inBubble") ?: surface, foreground)
    val inText = readableOn(c(inBubble, "chat_messageTextIn") ?: foreground, inBubble, 4.5f)
    val inTime = readableOn(c(inBubble, "chat_inTimeText") ?: subtle, inBubble, 3f)
    val outBubble = c(background, "chat_outBubble") ?: accent
    val outText = readableOn(c(outBubble, "chat_messageTextOut") ?: onAccent, outBubble, 4.5f)
    val outTime = readableOn(c(outBubble, "chat_outTimeText") ?: lerp(outText, outBubble, 0.25f), outBubble, 3f)
    return AttPalette(
        dark, background, foreground, subtle, surface, accent, onAccent, inBubble, inText, inTime, outBubble, outText, outTime,
        chatPage, bottom?.let { veiled(it, background, foreground, subtle) },
    )
}

