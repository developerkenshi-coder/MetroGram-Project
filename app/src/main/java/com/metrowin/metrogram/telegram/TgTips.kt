package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent

/** Hints told once: the one that was closed does not come back (until they are asked for again from the settings). */
internal object TgTips {
    private fun prefs(context: Context) = context.getSharedPreferences("tips", Context.MODE_PRIVATE)
    fun seen(context: Context, key: String) = prefs(context).getBoolean(key, false)
    fun close(context: Context, key: String) = prefs(context).edit().putBoolean(key, true).apply()
    fun again(context: Context) = prefs(context).edit().clear().apply()
}

/** A band with one hint and "OK". */
@Composable
internal fun Tip(key: String, text: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by remember(key) { mutableStateOf(!TgTips.seen(context, key)) }
    if (!open) return
    Row(modifier.fillMaxWidth().background(LocalAccent.current, controlShape(radius = 16.dp)).padding(horizontal = 12.dp).testTag("tg:tip:$key"), verticalAlignment = Alignment.CenterVertically) {
        MetroText(stringResource(text), Modifier.weight(1f).padding(vertical = 8.dp), size = 14.sp, weight = FontWeight.Normal, color = onAccent())
        MetroText("OK", Modifier.metroPress(onClick = { open = false; TgTips.close(context, key) }).padding(start = 16.dp, top = 12.dp, bottom = 12.dp).testTag("tg:tip:ok"), size = 15.sp, weight = FontWeight.SemiBold, color = onAccent())
    }
}
