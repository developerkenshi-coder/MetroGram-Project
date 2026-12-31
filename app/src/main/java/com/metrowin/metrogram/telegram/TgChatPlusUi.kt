package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.FrameworkBiometrics
import com.metrowin.metrogram.notify.NotifyIds
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.metroPress
import java.io.File
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

internal const val LIST_SAY = "say"
internal const val LIST_PROMISE = "promise"
internal const val LIST_GIFT = "gift"
internal const val LIST_SHOP = "shop"
internal const val LIST_MARK = "mark"

private enum class Plus { Menu, Promise, Gift, Shop, Marks, Say, Days, Keep, Writing, Look, Privacy, Away, Stats, Files, Do, Names }

private val LANGS = listOf("", "it", "en", "es", "fr", "de", "pt")
private val REACTS = listOf("", "👍", "❤", "😂", "🔥", "🎉")

private fun day(date: Int) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(date * 1000L))

@Composable
private fun Go(label: Int, tag: String, role: ButtonRole = ButtonRole.Normal, onClick: () -> Unit) =
    MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag("tg:cp:$tag"), role, onClick = onClick)

/** A row of choices, three to a line. */
@Composable
private fun <T> Picks(values: List<T>, on: T, tag: String, label: @Composable (T) -> String, pick: (T) -> Unit) {
    values.chunked(3).forEach { line ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            line.forEach { v -> Choice(label(v), v == on, "tg:cp:$tag:$v", Modifier.weight(1f)) { pick(v) } }
            repeat(3 - line.size) { Box(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Head(label: Int) = MetroText(stringResource(label), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)

/** A field and the button that adds what is in it. */
@Composable
private fun AddLine(hint: Int, tag: String, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    MetroTextField(text, { text = it.take(200) }, stringResource(hint), Modifier.testTag("tg:cp:$tag:field"))
    Go(R.string.tg_cp_add, "$tag:add") { if (text.isNotBlank()) { onAdd(text.trim()); text = "" } }
}

/** The tools of one chat, all kept on this phone. [onGo] closes the page and shows a message. */
@Composable
internal fun ChatPlusDialog(chatId: Long, title: String, userId: Long, s: TgSession, onGo: (Long) -> Unit, onClose: () -> Unit) {
    val store = s.store
    val local = store.local
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val data by local.data.collectAsState()
    val p = data.plus[chatId] ?: TgChatPlus()
    fun edit(f: (TgChatPlus) -> TgChatPlus) { local.editPlus(chatId, f) }
    var page by remember { mutableStateOf(Plus.Menu) }
    var confirm by remember { mutableStateOf<Pair<Int, suspend () -> Unit>?>(null) }
    var drawing by remember { mutableStateOf<File?>(null) }
    fun toast(id: Int) = MetroToast.show(context, id)
    fun send(text: String) { store.send(text, to = chatId); toast(R.string.tg_cp_sent) }

    DialogFrame(onClose, title = stringResource(R.string.tg_cp_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (page) {
                Plus.Menu -> {
                    val last = store.chatOf(chatId)?.lastMessage?.date ?: 0
                    daysSince(last, LocalDate.now())?.let { PageNote(stringResource(R.string.tg_cp_last, day(last), it), Modifier.testTag("tg:cp:last")) }
                    Go(R.string.tg_cp_say, "say") { page = Plus.Say }
                    Go(R.string.tg_cp_promises, "promises") { page = Plus.Promise }
                    Go(R.string.tg_cp_gifts, "gifts") { page = Plus.Gift }
                    Go(R.string.tg_cp_shop, "shop") { page = Plus.Shop }
                    Go(R.string.tg_cp_marks, "marks") { page = Plus.Marks }
                    Go(R.string.tg_cp_days, "days") { page = Plus.Days }
                    Go(R.string.tg_cp_keep, "keep") { page = Plus.Keep }
                    Go(R.string.tg_cp_writing, "writing") { page = Plus.Writing }
                    Go(R.string.tg_cp_look, "look") { page = Plus.Look }
                    Go(R.string.tg_cp_privacy, "privacy") { page = Plus.Privacy }
                    Go(R.string.tg_cp_away, "away") { page = Plus.Away }
                    Go(R.string.tg_cp_stats, "stats") { page = Plus.Stats }
                    Go(R.string.tg_cp_files, "files") { page = Plus.Files }
                    Go(R.string.tg_cp_do, "do") { page = Plus.Do }
                    if (userId != 0L) Go(R.string.tg_cp_names, "names") { page = Plus.Names }
                    Go(R.string.tg_cp_year_ago, "yearago") {
                        scope.launch {
                            val then = (System.currentTimeMillis() / 1000 - 365 * 86_400L).toInt()
                            val m = store.callTd(TdApi.GetChatMessageByDate(chatId, then)) as? TdApi.Message
                            if (m == null) toast(R.string.tg_g_nothing) else { onClose(); onGo(m.id) }
                        }
                    }
                }
                Plus.Say -> {
                    // The same list the call screen shows.
                    data.calls[userId.takeIf { it != 0L } ?: chatId]?.todos.orEmpty().forEach { line ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetroText(line, Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal, maxLines = 4)
                            MetroButton(stringResource(R.string.tg_cp_done)) { local.removeTodo(userId.takeIf { it != 0L } ?: chatId, line) }
                        }
                    }
                    AddLine(R.string.tg_cp_say, "say") { local.addTodo(userId.takeIf { it != 0L } ?: chatId, it) }
                }
                Plus.Promise, Plus.Gift, Plus.Shop, Plus.Marks -> {
                    val kind = when (page) { Plus.Promise -> LIST_PROMISE; Plus.Gift -> LIST_GIFT; Plus.Shop -> LIST_SHOP; else -> LIST_MARK }
                    val items = p.list(kind)
                    if (items.isEmpty()) PageNote(stringResource(R.string.tg_cp_empty))
                    items.forEach { item ->
                        Row(Modifier.fillMaxWidth().testTag("tg:cp:item"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (item.color >= 0) Box(Modifier.background(MetroAccents[item.color.coerceIn(MetroAccents.indices)], controlShape()).height(36.dp).fillMaxWidth(0.03f))
                            MetroText(
                                (if (item.done) "☑ " else "") + item.text,
                                Modifier.weight(1f).metroPress(onClick = { if (item.message != 0L) { onClose(); onGo(item.message) } }),
                                size = 16.sp, weight = FontWeight.Normal, maxLines = 4,
                            )
                            if (page != Plus.Marks) MetroButton(stringResource(R.string.tg_cp_done)) { edit { it.withList(kind, it.list(kind).map { x -> if (x == item) x.copy(done = !x.done) else x }) } }
                            MetroButton("✕", Modifier.label(R.string.tg_x_remove)) { edit { it.withList(kind, it.list(kind) - item) } }
                        }
                    }
                    if (page != Plus.Marks) AddLine(R.string.tg_cp_add, kind) { line -> edit { it.add(kind, TgItem(line)) } }
                    else PageNote(stringResource(R.string.tg_cp_marks_note))
                }
                Plus.Days -> {
                    p.days.forEach { d ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetroText("${d.mmdd.takeLast(2)}/${d.mmdd.take(2)}  ${d.label}", Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal, maxLines = 2)
                            MetroButton("✕", Modifier.label(R.string.tg_x_remove)) { edit { it.copy(days = it.days - d) } }
                        }
                    }
                    var on by remember { mutableStateOf("") }
                    var label by remember { mutableStateOf("") }
                    MetroTextField(on, { on = it.take(5) }, stringResource(R.string.tg_cp_day_hint), Modifier.testTag("tg:cp:day"))
                    MetroTextField(label, { label = it.take(60) }, stringResource(R.string.tg_cp_day_label), Modifier.testTag("tg:cp:daylabel"))
                    Go(R.string.tg_cp_add, "day:add") {
                        val mmdd = parseDay(on)
                        if (mmdd == null || label.isBlank()) toast(R.string.tg_cp_bad_day) else {
                            edit { it.copy(days = (it.days + TgAnniversary(mmdd, label.trim())).takeLast(30)) }
                            remindAt(context, store, chatId, -(mmdd.replace("-", "").toLong()), nextDay(mmdd, LocalDate.now()).toInt(), "$title: ${label.trim()}")
                            on = ""; label = ""
                        }
                    }
                }
                Plus.Keep -> {
                    Head(R.string.tg_cp_every)
                    Picks(listOf(0, 7, 14, 30, 90), p.everyDays, "every", { if (it == 0) stringResource(R.string.tg_x_off) else stringResource(R.string.tg_cp_n_days, it) }) { n ->
                        edit { it.copy(everyDays = n) }
                        keepInTouch(context, store, chatId, title, n)
                    }
                    Head(R.string.tg_cp_reply_in)
                    Picks(listOf(0, 4, 12, 24, 48), p.replyHours, "reply", { if (it == 0) stringResource(R.string.tg_x_off) else stringResource(R.string.tg_cp_n_hours, it) }) { n -> edit { it.copy(replyHours = n) } }
                    Head(R.string.tg_cp_delay)
                    Picks(listOf(0, 5, 10, 30), p.delaySec, "delay", { if (it == 0) stringResource(R.string.tg_x_off) else stringResource(R.string.tg_cp_n_seconds, it) }) { n -> edit { it.copy(delaySec = n) } }
                }
                Plus.Writing -> {
                    Toggle(stringResource(R.string.tg_cp_clean_voice), p.cleanVoice, "tg:cp:clean", Modifier.fillMaxWidth()) { edit { it.copy(cleanVoice = !it.cleanVoice) } }
                    Head(R.string.tg_cp_lang)
                    Picks(LANGS, p.lang, "lang", { if (it.isEmpty()) stringResource(R.string.tg_cp_default) else Locale.forLanguageTag(it).let { l -> l.getDisplayLanguage(l) } }) { v -> edit { it.copy(lang = v) } }
                    Head(R.string.tg_cp_react)
                    Picks(REACTS, p.react, "react", { it.ifEmpty { stringResource(R.string.tg_cp_default) } }) { v -> edit { it.copy(react = v) } }
                    Head(R.string.tg_cp_double)
                    val taps = listOf(R.string.tg_cp_default, R.string.tg_cp_tap_react, R.string.tg_edit, R.string.tg_reply, R.string.tg_x_off)
                    taps.forEachIndexed { i, label -> Choice(stringResource(label), p.doubleTap == i, "tg:cp:tap:$i", Modifier.fillMaxWidth()) { edit { it.copy(doubleTap = i) } } }
                }
                Plus.Look -> {
                    Head(R.string.tg_cp_accent)
                    Choice(stringResource(R.string.tg_cp_default), TgLook.chatAccents[chatId] == null, "tg:cp:accent:-1", Modifier.fillMaxWidth()) { TgLook.chooseChatAccent(context, chatId, null) }
                    MetroAccents.indices.chunked(7).forEach { line ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            line.forEach { i ->
                                Box(Modifier.weight(1f).height(40.dp).background(MetroAccents[i], controlShape()).metroPress(onClick = { TgLook.chooseChatAccent(context, chatId, i) }).testTag("tg:cp:accent:$i")) { if (TgLook.chatAccents[chatId] == i) MetroText("✓", size = 18.sp) }
                            }
                        }
                    }
                    Head(R.string.tg_cp_size)
                    Picks(listOf(0) + TgLook.TEXT_SCALES, p.scale, "scale", { if (it == 0) stringResource(R.string.tg_cp_default) else "$it%" }) { v -> edit { it.copy(scale = v) } }
                    Toggle(stringResource(R.string.tg_cp_flat), p.flat, "tg:cp:flat", Modifier.fillMaxWidth()) { edit { it.copy(flat = !it.flat) } }
                }
                Plus.Privacy -> {
                    val canLock = remember { FrameworkBiometrics.available(context) }
                    if (canLock || p.locked) Toggle(stringResource(R.string.tg_cp_locked), p.locked, "tg:cp:locked", Modifier.fillMaxWidth()) {
                        if (!p.locked) edit { it.copy(locked = true) }
                        // Taking the lock off asks for the finger too.
                        else FrameworkBiometrics.ask(context, title, resources.getString(android.R.string.cancel)) { edit { it.copy(locked = false) } }
                    }
                    else PageNote(stringResource(R.string.tg_cp_no_finger))
                    Toggle(stringResource(R.string.tg_cp_blur), p.blur, "tg:cp:blur", Modifier.fillMaxWidth()) { edit { it.copy(blur = !it.blur) } }
                    Head(R.string.tg_cp_alias)
                    var alias by remember { mutableStateOf(p.alias) }
                    MetroTextField(alias, { alias = it.take(40); edit { x -> x.copy(alias = alias.trim()) } }, stringResource(R.string.tg_cp_alias_hint), Modifier.testTag("tg:cp:alias"))
                    Head(R.string.tg_cp_hidden)
                    PageNote(stringResource(R.string.tg_cp_hidden_note))
                    var code by remember { mutableStateOf("") }
                    MetroTextField(code, { code = it.take(20) }, stringResource(if (data.hideCode.isEmpty()) R.string.tg_cp_code_new else R.string.tg_cp_code_change), Modifier.testTag("tg:cp:code"))
                    Toggle(stringResource(R.string.tg_cp_hide), p.hidden, "tg:cp:hide", Modifier.fillMaxWidth()) {
                        if (code.trim().length >= 4) local.update { it.copy(hideCode = codeHash(code)) }
                        if (!p.hidden && local.data.value.hideCode.isEmpty()) toast(R.string.tg_cp_code_short) else { edit { it.copy(hidden = !it.hidden) }; code = "" }
                    }
                    Head(R.string.tg_cp_keep_media)
                    Picks(listOf(0, 7, 30, 90), p.keepDays, "keepdays", { if (it == 0) stringResource(R.string.tg_cp_forever) else stringResource(R.string.tg_cp_n_days, it) }) { n -> edit { it.copy(keepDays = n) }; scope.launch { expireMedia(store, chatId, n) } }
                    PageNote(stringResource(R.string.tg_cp_keep_media_note))
                }
                Plus.Away -> {
                    var text by remember { mutableStateOf(p.away) }
                    PageNote(stringResource(R.string.tg_cp_away_note))
                    MetroTextField(text, { text = it.take(500) }, stringResource(R.string.tg_cp_away_hint), Modifier.testTag("tg:cp:away"), singleLine = false)
                    Go(R.string.tg_cp_away_on, "away:on", ButtonRole.Primary) { if (text.isNotBlank()) { edit { it.copy(away = text.trim(), awayAt = 0) }; toast(R.string.tg_cp_saved) } }
                    if (p.away.isNotEmpty()) Go(R.string.tg_cp_away_off, "away:off") { edit { it.copy(away = "") }; text = "" }
                    Toggle(stringResource(R.string.tg_cp_later_buttons), p.later, "tg:cp:later", Modifier.fillMaxWidth()) { edit { it.copy(later = !it.later) } }
                    Toggle(stringResource(R.string.tg_cp_big_photo), p.bigPhoto, "tg:cp:bigphoto", Modifier.fillMaxWidth()) { edit { it.copy(bigPhoto = !it.bigPhoto) } }
                }
                Plus.Stats -> {
                    val read by produceState<TgExported?>(null, chatId) { value = runCatching { TgExport(store).read(chatId, "", 2000) }.getOrNull() }
                    val lines = read?.lines
                    if (lines == null) PageNote(stringResource(R.string.tg_x_loading)) else {
                        val t = talkStats(lines.map { it.outgoing to it.date })
                        PageNote(stringResource(R.string.tg_cp_stats_note, lines.size))
                        MetroText(stringResource(R.string.tg_cp_who, t.mine, t.theirs), Modifier.testTag("tg:cp:who"), size = 18.sp)
                        t.answerMinutes?.let { MetroText(stringResource(R.string.tg_cp_answer, it), size = 16.sp, weight = FontWeight.Normal) }
                        val emoji = topEmoji(lines.filter { it.outgoing }.map { it.text })
                        if (emoji.isNotEmpty()) MetroText(emoji.joinToString(" "), size = 24.sp, weight = FontWeight.Normal)
                    }
                }
                Plus.Files -> {
                    var going by remember { mutableStateOf<List<String>?>(null) }
                    Go(R.string.tg_cp_vanishing, "vanishing") { scope.launch { going = vanishing(context, store, chatId) } }
                    going?.let { list -> if (list.isEmpty()) PageNote(stringResource(R.string.tg_cp_empty)) else list.forEach { PageNote(it) } }
                    Head(R.string.tg_cp_delete_mine)
                    Picks(listOf(1, 7, 30, 365), 0, "delmine", { stringResource(R.string.tg_cp_n_days, it) }) { n ->
                        confirm = R.string.tg_cp_delete_mine_ask to { deleteMine(store, chatId, (System.currentTimeMillis() / 1000).toInt() - n * 86_400, null) }
                    }
                    Go(R.string.tg_cp_delete_media, "delmedia", ButtonRole.Danger) { confirm = R.string.tg_cp_delete_media_ask to { deleteMine(store, chatId, 0, TdApi.SearchMessagesFilterPhotoAndVideo()) } }
                    Head(R.string.tg_cp_month_media)
                    Picks(List(6) { YearMonth.now().minusMonths(it.toLong()) }, null, "month", { "${it!!.monthValue}/${it.year}" }) { m ->
                        scope.launch { MetroToast.show(context, resources.getString(R.string.tg_cp_saving, saveMonth(store, chatId, m!!))) }
                    }
                }
                Plus.Do -> {
                    Go(R.string.tg_cp_arrived, "arrived") { send(resources.getString(R.string.tg_cp_arrived_text)) }
                    Go(R.string.tg_cp_dice, "dice") { store.sendTo(chatId, TdApi.InputMessageDice("🎲", false)); toast(R.string.tg_cp_sent) }
                    val score by produceState<Pair<Int, Int>?>(null, chatId) { value = runCatching { diceOf(store, chatId) }.getOrNull() }
                    score?.takeIf { it.first + it.second > 0 }?.let { PageNote(stringResource(R.string.tg_cp_score, it.first, it.second), Modifier.testTag("tg:cp:score")) }
                    Go(R.string.tg_cp_draw, "draw") { scope.launch { drawing = withContext(Dispatchers.IO) { blankSheet(context) } } }
                    var a by remember { mutableStateOf("") }
                    var b by remember { mutableStateOf("") }
                    Head(R.string.tg_cp_two)
                    MetroTextField(a, { a = it.take(100) }, "1", Modifier.testTag("tg:cp:two:a"))
                    MetroTextField(b, { b = it.take(100) }, "2", Modifier.testTag("tg:cp:two:b"))
                    Go(R.string.tg_cp_two_send, "two") { if (a.isNotBlank() && b.isNotBlank()) { send(resources.getString(R.string.tg_cp_two_text, a.trim(), b.trim())); a = ""; b = "" } }
                    if (p.stickers.isNotEmpty()) {
                        Head(R.string.tg_cp_stickers)
                        Picks(p.stickers, null, "sticker", { it!!.second.ifEmpty { "✦" } }) { st ->
                            store.sendTo(chatId, TdApi.InputMessageSticker(TdApi.InputSticker(TdApi.InputFileRemote(st!!.first), null, 512, 512), st.second)); toast(R.string.tg_cp_sent)
                        }
                    }
                    if (userId != 0L) {
                        Head(R.string.tg_cp_shortcut)
                        Go(R.string.tg_cp_shortcut_write, "short:write") { pinChat(context, chatId, title, call = false) }
                        Go(R.string.tg_cp_widget, "short:widget") { if (!com.metrowin.metrogram.notify.TgContactWidget.pin(context, chatId, title)) toast(R.string.tg_err_other) }
                        if (com.metrowin.metrogram.call.Calls.available) Go(R.string.tg_cp_shortcut_call, "short:call") { pinChat(context, chatId, title, call = true) }
                    }
                }
                Plus.Names -> {
                    if (p.seen.isEmpty()) PageNote(stringResource(R.string.tg_cp_empty))
                    p.seen.asReversed().forEach { line -> MetroText(line.split('|').filter { it.isNotBlank() }.joinToString(" · "), size = 15.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.foreground, maxLines = 3) }
                    PageNote(stringResource(R.string.tg_cp_names_note))
                }
            }
            if (page != Plus.Menu) Go(R.string.tg_u_back, "back") { page = Plus.Menu }
        }
    }
    confirm?.let { (ask, run) -> ConfirmDialog(title, stringResource(ask), stringResource(R.string.tg_delete), "tg:cp:ask", { confirm = null; scope.launch { run(); toast(R.string.tg_cp_saved) } }, { confirm = null }) }
    drawing?.let { file ->
        TgPhotoEditor(file, onDone = { e ->
            drawing = null
            scope.launch {
                val out = withContext(Dispatchers.IO) { val to = TgOut.target(context, "send", "draw.jpg"); TgPhotoEdit.save(file, to, e)?.let { TgOutgoing(to, OutKind.Photo, it.first, it.second, 0) }.also { TgOut.drop(file) } }
                if (out != null) { store.sendTo(chatId, out.content(TdApi.FormattedText("", emptyArray()))); toast(R.string.tg_cp_sent) }
            }
        }, onCancel = { drawing = null; TgOut.drop(file) })
    }
}

/** A white sheet to draw on with the editor of the photos. */
internal fun blankSheet(context: Context): File? = runCatching {
    val file = TgOut.target(context, "send", "sheet.jpg")
    val bitmap = createBitmap(1080, 1080).apply { eraseColor(AndroidColor.WHITE) }
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    bitmap.recycle()
    file
}.getOrNull()

/** The reminder "you have not talked in a while", [days] after now (0 takes it away). */
internal fun keepInTouch(context: Context, store: TgStore, chatId: Long, title: String, days: Int) {
    store.local.data.value.later.filter { it.chatId == chatId && it.messageId == KEEP_PLACE }.forEach { com.metrowin.metrogram.notify.TgReminders.cancel(context, it.id); store.local.doneLater(it.id) }
    if (days > 0) remindAt(context, store, chatId, KEEP_PLACE, (System.currentTimeMillis() / 1000).toInt() + days * 86_400, title)
}

private suspend fun search(store: TgStore, chatId: Long, sender: TdApi.MessageSender?, filter: TdApi.SearchMessagesFilter?, since: Int): List<TdApi.Message> {
    val found = ArrayList<TdApi.Message>()
    var from = 0L
    repeat(50) {
        val page = store.callTd(TdApi.SearchChatMessages(chatId, null, "", sender, from, 0, 100, filter)) as? TdApi.FoundChatMessages ?: return found
        val messages = page.messages.orEmpty().filterNotNull()
        found += messages.filter { it.date >= since }
        from = page.nextFromMessageId
        if (from == 0L || messages.isEmpty() || messages.last().date < since) return found
    }
    return found
}

/** Deletes for both what this account wrote after [since], of one kind with [filter]. */
internal suspend fun deleteMine(store: TgStore, chatId: Long, since: Int, filter: TdApi.SearchMessagesFilter?) {
    val me = store.meId().takeIf { it != 0L } ?: (store.callTd(TdApi.GetMe()) as? TdApi.User)?.id ?: return
    search(store, chatId, TdApi.MessageSenderUser(me), filter, since).map { it.id }.chunked(100).forEach { store.failed(store.callTd(TdApi.DeleteMessages(chatId, it.toLongArray(), true))) }
}

/** Keeps on the device the photos and videos of one month; says how many. */
private suspend fun saveMonth(store: TgStore, chatId: Long, month: YearMonth): Int {
    val zone = ZoneId.systemDefault()
    val since = month.atDay(1).atStartOfDay(zone).toEpochSecond().toInt()
    val all = search(store, chatId, null, TdApi.SearchMessagesFilterPhotoAndVideo(), since).filter { YearMonth.from(Instant.ofEpochSecond(it.date.toLong()).atZone(zone)) == month }
    return store.bubblesOf(all, chatId).count { b -> b.media?.let { store.saveToDevice(chatId, it) } == true }
}

private suspend fun diceOf(store: TgStore, chatId: Long): Pair<Int, Int> {
    val page = store.callTd(TdApi.GetChatHistory(chatId, 0, 0, 100, false)) as? TdApi.Messages ?: return 0 to 0
    return diceScore(page.messages.orEmpty().filterNotNull().mapNotNull { m -> (m.content as? TdApi.MessageDice)?.takeIf { it.emoji == "🎲" && it.value > 0 }?.let { m.isOutgoing to it.value } })
}

/** Deletes from the phone (not from Telegram) the media of [chatId] older than [days] days. */
internal suspend fun expireMedia(store: TgStore, chatId: Long, days: Int) {
    if (days <= 0) return
    store.callTd(TdApi.OptimizeStorage(-1, days * 86_400, -1, 0, null, longArrayOf(chatId), null, false, 0))
}

/** Which of the last 100 messages are on a timer, with what is left of it. */
private suspend fun vanishing(context: Context, store: TgStore, chatId: Long): List<String> =
    (store.callTd(TdApi.GetChatHistory(chatId, 0, 0, 100, false)) as? TdApi.Messages)?.messages.orEmpty().mapNotNull { m ->
        val left = m?.autoDeleteIn?.takeIf { it > 0 } ?: return@mapNotNull null
        context.getString(R.string.tg_cp_vanishes_in, android.text.format.DateUtils.formatElapsedTime(left.toLong()), previewOf(m.content).text.ifBlank { "📎" }.take(60))
    }

/** An icon on the home screen that opens the chat, or starts a call with the person. */
private fun pinChat(context: Context, chatId: Long, title: String, call: Boolean) {
    val intent = Intent(context, TelegramActivity::class.java).setAction(NotifyIds.ACTION_OPEN).putExtra(NotifyIds.EXTRA_CHAT, chatId).putExtra(NotifyIds.EXTRA_CALL, call)
    val name = title.ifBlank { context.getString(R.string.app_name) }
    val info = ShortcutInfoCompat.Builder(context, (if (call) "call:" else "write:") + chatId).setShortLabel((if (call) "📞 " else "") + name.take(10))
        .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher)).setIntent(intent).build()
    if (!runCatching { ShortcutManagerCompat.requestPinShortcut(context, info, null) }.getOrDefault(false)) MetroToast.show(context, R.string.tg_err_other)
}
