package com.metrowin.metrogram.notify

import com.metrowin.metrogram.ui.clockText
import androidx.compose.ui.semantics.heading
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TgLocal
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import com.metrowin.metrogram.ui.currentLocale

@Composable
private fun hhmm(min: Int) = clockText(LocalContext.current, min)

/** A number with a button to lower it and one to raise it. */
@Composable
private fun Stepper(label: String, value: String, tag: String, onLess: () -> Unit, onMore: () -> Unit) {
    val less = stringResource(R.string.tg_l9_less)
    val more = stringResource(R.string.tg_l9_more)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroText(label, Modifier.weight(1f), size = 16.sp)
        MetroButton("−", Modifier.width(64.dp).semantics { contentDescription = less }.testTag("$tag:less"), onClick = onLess)
        MetroText(value, Modifier.width(64.dp).testTag("$tag:value"), size = 18.sp, weight = FontWeight.SemiBold)
        MetroButton("+", Modifier.width(64.dp).semantics { contentDescription = more }.testTag("$tag:more"), onClick = onMore)
    }
}

/**
 * Focus and alerts: focus hours with VIP chats, quiet during calendar events, words to watch in muted chats, quiet for a chat that writes too much, the summary of the morning, reading aloud and the
 * mode of reception by battery. Everything is a choice kept on this phone; the people and the words are in the sealed file [TgLocal], the rest in numbers and flags ([CalmPrefs]).
 */
@Composable
fun CalmPage(local: TgLocal, nameOf: (Long) -> String = { "" }) {
    val context = LocalContext.current
    var c by remember { mutableStateOf(CalmPrefs.load(context)) }
    val data by local.data.collectAsState()
    fun change(n: CalmOptions) {
        val was = c
        c = n
        CalmPrefs.save(context, n)
        if (n.morning != was.morning || n.morningAt != was.morningAt) MorningAlarm.arm(context)
        if (n.batteryAuto != was.batteryAuto || n.batteryLow != was.batteryLow || n.batteryHigh != was.batteryHigh) {
            if (!n.batteryAuto) CalmPrefs.setLastMode(context, null)
            NotifyControl.apply(context)
        }
        if (!n.voice) CarVoice.stop()
    }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) change(c.copy(calendar = true)) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroText(stringResource(R.string.tg_l9_title).lowercase(currentLocale()), size = MetroType.Pivot, modifier = Modifier.semantics { heading() }.testTag("tg:c:title"))
        PageNote(stringResource(R.string.tg_l9_intro))

        // ---- 56: focus hours and VIP
        PageNote(stringResource(R.string.tg_l9_focus), Modifier.padding(top = 4.dp))
        Toggle(stringResource(R.string.tg_l9_focus_on), c.focus, "tg:c:focus", Modifier.fillMaxWidth()) { change(c.copy(focus = !c.focus)) }
        PageNote(stringResource(R.string.tg_l9_focus_note))
        if (c.focus) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..7).forEach { d ->
                    val bit = 1 shl (d - 1)
                    Toggle(DayOfWeek.of(d).getDisplayName(TextStyle.SHORT, currentLocale()).take(3), c.days and bit != 0, "tg:c:day:$d", Modifier.weight(1f)) { change(c.copy(days = c.days xor bit)) }
                }
            }
            Stepper(stringResource(R.string.tg_l9_from), hhmm(c.from), "tg:c:from", { change(c.copy(from = (c.from + 1410) % 1440)) }, { change(c.copy(from = (c.from + 30) % 1440)) })
            Stepper(stringResource(R.string.tg_l9_to), hhmm(c.to), "tg:c:to", { change(c.copy(to = (c.to + 1410) % 1440)) }, { change(c.copy(to = (c.to + 30) % 1440)) })
        }
        PageNote(stringResource(R.string.tg_l9_vip_title), Modifier.padding(top = 4.dp))
        PageNote(stringResource(R.string.tg_l9_vip_note))
        if (data.vips.isEmpty()) PageNote(stringResource(R.string.tg_l9_vip_none), Modifier.testTag("tg:c:vip:none"))
        data.vips.forEach { id ->
            val name = nameOf(id).ifBlank { id.toString() }
            MetroButton("✕  $name", Modifier.fillMaxWidth().testTag("tg:c:vip:$id")) { local.setVip(id, false) }
        }

        // ---- 99: calendar
        PageNote(stringResource(R.string.tg_l9_cal), Modifier.padding(top = 4.dp))
        Toggle(stringResource(R.string.tg_l9_cal_on), c.calendar, "tg:c:cal", Modifier.fillMaxWidth()) {
            when {
                c.calendar -> change(c.copy(calendar = false))
                CalendarBusy.granted(context) -> change(c.copy(calendar = true))
                // Asked here, at the touch, and never again by itself.
                else -> askCalendar.launch(Manifest.permission.READ_CALENDAR)
            }
        }
        PageNote(stringResource(R.string.tg_l9_cal_note))
        if (!c.calendar && !CalendarBusy.granted(context)) PageNote(stringResource(R.string.tg_l9_cal_denied), Modifier.testTag("tg:c:cal:denied"))

        // ---- 57: words
        PageNote(stringResource(R.string.tg_l9_kw_title), Modifier.padding(top = 4.dp))
        PageNote(stringResource(R.string.tg_l9_kw_note))
        var word by remember { mutableStateOf("") }
        MetroTextField(word, { word = it.take(CalmRules.MAX_KEYWORD) }, stringResource(R.string.tg_l9_kw_hint), Modifier.testTag("tg:c:kw:field"), plain = true)
        MetroButton(stringResource(R.string.tg_l9_kw_add), Modifier.fillMaxWidth().testTag("tg:c:kw:add")) { if (local.addKeyword(word)) word = "" }
        data.keywords.forEach { w -> MetroButton("✕  $w", Modifier.fillMaxWidth().testTag("tg:c:kw:rm:$w")) { local.removeKeyword(w) } }

        // ---- 58: a chat that writes too much
        PageNote(stringResource(R.string.tg_l9_smart), Modifier.padding(top = 4.dp))
        Toggle(stringResource(R.string.tg_l9_smart_on), c.smart, "tg:c:smart", Modifier.fillMaxWidth()) { change(c.copy(smart = !c.smart)) }
        PageNote(stringResource(R.string.tg_l9_smart_note))
        if (c.smart) {
            Stepper(stringResource(R.string.tg_l9_smart_count), c.smartCount.toString(), "tg:c:scount", { change(c.copy(smartCount = (c.smartCount - 5).coerceAtLeast(5))) }, { change(c.copy(smartCount = (c.smartCount + 5).coerceAtMost(200))) })
            Stepper(stringResource(R.string.tg_l9_smart_window), c.smartWindow.toString(), "tg:c:swindow", { change(c.copy(smartWindow = (c.smartWindow - 1).coerceAtLeast(1))) }, { change(c.copy(smartWindow = (c.smartWindow + 1).coerceAtMost(60))) })
            Stepper(stringResource(R.string.tg_l9_smart_quiet), c.smartQuiet.toString(), "tg:c:squiet", { change(c.copy(smartQuiet = (c.smartQuiet - 15).coerceAtLeast(5))) }, { change(c.copy(smartQuiet = (c.smartQuiet + 15).coerceAtMost(1440))) })
        }

        // ---- 55: summary of the morning
        PageNote(stringResource(R.string.tg_l9_morning), Modifier.padding(top = 4.dp))
        Toggle(stringResource(R.string.tg_l9_morning_on), c.morning, "tg:c:morning", Modifier.fillMaxWidth()) { change(c.copy(morning = !c.morning)) }
        PageNote(stringResource(R.string.tg_l9_morning_note))
        if (c.morning) Stepper(stringResource(R.string.tg_l9_morning_at), hhmm(c.morningAt), "tg:c:mat", { change(c.copy(morningAt = (c.morningAt + 1410) % 1440)) }, { change(c.copy(morningAt = (c.morningAt + 30) % 1440)) })

        // ---- 89: reading aloud
        PageNote(stringResource(R.string.tg_l9_voice), Modifier.padding(top = 4.dp))
        Toggle(stringResource(R.string.tg_l9_voice_on), c.voice, "tg:c:voice", Modifier.fillMaxWidth()) { change(c.copy(voice = !c.voice)) }
        PageNote(stringResource(R.string.tg_l9_voice_note))
        if (c.voice) Toggle(stringResource(R.string.tg_l9_voice_headset), c.voiceHeadset, "tg:c:voiceheadset", Modifier.fillMaxWidth()) { change(c.copy(voiceHeadset = !c.voiceHeadset)) }

        // ---- 95: the mode by battery
        PageNote(stringResource(R.string.tg_l9_bat), Modifier.padding(top = 4.dp))
        Toggle(stringResource(R.string.tg_l9_bat_on), c.batteryAuto, "tg:c:bat", Modifier.fillMaxWidth()) { change(c.copy(batteryAuto = !c.batteryAuto)) }
        PageNote(stringResource(R.string.tg_l9_bat_note))
        if (c.batteryAuto) {
            Stepper(stringResource(R.string.tg_l9_bat_high), "${c.batteryHigh}%", "tg:c:bhigh", { change(c.copy(batteryHigh = (c.batteryHigh - 5).coerceAtLeast(c.batteryLow + 5))) }, { change(c.copy(batteryHigh = (c.batteryHigh + 5).coerceAtMost(95))) })
            Stepper(stringResource(R.string.tg_l9_bat_low), "${c.batteryLow}%", "tg:c:blow", { change(c.copy(batteryLow = (c.batteryLow - 5).coerceAtLeast(5))) }, { change(c.copy(batteryLow = (c.batteryLow + 5).coerceAtMost(c.batteryHigh - 5))) })
        }
    }
}
