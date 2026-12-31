package com.metrowin.metrogram.ui

import androidx.compose.foundation.border
import android.content.Context
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * The look of the whole app: Windows Phone (the default, drawn exactly as before), a "liquid glass" look after Telegram for iOS, and
 * Material 3 Expressive with a tile flavour of its own. What differs between them is here; the shared components ask.
 */
enum class ThemeStyle { Classic, Glass, Droid }

val LocalStyle = staticCompositionLocalOf { ThemeStyle.Classic }

val classic: Boolean @Composable get() = LocalStyle.current == ThemeStyle.Classic

/** Windows Phone writes its titles in lower case; the other looks do not. */
@Composable
fun String.titled(): String = if (classic) lowercase(currentLocale()) else replaceFirstChar { it.titlecase(currentLocale()) }

/** The large title of a page. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier, /** False where the page writes the name of the app by itself. */ app: Boolean = true) {
    val old = classic
    if (old && app) AppTitleLine()
    MetroText(text.titled(), modifier.land("page:$text").semantics { heading() }, size = if (old) MetroType.Pivot else 34.sp, weight = if (old) FontWeight.Light else FontWeight.Bold)
}

/** Windows Phone's Light is a thin type: the other looks are a step heavier. */
fun ThemeStyle.weight(asked: FontWeight): FontWeight = when {
    this == ThemeStyle.Classic -> asked
    asked == FontWeight.Light -> FontWeight.Normal
    asked == FontWeight.SemiBold && this == ThemeStyle.Droid -> FontWeight.Medium
    else -> asked
}

/** The signature of Droid: a "leaf", round on one diagonal and tight on the other. */
fun leaf(corner: Dp): Shape = RoundedCornerShape(topStart = corner, topEnd = corner / 4, bottomEnd = corner, bottomStart = corner / 4)

/** The shape of a button or a field: square, a capsule, or a Droid leaf that tightens with a spring while [pressed]. */
@Composable
fun controlShape(pressed: Boolean = false, radius: Dp = 24.dp): Shape = when (LocalStyle.current) {
    ThemeStyle.Classic -> RectangleShape
    ThemeStyle.Glass -> RoundedCornerShape(radius)
    ThemeStyle.Droid -> {
        val corner by animateDpAsState(if (pressed) 10.dp else radius, spring(dampingRatio = 0.45f), label = "shape")
        leaf(corner.coerceAtLeast(0.dp))
    }
}

/** One choice among a few: the outlined box of Windows Phone, else a filled pill (Glass) or leaf (Droid). */
@Composable
fun Modifier.chip(on: Boolean, accent: Color, ink: Color): Modifier {
    if (classic) return border(2.dp, if (on) accent else ink).background(if (on) accent else Color.Transparent)
    val shape = controlShape(radius = 20.dp)
    return clip(shape).background(if (on) accent else LocalMetroColors.current.surface)
        .then(if (Look.contrast) Modifier.border(2.dp, LocalMetroColors.current.foreground, shape) else Modifier)
}

/** A surface that floats (a bar, a menu, a dialog): flat in Classic, a pane of glass with a light rim, or a tonal rounded card. */
@Composable
fun Modifier.panel(shape: Shape? = null): Modifier {
    @Suppress("NAME_SHADOWING") val shape = shape ?: controlShape(radius = 28.dp)
    val colors = LocalMetroColors.current
    return when (LocalStyle.current) {
        ThemeStyle.Classic -> background(colors.surface)
        ThemeStyle.Glass -> glass(shape)
        ThemeStyle.Droid -> clip(shape).background(colors.surface).then(if (Look.contrast) Modifier.drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), colors.foreground, style = Stroke(2.dp.toPx())) } else Modifier)
    }
}

/** Translucent veil, a highlight from the top left and a light rim. The brushes are made once for each size; nothing is kept off screen. */
@Composable
private fun Modifier.glass(shape: Shape): Modifier {
    val colors = LocalMetroColors.current
    val dark = colors.dark
    // High contrast: a solid edge in the colour of the text instead of the pale glint.
    val edge = if (Look.contrast) SolidColor(colors.foreground) else null
    return clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val veil = colors.surface.copy(alpha = if (Look.contrast) 1f else 0.72f)
        val shine = Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) 0.12f else 0.55f), Color.Transparent), Offset.Zero, Offset(size.width * 0.6f, size.height))
        val rim = edge ?: Brush.linearGradient(
            if (dark) listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.22f))
            else listOf(Color.White, Color.Black.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.12f)),
            Offset.Zero, Offset(size.width, size.height),
        )
        val stroke = Stroke(1.5.dp.toPx())
        onDrawBehind {
            drawRect(veil)
            drawRect(shine)
            drawOutline(outline, rim, style = stroke)
        }
    }
}

/**
 * The background of a page. Glass has faint pools of the accent behind it, or its panes would look flat: they are drawn once into a
 * bitmap a quarter of the size and stretched, so scrolling over them repaints no gradient.
 */
@Composable
fun Modifier.pageBackground(): Modifier {
    val colors = LocalMetroColors.current
    if (LocalStyle.current != ThemeStyle.Glass || Look.contrast) return background(colors.background)
    val accent = LocalAccent.current
    return drawWithCache {
        val w = (size.width / 4f).roundToInt().coerceAtLeast(1)
        val h = (size.height / 4f).roundToInt().coerceAtLeast(1)
        val small = ImageBitmap(w, h)
        CanvasDrawScope().draw(this, layoutDirection, Canvas(small), Size(w.toFloat(), h.toFloat())) {
            drawRect(colors.background)
            fun pool(x: Float, y: Float, alpha: Float) {
                val center = Offset(this.size.width * x, this.size.height * y)
                val radius = this.size.maxDimension * 0.55f
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = alpha), Color.Transparent), center, radius), radius, center)
            }
            pool(0.05f, 0f, if (colors.dark) 0.20f else 0.14f)
            pool(1f, 1f, if (colors.dark) 0.16f else 0.10f)
        }
        val page = IntSize(size.width.roundToInt(), size.height.roundToInt())
        onDrawBehind { drawImage(small, dstSize = page) }
    }
}

/** A group of lines of a settings page: as they are in Classic; else one rounded block, its lines apart by a hair (Glass) or a gap (Droid). */
@Composable
fun SettingGroup(content: @Composable () -> Unit) {
    if (classic) content()
    else androidx.compose.foundation.layout.Column(
        Modifier.clip(RoundedCornerShape(24.dp)),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(if (LocalStyle.current == ThemeStyle.Glass) 1.dp else 3.dp),
    ) { content() }
}

/** The surface of one line of a list or a group: none in Classic, a card elsewhere; [first] and [last] round the ends of a run. */
@Composable
fun Modifier.rowCard(first: Boolean = false, last: Boolean = false): Modifier {
    if (classic) return this
    val droid = LocalStyle.current == ThemeStyle.Droid
    val end = if (droid) 28.dp else 22.dp
    val middle = 6.dp
    val top = if (first) end else middle
    val bottom = if (last) end else middle
    // Droid keeps its leaf over the whole run.
    return clip(RoundedCornerShape(top, if (droid && first) 8.dp else top, bottom, if (droid && last) 8.dp else bottom)).background(LocalMetroColors.current.surface).padding(horizontal = 12.dp)
}

/** A line of the chat list: as it is in Classic, ruled off under the words in Glass, a tile of its own in Droid. */
@Composable
fun Modifier.listRow(first: Boolean = false, last: Boolean = false): Modifier = when (LocalStyle.current) {
    ThemeStyle.Classic -> this
    ThemeStyle.Glass -> {
        val line = LocalMetroColors.current.foreground.copy(alpha = if (Look.contrast) 0.7f else 0.12f)
        drawBehind { drawLine(line, Offset(66.dp.toPx(), size.height), Offset(size.width, size.height), 1f) }
    }
    ThemeStyle.Droid -> padding(vertical = 1.5.dp).rowCard(first, last)
}

/** White on the accent as on a tile (the default cyan too, 2.9 to 1); the newer looks take black where white would not read (yellow, lime). */
internal fun inkOnAccent(style: ThemeStyle, accent: Color): Color =
    if (style == ThemeStyle.Classic || contrast(Color.White, accent) >= 2.8f) Color.White else Color.Black

/** The colour of the palette of the wallpaper (Android 12 and later), or null. */
internal fun wallpaper(context: Context?): ((Int) -> Color)? =
    if (context == null || android.os.Build.VERSION.SDK_INT < 31) null else { id -> Color(context.getColor(id)) }

/** The colours of the page of Glass and Droid; [system] reads the palette of the wallpaper, else Droid tints from the [accent]. */
internal fun styleColors(style: ThemeStyle, dark: Boolean, accent: Color, system: ((Int) -> Color)? = null): MetroColors = when {
    style == ThemeStyle.Classic -> if (dark) DarkColors else LightColors
    style == ThemeStyle.Glass ->
        if (dark) MetroColors(true, Color(0xFF000000), Color.White, Color(0xFF98989F), Color(0xFF1C1C1E))
        else MetroColors(false, Color(0xFFF2F2F7), Color(0xFF111114), Color(0xFF5E5E63), Color.White)
    system != null && android.os.Build.VERSION.SDK_INT >= 31 ->
        if (dark) MetroColors(true, system(android.R.color.system_neutral1_900), system(android.R.color.system_neutral1_50), system(android.R.color.system_neutral2_200), system(android.R.color.system_neutral1_800))
        else MetroColors(false, system(android.R.color.system_neutral1_50), system(android.R.color.system_neutral1_900), system(android.R.color.system_neutral2_700), system(android.R.color.system_neutral1_10))
    dark -> lerp(Color(0xFF121214), accent, 0.06f).let { MetroColors(true, it, Color(0xFFECE9F0), Color(0xFFC4C1CA), lerp(Color(0xFF222226), accent, 0.12f)) }
    else -> MetroColors(false, lerp(Color(0xFFF6F5F8), accent, 0.07f), Color(0xFF1B1B1F), Color(0xFF4A4850), lerp(Color.White, accent, 0.04f))
}
