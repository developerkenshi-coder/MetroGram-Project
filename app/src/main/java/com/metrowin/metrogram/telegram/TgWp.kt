package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.currentLocale
import com.metrowin.metrogram.ui.metroPress
import java.time.LocalDate
import java.time.format.TextStyle

/** One yes-or-no choice of the look, kept in the preferences of the look of the chats. */
class TgFlag(val key: String, val label: Int) {
    var on by mutableStateOf(false)
        private set
    fun load(p: android.content.SharedPreferences) { on = p.getBoolean(key, false) }
    fun choose(context: Context, value: Boolean) { on = value; context.applicationContext.getSharedPreferences(TgLook.PREFS, Context.MODE_PRIVATE).edit { putBoolean(key, value) } }
}

/** The choices of Windows Phone that are off until asked for. */
object TgWp {
    val steps = TgFlag("wp_steps", R.string.tg_wp2_steps)
    val timeUnder = TgFlag("wp_time_under", R.string.tg_wp2_time_under)
    val softIn = TgFlag("wp_soft_in", R.string.tg_wp2_soft_in)
    val panorama = TgFlag("wp_panorama", R.string.tg_wp2_panorama)
    val wall = TgFlag("wp_wall", R.string.tg_wp2_wall)
    val all = listOf(steps, timeUnder, softIn, panorama, wall)
}

@Composable
internal fun WpSettings() {
    val context = LocalContext.current
    Heading(stringResource(R.string.tg_wp2_title))
    TgWp.all.forEach { f -> Switch(stringResource(f.label), f.on, "tg:look:${f.key}") { f.choose(context, it) } }
}

/** The semantic zoom of a history: the years back to the first one of Telegram, each with its months; a month to come cannot be touched. */
@Composable
internal fun MonthZoom(onPick: (LocalDate) -> Unit, onClose: () -> Unit) {
    val today = LocalDate.now()
    DialogFrame(onClose, title = stringResource(R.string.tg_wp2_months)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (year in today.year downTo FIRST_YEAR) {
                MetroText(year.toString(), size = 28.sp, maxLines = 1)
                for (line in 0..2) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 1..4) {
                        val first = LocalDate.of(year, line * 4 + i, 1)
                        val there = !first.isAfter(today)
                        Box(
                            Modifier.weight(1f).wpTile(there).then(if (there) Modifier.metroPress(onClick = { onPick(first) }) else Modifier).padding(vertical = 14.dp).testTag("tg:month:$year-${first.monthValue}"),
                            contentAlignment = Alignment.Center,
                        ) { MetroText(first.month.getDisplayName(TextStyle.SHORT_STANDALONE, currentLocale()), size = 16.sp, weight = FontWeight.SemiBold, color = if (there) com.metrowin.metrogram.ui.onAccent() else LocalMetroColors.current.subtle, maxLines = 1) }
                    }
                }
            }
        }
    }
}

private const val FIRST_YEAR = 2013

@Composable
internal fun Modifier.wpTile(on: Boolean = true): Modifier = background(if (on) LocalAccent.current else LocalMetroColors.current.surface)
