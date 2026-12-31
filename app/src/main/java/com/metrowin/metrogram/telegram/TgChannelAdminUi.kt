package com.metrowin.metrogram.telegram

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.panel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private enum class Desk { Write, Preview, Others, Drafts, Ideas, Checklist, Schedule, Links, Comments }

/** The lists of one channel kept with the other lists of its chat. */
private const val DRAFTS = "drafts"
private const val IDEAS = "ideas"
private const val CHECK = "check"

private fun textContent(text: String) = TdApi.InputMessageText(TdApi.FormattedText(text, emptyArray()), null, false)

/** [signature] under [text], once. */
fun signed(text: String, signature: String): String =
    if (signature.isBlank() || text.trimEnd().endsWith(signature.trim())) text else text.trimEnd() + "\n\n" + signature.trim()

/** What is wrong with the links of a draft: the address and the name it looks like (or the address alone when it hides where it goes). */
fun linkTrouble(text: String): List<String> = linksIn(text).filter { url ->
    val host = TgLinkClean.hostOf(url)
    host.isEmpty() || TgScam.lookalike(host) != null || host.startsWith("xn--") || "@" in url.substringAfter("://").substringBefore('/') || url.startsWith("http://")
}

private fun publish(context: Context, store: TgStore, chats: List<Long>, text: String, silent: Boolean) {
    chats.forEach { id ->
        val pref = store.local.channelPref(id)
        val body = signed(text, pref.signature).take(4096)
        store.fire(TdApi.SendMessage(id, null, null, TdApi.MessageSendOptions().apply { disableNotification = silent }, null, textContent(body)))
        if (pref.remindDays > 0) keepInTouch(context, store, id, context.getString(R.string.tg_ch_publish_reminder), pref.remindDays)
    }
    MetroToast.show(context, R.string.tg_cp_sent)
}

/** The desk of who runs a channel: write and publish, what is scheduled, the links, the comments. */
@Composable
internal fun ChannelAdminDialog(chatId: Long, title: String, s: TgSession, onGo: (Long) -> Unit, onClose: () -> Unit) {
    val store = s.store
    val local = store.local
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val data by local.data.collectAsState()
    val pref = data.channel.pref(chatId)
    val lists = data.plus[chatId] ?: TgChatPlus()
    fun edit(f: (TgChannelPref) -> TgChannelPref) { local.editChannel(chatId, f) }
    fun add(kind: String, text: String) { local.editPlus(chatId) { it.add(kind, TgItem(text)) } }
    fun drop(kind: String, item: TgItem) { local.editPlus(chatId) { it.withList(kind, it.list(kind) - item) } }
    var page by remember { mutableStateOf(Desk.Write) }
    var draft by remember { mutableStateOf("") }
    var silent by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(emptySet<String>()) }
    val recent by produceState(emptyList<String>(), chatId) { value = store.recentOf(chatId, 100).map { it.text } }
    DialogFrame(onClose, title = stringResource(R.string.tg_ch_admin)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun go(label: Int, tag: String, role: ButtonRole = ButtonRole.Normal, onClick: () -> Unit) = MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag("tg:ch:a:$tag"), role, onClick = onClick)
            when (page) {
                Desk.Write -> {
                    MetroTextField(draft, { draft = it.take(4096) }, stringResource(R.string.tg_ch_draft), Modifier.testTag("tg:ch:a:draft"))
                    val bad = linkTrouble(draft)
                    if (bad.isNotEmpty()) PageNote(stringResource(R.string.tg_ch_badlink, bad.joinToString("  ")), Modifier.testTag("tg:ch:a:badlink"))
                    topTags(recent, 8).filter { it !in draft }.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { tag -> MetroButton(tag, Modifier.weight(1f)) { draft = (draft.trimEnd() + " " + tag).trim() } }
                        }
                    }
                    var series by remember { mutableStateOf("") }
                    MetroTextField(series, { series = it.take(40) }, stringResource(R.string.tg_ch_series), Modifier.testTag("tg:ch:a:series"))
                    if (series.isNotBlank()) go(R.string.tg_ch_series_add, "series") { draft = (nextInSeries(recent, series) + "\n" + draft).trimEnd() }
                    MetroTextField(pref.signature, { v -> edit { it.copy(signature = v.take(64)) } }, stringResource(R.string.tg_ch_signature), Modifier.testTag("tg:ch:a:signature"))
                    Toggle(stringResource(R.string.tg_ch_silent), silent, "tg:ch:a:silent", Modifier.fillMaxWidth()) { silent = !silent }
                    val todo = lists.list(CHECK)
                    todo.forEach { item -> Toggle(item.text, item.text in checked, "tg:ch:a:check", Modifier.fillMaxWidth()) { checked = if (item.text in checked) checked - item.text else checked + item.text } }
                    go(R.string.tg_ch_preview, "preview") { if (draft.isNotBlank()) page = Desk.Preview }
                    go(R.string.tg_ch_publish, "publish", ButtonRole.Primary) {
                        if (draft.isBlank()) Unit
                        else if (todo.any { it.text !in checked }) MetroToast.show(context, R.string.tg_ch_check_first)
                        else { publish(context, store, listOf(chatId), draft, silent); draft = ""; checked = emptySet() }
                    }
                    go(R.string.tg_ch_publish_many, "many") { if (draft.isNotBlank()) page = Desk.Others }
                    go(R.string.tg_ch_draft_keep, "keep") { if (draft.isNotBlank()) { add(DRAFTS, draft); draft = ""; MetroToast.show(context, R.string.tg_ch_saved) } }
                    go(R.string.tg_ch_drafts, "drafts") { page = Desk.Drafts }
                    go(R.string.tg_ch_ideas, "ideas") { page = Desk.Ideas }
                    go(R.string.tg_ch_checklist, "checklist") { page = Desk.Checklist }
                    go(R.string.tg_ch_calendar, "calendar") { page = Desk.Schedule }
                    go(R.string.tg_ch_fixlink, "fixlink") { page = Desk.Links }
                    go(R.string.tg_ch_moderate, "moderate") { page = Desk.Comments }
                    PageNote(stringResource(R.string.tg_ch_remind))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 3, 7, 14).forEach { d ->
                            Toggle(if (d == 0) stringResource(R.string.tg_ch_never) else stringResource(R.string.tg_ch_days, d), pref.remindDays == d, "tg:ch:a:remind:$d", Modifier.weight(1f)) {
                                edit { it.copy(remindDays = d) }
                                keepInTouch(context, store, chatId, resources.getString(R.string.tg_ch_publish_reminder), d)
                            }
                        }
                    }
                }
                Desk.Preview -> {
                    // As a member reads it: the name of the channel and the words with the signature.
                    Column(Modifier.fillMaxWidth().panel().padding(14.dp).testTag("tg:ch:a:previewbox")) {
                        SmallText(title, accent = true)
                        MetroText(signed(draft, pref.signature), size = 16.sp, weight = FontWeight.Normal)
                    }
                }
                Desk.Others -> {
                    val channels by produceState(emptyList<TgChatRow>()) { value = s.info.myChannels().filter { it.id != chatId && store.rightsIn(it.id).canWrite } }
                    var picked by remember { mutableStateOf(emptySet<Long>()) }
                    channels.forEach { c -> Toggle(c.title, c.id in picked, "tg:ch:a:other", Modifier.fillMaxWidth()) { picked = if (c.id in picked) picked - c.id else picked + c.id } }
                    go(R.string.tg_ch_publish, "publishmany", ButtonRole.Primary) { publish(context, store, listOf(chatId) + picked, draft, silent); draft = ""; page = Desk.Write }
                }
                Desk.Drafts -> {
                    if (lists.list(DRAFTS).isEmpty()) PageNote(stringResource(R.string.tg_ch_nothing))
                    lists.list(DRAFTS).forEach { item ->
                        CardRow("tg:ch:a:draftitem", { draft = item.text; drop(DRAFTS, item); page = Desk.Write }) { MetroText(item.text, size = 15.sp, weight = FontWeight.Normal, maxLines = 4) }
                    }
                }
                Desk.Ideas, Desk.Checklist -> {
                    val kind = if (page == Desk.Ideas) IDEAS else CHECK
                    var line by remember(kind) { mutableStateOf("") }
                    MetroTextField(line, { line = it.take(if (kind == IDEAS) 100 else 80) }, stringResource(if (kind == IDEAS) R.string.tg_ch_idea else R.string.tg_ch_check_item), Modifier.testTag("tg:ch:a:line"))
                    go(R.string.tg_ch_add, "add") { if (line.isNotBlank()) { add(kind, line.trim()); line = "" } }
                    lists.list(kind).forEach { item -> CardRow("tg:ch:a:item", { drop(kind, item) }) { MetroText(item.text, size = 15.sp, weight = FontWeight.Normal); SmallText(stringResource(R.string.tg_ch_tap_remove)) } }
                    val ideas = lists.list(IDEAS)
                    if (kind == IDEAS && ideas.size >= 2) {
                        val question = stringResource(R.string.tg_ch_next_topic)
                        go(R.string.tg_ch_idea_poll, "poll") {
                            store.fire(TdApi.SendMessage(chatId, null, null, null, null, TgContentPoll.of(question, ideas.takeLast(10).map { it.text })))
                            MetroToast.show(context, R.string.tg_cp_sent)
                        }
                    }
                }
                Desk.Schedule -> ScheduleCalendar(chatId, store)
                Desk.Links -> {
                    var old by remember { mutableStateOf("") }
                    var new by remember { mutableStateOf("") }
                    var hits by remember { mutableStateOf<List<TdApi.Message>?>(null) }
                    var ask by remember { mutableStateOf(false) }
                    MetroTextField(old, { old = it.trim(); hits = null }, stringResource(R.string.tg_ch_oldlink), Modifier.testTag("tg:ch:a:old"))
                    MetroTextField(new, { new = it.trim() }, stringResource(R.string.tg_ch_newlink), Modifier.testTag("tg:ch:a:new"))
                    go(R.string.tg_ch_search, "findlink") {
                        if (old.length >= 8) scope.launch {
                            val r = store.callTd(TdApi.SearchChatMessages(chatId, null, old, null, 0, 0, 100, TdApi.SearchMessagesFilterEmpty())) as? TdApi.FoundChatMessages
                            hits = r?.messages?.filterNotNull().orEmpty().filter { m -> formattedOf(m.content)?.text?.contains(old) == true }
                        }
                    }
                    hits?.let { found ->
                        PageNote(stringResource(R.string.tg_ch_found_n, found.size))
                        if (found.isNotEmpty() && new.isNotEmpty()) go(R.string.tg_ch_fix, "fix", ButtonRole.Primary) { ask = true }
                        if (ask) ConfirmDialog(stringResource(R.string.tg_ch_fixlink), stringResource(R.string.tg_ch_fix_ask, found.size), stringResource(R.string.tg_ch_fix), "tg:ch:a:fixask", {
                            ask = false
                            hits = null
                            scope.launch {
                                var done = 0
                                found.forEach { m -> if (fixLink(store, m, old, new)) done++ }
                                MetroToast.show(context, resources.getString(R.string.tg_ch_fixed, done))
                            }
                        }, { ask = false })
                    }
                }
                Desk.Comments -> {
                    var words by remember { mutableStateOf(pref.blocked.joinToString(", ")) }
                    MetroTextField(words, { t -> words = t.take(300); edit { it.copy(blocked = t.split(',').map { w -> w.trim() }.filter { w -> w.isNotEmpty() }) } }, stringResource(R.string.tg_ch_blocked), Modifier.testTag("tg:ch:a:blocked"))
                    var round by remember { mutableStateOf(0) }
                    val queue by produceState<Pair<Long, List<TgBubble>>?>(null, round, pref.blocked) {
                        val linked = s.info.info(chatId)?.linkedChat ?: 0L
                        value = linked to if (linked == 0L) emptyList() else store.recentOf(linked, 200).filter { b -> !b.outgoing && b.kind != TgKind.Service && (saysOne(b.text, pref.blocked) || linksIn(b.text).isNotEmpty()) }
                    }
                    queue?.let { (linked, list) ->
                        if (linked == 0L) PageNote(stringResource(R.string.tg_ch_no_comments)) else if (list.isEmpty()) PageNote(stringResource(R.string.tg_ch_nothing))
                        list.forEach { b ->
                            Column(Modifier.fillMaxWidth().panel().padding(12.dp)) {
                                SmallText(b.sender.orEmpty(), accent = true)
                                MetroText(b.text, size = 15.sp, weight = FontWeight.Normal, maxLines = 4)
                                if (store.rightsIn(linked).canDelete) MetroButton(stringResource(R.string.tg_delete), Modifier.padding(top = 6.dp).testTag("tg:ch:a:del"), ButtonRole.Danger) {
                                    scope.launch { store.failed(store.callTd(TdApi.DeleteMessages(linked, longArrayOf(b.id), true))); round++ }
                                }
                            }
                        }
                    }
                }
            }
            if (page != Desk.Write) go(R.string.tg_ch_back, "back") { page = Desk.Write }
        }
    }
}

private object TgContentPoll {
    fun of(question: String, options: List<String>) = TdApi.InputMessagePoll(
        TdApi.FormattedText(question, emptyArray()), options.map { TdApi.InputPollOption(TdApi.FormattedText(it.take(100), emptyArray()), null) }.toTypedArray(),
        null, null, true, false, false, false, emptyArray(), false, false, TdApi.InputPollTypeRegular(false), 0, 0, false,
    )
}

private fun formattedOf(c: TdApi.MessageContent?): TdApi.FormattedText? = when (c) {
    is TdApi.MessageText -> c.text
    is TdApi.MessagePhoto -> c.caption
    is TdApi.MessageVideo -> c.caption
    is TdApi.MessageDocument -> c.caption
    is TdApi.MessageAudio -> c.caption
    is TdApi.MessageAnimation -> c.caption
    else -> null
}

/** The post [m] with [old] made [new], in the words and in the addresses behind them; the styles stay where they were. */
private suspend fun fixLink(store: TgStore, m: TdApi.Message, old: String, new: String): Boolean {
    val f = formattedOf(m.content) ?: return false
    val entities = f.entities.orEmpty()
    val (text, moved) = replaceWithPieces(f.text, entities.map { TgPiece(it.offset, it.length) }, old, new)
    val fixed = TdApi.FormattedText(text, entities.mapIndexed { i, e ->
        val type = (e.type as? TdApi.TextEntityTypeTextUrl)?.let { TdApi.TextEntityTypeTextUrl(it.url.replace(old, new)) } ?: e.type
        TdApi.TextEntity(moved[i].offset, moved[i].length, type)
    }.toTypedArray())
    val edit: TdApi.Function<*> = if (m.content is TdApi.MessageText) TdApi.EditMessageText(m.chatId, m.id, m.replyMarkup, TdApi.InputMessageText(fixed, (m.content as TdApi.MessageText).linkPreviewOptions, false))
    else TdApi.EditMessageCaption(m.chatId, m.id, m.replyMarkup, fixed, false)
    return !store.failed(store.callTd(edit))
}

/** What is scheduled, day by day. A long touch picks a post up: dragged down it goes later, up earlier, a day for each step. */
@Composable
private fun ScheduleCalendar(chatId: Long, store: TgStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var round by remember { mutableStateOf(0) }
    val items by produceState(emptyList<TdApi.Message>(), round) {
        value = (store.callTd(TdApi.GetChatScheduledMessages(chatId)) as? TdApi.Messages)?.messages?.filterNotNull().orEmpty()
            .sortedBy { (it.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)?.sendDate ?: 0 }
    }
    if (items.isEmpty()) PageNote(stringResource(R.string.tg_ch_nothing)) else PageNote(stringResource(R.string.tg_ch_drag))
    var day = ""
    items.forEach { m ->
        val at = (m.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)?.sendDate ?: return@forEach
        val name = DateUtils.formatDateTime(context, at * 1000L, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL)
        if (name != day) { day = name; MetroText(name, size = 16.sp, weight = FontWeight.SemiBold) }
        var drag by remember(m.id, at) { mutableFloatStateOf(0f) }
        fun move(days: Int) {
            if (days == 0) return
            val to = movedDays(at, days)
            if (to <= System.currentTimeMillis() / 1000 + 60) MetroToast.show(context, R.string.tg_ch_past)
            else scope.launch { store.failed(store.callTd(TdApi.EditMessageSchedulingState(chatId, m.id, TdApi.MessageSchedulingStateSendAtDate(to, 0)))); kotlinx.coroutines.delay(400); round++ }
        }
        Column(
            Modifier.fillMaxWidth().offset { IntOffset(0, drag.roundToInt()) }.panel().pointerInput(m.id, at) {
                detectDragGesturesAfterLongPress(onDragEnd = { val d = (drag / 56.dp.toPx()).roundToInt(); drag = 0f; move(d) }, onDragCancel = { drag = 0f }) { change, amount -> change.consume(); drag += amount.y }
            }.padding(12.dp).testTag("tg:ch:a:scheduled"),
        ) {
            SmallText(DateUtils.formatDateTime(context, at * 1000L, DateUtils.FORMAT_SHOW_TIME) + if (drag != 0f) "  " + (drag / 56f / context.resources.displayMetrics.density).roundToInt().let { if (it > 0) "+$it" else "$it" } else "", accent = true)
            MetroText(previewOf(m.content).text.ifBlank { "📎" }, size = 15.sp, weight = FontWeight.Normal, maxLines = 3)
            // For who cannot drag (a screen reader, too).
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MetroButton(stringResource(R.string.tg_ch_day_before), Modifier.weight(1f)) { move(-1) }
                MetroButton(stringResource(R.string.tg_ch_day_after), Modifier.weight(1f)) { move(1) }
            }
        }
    }
}

/** Under the statistics of a channel: the best hour, the week against the one before, the growth with the person's notes, and the numbers as a file. */
@Composable
internal fun ChannelNumbers(chatId: Long, s: TgSession, st: TgStats) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val data by s.store.local.data.collectAsState()
    fun lines(title: Int) = st.graphs.firstOrNull { it.title == title }?.lines.orEmpty()
    lines(R.string.tg_gr_hours).lastOrNull()?.values?.let(::bestIndex)?.let { MetroText(stringResource(R.string.tg_ch_best_hour, it), Modifier.testTag("tg:ch:besthour"), size = 18.sp) }
    lines(R.string.tg_gr_members).firstOrNull()?.values?.let { v ->
        // The graph of the members is a total a day: the difference of each day is what is compared.
        weekOverWeek(v.zipWithNext { a, b -> b - a })?.let { (now, before) -> MetroText(stringResource(R.string.tg_ch_wow, now.roundToInt(), before.roundToInt()), Modifier.testTag("tg:ch:wow"), size = 18.sp) }
    }
    val notes = (data.plus[chatId] ?: TgChatPlus()).list("statnotes")
    var note by remember { mutableStateOf("") }
    PageNote(stringResource(R.string.tg_ch_annotations))
    MetroTextField(note, { note = it.take(100) }, stringResource(R.string.tg_ch_note), Modifier.testTag("tg:ch:annotation"))
    MetroButton(stringResource(R.string.tg_ch_add), Modifier.fillMaxWidth()) {
        if (note.isNotBlank()) { s.store.local.editPlus(chatId) { it.add("statnotes", TgItem(java.time.LocalDate.now().toString() + "  " + note.trim())) }; note = "" }
    }
    notes.asReversed().forEach { n -> CardRow("tg:ch:annotationitem", { s.store.local.editPlus(chatId) { it.withList("statnotes", it.list("statnotes") - n) } }) { MetroText(n.text, size = 15.sp, weight = FontWeight.Normal) } }
    val io = rememberTgIo("text/csv", { ok -> MetroToast.show(context, if (ok) R.string.tg_saved else R.string.tg_save_failed) }, {})
    MetroButton(stringResource(R.string.tg_ch_csv), Modifier.fillMaxWidth().testTag("tg:ch:csv")) {
        val rows = st.numbers.map { listOf(it.key.name, it.value.toString(), it.growth?.toString().orEmpty()) } +
            st.graphs.flatMap { g -> g.lines.map { l -> listOf(resources.getString(g.title), l.name) + l.values.map { it.toString() } } } + notes.map { listOf("note", it.text) }
        io.save("statistics.csv", csv(rows).toByteArray())
    }
}
