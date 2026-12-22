package com.metrowin.metrogram.telegram

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.onAccent

/** A list to put in order: a line is taken by its grip and goes, lifted, to where it is let go. */
@Composable
internal fun <T : Any> ReorderDialog(items: List<Pair<T, String>>, onDone: (List<T>) -> Unit, onClose: () -> Unit) {
    var order by remember { mutableStateOf(items) }
    var held by remember { mutableStateOf<T?>(null) }
    var moved by remember { mutableFloatStateOf(0f) }
    val row = with(LocalDensity.current) { 56.dp.toPx() }
    DialogFrame(onClose, title = stringResource(R.string.tg_reorder)) {
        Column {
            order.forEach { item ->
                key(item.first) {
                    val id by rememberUpdatedState(item.first)
                    val on = held == item.first
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).zIndex(if (on) 1f else 0f).graphicsLayer { if (on) { translationY = moved; scaleX = 1.03f; scaleY = 1.03f } }
                            .background(if (on) LocalAccent.current else LocalMetroColors.current.surface).padding(horizontal = 8.dp).testTag("tg:reorder:row"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MetroText(item.second, Modifier.weight(1f), size = 20.sp, weight = FontWeight.Light, color = if (on) onAccent() else LocalMetroColors.current.foreground, maxLines = 1)
                        Box(
                            Modifier.size(48.dp).pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { held = id; moved = 0f }, onDragEnd = { held = null; moved = 0f }, onDragCancel = { held = null; moved = 0f },
                                ) { change, d ->
                                    change.consume(); moved += d.y
                                    val at = order.indexOfFirst { it.first == id }
                                    val to = if (moved > row / 2) at + 1 else if (moved < -row / 2) at - 1 else at
                                    if (to != at && to in order.indices) {
                                        order = order.toMutableList().also { it.add(to, it.removeAt(at)) }
                                        moved -= (to - at) * row
                                    }
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) { MetroText("≡", size = 26.sp, weight = FontWeight.Normal, color = if (on) onAccent() else LocalMetroColors.current.subtle) }
                    }
                }
            }
            MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().padding(top = 10.dp).testTag("tg:reorder:ok")) { onDone(order.map { it.first }); onClose() }
        }
    }
}
