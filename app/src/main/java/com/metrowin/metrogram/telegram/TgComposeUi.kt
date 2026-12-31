package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.panel
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.chip
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroFont
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextBox
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.launch

private fun TextFieldValue.edited(e: TgEdit) = TextFieldValue(e.text, TextRange(e.start, e.end))

@Composable
private fun Glyph(text: String, color: Color, weight: FontWeight = FontWeight.SemiBold, italic: Boolean = false, decoration: TextDecoration? = null, mono: Boolean = false) =
    BasicText(text, style = TextStyle(color = color, fontSize = 16.sp, fontWeight = weight, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal, textDecoration = decoration, fontFamily = if (mono) FontFamily.Monospace else MetroFont))

/** A square button of the tools over the box: filled with the accent while [on]. */
@Composable
private fun ToolButton(label: String, description: String, tag: String, on: Boolean = false, style: @Composable (Color) -> Unit = { Glyph(label, it) }, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    Box(
        Modifier.size(44.dp).chip(on, accent, ink).semantics { selected = on }.metroPress(onClick = onClick)
            .semantics { contentDescription = description }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { style(if (on) onAccent() else ink) }
}

/**
 * The tools over the box of a message: the signs that style the selection (bold, italic, underline, strike, mono, spoiler, quote, link), the phrases kept for quick answers, the options of the
 * send (a time, the preview of the link), and where a group allows it the choice to send without sound. All of it is only about what is written; nothing here touches reading or writing states.
 */
@Composable
internal fun ComposeTools(box: TextFieldValue, onBox: (TextFieldValue) -> Unit, silent: Boolean?, onSilent: () -> Unit, onTemplates: () -> Unit, onOptions: () -> Unit, onSendAs: (() -> Unit)? = null) {
    val sel = box.selection
    fun mark(m: TgMarker) = onBox(box.edited(TgMarks.wrap(box.text, sel.min, sel.max, m)))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp).testTag("tg:tools"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ToolButton("B", stringResource(R.string.tg_c_bold), "tg:fmt:Bold", style = { Glyph("B", it, FontWeight.Bold) }) { mark(TgMarker.Bold) }
        ToolButton("I", stringResource(R.string.tg_c_italic), "tg:fmt:Italic", style = { Glyph("I", it, italic = true) }) { mark(TgMarker.Italic) }
        ToolButton("U", stringResource(R.string.tg_c_underline), "tg:fmt:Underline", style = { Glyph("U", it, decoration = TextDecoration.Underline) }) { mark(TgMarker.Underline) }
        ToolButton("S", stringResource(R.string.tg_c_strike), "tg:fmt:Strike", style = { Glyph("S", it, decoration = TextDecoration.LineThrough) }) { mark(TgMarker.Strike) }
        ToolButton("<>", stringResource(R.string.tg_c_mono), "tg:fmt:Mono", style = { Glyph("<>", it, mono = true) }) { mark(TgMarker.Mono) }
        ToolButton("||", stringResource(R.string.tg_c_spoiler), "tg:fmt:Spoiler") { mark(TgMarker.Spoiler) }
        ToolButton(">", stringResource(R.string.tg_c_quote), "tg:fmt:Quote") { onBox(box.edited(TgMarks.quote(box.text, sel.min, sel.max))) }
        ToolButton("[ ]", stringResource(R.string.tg_c_link), "tg:fmt:Link") { onBox(box.edited(TgMarks.link(box.text, sel.min, sel.max))) }
        ToolButton("⚡", stringResource(R.string.tg_c_templates), "tg:templates", onClick = onTemplates)
        ToolButton("⏰", stringResource(R.string.tg_c_options), "tg:options", onClick = onOptions)
        if (onSendAs != null) ToolButton("↪", stringResource(R.string.tg_a_as_btn), "tg:sendas", onClick = onSendAs)
        if (silent != null) ToolButton(if (silent) "🔕" else "🔔", stringResource(R.string.tg_c_silent), "tg:silent", on = silent, onClick = onSilent)
    }
}

/** The suggestions for what is typed: a line each, a touch puts it into the text. */
@Composable
internal fun Suggestions(list: List<TgSuggest>, onPick: (TgSuggest) -> Unit) {
    if (list.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).panel(controlShape(radius = 20.dp)).testTag("tg:suggest")) {
        list.take(5).forEach { s ->
            Row(Modifier.fillMaxWidth().metroPress(onClick = { onPick(s) }).padding(horizontal = 12.dp, vertical = 10.dp).testTag("tg:suggest:item"), verticalAlignment = Alignment.CenterVertically) {
                s.who?.let { TgAvatar(it, 28.dp, Modifier.padding(end = 10.dp), face = s.face) }
                MetroText(s.shown, size = 17.sp, weight = FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

/** A choice among a few, as the boxes of the theme and of the downloads: the one chosen is filled with the accent. */
@Composable
private fun <T> Choice(options: List<Pair<T, Int>>, now: T, tag: String, onPick: (T) -> Unit) {
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, label) ->
            val on = v == now
            Box(
                Modifier.weight(1f).semantics { selected = on }.metroPress(onClick = { onPick(v) }).chip(on, accent, ink).padding(vertical = 8.dp, horizontal = 2.dp).testTag("$tag:$v"),
                contentAlignment = Alignment.Center,
            ) { MetroText(stringResource(label), size = 13.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink, textAlign = TextAlign.Center, maxLines = 2) }
        }
    }
}

/**
 * What can be chosen for the next message besides its words: how the preview of a link goes (only when the text has an address), to send it later, and the list of the ones that wait.
 * [canSchedule] is false while the box is empty.
 */
@Composable
internal fun SendOptionsDialog(
    hasLink: Boolean, link: TgLinkOpt, onLink: (TgLinkOpt) -> Unit, canSchedule: Boolean, hasScheduled: Boolean, onSchedule: () -> Unit, onScheduled: () -> Unit, onClose: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    DialogFrame(onClose, title = stringResource(R.string.tg_c_options)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasLink) {
                PageNote(stringResource(R.string.tg_c_preview))
                val all = listOf(TgLinkOpt.Normal to R.string.tg_c_pv_normal, TgLinkOpt.Off to R.string.tg_c_pv_off, TgLinkOpt.Above to R.string.tg_c_pv_above, TgLinkOpt.Small to R.string.tg_c_pv_small, TgLinkOpt.Large to R.string.tg_c_pv_large)
                Choice(all.take(2), link, "tg:pv", onLink)
                Choice(all.drop(2), link, "tg:pv", onLink)
            }
            MetroButton(stringResource(R.string.tg_c_schedule), Modifier.fillMaxWidth().testTag("tg:opt:schedule"), ButtonRole.Primary) { if (canSchedule) onSchedule() }
            if (!canSchedule) PageNote(stringResource(R.string.tg_c_schedule_empty), Modifier.testTag("tg:opt:empty"))
            if (hasScheduled) MetroButton(stringResource(R.string.tg_c_scheduled), Modifier.fillMaxWidth().testTag("tg:opt:list"), onClick = onScheduled)
            extra()
            MetroButton(stringResource(R.string.tg_c_done), Modifier.fillMaxWidth().testTag("tg:opt:done"), onClick = onClose)
        }
    }
}

/** A wheel of values as on Windows Phone: the chosen one in a tile of the accent, the one before above and the one after below; a touch or a drag turns it. */
@Composable
internal fun Stepper(text: String, tag: String, onMinus: () -> Unit, onPlus: () -> Unit, before: String = "−", after: String = "+", modifier: Modifier = Modifier) {
    val less by rememberUpdatedState(onMinus)
    val more by rememberUpdatedState(onPlus)
    Column(
        modifier.pointerInput(Unit) {
            var gone = 0f
            detectVerticalDragGestures(onDragStart = { gone = 0f }) { change, d ->
                change.consume()
                gone += d
                // The wheel follows the finger: down brings the one before.
                while (gone > 40.dp.toPx()) { gone -= 40.dp.toPx(); less() }
                while (gone < -40.dp.toPx()) { gone += 40.dp.toPx(); more() }
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val faint = LocalMetroColors.current.subtle
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).border(2.dp, faint.copy(alpha = 0.4f), controlShape(radius = 20.dp)).metroPress(onClick = onMinus).label(R.string.tg_a11y_less).testTag("$tag:minus"), contentAlignment = Alignment.Center) { MetroText(before, size = 16.sp, color = faint, maxLines = 1, textAlign = TextAlign.Center) }
        Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).background(LocalAccent.current, controlShape(radius = 20.dp)).padding(4.dp), contentAlignment = Alignment.Center) { MetroText(text, Modifier.testTag("$tag:text"), size = 24.sp, weight = FontWeight.SemiBold, color = onAccent(), textAlign = TextAlign.Center, maxLines = 2) }
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).border(2.dp, faint.copy(alpha = 0.4f), controlShape(radius = 20.dp)).metroPress(onClick = onPlus).label(R.string.tg_a11y_more).testTag("$tag:plus"), contentAlignment = Alignment.Center) { MetroText(after, size = 16.sp, color = faint, maxLines = 1, textAlign = TextAlign.Center) }
    }
}

/**
 * Picks a day and a time by steps (a day, an hour, five minutes), or one of two quick choices; [onPick] gets seconds since 1970, which are at least [TgWhen.MIN_SECONDS] ahead.
 * [online] offers "when online" (a private chat: it goes when the other person is next online).
 */
@Composable
internal fun SchedulePicker(initial: Long, online: Boolean, onPick: (Long) -> Unit, onOnline: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis() / 1000
    var at by remember { mutableStateOf(if (initial > now + TgWhen.MIN_SECONDS) initial else TgWhen.shift(now, hours = 1).let { it - it % 60 }) }
    val z = Instant.ofEpochSecond(at).atZone(zone)
    val ok = TgWhen.valid(at, now)
    DialogFrame(onClose, title = stringResource(R.string.tg_c_when)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            fun day(t: Long) = DateUtils.formatDateTime(context, t * 1000, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
            fun two(n: Int) = "%02d".format(n)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Stepper(day(at), "tg:when:day", { at = TgWhen.shift(at, days = -1) }, { at = TgWhen.shift(at, days = 1) }, day(TgWhen.shift(at, days = -1)), day(TgWhen.shift(at, days = 1)), Modifier.weight(2f))
                Stepper(two(z.hour), "tg:when:hour", { at = TgWhen.shift(at, hours = -1) }, { at = TgWhen.shift(at, hours = 1) }, two((z.hour + 23) % 24), two((z.hour + 1) % 24), Modifier.weight(1f))
                Stepper(two(z.minute), "tg:when:min", { at = TgWhen.shift(at, minutes = -5) }, { at = TgWhen.shift(at, minutes = 5) }, two((z.minute + 55) % 60), two((z.minute + 5) % 60), Modifier.weight(1f))
            }
            MetroText(DateFormat.getTimeFormat(context).format(Date(at * 1000)), Modifier.fillMaxWidth().testTag("tg:when:shown"), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, textAlign = TextAlign.Center)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MetroButton(stringResource(R.string.tg_c_in_hour), Modifier.weight(1f).testTag("tg:when:hourahead")) { at = TgWhen.shift(now, hours = 1).let { it - it % 60 } }
                MetroButton(stringResource(R.string.tg_c_tomorrow), Modifier.weight(1f).testTag("tg:when:tomorrow")) { at = TgWhen.tomorrowAt(now, 9, zone) }
            }
            if (!ok) PageNote(stringResource(R.string.tg_c_when_bad), Modifier.testTag("tg:when:bad"))
            if (online) MetroButton(stringResource(R.string.tg_c_when_online), Modifier.fillMaxWidth().testTag("tg:when:online"), onClick = onOnline)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_c_set), Modifier.weight(1f).testTag("tg:when:ok"), ButtonRole.Primary) { if (ok) onPick(at) }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:when:no"), onClick = onClose)
            }
        }
    }
}

/** The messages of the open chat that wait for their time: change the time, send now, or take back. */
@Composable
internal fun ScheduledDialog(store: TgStore, online: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var moving by remember { mutableStateOf<TgBubble?>(null) }
    val items by produceState(emptyList<TgBubble>(), refresh) { value = store.scheduled() }
    DialogFrame(onClose, title = stringResource(R.string.tg_c_scheduled)) {
        if (items.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:sched:empty"))
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()).testTag("tg:sched"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items.forEach { b ->
                Column(Modifier.fillMaxWidth().testTag("tg:sched:item")) {
                    val whenText = if (b.scheduled > 0) DateUtils.formatDateTime(context, b.scheduled * 1000L, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL) else stringResource(R.string.tg_c_when_online)
                    MetroText(whenText, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1, modifier = Modifier.testTag("tg:sched:when"))
                    MetroText(lineOf(b.kind, b.text), size = 16.sp, weight = FontWeight.Normal, maxLines = 3)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetroButton(stringResource(R.string.tg_c_change), Modifier.weight(1f).testTag("tg:sched:change")) { moving = b }
                        MetroButton(stringResource(R.string.tg_c_send_now), Modifier.weight(1f).testTag("tg:sched:now")) { scope.launch { store.sendScheduledNow(b.id); refresh++ } }
                        MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f).testTag("tg:sched:delete"), ButtonRole.Danger) { scope.launch { store.cancelScheduled(b.id); refresh++ } }
                    }
                }
            }
        }
    }
    moving?.let { b ->
        SchedulePicker(b.scheduled.toLong(), online, onPick = { at -> moving = null; scope.launch { store.reschedule(b.id, at); refresh++ } }, onOnline = { moving = null }, onClose = { moving = null })
    }
}

/** The part of a message to answer: its words, which can be selected and not changed; the selection becomes the quote. */
@Composable
internal fun QuoteDialog(b: TgBubble, onQuote: (TgQuote) -> Unit, onClose: () -> Unit) {
    var tf by remember { mutableStateOf(TextFieldValue(b.text)) }
    val q = TgMarks.quoteOf(b.text, tf.selection.min, tf.selection.max)
    DialogFrame(onClose, title = stringResource(R.string.tg_c_quote_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_c_quote_help))
            Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) { MetroTextBox(tf, { tf = it }, "", Modifier.testTag("tg:quote:text"), readOnly = true) }
            MetroButton(stringResource(R.string.tg_c_quote_use), Modifier.fillMaxWidth().testTag("tg:quote:use"), ButtonRole.Primary) { q?.let(onQuote) }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:quote:no"), onClick = onClose)
        }
    }
}

/** The phrases kept for quick answers: a touch puts one into the box with its places filled ([fill]); a new one is kept on this phone only. */
@Composable
internal fun TemplatesDialog(start: String, fill: (String) -> String, onPick: (String) -> Unit, onClose: () -> Unit) {
    val book = TgBook.of(LocalContext.current)
    var refresh by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(start) }
    val list = remember(refresh) { book.all() }
    DialogFrame(onClose, title = stringResource(R.string.tg_c_templates)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.isEmpty()) PageNote(stringResource(R.string.tg_c_tpl_empty), Modifier.testTag("tg:tpl:empty"))
            Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).testTag("tg:tpl")) {
                list.forEach { t ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MetroText(t.text.replace('\n', ' '), Modifier.weight(1f).metroPress(onClick = { onPick(fill(t.text)) }).padding(vertical = 10.dp).testTag("tg:tpl:item"), size = 17.sp, weight = FontWeight.Normal, maxLines = 2)
                        MetroText("✕", Modifier.metroPress(onClick = { book.remove(t.id); refresh++ }).padding(12.dp).label(R.string.tg_a11y_remove).testTag("tg:tpl:remove"), size = 18.sp, weight = FontWeight.SemiBold)
                    }
                }
            }
            PageNote(stringResource(R.string.tg_c_tpl_help))
            MetroTextField(draft, { draft = it.take(TgStore.MAX_TEXT) }, stringResource(R.string.tg_c_tpl_new), Modifier.testTag("tg:tpl:field"), capital = KeyboardCapitalization.Sentences, singleLine = false)
            MetroButton(stringResource(R.string.tg_c_tpl_keep), Modifier.fillMaxWidth().testTag("tg:tpl:keep")) { if (book.put(draft)) { draft = ""; refresh++ } }
            MetroButton(stringResource(R.string.tg_c_done), Modifier.fillMaxWidth().testTag("tg:tpl:done"), onClick = onClose)
        }
    }
}
