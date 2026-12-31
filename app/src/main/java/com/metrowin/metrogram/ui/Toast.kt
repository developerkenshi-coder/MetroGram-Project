package com.metrowin.metrogram.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The short notices of the app: a band of the accent that comes up from the bottom and goes by itself. */
object MetroToast {
    private var said by mutableStateOf<String?>(null)
    private var turn by mutableIntStateOf(0)
    private var act by mutableStateOf<Pair<CharSequence, () -> Unit>?>(null)
    private var hosts = 0

    fun show(context: Context, text: CharSequence) {
        act = null
        if (hosts > 0) { said = text.toString(); turn++ } else Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
    }

    fun show(context: Context, id: Int) = show(context, context.getText(id))

    /** A notice with a way back: five seconds to take it. */
    fun undo(context: Context, id: Int, word: Int, back: () -> Unit) {
        if (hosts == 0) return
        show(context, id)
        act = context.getText(word) to back
    }

    @Composable
    internal fun Host(modifier: Modifier = Modifier) {
        DisposableEffect(Unit) { hosts++; onDispose { hosts-- } }
        val last = remember { mutableStateOf("") }
        said?.let { last.value = it }
        LaunchedEffect(turn) { if (said != null) { delay(if (act != null) 5000L else 2500L + last.value.length * 30L); said = null } }
        val drag = remember { mutableFloatStateOf(0f) }
        LaunchedEffect(turn) { drag.floatValue = 0f }
        AnimatedVisibility(said != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            // Above the keyboard and above the application bar or the box of a message, which stay in reach.
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(bottom = 72.dp)) {
            MetroText(
                last.value, Modifier.fillMaxWidth().graphicsLayer { translationX = drag.floatValue }.pointerInput(Unit) {
                    // Dragged far enough to a side, the notice is gone; else it comes back.
                    detectHorizontalDragGestures(
                        onDragEnd = { if (kotlin.math.abs(drag.floatValue) > size.width / 4) said = null else drag.floatValue = 0f },
                        onDragCancel = { drag.floatValue = 0f },
                    ) { change, d -> change.consume(); drag.floatValue += d }
                }.then(if (classic) Modifier.background(LocalAccent.current) else Modifier.padding(10.dp).background(LocalAccent.current, controlShape())).padding(horizontal = 24.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("metro:toast"),
                size = 16.sp, weight = FontWeight.SemiBold, color = onAccent(),
            )
            act?.let { (word, back) ->
                MetroText(word.toString(), Modifier.align(androidx.compose.ui.Alignment.CenterEnd).then(if (classic) Modifier else Modifier.padding(10.dp)).metroPress(onClick = { said = null; act = null; back() }).padding(14.dp).testTag("metro:undo"), size = 16.sp, weight = FontWeight.Bold, color = onAccent())
            }
            }
        }
    }
}
