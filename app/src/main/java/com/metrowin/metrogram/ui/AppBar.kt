package com.metrowin.metrogram.ui

import com.metrowin.metrogram.R
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** One round button of an [AppBar]: a [mark] in a ring, with its [label] under it. */
class AppBarItem(val mark: Mark, val label: String, val onClick: () -> Unit)

/**
 * The application bar at the bottom of a Windows Phone app: a few round buttons with a label each, filled while touched. It goes down
 * when the keyboard is up. Every button takes an equal share of the width, so a long label shrinks inside it instead of being cut.
 */
@Composable
fun AppBar(items: List<AppBarItem>, modifier: Modifier = Modifier, /** Only the three dots, while the page is being scrolled down. */ small: () -> Boolean = { false }) {
    if (!classic) {
        // Round buttons for the title line: no bar, no words under them (TalkBack still reads them).
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { item -> RoundButton(item.mark, item.label, onClick = item.onClick) }
        }
        return
    }
    // The room the keyboard takes (not its "visible" flag, which some phones report true with no keyboard up).
    if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) return
    val colors = LocalMetroColors.current
    val still = LocalReduceMotion.current
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().background(colors.surface.copy(alpha = 0.9f)).drawBehind { drawLine(colors.subtle.copy(alpha = 0.4f), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }.padding(vertical = 8.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val moreSaid = stringResource(R.string.tg_more_menu)
        Box(Modifier.align(Alignment.End).height(16.dp).widthIn(min = 48.dp).metroPress(onClick = { open = !open }).semantics { contentDescription = moreSaid }.testTag("metro:more"), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(20.dp, 4.dp)) { repeat(3) { drawRect(colors.foreground, Offset(it * 8.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(4.dp.toPx(), 4.dp.toPx())) } }
        }
        if (open || !small()) Row(Modifier.widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, item ->
                var pressed by remember { mutableStateOf(false) }
                val low = remember { androidx.compose.animation.core.Animatable(if (still) 0f else 1f) }
                androidx.compose.runtime.LaunchedEffect(Unit) { low.animateTo(0f, androidx.compose.animation.core.tween(240, delayMillis = 220 + 40 * i)) }
                Column(
                    Modifier.weight(1f).graphicsLayer { translationY = low.value * size.height; alpha = 1f - low.value }.metroPress(onClick = item.onClick, onPressedChange = { pressed = it }).semantics { contentDescription = item.label },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ink = colors.foreground
                    Box(
                        Modifier.size(40.dp).border(2.25.dp, ink, CircleShape).clip(CircleShape).background(if (pressed) ink else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) { MarkIcon(item.mark, 20.dp, color = if (pressed) colors.background else ink) }
                    MetroText(item.label.replaceFirstChar { it.titlecase(currentLocale()) }, size = 12.sp, weight = FontWeight.Light, color = colors.subtle, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        if (open) items.forEach { item ->
            MetroText(item.label.lowercase(currentLocale()), Modifier.widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth().cascade().metroPress(onClick = { open = false; item.onClick() }).padding(horizontal = 16.dp, vertical = 10.dp).testTag("metro:menu"), size = 24.sp, weight = FontWeight.Light, maxLines = 1)
        }
    }
}

@Composable
private fun RoundButton(mark: Mark, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier.size(48.dp).panel(controlShape(pressed, 24.dp)).metroPress(onClick = onClick, onPressedChange = { pressed = it }).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { MarkIcon(mark, 22.dp) }
}

/** The actions of an [AppBar] behind one round button of dots, for a page whose bottom is taken (the box of a message): newer looks only. */
@Composable
fun AppMore(items: List<AppBarItem>) {
    var open by remember { mutableStateOf(false) }
    val said = stringResource(R.string.tg_more_menu)
    val ink = LocalMetroColors.current.foreground
    Box(Modifier.size(48.dp).metroPress(onClick = { open = true }).semantics { contentDescription = said }.testTag("metro:more"), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.size(4.dp, 20.dp)) { repeat(3) { drawCircle(ink, 2.dp.toPx(), Offset(size.width / 2, 2.dp.toPx() + it * 8.dp.toPx())) } }
    }
    // A window of its own: it is opened from the title line, which has no room for a dialog over the page.
    if (open) com.metrowin.metrogram.lock.Unlocked { androidx.compose.ui.window.Dialog({ open = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogFrame({ open = false }) {
            Column {
                items.forEach { item ->
                    Row(Modifier.fillMaxWidth().metroPress(onClick = { open = false; item.onClick() }).padding(vertical = 12.dp).testTag("metro:menu"), verticalAlignment = Alignment.CenterVertically) {
                        MarkIcon(item.mark, 20.dp, Modifier.padding(end = 12.dp))
                        MetroText(item.label.titled(), size = 16.sp, maxLines = 1)
                    }
                }
            }
        }
    } }
}
