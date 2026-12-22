package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.onAccent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.background
import androidx.compose.ui.text.input.ImeAction
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch
import com.metrowin.metrogram.ui.currentLocale

/** One message as a line to read: who, when, what (read only; nothing here changes a message). */
@Composable
internal fun MessageLine(b: TgBubble, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val me = stringResource(R.string.tg_o_from_me)
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        MetroText(
            (if (b.outgoing) me else b.sender ?: "") .let { if (it.isEmpty()) "" else "$it · " } + DateUtils.formatDateTime(context, b.date * 1000L, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL),
            size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1,
        )
        MetroText(lineOf(b.kind, b.text), size = 16.sp, weight = FontWeight.Normal, maxLines = 4)
    }
}

/**
 * The timeline of a chat: go to a date, the same day of the years before ("on this day"), and the days that have messages, newest first. A touch on a day shows its messages, read only,
 * as Telegram gives them (the conversation itself is not moved: it keeps its place and its read marks).
 */
@Composable
internal fun TgTimelinePage(chatId: Long, startDay: Long, s: TgSession, onFind: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val today = remember { LocalDate.now(zone) }
    var picked by remember { mutableStateOf(if (startDay != 0L) LocalDate.ofEpochDay(startDay) else today) }
    var shown by remember { mutableStateOf(if (startDay != 0L) picked else null) }
    val items by produceState<List<TgBubble>?>(null, shown) { value = null; shown?.let { value = s.organize.day(chatId, it, zone) } }
    val thatDay by produceState(emptyList<TgThatDay>(), chatId) { value = s.organize.thatDay(chatId, today, zone = zone) }
    var days by remember { mutableStateOf<List<TgDay>?>(null) }
    var next by remember { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(chatId) { val c = s.organize.calendar(chatId, 0, zone); days = c.days; next = c.next }
    val context = LocalContext.current
    fun show(d: LocalDate) { picked = d; shown = d }
    fun fmt(d: LocalDate) = DateUtils.formatDateTime(context, d.atStartOfDay(zone).toEpochSecond() * 1000, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
    AccountPage(R.string.tg_o_timeline, "tg:tl") {
        MetroText(s.store.chatOf(chatId)?.title.orEmpty(), size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
        PageNote(stringResource(R.string.tg_o_timeline_note))
        MetroButton(stringResource(R.string.tg_o_find), Modifier.fillMaxWidth().testTag("tg:tl:find"), onClick = onFind)

        PageNote(stringResource(R.string.tg_o_date_go))
        val names = currentLocale()
        fun name(d: LocalDate) = d.month.getDisplayName(TextStyle.SHORT_STANDALONE, names)
        val dayBefore = picked.minusDays(1).dayOfMonth.toString()
        val dayAfter = picked.plusDays(1).dayOfMonth.toString()
        val monthBefore = name(picked.minusMonths(1))
        val monthAfter = name(picked.plusMonths(1))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            Stepper(picked.dayOfMonth.toString(), "tg:tl:day", { picked = picked.minusDays(1) }, { if (picked < today) picked = picked.plusDays(1) }, dayBefore, dayAfter, Modifier.weight(1f))
            Stepper(picked.month.getDisplayName(TextStyle.FULL_STANDALONE, currentLocale()), "tg:tl:month", { picked = picked.minusMonths(1) }, { if (picked.plusMonths(1) <= today) picked = picked.plusMonths(1) }, monthBefore, monthAfter, Modifier.weight(2f))
            Stepper(picked.year.toString(), "tg:tl:year", { picked = picked.minusYears(1) }, { if (picked.plusYears(1) <= today) picked = picked.plusYears(1) }, (picked.year - 1).toString(), (picked.year + 1).toString(), Modifier.weight(1f))
        }
        MetroButton(stringResource(R.string.tg_o_date_open, fmt(picked)), Modifier.fillMaxWidth().testTag("tg:tl:go"), ButtonRole.Primary) { shown = picked }

        shown?.let { d ->
            MetroText(fmt(d), Modifier.testTag("tg:tl:shown"), size = 20.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            if (items?.isEmpty() == true) PageNote(stringResource(R.string.tg_o_day_none), Modifier.testTag("tg:tl:daynone"))
            items.orEmpty().forEach { MessageLine(it, Modifier.testTag("tg:tl:msg")) }
        }

        if (thatDay.isNotEmpty()) {
            PageNote(stringResource(R.string.tg_o_that_day), Modifier.padding(top = 6.dp))
            thatDay.forEach { t ->
                Column(Modifier.fillMaxWidth().metroPress(onClick = { show(t.date) }).padding(vertical = 4.dp).testTag("tg:tl:that")) {
                    MetroText(t.year.toString(), size = 20.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                    MetroText(lineOf(t.bubbles.first().kind, t.bubbles.first().text), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
                }
            }
        }

        PageNote(stringResource(R.string.tg_o_days), Modifier.padding(top = 6.dp))
        if (days?.isEmpty() == true) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:tl:none"))
        days.orEmpty().chunked(3).forEach { part ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                part.forEach { d ->
                    val small = remember(d.thumb) { d.thumb?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() } }
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f).aspectRatio(1f).background(LocalAccent.current).metroPress(onClick = { show(d.day) }).testTag("tg:tl:dayrow")) {
                        small?.let { androidx.compose.foundation.Image(it, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop, alpha = 0.55f) }
                        Column(Modifier.padding(6.dp)) {
                            MetroText(d.day.dayOfMonth.toString(), size = 30.sp, weight = FontWeight.Light, color = onAccent())
                            MetroText(fmt(d.day), size = 11.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 2)
                        }
                        MetroText(stringResource(R.string.tg_o_day_count, d.count), Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(6.dp), size = 11.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
                    }
                }
                repeat(3 - part.size) { androidx.compose.foundation.layout.Box(Modifier.weight(1f)) }
            }
        }
        if (next != 0L) MetroButton(stringResource(R.string.tg_o_more), Modifier.fillMaxWidth().testTag("tg:tl:more")) {
            scope.launch { val c = s.organize.calendar(chatId, next, zone); days = days.orEmpty() + c.days; next = c.next }
        }
    }
}

/** Search in one chat by words, by type of content and by person; a touch on a result goes to its day in the timeline. */
@Composable
internal fun TgFindPage(chatId: Long, s: TgSession, onDay: (LocalDate) -> Unit) {
    val zone = ZoneId.systemDefault()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(TgFind.All) }
    var person by remember { mutableStateOf<TgPerson?>(null) }
    var picking by remember { mutableStateOf(false) }
    var personQuery by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<TgBubble>?>(null) }
    var next by remember { mutableLongStateOf(0L) }
    val c = s.store.chatOf(chatId)
    val channel = (c?.type as? org.drinkless.tdlib.TdApi.ChatTypeSupergroup)?.isChannel == true
    val people by produceState(emptyList<TgPerson>(), picking, personQuery) { value = if (picking) s.organize.people(chatId, personQuery) else emptyList() }
    val me = stringResource(R.string.tg_o_from_me)
    val anyone = stringResource(R.string.tg_o_from_anyone)
    fun run(more: Boolean) {
        scope.launch {
            val r = s.organize.find(chatId, query, kind, person?.userId ?: 0, if (more) next else 0)
            results = if (more) results.orEmpty() + r.bubbles else r.bubbles
            next = r.next
        }
    }
    AccountPage(R.string.tg_o_find, "tg:find") {
        MetroText(c?.title.orEmpty(), size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
        MetroTextField(query, { query = it.take(100) }, stringResource(R.string.tg_o_find_hint), Modifier.testTag("tg:find:field"), action = ImeAction.Search, onSearch = { run(false) })
        PageNote(stringResource(R.string.tg_o_type))
        TgFind.entries.chunked(3).forEach { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                r.forEach { k -> Choice(stringResource(findLabel(k)), kind == k, "tg:find:type:${k.name}", Modifier.weight(1f)) { kind = k } }
                repeat(3 - r.size) { Box(Modifier.weight(1f)) }
            }
        }
        if (!channel) {
            PageNote(stringResource(R.string.tg_o_from))
            MetroButton(person?.let { p -> if (p.name.isEmpty()) me else p.name } ?: anyone, Modifier.fillMaxWidth().testTag("tg:find:person")) { picking = !picking }
            if (picking) {
                MetroTextField(personQuery, { personQuery = it.take(40) }, stringResource(R.string.tg_search), Modifier.testTag("tg:find:personfield"), action = ImeAction.Search)
                MetroButton(anyone, Modifier.fillMaxWidth().testTag("tg:find:anyone")) { person = null; picking = false }
                people.forEach { p ->
                    MetroText(
                        if (p.name.isEmpty()) me else p.name, Modifier.fillMaxWidth().metroPress(onClick = { person = p; picking = false }).padding(vertical = 8.dp).testTag("tg:find:pick"),
                        size = 18.sp, weight = FontWeight.Normal, maxLines = 1,
                    )
                }
            }
        }
        MetroButton(stringResource(R.string.tg_o_find_go), Modifier.fillMaxWidth().testTag("tg:find:go"), ButtonRole.Primary) { run(false) }
        val r = results
        if (r != null && r.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:find:none"))
        r.orEmpty().forEach { b -> MessageLine(b, Modifier.metroPress(onClick = { onDay(TgDays.dayOf(b.date.toLong(), zone)) }).testTag("tg:find:result")) }
        if (next != 0L && r != null) MetroButton(stringResource(R.string.tg_o_more), Modifier.fillMaxWidth().testTag("tg:find:more")) { run(true) }
    }
}

internal fun findLabel(k: TgFind): Int = when (k) {
    TgFind.All -> R.string.tg_o_type_all
    TgFind.Photo -> R.string.tg_o_type_photo
    TgFind.Video -> R.string.tg_o_type_video
    TgFind.Document -> R.string.tg_o_type_file
    TgFind.Audio -> R.string.tg_o_type_audio
    TgFind.Voice -> R.string.tg_o_type_voice
    TgFind.Link -> R.string.tg_o_type_link
    TgFind.Animation -> R.string.tg_o_type_gif
}
