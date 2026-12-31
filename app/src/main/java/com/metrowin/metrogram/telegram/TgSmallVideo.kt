package com.metrowin.metrogram.telegram

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.metroPress
import kotlin.math.roundToInt

/** A video that goes on in a small window at the top of the chat: dragged where it is not in the way, a touch brings it back, the cross ends it. */
@Composable
internal fun SmallVideo(clip: TgMedia.Clip, store: TgStore, onOpen: () -> Unit, onClose: () -> Unit) {
    var at by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 64.dp).offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(192.dp, 128.dp).background(Color.Black).border(2.dp, LocalAccent.current)
                .pointerInput(Unit) { detectDragGestures { change, d -> change.consume(); at += d } }.testTag("tg:smallvideo"),
        ) {
            ClipPage(clip, true, store, bare = true, onTap = onOpen)
            Box(Modifier.align(Alignment.TopEnd).size(40.dp).background(Color.Black.copy(alpha = 0.6f)).metroPress(onClick = onClose).label(R.string.tg_a11y_close).testTag("tg:smallvideo:close"), contentAlignment = Alignment.Center) { MarkIcon(Mark.Close, 14.dp, color = Color.White) }
        }
    }
}
