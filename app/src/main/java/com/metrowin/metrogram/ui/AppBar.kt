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
fun AppBar(items: List<AppBarItem>, modifier: Modifier = Modifier) {
    // The room the keyboard takes (not its "visible" flag, which some phones report true with no keyboard up).
    if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) return
    val colors = LocalMetroColors.current
    val still = LocalReduceMotion.current
    var open by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().background(colors.surface).drawBehind { drawLine(colors.subtle.copy(alpha = 0.4f), Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }.padding(vertical = 8.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val moreSaid = stringResource(R.string.tg_more_menu)
        Box(Modifier.align(Alignment.End).height(16.dp).widthIn(min = 48.dp).metroPress(onClick = { open = !open }).semantics { contentDescription = moreSaid }.testTag("metro:more"), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(20.dp, 4.dp)) { repeat(3) { drawRect(colors.foreground, Offset(it * 8.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(4.dp.toPx(), 4.dp.toPx())) } }
        }
        Row(Modifier.widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, item ->
                var pressed by remember { mutableStateOf(false) }
                val low = remember { androidx.compose.animation.core.Animatable(if (still) 0f else 1f) }
                androidx.compose.runtime.LaunchedEffect(Unit) { low.animateTo(0f, androidx.compose.animation.core.tween(240, delayMillis = 60 + 50 * i)) }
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
            MetroText(item.label.lowercase(currentLocale()), Modifier.widthIn(max = PAGE_MAX_WIDTH).fillMaxWidth().metroPress(onClick = { open = false; item.onClick() }).padding(horizontal = 16.dp, vertical = 10.dp).testTag("metro:menu"), size = 24.sp, weight = FontWeight.Light, maxLines = 1)
        }
    }
}
