package com.metrowin.metrogram.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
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
import kotlin.math.sign
import kotlinx.coroutines.launch

/** The name of the app in small capitals above its pivot ("SETTINGS" over "system", as in Windows Phone); null for no line. */
val LocalAppTitle = staticCompositionLocalOf<String?> { null }

/** True while the app is reaching for the network: the line of its name becomes the dots. */
val LocalBusy = androidx.compose.runtime.compositionLocalOf { false }

/**
 * The titles of a Windows Phone pivot: large, lower case, side by side, the current one in full ink and the next
 * one peeking in at the edge. They slide with the pages, so swiping the pages moves the titles.
 * A title is touched too: the pivot swings to its page. And the header is swiped like the pages: it moves the same pager.
 */
// FrequentlyChangingValue: the header has to follow the finger on every frame of the swipe, so it reads the offset while it draws.
@Suppress("FrequentlyChangingValue")
@Composable
fun PivotHeader(titles: List<String>, pagerState: PagerState, modifier: Modifier = Modifier) {
    // The finger on the titles drags the pages; a flick or a short drag goes to the next one. Not the fling of the pager: that
    // knows the direction only from touches on the pages themselves, and a flick up here sprang back.
    val scope = rememberCoroutineScope()
    var from by remember { mutableIntStateOf(0) }
    var moved by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val swipe = Modifier.draggable(
        rememberDraggableState { moved += it; pagerState.dispatchRawDelta(it) },
        Orientation.Horizontal,
        // Positive is forward, whichever way the language reads.
        reverseDirection = LocalLayoutDirection.current == LayoutDirection.Ltr,
        onDragStarted = { from = pagerState.currentPage; moved = 0f },
        onDragStopped = { velocity ->
            val step = with(density) { if (abs(velocity) > 200.dp.toPx()) sign(velocity) else if (abs(moved) > 12.dp.toPx()) sign(moved) else 0f }
            scope.launch { pagerState.animateScrollToPage((from + step.toInt()).coerceIn(0, pagerState.pageCount - 1)) }
        },
    ).testTag("metro:pivot")
    if (!classic) {
        // The newer looks have one large title; the pages are chosen in the bar at the bottom ([PivotTabs]).
        PageTitle(titles[pagerState.currentPage % titles.size], swipe.then(modifier))
        return
    }
    val colors = LocalMetroColors.current
    val widths = remember(titles) { mutableStateListOf<Int>().apply { repeat(titles.size) { add(0) } } }
    val spacing = with(LocalDensity.current) { 24.dp.roundToPx() }
    val position = pagerState.currentPage + pagerState.currentPageOffsetFraction
    // A pager with more pages than titles goes round in a circle: the current title is first and the ones after it follow, the first again after the last.
    val round = pagerState.pageCount > titles.size
    val lower = floor(position).toInt().coerceAtLeast(0)
    val fraction = (position - lower).coerceIn(0f, 1f)
    // The titles run ahead of the pages under them.
    val ahead = 1f - (1f - fraction) * (1f - fraction)
    val shift = (if (round) 0 else (0 until lower.coerceAtMost(titles.lastIndex)).sumOf { widths[it] + spacing }) +
        (if (round || lower < titles.lastIndex) (widths[lower % titles.size] + spacing) * ahead else 0f)

    // A short window (a phone lying down): smaller titles and no name of the app, or the header leaves two rows to the list.
    val short = LocalWindowInfo.current.containerDpSize.height < 480.dp
    BoxWithConstraints(swipe.then(modifier).fillMaxWidth()) {
        // A title longer than the page (German, French) is drawn smaller to fit it, not run off the edge.
        val room = maxWidth
        Column {
            if (!short) AppTitleLine()
            Row(
                Modifier.clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true).offset { IntOffset(-shift.roundToInt(), 0) },
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                val shown = if (round) (lower..lower + titles.size).toList() else titles.indices.toList()
                shown.forEach { page -> androidx.compose.runtime.key(page) {
                    val index = page % titles.size
                    val title = titles[index]
                    val away = abs(position - page).coerceIn(0f, 1f)
                    MetroText(
                        text = title.titled(),
                        size = if (short) 32.sp else MetroType.Pivot,
                        maxLines = 1,
                        lineHeight = if (short) 42.sp else 72.sp,
                        // The same ink, fainter (as Windows Phone does).
                        color = colors.foreground.copy(alpha = 1f - (1f - MetroType.PivotIdleAlpha) * away),
                        modifier = Modifier
                            .widthIn(max = room)
                            .onSizeChanged { widths[index] = it.width }
                            // A title is a tab of the pivot, and says which page it is on; the one that only closes the circle is not read twice.
                            .then(if (round && page == lower + titles.size) Modifier.clearAndSetSemantics { } else Modifier.semantics { heading(); role = Role.Tab; selected = page == pagerState.currentPage })
                            .metroPress(onClick = { scope.launch { pagerState.animateScrollToPage(page) } }),
                    )
                } }
            }
        }
    }
}

/**
 * The floating tab bar of the newer looks: a capsule of glass with the chosen tab in the accent (Glass), or a tonal toolbar whose
 * chosen tab is a filled tile that springs into shape (Droid).
 */
@Composable
fun PivotTabs(titles: List<String>, marks: List<Mark>, pagerState: PagerState, modifier: Modifier = Modifier) {
    if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) return
    val scope = rememberCoroutineScope()
    val colors = LocalMetroColors.current
    val accent = LocalAccent.current
    val droid = LocalStyle.current == ThemeStyle.Droid
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).panel(RoundedCornerShape(if (droid) 30.dp else 34.dp)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        titles.forEachIndexed { i, title ->
            val on = pagerState.currentPage % titles.size == i
            val corner by animateDpAsState(if (!droid) 28.dp else if (on) 18.dp else 30.dp, spring(dampingRatio = 0.45f), label = "tab")
            val fill = if (!on) Color.Transparent else if (droid) accent else colors.foreground.copy(alpha = 0.10f)
            val ink = if (!on) colors.foreground else if (droid) onAccent() else readableOn(accent, colors.surface)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(corner.coerceAtLeast(0.dp))).background(fill).semantics { role = Role.Tab; selected = on }
                    .metroPress(onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - pagerState.currentPage % titles.size + i) } }).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MarkIcon(marks[i], 24.dp, color = ink)
                MetroText(title.titled(), size = 12.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
            }
        }
    }
}

/** The name of the app in small capitals over a page title ([LocalAppTitle]); nothing when the app has none. */
@Composable
fun AppTitleLine() {
    if (LocalBusy.current) { Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("tg:connecting")) { MetroProgress() }; return }
    LocalAppTitle.current?.let {
        MetroText(it.uppercase(currentLocale()), size = MetroType.AppTitle, weight = FontWeight.SemiBold, maxLines = 1, letterSpacing = 1.sp, modifier = Modifier.padding(bottom = 2.dp))
    }
}
