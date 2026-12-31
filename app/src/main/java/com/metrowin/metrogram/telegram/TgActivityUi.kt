package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.clockText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import com.metrowin.metrogram.ui.currentLocale

/** A row of bars; the tallest fills [height]. Each bar says its label and value to a screen reader. */
@Composable
private fun Bars(values: List<Int>, labels: List<String>, tag: String, height: androidx.compose.ui.unit.Dp = 72.dp) {
    val top = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(v.toFloat() / top).background(LocalAccent.current, controlShape(radius = 6.dp)).semantics { contentDescription = "${labels[i]}: $v" }.testTag("$tag:$i"))
            }
        }
    }
}

/** The statistics page: a switch (off at first), messages per day, the busiest chats and the hours of the day. Everything is counted and kept on this phone only. */
@Composable
internal fun TgActivityPage(activity: TgActivity, nameOf: (Long) -> String, today: LocalDate = LocalDate.now()) {
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) { activity.onChange { tick++ }; activity.flush(); onDispose { activity.flush() } }
    // [tick] changes with every count, so the page reads the counters again.
    val on = tick >= 0 && activity.enabled
    val sum = remember(tick, on) { activity.summary(today) }
    AccountPage(R.string.tg_l10_act_title, "tg:act") {
        PageNote(stringResource(R.string.tg_l10_act_intro))
        Toggle(stringResource(R.string.tg_l10_act_on), on, "tg:act:on", Modifier.fillMaxWidth()) { activity.setEnabled(!activity.enabled) }
        if (!on) { PageNote(stringResource(R.string.tg_l10_act_off), Modifier.testTag("tg:act:off")); return@AccountPage }
        Toggle(stringResource(R.string.tg_l10_act_no_archive), activity.data().skipArchived, "tg:act:noarchive", Modifier.fillMaxWidth()) { activity.setSkipArchived(!activity.data().skipArchived) }
        if (sum.days.all { it.second == 0 } && sum.received + sum.sent == 0) PageNote(stringResource(R.string.tg_l10_act_empty), Modifier.testTag("tg:act:empty"))
        MetroText(stringResource(R.string.tg_l10_act_totals, sum.received, sum.sent), Modifier.testTag("tg:act:totals"), size = 18.sp, weight = FontWeight.SemiBold)
        PageNote(pluralStringResource(R.plurals.tg_l10_act_days, sum.days.size, sum.days.size))
        Bars(sum.days.map { it.second }, sum.days.map { it.first.dayOfWeek.getDisplayName(TextStyle.SHORT, currentLocale()) + " " + it.first.dayOfMonth }, "tg:act:day")
        MetroText(stringResource(R.string.tg_l10_act_today, sum.days.lastOrNull()?.second ?: 0), Modifier.testTag("tg:act:today"), size = 14.sp)
        PageNote(stringResource(R.string.tg_l10_act_chats), Modifier.padding(top = 6.dp))
        sum.topChats.forEachIndexed { i, (id, n) ->
            Row(Modifier.fillMaxWidth().testTag("tg:act:chat:$i"), horizontalArrangement = Arrangement.SpaceBetween) {
                MetroText(nameOf(id).ifBlank { id.toString() }, Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal, maxLines = 1)
                MetroText(n.toString(), size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            }
        }
        val context = androidx.compose.ui.platform.LocalContext.current
        val files = rememberTgIo("text/csv", {}, {})
        MetroButton(stringResource(R.string.tg_d_csv), Modifier.fillMaxWidth().testTag("tg:act:csv")) { files.save("metrogram-activity.csv", activityCsv(activity.data()).toByteArray()) }
        PageNote(stringResource(R.string.tg_l10_act_hours), Modifier.padding(top = 6.dp))
        Bars(sum.hours, sum.hours.indices.map { clockText(context, it * 60) }, "tg:act:hour")
        if (sum.peakHour >= 0) MetroText(stringResource(R.string.tg_l10_act_peak, clockText(context, sum.peakHour * 60)), Modifier.testTag("tg:act:peak"), size = 14.sp)
        MetroButton(stringResource(R.string.tg_l10_act_erase), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:act:erase"), ButtonRole.Danger) { activity.erase() }
    }
}
