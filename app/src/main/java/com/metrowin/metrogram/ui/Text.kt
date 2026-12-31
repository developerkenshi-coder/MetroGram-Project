package com.metrowin.metrogram.ui

import androidx.compose.ui.text.font.FontFamily
import java.util.Calendar
import android.text.format.DateFormat
import android.content.Context
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The sizes of text, by what the text is: a screen picks a role, not a number. */
object MetroType {
    val Note = 14.sp
    val Body = 16.sp
    val Subtitle = 20.sp
    /** The titles of a pivot, as in Windows Phone: 56 sp, lower case. */
    val Pivot = 56.sp
    /** The name of the app over the pivot: 14 sp in capitals with the letters spaced. */
    val AppTitle = 14.sp
    /** Titles of the pivot that are not the current one: how faint the ink is. */
    const val PivotIdleAlpha = 0.4f
}

/**
 * Text in the Metro typeface. Light by default, like the big Windows Phone titles.
 *
 * A text is never cut off and a word is never broken in two: it goes to a new line when it is too wide, and when the room it
 * was given is too narrow for its longest word (or for its one line, with [maxLines] of 1) or too short for its lines it is drawn smaller,
 * down to [minScale] of its size, until it fits. Only what the user wrote (a name, a message) is meant to end in "…": those places say [maxLines].
 */
@Composable
fun MetroText(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = MetroType.Subtitle,
    weight: FontWeight = FontWeight.Light,
    color: Color = LocalMetroColors.current.foreground,
    maxLines: Int = Int.MAX_VALUE,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Unspecified,
    minScale: Float = DEFAULT_MIN_SCALE,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    /** A part of [text] to make stand out: what was searched for. */
    highlight: String = "",
    tabular: Boolean = false,
) {
    // An accent used as the colour of text is made to read on the page (the yellow accent on the white of the light theme would not).
    val ink = if (color == LocalAccent.current) readableOn(color, LocalMetroColors.current.background) else color
    val style = TextStyle(color = ink, fontSize = size, fontWeight = LocalStyle.current.weight(weight), fontFamily = if (tabular) FontFamily.Default else MetroFont, lineHeight = lineHeight, textAlign = textAlign, letterSpacing = letterSpacing)
    val shaped = if (minScale < 1f) modifier.shrinkToFit(minScale, singleLine = maxLines == 1) else modifier
    val at = if (highlight.isBlank()) -1 else text.indexOf(highlight, ignoreCase = true)
    if (at < 0) BasicText(text = text, modifier = shaped, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    else {
        val accent = readableOn(LocalAccent.current, LocalMetroColors.current.background)
        BasicText(
            text = androidx.compose.ui.text.buildAnnotatedString { append(text); addStyle(androidx.compose.ui.text.SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), at, at + highlight.length) },
            modifier = shaped, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Lays the text out as if the room were wider and taller than it is, and draws it smaller by the same factor, so that the
 * whole of it fits: the longest word on a line of its own (the whole line for a single line), and all the lines in the height.
 * One pass of the layout, no state: nothing is drawn at a wrong size first.
 */
private fun Modifier.shrinkToFit(minScale: Float, singleLine: Boolean): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val maxWidth = constraints.maxWidth
    val needed = if (singleLine) measurable.maxIntrinsicWidth(Constraints.Infinity) else measurable.minIntrinsicWidth(Constraints.Infinity)
    // One pixel of room on top: the text is measured in whole pixels, and a word that is a fraction too wide breaks in two.
    var scale = if (needed > maxWidth && needed > 0) (maxWidth.toFloat() / (needed + 1)).coerceAtLeast(minScale) else 1f
    var placeable = measurable.measure(virtual(constraints, scale))
    if (constraints.hasBoundedHeight) {
        repeat(MAX_PASSES) {
            val height = placeable.height * scale
            if (height <= constraints.maxHeight || scale <= minScale) return@repeat
            scale = (scale * constraints.maxHeight / height).coerceAtLeast(minScale)
            placeable = measurable.measure(virtual(constraints, scale))
        }
    }
    val width = (placeable.width * scale).roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth)
    val height = (placeable.height * scale).roundToInt().coerceAtLeast(constraints.minHeight)
    layout(width, height) {
        if (scale >= 1f) {
            placeable.place(0, 0)
        } else {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** The constraints of a room [scale] times as big as the real one in both ways. */
private fun virtual(c: Constraints, scale: Float): Constraints {
    if (scale >= 1f) return Constraints(minWidth = c.minWidth, maxWidth = c.maxWidth, minHeight = c.minHeight, maxHeight = Constraints.Infinity)
    val maxWidth = ceil(c.maxWidth / scale).toInt()
    return Constraints(minWidth = ceil(c.minWidth / scale).toInt().coerceAtMost(maxWidth), maxWidth = maxWidth)
}

/** A time of the day ([minutes] after midnight) as the clock of the phone writes it (24 hours, or AM and PM). */
fun clockText(context: Context, minutes: Int): String = DateFormat.getTimeFormat(context).format(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minutes / 60); set(Calendar.MINUTE, minutes % 60) }.time)

/** How far the type of a text may shrink to fit, when nothing else is said. */
const val DEFAULT_MIN_SCALE = 0.5f

private const val MAX_PASSES = 4
