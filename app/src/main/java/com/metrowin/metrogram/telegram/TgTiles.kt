package com.metrowin.metrogram.telegram

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalReduceMotion
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.delay

private const val ACROSS = 3

/** The pinned chats as the tiles of a start screen: the face and the name, and every few seconds the tile turns to show the last words. */
@Composable
internal fun ChatTiles(rows: List<TgChatRow>, onOpen: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("tg:tiles"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.chunked(ACROSS).forEachIndexed { line, part ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                part.forEachIndexed { i, row -> Tile(row, line * ACROSS + i, Modifier.weight(1f).aspectRatio(1f)) { onOpen(row.id) } }
                repeat(ACROSS - part.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tile(row: TgChatRow, index: Int, modifier: Modifier, onClick: () -> Unit) {
    val still = LocalReduceMotion.current
    var back by remember { mutableStateOf(false) }
    val turn = remember { Animatable(0f) }
    // Each tile has its own time, so that they never turn all together.
    LaunchedEffect(row.id, still) {
        if (still) return@LaunchedEffect
        delay(index * 1300L)
        while (true) {
            delay(6000)
            turn.animateTo(90f, tween(200))
            back = !back
            turn.snapTo(-90f)
            turn.animateTo(0f, tween(200))
        }
    }
    Box(modifier.graphicsLayer { rotationX = turn.value; cameraDistance = 12f * density }.background(LocalAccent.current).metroPress(onClick = onClick).padding(8.dp).testTag("tg:tile")) {
        if (back) MetroText(lineOf(row.preview.kind, row.preview.text), size = 13.sp, weight = FontWeight.Normal, color = onAccent(), maxLines = 4)
        else Box(Modifier.align(Alignment.TopStart)) { TgAvatar(row.title, 44.dp, face = row.face) }
        MetroText(row.title, Modifier.align(Alignment.BottomStart), size = 13.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
        if (row.unread > 0) MetroText("${row.unread}", Modifier.align(Alignment.TopEnd), size = 20.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
    }
}
