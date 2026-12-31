package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.TgReminders
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.clockText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.whenText
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun today() = LocalDate.now().toEpochDay()

@Composable
private fun Section(title: Int) = MetroText(stringResource(title), Modifier.padding(top = 8.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)

/** One entry: a line in two, a touch opens it, [action] sits under it. */
@Composable
private fun Entry(title: String, text: String, tag: String, onClick: () -> Unit, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().testTag(tag)) {
        Column(Modifier.fillMaxWidth().metroPress(onClick = onClick).padding(vertical = 4.dp)) {
            MetroText(title, size = 18.sp, weight = FontWeight.Light, maxLines = 1)
            if (text.isNotEmpty()) MetroText(text, size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 3)
        }
        if (action != null) MetroButton(action, Modifier.testTag("$tag:act"), onClick = onAction)
    }
}

private fun money(cents: Long) = "%.2f".format(cents / 100.0)

/** The desk: who waits for an answer, the pieces pinned, the threads, what is owed, and the list of chats of the past days. */
@Composable
internal fun TgDeskPage(s: TgSession, onOpen: (Long) -> Unit) {
    val local by s.store.local.data.collectAsState()
    val main by s.store.main.collectAsState()
    val context = LocalContext.current
    val waiting = remember(main, local.more.done) { waitingForMe(main, System.currentTimeMillis() / 1000, local.more.done) }
    val noReply = stringResource(R.string.tg_x_no_reply)
    var day by remember { mutableIntStateOf(-1) }
    AccountPage(R.string.tg_x_desk, "tg:desk") {
        Section(R.string.tg_x_waiting)
        if (waiting.isEmpty()) PageNote(stringResource(R.string.tg_x_nothing))
        waiting.forEach { r -> Entry(r.title, whenText(r.date * 1000L) + " · " + lineOf(r.preview.kind, r.preview.text), "tg:desk:wait", { onOpen(r.id) }, noReply) { s.store.local.more { it.copy(done = it.done + (r.id to r.date)) } } }

        val pins = local.more.pins
        val remove = stringResource(R.string.tg_x_remove)
        pins.filter { it.cents == 0L }.groupBy { it.board }.toSortedMap().forEach { (board, list) ->
            if (board.isEmpty()) Section(R.string.tg_x_pins) else MetroText(board, Modifier.padding(top = 8.dp), size = 18.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            list.sortedBy { it.date }.forEach { p -> Entry(p.title + " · " + whenText(p.date * 1000L), p.text, "tg:desk:pin", { onOpen(p.chatId) }, remove) { s.store.local.unpin(p) } }
        }
        val debts = pins.filter { it.cents != 0L }
        if (debts.isNotEmpty()) {
            Section(R.string.tg_x_debts)
            debts.groupBy { it.chatId }.values.forEach { list ->
                val sum = list.sumOf { it.cents }
                MetroText(list.last().title + ": " + stringResource(if (sum >= 0) R.string.tg_x_owes_me else R.string.tg_x_i_owe, money(kotlin.math.abs(sum))), size = 18.sp, weight = FontWeight.SemiBold)
                list.forEach { p -> Entry(money(p.cents), p.text, "tg:desk:debt", { onOpen(p.chatId) }, stringResource(R.string.tg_x_settled)) { s.store.local.unpin(p) } }
            }
        }

        val snaps = local.more.snaps.asReversed()
        if (snaps.isNotEmpty()) {
            Section(R.string.tg_x_past)
            PageNote(stringResource(R.string.tg_x_past_note))
            snaps.forEachIndexed { i, snap ->
                MetroButton(LocalDate.ofEpochDay(snap.day).toString(), Modifier.fillMaxWidth().testTag("tg:desk:day")) { day = if (day == i) -1 else i }
                if (day == i) snap.chats.forEach { (id, title) -> MetroText(title, Modifier.fillMaxWidth().metroPress(onClick = { onOpen(id) }).padding(vertical = 4.dp), size = 18.sp, weight = FontWeight.Light, maxLines = 1) }
            }
        }
    }
}

/** A look back at one chat, computed on the phone from its last messages. */
@Composable
internal fun TgInsightPage(chatId: Long, s: TgSession, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var drop by remember { mutableStateOf<TgBubble?>(null) }
    var refused by remember { mutableStateOf(false) }
    val all by produceState<List<TgBubble>?>(null, chatId, tick) { value = s.store.history(chatId) }
    AccountPage(R.string.tg_x_insight, "tg:insight") {
        val list = all
        if (list == null) { PageNote(stringResource(R.string.tg_x_loading)); return@AccountPage }
        val found = remember(list) { listOf(unanswered(list), sinceMine(list), sentPrivate(list)) }
        val versions = remember(list) { fileVersions(list) }
        PageNote(stringResource(R.string.tg_x_insight_note, list.size))
        fun words(b: TgBubble) = when (val m = b.media) { is TgMedia.Doc -> m.name; is TgMedia.Card -> m.name + " " + m.phone; is TgMedia.Place -> m.name.ifEmpty { "${m.lat}, ${m.lon}" }; else -> b.text }
        @Composable
        fun lines(title: Int, items: List<TgBubble>, tag: String, action: Int? = null) {
            Section(title)
            if (items.isEmpty()) PageNote(stringResource(R.string.tg_x_nothing))
            items.takeLast(30).reversed().forEach { b ->
                Entry(listOfNotNull(b.sender, whenText(b.date * 1000L)).joinToString(" · "), words(b), tag, { onOpen(chatId) }, action?.let { stringResource(it) }) { drop = b }
            }
        }
        lines(R.string.tg_x_unanswered, found[0], "tg:insight:q")
        lines(R.string.tg_x_since, found[1], "tg:insight:since")
        Section(R.string.tg_x_versions)
        if (versions.isEmpty()) PageNote(stringResource(R.string.tg_x_nothing))
        versions.forEach { v ->
            MetroText((v.last().media as TgMedia.Doc).name, size = 18.sp, weight = FontWeight.SemiBold, maxLines = 1)
            v.forEachIndexed { i, b -> Entry("${i + 1}. " + whenText(b.date * 1000L), words(b), "tg:insight:ver", { onOpen(chatId) }) }
        }
        lines(R.string.tg_x_private, found[2], "tg:insight:mine", R.string.tg_delete)
        if (refused) PageNote(stringResource(R.string.tg_x_not_deleted))
    }
    drop?.let { b ->
        ConfirmDialog(stringResource(R.string.tg_x_delete_all), stringResource(R.string.tg_x_delete_all_ask), stringResource(R.string.tg_delete), "tg:insight:del",
            { drop = null; scope.launch { refused = !s.store.takeBack(chatId, b.id); tick++ } }, { drop = null })
    }
}

/** Puts one message on the desk: with a name it joins that thread, with an amount it is a debt. */
@Composable
internal fun PinDialog(chatId: Long, title: String, b: TgBubble, local: TgLocal, onClose: () -> Unit) {
    var board by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val data by local.data.collectAsState()
    val text = b.text.ifEmpty { (b.media as? TgMedia.Doc)?.name.orEmpty() }.take(200)
    DialogFrame(onClose, title = stringResource(R.string.tg_x_pin)) {
        Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(board, { board = it.take(40) }, stringResource(R.string.tg_x_board), Modifier.testTag("tg:pin:board"))
            data.more.pins.map { it.board }.filter { it.isNotEmpty() }.distinct().forEach { name -> MetroButton(name, Modifier.fillMaxWidth()) { board = name } }
            MetroTextField(amount, { amount = it.take(12) }, stringResource(R.string.tg_x_amount), Modifier.testTag("tg:pin:amount"))
            PageNote(stringResource(R.string.tg_x_amount_note))
            MetroButton(stringResource(R.string.tg_x_save), Modifier.fillMaxWidth().testTag("tg:pin:ok"), ButtonRole.Primary) {
                local.pin(TgPin(chatId, b.id, board.trim(), title.take(60), text, b.date, cents(amount)))
                onClose()
            }
        }
    }
}

private fun offsetText(min: Int) = "UTC" + (if (min < 0) "-" else "+") + "%d:%02d".format(kotlin.math.abs(min) / 60, kotlin.math.abs(min) % 60)
private fun myOffset() = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000

/** The rows of the page of information of a chat: their time zone, the minutes a day, the walkie-talkie that ends by itself, the look back. */
@Composable
internal fun MoreInfoRows(chatId: Long, kind: TgChatKind, s: TgSession, onRoute: (TgRoute) -> Unit) {
    val local by s.store.local.data.collectAsState()
    val more = local.more
    if (kind == TgChatKind.Private) {
        val zone = more.zones[chatId]
        fun set(z: Int?) { s.store.local.more { it.copy(zones = if (z == null) it.zones - chatId else it.zones + (chatId to z.coerceIn(-12 * 60, 14 * 60))) } }
        PageNote(stringResource(R.string.tg_x_zone) + ": " + if (zone == null) stringResource(R.string.tg_x_off) else offsetText(zone) + " · " + clockText(LocalContext.current, Math.floorMod(System.currentTimeMillis() / 60_000 + zone, 1440L).toInt()))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton("−", Modifier.weight(1f).testTag("tg:info:zone:less")) { set((zone ?: myOffset()) - 30) }
            MetroButton("+", Modifier.weight(1f).testTag("tg:info:zone:more")) { set((zone ?: myOffset()) + 30) }
            MetroButton(stringResource(R.string.tg_x_off), Modifier.weight(1f)) { set(null) }
        }
    }
    val budget = more.budget[chatId] ?: 0
    val minutes = stringResource(R.string.tg_x_minutes, budget)
    MetroButton(stringResource(R.string.tg_x_budget) + ": " + if (budget == 0) stringResource(R.string.tg_x_off) else minutes, Modifier.fillMaxWidth().testTag("tg:info:budget"), mark = com.metrowin.metrogram.ui.Mark.Clock) {
        val steps = listOf(0, 5, 15, 30, 60)
        val next = steps[(steps.indexOf(budget) + 1) % steps.size]
        s.store.local.more { it.copy(budget = if (next == 0) it.budget - chatId else it.budget + (chatId to next)) }
    }
    if (chatId in local.walkie) {
        val until = more.walkieUntil[chatId]
        val at = until?.let { whenText(it) }
        MetroButton(stringResource(R.string.tg_x_walkie_end) + ": " + (at ?: stringResource(R.string.tg_x_off)), Modifier.fillMaxWidth().testTag("tg:info:walkie:end"), mark = com.metrowin.metrogram.ui.Mark.Clock) {
            val now = System.currentTimeMillis()
            // Off, then 15 minutes, then 60, then off again.
            val next = when { until == null -> now + 15 * 60_000; until - now <= 15 * 60_000 -> now + 60 * 60_000; else -> null }
            s.store.local.more { it.copy(walkieUntil = if (next == null) it.walkieUntil - chatId else it.walkieUntil + (chatId to next)) }
        }
    }
    MetroButton(stringResource(R.string.tg_x_insight), Modifier.fillMaxWidth().testTag("tg:info:insight"), mark = com.metrowin.metrogram.ui.Mark.Chart) { onRoute(TgRoute.Insight(chatId)) }
}

/**
 * The lines over the box of a conversation: it is night there, a promise to be reminded of, times that can become a poll. None of them does anything until it is touched.
 * It also counts the minutes of a chat with a budget and ends a walkie-talkie whose time is over.
 */
@Composable
internal fun MoreBars(chatId: Long, c: TgConv?, s: TgSession, promise: Long?, onPromise: (Boolean) -> Unit, onSchedule: (() -> Unit)?, onPoll: (List<String>) -> Unit) {
    val local by s.store.local.data.collectAsState()
    val context = LocalContext.current
    val more = local.more

    val until = more.walkieUntil[chatId]
    LaunchedEffect(chatId, until) { if (until != null) { delay(until - System.currentTimeMillis()); s.store.local.walkie(chatId, false) } }

    val budget = more.budget[chatId]
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(chatId, budget) {
        if (budget != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { delay(15_000); withContext(Dispatchers.IO) { s.store.local.addSpent(chatId, 15, today()) } }
        }
    }
    if (more.over(chatId, today())) Bar(stringResource(R.string.tg_x_budget_over), "tg:bar:budget")

    val zone = more.zones[chatId]
    if (zone != null && nightThere(zone, System.currentTimeMillis() / 1000)) {
        Bar(stringResource(R.string.tg_x_night, clockText(context, Math.floorMod(System.currentTimeMillis() / 60_000 + zone, 1440L).toInt())), "tg:bar:night", onSchedule?.let { stringResource(R.string.tg_x_schedule) }) { onSchedule?.invoke() }
    }
    if (promise != null) Bar(stringResource(R.string.tg_x_promise), "tg:bar:promise", stringResource(R.string.tg_x_remind), onClose = { onPromise(false) }) { onPromise(true) }

    if (c?.kind == TgChatKind.Group && c.canWrite) {
        val times = remember(c.bubbles) { proposedTimes(c.bubbles) }
        var closed by remember(chatId) { mutableStateOf<List<String>>(emptyList()) }
        if (times.size >= 2 && times != closed) Bar(stringResource(R.string.tg_x_times, times.size), "tg:bar:poll", stringResource(R.string.tg_x_poll), onClose = { closed = times }) { onPoll(times) }
    }
}

@Composable
private fun Bar(text: String, tag: String, action: String? = null, onClose: (() -> Unit)? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).testTag(tag), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        MetroText(text, Modifier.weight(1f), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 2)
        if (action != null) MetroButton(action, Modifier.testTag("$tag:act"), onClick = onAction)
        if (onClose != null) MetroText("×", Modifier.metroPress(onClick = onClose).padding(horizontal = 10.dp, vertical = 6.dp).label(R.string.tg_a11y_remove), size = 22.sp)
    }
}

/** Keeps the promise as a reminder of this chat (a place of its own, so that it covers no other reminder). */
internal fun remindPromise(context: android.content.Context, local: TgLocal, chatId: Long, title: String, after: Long) {
    val now = System.currentTimeMillis() / 1000
    TgReminders.schedule(context, local.readLater(chatId, -now, now + after, title))
}
