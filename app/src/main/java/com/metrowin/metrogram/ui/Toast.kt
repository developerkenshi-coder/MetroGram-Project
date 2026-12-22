package com.metrowin.metrogram.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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

/** The short notices of the app: a band of the accent that comes down from the top and goes by itself. */
object MetroToast {
    private var said by mutableStateOf<String?>(null)
    private var turn by mutableIntStateOf(0)
    private var hosts = 0

    fun show(context: Context, text: CharSequence) {
        if (hosts > 0) { said = text.toString(); turn++ } else Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
    }

    fun show(context: Context, id: Int) = show(context, context.getText(id))

    @Composable
    internal fun Host(modifier: Modifier = Modifier) {
        DisposableEffect(Unit) { hosts++; onDispose { hosts-- } }
        val last = remember { mutableStateOf("") }
        said?.let { last.value = it }
        LaunchedEffect(turn) { if (said != null) { delay(2500L + last.value.length * 30L); said = null } }
        AnimatedVisibility(said != null, modifier, enter = slideInVertically { -it }, exit = slideOutVertically { -it }) {
            MetroText(
                last.value, Modifier.fillMaxWidth().background(LocalAccent.current).statusBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("metro:toast"),
                size = 16.sp, weight = FontWeight.SemiBold, color = onAccent(),
            )
        }
    }
}
