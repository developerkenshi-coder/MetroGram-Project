package com.metrowin.metrogram.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The widest a page goes on a tablet or a phone on its side: a column of 640 dp in the middle. */
internal val PAGE_MAX_WIDTH = 640.dp

/** The margin at the sides of a page: 24 dp, the design of the stock apps of Windows Phone. */
fun Modifier.pageSide(base: Dp = 24.dp): Modifier = padding(horizontal = base)

/**
 * The page of the app: the background of the theme, clear of the bars and of the camera hole, at most [PAGE_MAX_WIDTH] wide.
 * The margin inside is [pageSide]; with [ime] the page is lifted by the keyboard.
 */
@Composable
fun MetroFrame(modifier: Modifier = Modifier, ime: Boolean = false, contentPadding: PaddingValues = PaddingValues(), content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.then(modifier).fillMaxSize().pageBackground(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.fillMaxHeight().widthIn(max = PAGE_MAX_WIDTH).statusBarsPadding().navigationBarsPadding().then(if (ime) Modifier.imePadding() else Modifier)
                .displayCutoutPadding().padding(contentPadding),
            content = content,
        )
    }
}

/** The day a moment falls on, in the time zone of the phone. */
fun dayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

/** "Today 18:00", "Yesterday 9:30 AM", "Mon, 26 Oct 18:00": a moment as a list says it, in the language and the clock of the phone. */
@Composable
fun whenText(millis: Long, now: Long = System.currentTimeMillis()): String {
    val context = LocalContext.current
    val today = dayOf(now)
    val day = when (dayOf(millis)) {
        // A message of today needs no word: the hour says it.
        today -> return DateFormat.getTimeFormat(context).format(millis)
        today.minusDays(1) -> stringResource(R.string.messages_yesterday)
        else -> DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
    }
    return day + " " + DateFormat.getTimeFormat(context).format(millis)
}

/** The bubble of Windows Phone: square corners (or rounded ones by [corner], the choice of the person) and a small tail under the side of whoever wrote it. */
class BubbleShape(private val outgoing: Boolean, private val corner: Dp = 0.dp, private val pointed: Boolean = true, private val style: ThemeStyle = ThemeStyle.Classic) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (style != ThemeStyle.Classic) return modern(size, density)
        val tail = with(density) { TAIL.toPx() }
        val inset = with(density) { maxOf(10.dp, corner + 4.dp).toPx() }
        val body = size.height - tail
        val path = Path().apply {
            val radius = with(density) { corner.toPx() }.coerceAtMost(body / 2f)
            if (radius > 0f) addRoundRect(RoundRect(Rect(0f, 0f, size.width, body), CornerRadius(radius))) else addRect(Rect(0f, 0f, size.width, body))
            val edge = if (outgoing) size.width - inset else inset
            val toward = if (outgoing) -tail else tail
            // Only the last message of a run of the same person has the tail. It starts a pixel inside the body, so no seam shows.
            if (pointed) { moveTo(edge + toward, body - 1f); lineTo(edge, body - 1f); lineTo(edge, body + tail); close() }
        }
        return Outline.Generic(path)
    }

    /** Strongly rounded: Glass grows the curled tail of iOS out of the lower corner, Droid squeezes that corner instead. */
    private fun modern(size: Size, density: Density): Outline = with(density) {
        // Square, soft and round stay apart here too: these looks are never quite square.
        val round = (if (corner <= 0.dp) 6.dp else if (corner < 18.dp) 12.dp else corner).toPx().coerceAtMost(size.height / 2f)
        val tight = if (style == ThemeStyle.Droid && pointed) 5.dp.toPx() else round
        val body = Path().apply {
            addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(round), CornerRadius(round), CornerRadius(if (outgoing) tight else round), CornerRadius(if (outgoing) round else tight)))
        }
        if (style != ThemeStyle.Glass || !pointed) return Outline.Generic(body)
        // Drawn for the right side and mirrored for the left.
        val unit = 1.dp.toPx()
        fun x(fromRight: Float) = if (outgoing) size.width - fromRight * unit else fromRight * unit
        val tail = Path().apply {
            moveTo(x(1f), size.height - 14 * unit)
            quadraticTo(x(1f), size.height - 3 * unit, x(-6f), size.height)
            quadraticTo(x(4f), size.height + unit, x(12f), size.height - 4 * unit)
            close()
        }
        Outline.Generic(Path.combine(androidx.compose.ui.graphics.PathOperation.Union, body, tail))
    }

    companion object {
        val TAIL = 8.dp

        /** The room under the words for the tail: only the Windows Phone one hangs below. */
        @Composable fun room(): Dp = if (classic) TAIL else 0.dp
    }
}
