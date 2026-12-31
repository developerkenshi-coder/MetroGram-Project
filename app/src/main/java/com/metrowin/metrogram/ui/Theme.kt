package com.metrowin.metrogram.ui

import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.animateColorAsState
import androidx.core.content.edit
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.metrowin.metrogram.R

/** The red of what is wrong or cannot be undone. Same in every theme, like the red of the accent palette. */
val Danger = Color(0xFFE51400)

/** The 21 accent colours of Windows Phone 8.1, in the order of its colour picker. Microsoft only published the table as an image, so these may be a shade off. */
val MetroAccents: List<Color> = listOf(
    Color(0xFFA4C400), Color(0xFF60A917), Color(0xFF008A00), Color(0xFF00ABA9), Color(0xFF1BA1E2), Color(0xFF0050EF), Color(0xFF6A00FF),
    Color(0xFFAA00FF), Color(0xFFF472D0), Color(0xFFD80073), Color(0xFFA20025), Color(0xFFE51400), Color(0xFFFA6800), Color(0xFFF0A30A),
    Color(0xFFD8C100), Color(0xFF825A2C), Color(0xFF6D8764), Color(0xFF647687), Color(0xFF76608A), Color(0xFF7A3B3F), Color(0xFF87794E),
)

/** The cyan of the Windows Phone 8 palette is the default accent. */
const val DEFAULT_ACCENT = 4

/** The two Windows Phone backgrounds: dark (the default) and light. */
class MetroColors(val dark: Boolean, val background: Color, val foreground: Color, val subtle: Color, val surface: Color, /** Set while a theme of Telegram is applied. */ val att: AttPalette? = null)

val DarkColors = MetroColors(true, Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFFA6A6A6), Color(0xFF1F1F1F))

// 87% black as the light theme of Windows Phone; its grey for secondary text is under 4.5:1, so the subtle colour is darker.
val LightColors = MetroColors(false, Color(0xFFFFFFFF), Color(0xFF212121), Color(0xFF666666), Color(0xFFE6E6E6))

val LocalMetroColors = staticCompositionLocalOf { DarkColors }
val LocalAccent = staticCompositionLocalOf { MetroAccents[DEFAULT_ACCENT] }
val LocalReduceMotion = staticCompositionLocalOf { false }

/** The colours of the page, turning softly from one theme to the other. */
@Composable
private fun themeColors(dark: Boolean, accent: Color, style: ThemeStyle): MetroColors {
    val system = wallpaper(androidx.compose.ui.platform.LocalContext.current)
    val att = Look.att
    val base = when {
        att != null -> MetroColors(att.dark, att.background, att.foreground, att.subtle, att.surface, att)
        Look.paper != 0 -> Color(Look.paper).let { page ->
            val ink = if (dark) Color.White else Color(0xFF212121)
            MetroColors(dark, page, ink, lerp(page, ink, 0.66f), lerp(page, ink, 0.12f))
        }
        style != ThemeStyle.Classic -> styleColors(style, dark, accent, system)
        !dark -> LightColors
        Look.grey -> MetroColors(true, Color(0xFF1B1B1B), Color.White, DarkColors.subtle, Color(0xFF2D2D2D))
        else -> DarkColors
    }
    val strong = if (Look.contrast) { if (dark) Color.White else Color.Black } else null
    val background by animateColorAsState(base.background, label = "page")
    val foreground by animateColorAsState(strong ?: base.foreground, label = "ink")
    val subtle by animateColorAsState(strong ?: base.subtle, label = "subtle")
    val surface by animateColorAsState(base.surface, label = "surface")
    return MetroColors(base.dark, background, foreground, subtle, surface, att)
}

/** Text and glyphs on the accent are white, as on a Windows Phone tile. */
@Composable
fun onAccent(): Color {
    val accent = LocalAccent.current
    return LocalMetroColors.current.att?.takeIf { it.accent == accent }?.onAccent ?: inkOnAccent(LocalStyle.current, accent)
}

/**
 * Selawik stands in for Segoe WP, which is proprietary. Microsoft made it as the open font with the metrics of Segoe UI, the
 * successor of Segoe WP: the same humanist shapes and the Light weight that gives Windows Phone its look.
 */
private val Selawik = FontFamily(
    Font(R.font.selawik_light, FontWeight.Light),
    Font(R.font.selawik_regular, FontWeight.Normal),
    Font(R.font.selawik_semibold, FontWeight.SemiBold),
)

/** The font of every word of the app. */
val MetroFont: FontFamily get() = if (Look.systemFont || Look.style != ThemeStyle.Classic) FontFamily.Default else Selawik

@Composable
fun MetroTheme(accent: Color, dark: Boolean, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAccent provides accent,
        LocalStyle provides Look.style,
        LocalMetroColors provides themeColors(dark, accent, Look.style),
        LocalReduceMotion provides (reduceMotion || Look.speed == Look.MINIMAL),
        // Windows Phone squeezes a list pulled past its end; the newer looks keep the stretch of the system.
        androidx.compose.foundation.LocalOverscrollFactory provides if (Look.style == ThemeStyle.Classic && !reduceMotion) SquashOverscroll else androidx.compose.foundation.LocalOverscrollFactory.current,
        // Selection and its handles in the accent, as on Windows Phone.
        LocalTextSelectionColors provides TextSelectionColors(accent, accent.copy(alpha = 0.5f)),
        content = content,
    )
}

/**
 * What the user chose for the look: the accent (an index of [MetroAccents]), the theme (0 follows the phone, 1 dark, 2 light, 3 dark at night and like the phone by day) and
 * the way pages change (turnstile, flip, none). Kept in preferences with nothing private in them.
 */
object Look {
    const val SYSTEM = 0
    const val DARK = 1
    const val LIGHT = 2
    const val NIGHT = 3

    const val TURNSTILE = 0
    const val FLIP = 1
    const val NO_MOTION = 2

    var style by mutableStateOf(ThemeStyle.Classic)
        private set
    fun chooseStyle(context: Context, chosen: ThemeStyle) { style = chosen; prefs(context).edit { putInt("style", chosen.ordinal) } }

    /** The theme of Telegram that is applied (its name and its colours), or null for the colours of the app. */
    var att by mutableStateOf<AttPalette?>(null)
        private set
    var attName by mutableStateOf<String?>(null)
        private set

    fun chooseAtt(context: Context, name: String, theme: AttTheme) {
        att = attPalette(theme)
        attName = name
        paper = 0
        prefs(context).edit { putString("att", name); putString("attColors", theme.encodeColors()); putInt("paper", 0) }
    }

    /** Back to the colours of the app: also done by any choice of theme, accent or page colour. */
    fun clearAtt(context: Context) {
        att = null
        attName = null
        prefs(context).edit { remove("att"); remove("attColors") }
    }

    var accent by mutableIntStateOf(DEFAULT_ACCENT)
        private set
    /** The colour picked on the wheel (when [accent] is [CUSTOM]) and the colour of the page of the own theme (0: none). */
    var custom by mutableIntStateOf(0)
        private set
    var paper by mutableIntStateOf(0)
        private set
    const val CUSTOM = -1
    const val PHONE = -2

    /** The accent as a colour: one of the 21, the own one, or the one Android takes from the wallpaper. */
    fun accentColor(context: Context): Color = when {
        att != null -> att!!.accent
        accent == CUSTOM && custom != 0 -> Color(custom)
        accent == PHONE && android.os.Build.VERSION.SDK_INT >= 31 -> Color(context.getColor(android.R.color.system_accent1_600))
        else -> MetroAccents.getOrElse(accent) { MetroAccents[DEFAULT_ACCENT] }
    }

    fun chooseCustom(context: Context, argb: Int) { clearAtt(context); custom = argb; accent = CUSTOM; prefs(context).edit { putInt("custom", argb); putInt("accent", CUSTOM) } }
    fun choosePhone(context: Context) { clearAtt(context); accent = PHONE; prefs(context).edit { putInt("accent", PHONE) } }
    fun choosePaper(context: Context, argb: Int) { clearAtt(context); paper = argb; prefs(context).edit { putInt("paper", argb) } }
    var theme by mutableIntStateOf(SYSTEM)
        private set
    /** The hours (0 to 23) between which the theme "night" is dark: from 21:00 to 7:00 unless chosen. */
    var nightFrom by mutableIntStateOf(21)
        private set
    var nightTo by mutableIntStateOf(7)
        private set
    var transition by mutableIntStateOf(TURNSTILE)
        private set
    /** Dark as a grey instead of black; secondary text as strong as the rest; the font of the phone instead of Selawik. */
    var grey by mutableStateOf(false)
        private set
    var contrast by mutableStateOf(false)
        private set
    var systemFont by mutableStateOf(false)
        private set
    fun chooseGrey(context: Context, on: Boolean) { grey = on; prefs(context).edit { putBoolean("grey", on) } }
    fun chooseContrast(context: Context, on: Boolean) { contrast = on; prefs(context).edit { putBoolean("contrast", on) } }
    fun chooseSystemFont(context: Context, on: Boolean) { systemFont = on; prefs(context).edit { putBoolean("sysfont", on) } }

    /** The screen at its highest refresh rate while the app is in front; on unless turned off. */
    var fast by mutableStateOf(true)
        private set
    fun chooseFast(context: Context, on: Boolean) { fast = on; prefs(context).edit { putBoolean("fast", on) } }

    const val FULL = 0
    const val FAST = 1
    const val MINIMAL = 2
    /** How fast the pages and dialogs move; [MINIMAL] counts as reduced motion. */
    var speed by mutableIntStateOf(FULL)
        private set
    fun chooseSpeed(context: Context, chosen: Int) { if (chosen !in FULL..MINIMAL) return; speed = chosen; prefs(context).edit { putInt("speed", chosen) } }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("look", Context.MODE_PRIVATE)

    fun load(context: Context) {
        val p = prefs(context)
        accent = p.getInt("accent", DEFAULT_ACCENT).takeIf { it in MetroAccents.indices || it == CUSTOM || it == PHONE } ?: DEFAULT_ACCENT
        style = ThemeStyle.entries.getOrElse(p.getInt("style", 0)) { ThemeStyle.Classic }
        custom = p.getInt("custom", 0)
        paper = p.getInt("paper", 0)
        theme = p.getInt("theme", SYSTEM).takeIf { it in SYSTEM..NIGHT } ?: SYSTEM
        nightFrom = p.getInt("nightFrom", 21).coerceIn(0, 23)
        nightTo = p.getInt("nightTo", 7).coerceIn(0, 23)
        transition = p.getInt("transition", TURNSTILE).takeIf { it in TURNSTILE..NO_MOTION } ?: TURNSTILE
        grey = p.getBoolean("grey", false)
        contrast = p.getBoolean("contrast", false)
        systemFont = p.getBoolean("sysfont", false)
        att = p.getString("attColors", null)?.let { parseAttheme(it.toByteArray()) }?.let(::attPalette)
        attName = p.getString("att", null)?.takeIf { att != null }
        fast = p.getBoolean("fast", true)
        speed = p.getInt("speed", FULL).coerceIn(FULL, MINIMAL)
    }

    fun chooseAccent(context: Context, index: Int) {
        if (index !in MetroAccents.indices) return
        clearAtt(context)
        accent = index
        prefs(context).edit { putInt("accent", index) }
    }

    fun chooseTheme(context: Context, mode: Int) {
        if (mode !in SYSTEM..NIGHT) return
        clearAtt(context)
        theme = mode
        prefs(context).edit { putInt("theme", mode) }
    }

    /** The hours wrap round the clock: one hour before 0 is 23, one after 23 is 0. */
    fun chooseNight(context: Context, from: Int, to: Int) {
        nightFrom = Math.floorMod(from, 24)
        nightTo = Math.floorMod(to, 24)
        prefs(context).edit { putInt("nightFrom", nightFrom); putInt("nightTo", nightTo) }
    }

    fun chooseTransition(context: Context, style: Int) {
        if (style !in TURNSTILE..NO_MOTION) return
        transition = style
        prefs(context).edit { putInt("transition", style) }
    }

    /** Whether the page is dark now: [systemDark] is the choice of the phone, [hour] the hour of the day (0 to 23). */
    fun dark(systemDark: Boolean, hour: Int): Boolean = att?.dark ?: if (paper != 0) Color(paper).luminance() < 0.4f else when (theme) {
        DARK -> true
        LIGHT -> false
        NIGHT -> isNight(hour, nightFrom, nightTo) || systemDark
        else -> systemDark
    }
}

/** True when [hour] falls from [from] (included) to [to] (excluded), past midnight if [from] is later than [to]; the same hour twice is never night. */
fun isNight(hour: Int, from: Int, to: Int): Boolean = when {
    from == to -> false
    from < to -> hour in from until to
    else -> hour >= from || hour < to
}

/** Contrast between two colours, 1 to 21 (the WCAG ratio). */
internal fun contrast(a: Color, b: Color): Float {
    val (hi, lo) = if (a.luminance() >= b.luminance()) a to b else b to a
    return (hi.luminance() + 0.05f) / (lo.luminance() + 0.05f)
}

/** [color] if it reads on [background]; else drawn towards the ink of the background just far enough (a yellow accent on white becomes a dark yellow). */
internal fun readableOn(color: Color, background: Color, minimum: Float = 3f): Color {
    if (contrast(color, background) >= minimum) return color
    val ink = if (contrast(Color.Black, background) >= contrast(Color.White, background)) Color.Black else Color.White
    for (step in 1..20) {
        val blended = lerp(color, ink, step * 0.05f)
        if (contrast(blended, background) >= minimum) return blended
    }
    return ink
}
