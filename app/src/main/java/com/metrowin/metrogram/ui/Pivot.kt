package com.metrowin.metrogram.ui

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The name of the app in small capitals above its pivot ("SETTINGS" over "system", as in Windows Phone); null for no line. */
val LocalAppTitle = staticCompositionLocalOf<String?> { null }

/**
 * The titles of a Windows Phone pivot: large, lower case, side by side, the current one in full ink and the next
 * one peeking in at the edge. They slide with the pages, so swiping the pages moves the titles.
 * A title is touched too: the pivot swings to its page.
 */
// FrequentlyChangingValue: the header has to follow the finger on every frame of the swipe, so it reads the offset while it draws.
@Suppress("FrequentlyChangingValue")
@Composable
fun PivotHeader(titles: List<String>, pagerState: PagerState, modifier: Modifier = Modifier) {
    val colors = LocalMetroColors.current
    val scope = rememberCoroutineScope()
    val widths = remember(titles) { mutableStateListOf<Int>().apply { repeat(titles.size) { add(0) } } }
    val spacing = with(LocalDensity.current) { 24.dp.roundToPx() }
    val position = pagerState.currentPage + pagerState.currentPageOffsetFraction

    fun leftOf(index: Int): Float {
        var x = 0f
        for (k in 0 until index) x += widths[k] + spacing
        return x
    }

    val lower = floor(position).toInt().coerceIn(0, titles.lastIndex)
    val upper = (lower + 1).coerceAtMost(titles.lastIndex)
    val fraction = (position - lower).coerceIn(0f, 1f)
    val shift = leftOf(lower) + (leftOf(upper) - leftOf(lower)) * fraction

    // A short window (a phone lying down): smaller titles and no name of the app, or the header leaves two rows to the list.
    val short = LocalWindowInfo.current.containerDpSize.height < 480.dp
    BoxWithConstraints(modifier) {
        // A title longer than the page (German, French) is drawn smaller to fit it, not run off the edge.
        val room = maxWidth
        Column {
            if (!short) AppTitleLine()
            Row(
                Modifier.clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true).offset { IntOffset(-shift.roundToInt(), 0) },
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                titles.forEachIndexed { index, title ->
                    val away = abs(position - index).coerceIn(0f, 1f)
                    MetroText(
                        text = title.lowercase(currentLocale()),
                        size = if (short) 32.sp else MetroType.Pivot,
                        maxLines = 1,
                        lineHeight = if (short) 42.sp else 72.sp,
                        // The same ink, fainter (as Windows Phone does).
                        color = colors.foreground.copy(alpha = 1f - (1f - MetroType.PivotIdleAlpha) * away),
                        modifier = Modifier
                            .widthIn(max = room)
                            .onSizeChanged { widths[index] = it.width }
                            // A title is a tab of the pivot, and says which page it is on.
                            .semantics { heading(); role = Role.Tab; selected = index == pagerState.currentPage }
                            .metroPress(onClick = { scope.launch { pagerState.animateScrollToPage(index) } }),
                    )
                }
            }
        }
    }
}

/** The name of the app in small capitals over a page title ([LocalAppTitle]); nothing when the app has none. */
@Composable
fun AppTitleLine() {
    LocalAppTitle.current?.let {
        MetroText(it.uppercase(currentLocale()), size = MetroType.AppTitle, weight = FontWeight.SemiBold, maxLines = 1, letterSpacing = 1.sp, modifier = Modifier.padding(bottom = 2.dp))
    }
}
