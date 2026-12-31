package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.FrameworkBiometrics
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroToast import com.metrowin.metrogram.ui.clockText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.panel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** A message that waits a few seconds before it goes, so that it can be taken back. */
internal object TgPending {
    /** Chat to the seconds left. */
    val left = MutableStateFlow<Map<Long, Int>>(emptyMap())
    private val jobs = HashMap<Long, Pair<Job, () -> Unit>>()

    // shortcut: held in memory, a process that dies within these seconds loses the text; keep it in the draft if the delay ever grows past 30 s.
    @Synchronized
    fun start(store: TgStore, chat: Long, seconds: Int, back: () -> Unit, send: () -> Unit) {
        now(chat)
        val job = store.scope.launch {
            for (s in seconds downTo 1) { left.value = left.value + (chat to s); delay(1000) }
            synchronized(this@TgPending) { jobs.remove(chat) }
            left.value = left.value - chat
            send()
        }
        jobs[chat] = job to back
    }

    /** Takes the message of [chat] back into the box. */
    @Synchronized
    fun cancel(chat: Long) { jobs.remove(chat)?.let { (job, back) -> job.cancel(); left.value = left.value - chat; back() } }

    /** A second message does not wait for the first to be taken back: the first goes at once. */
    @Synchronized
    private fun now(chat: Long) { jobs[chat]?.let { (job, _) -> job.cancel() }; jobs.remove(chat) }
}

/** The words under the name of a person: their time, their birthday, an anniversary, a long silence. */
@Composable
internal fun plusStatus(chatId: Long, c: TgConv?, s: TgSession): String {
    if (c == null || c.kind != TgChatKind.Private || c.saved) return ""
    val data by s.store.local.data.collectAsState()
    val p = data.plus[chatId] ?: TgChatPlus()
    val today = LocalDate.now()
    val parts = ArrayList<String>()
    data.more.zones[chatId]?.let { z -> parts += stringResource(R.string.tg_cp_their_time, clockText(LocalContext.current, Math.floorMod(System.currentTimeMillis() / 60_000 + z, 1440L).toInt())) }
    if (data.birthdays[chatId]?.let { it.day == today.dayOfMonth && it.month == today.monthValue } == true) parts += stringResource(R.string.tg_cp_birthday)
    parts += labelsToday(p.days, today)
    if (p.everyDays > 0) daysSince(c.bubbles.lastOrNull()?.date ?: 0, today)?.takeIf { it >= p.everyDays }?.let { parts += stringResource(R.string.tg_cp_quiet_for, it) }
    return parts.joinToString(" · ")
}

@Composable
private fun PlusBar(text: String, action: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).panel(controlShape()).padding(horizontal = 12.dp, vertical = 8.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        MetroText(text, Modifier.weight(1f), size = 14.sp, weight = FontWeight.Normal, maxLines = 3)
        MetroText(action, Modifier.metroPress(onClick = onClick).padding(start = 12.dp, top = 8.dp, bottom = 8.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
    }
}

/**
 * Above the box of a chat: the message that waits to go, the draft another device changed, the contact whose name changed. It also notes, when the chat opens, who the contact is now
 * and takes old media off the phone.
 */
@Composable
internal fun ChatPlusBars(chatId: Long, c: TgConv?, s: TgSession, box: () -> String, put: (String) -> Unit) {
    val store = s.store
    val waiting by TgPending.left.collectAsState()
    waiting[chatId]?.let { PlusBar(stringResource(R.string.tg_cp_waiting, it), stringResource(R.string.tg_cp_undo), "tg:cp:waiting") { TgPending.cancel(chatId) } }

    var changed by remember(chatId) { mutableStateOf(false) }
    var names by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(chatId, c?.kind) {
        if (c?.kind != TgChatKind.Private || c.saved) return@LaunchedEffect
        store.userOf(chatId)?.let { u ->
            val line = identityLine(LocalDate.now(), "${u.firstName.orEmpty()} ${u.lastName.orEmpty()}".trim(), u.usernames?.activeUsernames?.firstOrNull().orEmpty(), u.phoneNumber.orEmpty())
            val before = store.local.plus(chatId).seen
            val after = rememberIdentity(before, line)
            if (after != before) { store.local.editPlus(chatId) { it.copy(seen = after) }; changed = before.isNotEmpty() }
        }
        expireMedia(store, chatId, store.local.plus(chatId).keepDays)
    }
    if (changed) {
        PlusBar(stringResource(R.string.tg_cp_name_changed), stringResource(R.string.tg_cp_see), "tg:cp:changed") { names = true }
        if (names) DialogFrame({ names = false; changed = false }, title = stringResource(R.string.tg_cp_names)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                store.local.plus(chatId).seen.asReversed().forEach { line -> MetroText(line.split('|').filter { it.isNotBlank() }.joinToString(" · "), size = 15.sp, weight = FontWeight.Normal, maxLines = 3) }
            }
        }
    }

    // The draft of Telegram changes while this box is open only when another device wrote it.
    val atOpen = remember(chatId) { store.draftOf(chatId) }
    var seenDraft by remember(chatId) { mutableStateOf(atOpen) }
    val remote by produceState(atOpen, chatId) { while (true) { delay(2000); value = store.draftOf(chatId) } }
    if (remote != seenDraft && remote.isNotBlank() && remote != box()) {
        PlusBar(stringResource(R.string.tg_cp_draft_other) + " " + remote.take(60), stringResource(R.string.tg_cp_draft_take), "tg:cp:draft") { put(remote); seenDraft = remote }
    }
}

internal fun TgStore.draftOf(chatId: Long): String = (chatOf(chatId)?.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()

/** A locked chat: nothing of it until the finger or the face says yes. */
@Composable
internal fun ChatLock(title: String, onOpen: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val cancel = stringResource(android.R.string.cancel)
    LaunchedEffect(Unit) { FrameworkBiometrics.ask(context, title, cancel, onOpen) }
    Column(Modifier.fillMaxWidth().padding(32.dp).testTag("tg:cp:lock"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroText(title, size = 30.sp, weight = FontWeight.Light, maxLines = 2)
        PageNote(stringResource(R.string.tg_cp_locked_chat))
        MetroButton(stringResource(R.string.tg_cp_unlock), Modifier.fillMaxWidth(), ButtonRole.Primary) { FrameworkBiometrics.ask(context, title, cancel, onOpen) }
        MetroButton(stringResource(R.string.tg_u_back), Modifier.fillMaxWidth(), onClick = onBack)
    }
}

/** The tools of one message: the lists of the chat, the private note, what the words name (a place, an account, a parcel, a time), a sticker or a picture to keep, to draw on, to print. */
@Composable
internal fun PlusMessageDialog(b: TgBubble, chatId: Long, title: String, userId: Long, protected: Boolean, s: TgSession, onDraw: (java.io.File) -> Unit, onClose: () -> Unit) {
    val store = s.store
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val person = userId.takeIf { it != 0L } ?: chatId
    val p = store.local.plus(chatId)
    var marking by remember { mutableStateOf(false) }
    var edits by remember { mutableStateOf(false) }
    val words = b.text.trim().take(200)
    fun done() { MetroToast.show(context, R.string.tg_cp_saved); onClose() }
    fun keep(kind: String, color: Int = -1) { store.local.editPlus(chatId) { it.add(kind, TgItem(words.ifEmpty { b.kind.name }, b.id, color = color)) }; done() }
    fun open(intent: Intent) { runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { MetroToast.show(context, R.string.tg_err_other) }; onClose() }

    DialogFrame(onClose, title = stringResource(R.string.tg_cp_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun row(label: Int, tag: String, onClick: () -> Unit) = MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag("tg:cp:m:$tag"), onClick = onClick)
            when {
                marking -> {
                    row(R.string.tg_cp_m_mark, "plain") { keep(LIST_MARK) }
                    MetroAccents.indices.chunked(7).forEach { line ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            line.forEach { i -> Box(Modifier.weight(1f).height(40.dp).background(MetroAccents[i], controlShape()).metroPress(onClick = { keep(LIST_MARK, i) }).testTag("tg:cp:m:color:$i")) }
                        }
                    }
                }
                edits -> p.edits[b.id].orEmpty().asReversed().forEach { MetroText(it, size = 16.sp, weight = FontWeight.Normal, maxLines = 12) }
                else -> {
                    if (words.isNotEmpty()) {
                        row(R.string.tg_cp_m_promise, "promise") { keep(LIST_PROMISE) }
                        row(R.string.tg_cp_m_gift, "gift") { keep(LIST_GIFT) }
                        row(R.string.tg_cp_m_shop, "shop") { keep(LIST_SHOP) }
                        row(R.string.tg_cp_m_say, "say") { store.local.addTodo(person, words); done() }
                        row(R.string.tg_cp_m_note, "note") { store.local.setNote(chatId, (store.local.note(chatId) + "\n" + LocalDate.now() + " " + words).trim()); done() }
                    }
                    if (b.id > 0) row(R.string.tg_cp_m_mark, "mark") { marking = true }
                    addressIn(b.text)?.let { a -> row(R.string.tg_cp_m_maps, "maps") { open(Intent(Intent.ACTION_VIEW, ("geo:0,0?q=" + android.net.Uri.encode(a)).toUri())) } }
                    if (!protected) ibanIn(b.text)?.let { v -> row(R.string.tg_cp_m_iban, "iban") { TgClip.copy(context, v); onClose() } }
                    // The code goes to a tracking site only on this touch.
                    trackingIn(b.text)?.let { n -> row(R.string.tg_cp_m_track, "track") { open(Intent(Intent.ACTION_VIEW, ("https://t.17track.net/en#nums=" + n).toUri())) } }
                    val sent = LocalDateTime.ofInstant(java.time.Instant.ofEpochSecond(b.date.toLong()), ZoneId.systemDefault())
                    eventTime(b.text, sent)?.let { at -> row(R.string.tg_cp_m_calendar, "calendar") { onClose(); addToCalendar(context, at, "$title: ${words.take(60)}") } }
                    (b.media as? TgMedia.Sticker)?.let { st ->
                        row(R.string.tg_cp_m_sticker, "sticker") {
                            scope.launch {
                                val remote = (store.callTd(TdApi.GetFile(st.file.id)) as? TdApi.File)?.remote?.id.orEmpty()
                                if (remote.isNotEmpty()) store.local.editPlus(chatId) { it.copy(stickers = (it.stickers.filter { x -> x.second != st.emoji || x.first != remote } + (remote to st.emoji)).takeLast(12)) }
                                done()
                            }
                        }
                    }
                    val picture = if (protected || b.media !is TgMedia.Photo) null else s.files.fileOf(b.media)?.path
                    if (picture != null) {
                        row(R.string.tg_cp_m_bg, "bg") { if (TgLook.saveChatPicture(context, picture, chatId)) store.local.setChatBg(chatId, TgBg(TgBgKind.Picture, 1)); done() }
                        row(R.string.tg_cp_m_draw, "draw") { runCatching { java.io.File(picture).copyTo(TgOut.target(context, "send", "on.jpg"), overwrite = true) }.getOrNull()?.let(onDraw); onClose() }
                    }
                    if (p.edits[b.id] != null) row(R.string.tg_cp_m_edits, "edits") { edits = true }
                    if (!protected) row(R.string.tg_cp_m_print, "print") { printLines(context, title, listOf(lineOfBubble(b))); onClose() }
                }
            }
        }
    }
}

internal fun lineOfBubble(b: TgBubble) = TgExportLine(b.id, b.date, b.sender.orEmpty(), b.senderId, b.outgoing, b.kind, b.text, b.edited, b.reply?.id ?: 0)

/** Prints the words of some messages with the print service of Android (which also saves a PDF). */
internal fun printLines(context: Context, title: String, lines: List<TgExportLine>) {
    val web = WebView(context)
    web.settings.allowFileAccess = false
    web.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            context.getSystemService(PrintManager::class.java)?.print(title.ifBlank { "chat" }, view.createPrintDocumentAdapter("chat"), PrintAttributes.Builder().build())
        }
    }
    web.loadDataWithBaseURL(null, TgExport.html(title, lines), "text/html", "utf-8", null)
}

/** Two pictures one above the other. */
@Composable
internal fun CompareDialog(paths: List<String>, onClose: () -> Unit) {
    DialogFrame(onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            paths.forEach { path ->
                val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, path) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() }
                }
                bitmap?.let { Image(it, null, Modifier.fillMaxWidth().height(240.dp).testTag("tg:cp:compare"), contentScale = ContentScale.Fit) }
            }
        }
    }
}

/** More ways to send what is in the box: tomorrow morning where the person is, translated into their language, and the emoji used most with them. */
@Composable
internal fun PlusSendOptions(chatId: Long, text: String, c: TgConv?, s: TgSession, put: (String) -> Unit, onMorning: (Long) -> Unit, onClose: () -> Unit) {
    val store = s.store
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by store.local.data.collectAsState()
    val zone = data.more.zones[chatId]
    if (zone != null && text.isNotBlank()) MetroButton(stringResource(R.string.tg_cp_morning), Modifier.fillMaxWidth().testTag("tg:cp:morning")) { onClose(); onMorning(morningThere(zone, System.currentTimeMillis() / 1000)) }
    val lang = data.plus[chatId]?.lang.orEmpty()
    if (lang.isNotEmpty() && text.isNotBlank() && c?.kind != TgChatKind.Secret) MetroButton(stringResource(R.string.tg_cp_translate_send), Modifier.fillMaxWidth().testTag("tg:cp:translate")) {
        onClose()
        scope.launch {
            val r = store.callTd(TdApi.TranslateText(TdApi.FormattedText(text, emptyArray()), lang, "")) as? TdApi.FormattedText
            if (r == null) MetroToast.show(context, R.string.tg_r_tr_none) else put(r.text)
        }
    }
    val emoji = remember(c?.bubbles?.size) { topEmoji(c?.bubbles.orEmpty().filter { it.outgoing }.map { it.text }) }
    if (emoji.isNotEmpty()) {
        PageNote(stringResource(R.string.tg_cp_emoji))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            emoji.forEach { e -> MetroText(e, Modifier.weight(1f).metroPress(onClick = { put(text + e); onClose() }).padding(vertical = 8.dp), size = 22.sp, weight = FontWeight.Normal) }
        }
    }
}
