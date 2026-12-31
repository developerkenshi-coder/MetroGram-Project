package com.metrowin.metrogram.call

import com.metrowin.metrogram.ui.onAccent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import com.metrowin.metrogram.ui.metroPress
import androidx.compose.ui.Alignment
import java.time.ZoneId
import java.time.LocalDate
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.LocalData
import com.metrowin.metrogram.lock.LockGate
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.Toggle
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroActivity
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import kotlin.math.roundToLong
import org.drinkless.tdlib.TdApi

/** The page of the calls: who called and when (to call back or to clear), the choices of the calls, and what the engine says about itself. Behind the lock of the app. */
class CallsActivity : MetroActivity() {
    override fun onStart() {
        super.onStart()
        com.metrowin.metrogram.lock.AppLock.enter(this)
    }

    override fun onStop() {
        super.onStop()
        com.metrowin.metrogram.lock.AppLock.leave(this, isChangingConfigurations)
    }

    @Composable
    override fun Content() {
        LockGate(onForgot = { LocalData.wipe(it) }) {
            val s = remember { Telegram.session(this) }
            CallsPage(s)
        }
    }

    companion object {
        fun intent(context: Context) = Intent(context, CallsActivity::class.java)
    }
}

private data class Row1(val chatId: Long, val id: Long, val name: String, val date: Int, val duration: Int, val video: Boolean, val outgoing: Boolean, val missed: Boolean)

private suspend fun history(s: TgSession, onlyMissed: Boolean): List<Row1> {
    val found = s.store.callTd(TdApi.SearchCallMessages("", 50, onlyMissed)) as? TdApi.FoundMessages ?: return emptyList()
    return found.messages.orEmpty().filterNotNull().mapNotNull { m ->
        val call = m.content as? TdApi.MessageCall ?: return@mapNotNull null
        val who = s.store.callTd(TdApi.GetUser(m.chatId)) as? TdApi.User
        Row1(
            m.chatId, m.id, listOfNotNull(who?.firstName, who?.lastName).filter { it.isNotBlank() }.joinToString(" "), m.date, call.duration, call.isVideo, m.isOutgoing,
            !m.isOutgoing && call.discardReason is TdApi.CallDiscardReasonMissed,
        )
    }
}

@Composable
private fun CallsPage(s: TgSession) {
    val context = LocalContext.current
    var page by remember { mutableIntStateOf(if (CallPrefs.load(context).simple) 1 else 0) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroText(stringResource(R.string.tg_call_page), size = 40.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.tg_call_page_history, R.string.tg_call_page_big, R.string.tg_call_page_options).forEachIndexed { i, label ->
                MetroButton(stringResource(label), Modifier.weight(1f).testTag("calls:tab:$i"), if (page == i) ButtonRole.Primary else ButtonRole.Normal) { page = i }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (page) { 0 -> History(s); 1 -> Big(s); else -> Options() }
        }
    }
}

/** This month's calls, read page by page from the chats (four pages at most). */
private suspend fun month(s: TgSession): Pair<CallMonth, List<String>> {
    val since = LocalDate.now().withDayOfMonth(1).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    val all = mutableListOf<TdApi.Message>()
    var offset = ""
    for (page in 0 until 4) {
        val found = s.store.callTd(TdApi.SearchCallMessages(offset, 100, false)) as? TdApi.FoundMessages ?: break
        all += found.messages.orEmpty().filterNotNull()
        offset = found.nextOffset.orEmpty()
        if (offset.isEmpty() || all.lastOrNull()?.date?.let { it < since } != false) break
    }
    val m = monthOf(all, since)
    return m to m.top.map { (s.store.callTd(TdApi.GetUser(it)) as? TdApi.User)?.firstName.orEmpty() }.filter { it.isNotBlank() }
}

/** The chosen people (the grid of favorites of the app), as buttons nobody can miss. */
@Composable
private fun Big(s: TgSession) {
    val context = LocalContext.current
    val data by s.store.local.data.collectAsState()
    val people by produceState(emptyList<Pair<Long, String>>(), data.favoritePeople) {
        value = data.favoritePeople.map { id -> id to ((s.store.callTd(TdApi.GetUser(id)) as? TdApi.User)?.firstName.orEmpty()) }
    }
    if (data.favoritePeople.isEmpty()) PageNote(stringResource(R.string.tg_call_big_none), Modifier.testTag("calls:big:none"))
    people.forEach { (id, name) ->
        MetroButton(name, Modifier.fillMaxWidth().height(96.dp).testTag("calls:big"), ButtonRole.Primary) { Calls.place(context, id, false) }
    }
}

@Composable
private fun History(s: TgSession) {
    val context = LocalContext.current
    var onlyMissed by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<Row1>?>(null) }
    var deleting by remember { mutableStateOf<Row1?>(null) }
    LaunchedEffect(onlyMissed, version) { rows = history(s, onlyMissed) }
    val month by produceState<Pair<CallMonth, List<String>>?>(null, version) { value = month(s) }
    month?.takeIf { it.first.count > 0 }?.let { (m, names) -> PageNote(stringResource(R.string.tg_call_month, m.count, talkTime(m.seconds), names.joinToString(", ")), Modifier.testTag("calls:month")) }
    val trying by Calls.retryingFor.collectAsState()
    if (trying != 0L) MetroButton(stringResource(R.string.tg_call_retry_stop), Modifier.fillMaxWidth().testTag("calls:retry:stop"), ButtonRole.Primary) { Calls.stopTrying() }
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        listOf(false to R.string.tg_call_all, true to R.string.tg_call_only_missed).forEach { (missed, label) ->
            MetroText(stringResource(label).lowercase(), Modifier.metroPress(onClick = { onlyMissed = missed }).padding(vertical = 6.dp).testTag(if (missed) "calls:missed" else "calls:all"), size = 24.sp, weight = FontWeight.Light, color = if (onlyMissed == missed) LocalMetroColors.current.foreground else LocalMetroColors.current.subtle, maxLines = 1)
        }
    }
    if (rows?.isEmpty() == true) PageNote(stringResource(R.string.tg_call_none), Modifier.testTag("calls:none"))
    rows.orEmpty().chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { r ->
                val kind = stringResource(if (r.missed) R.string.tg_call_row_missed else if (r.outgoing) R.string.tg_call_row_out else R.string.tg_call_row_in)
                val time = DateUtils.getRelativeDateTimeString(context, r.date * 1000L, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString()
                val ink = if (r.missed) androidx.compose.ui.graphics.Color.White else onAccent()
                val back = stringResource(R.string.tg_call_back)
                Box(Modifier.weight(1f).aspectRatio(1f).background(if (r.missed) com.metrowin.metrogram.ui.Danger else LocalAccent.current).testTag("calls:row")) {
                    Column(Modifier.fillMaxSize().metroPress(onClick = { Calls.place(context, r.chatId, r.video) }).semantics { onClick(back, null) }.padding(10.dp).testTag("calls:back"), verticalArrangement = Arrangement.Bottom) {
                        com.metrowin.metrogram.ui.MarkIcon(if (r.outgoing) com.metrowin.metrogram.ui.Mark.ArrowOut else com.metrowin.metrogram.ui.Mark.ArrowIn, 28.dp, color = ink)
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        MetroText(r.name, size = 22.sp, maxLines = 2, color = ink)
                        MetroText(listOfNotNull(kind, time, r.duration.takeIf { it > 0 }?.let { talkTime(it.toDouble().roundToLong()) }).joinToString(" · "), size = 13.sp, weight = FontWeight.Normal, color = ink, maxLines = 3)
                    }
                    val delete = stringResource(R.string.tg_call_delete)
                    Box(Modifier.align(Alignment.TopEnd).size(48.dp).metroPress(onClick = { deleting = r }).semantics { contentDescription = delete }.testTag("calls:delete"), contentAlignment = Alignment.Center) {
                        com.metrowin.metrogram.ui.MarkIcon(com.metrowin.metrogram.ui.Mark.Trash, 20.dp, color = ink)
                    }
                }
            }
            if (pair.size == 1) Box(Modifier.weight(1f))
        }
    }
    deleting?.let { r ->
        DialogFrame({ deleting = null }, title = stringResource(R.string.tg_call_delete)) {
            PageNote(stringResource(R.string.tg_call_delete_note))
            MetroButton(stringResource(R.string.tg_call_delete), Modifier.fillMaxWidth().testTag("calls:delete:ok"), ButtonRole.Danger) {
                deleting = null
                Calls.run { s.store.callTd(TdApi.DeleteMessages(r.chatId, longArrayOf(r.id), false)); version++ }
            }
        }
    }
}

@Composable
private fun Options() {
    val context = LocalContext.current
    var o by remember { mutableStateOf(CallPrefs.load(context)) }
    fun set(next: CallOptions) { o = next; CallPrefs.save(context, next) }

    PageNote(stringResource(R.string.tg_call_saving))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(R.string.tg_call_saving_never, R.string.tg_call_saving_mobile, R.string.tg_call_saving_always).forEachIndexed { i, label ->
            MetroButton(stringResource(label), Modifier.weight(1f).testTag("calls:saving:$i"), if (o.dataSaving == i) ButtonRole.Primary else ButtonRole.Normal) { set(o.copy(dataSaving = i)) }
        }
    }
    Toggle(stringResource(R.string.tg_call_opt_shield), o.shieldStrangers, "calls:shield", Modifier.fillMaxWidth()) { set(o.copy(shieldStrangers = !o.shieldStrangers)) }
    Toggle(stringResource(R.string.tg_call_opt_preview), o.previewFirst, "calls:preview", Modifier.fillMaxWidth()) { set(o.copy(previewFirst = !o.previewFirst)) }
    Toggle(stringResource(R.string.tg_call_opt_quiet), o.quietCalls, "calls:quiet", Modifier.fillMaxWidth()) { set(o.copy(quietCalls = !o.quietCalls)) }
    if (o.quietCalls) Toggle(stringResource(R.string.tg_call_opt_reply), o.quietReply, "calls:reply", Modifier.fillMaxWidth()) { set(o.copy(quietReply = !o.quietReply)) }
    if (CallCaptions.supported(context)) {
        Toggle(stringResource(R.string.tg_call_opt_captions), o.captions, "calls:captions", Modifier.fillMaxWidth()) { set(o.copy(captions = !o.captions)) }
    } else PageNote(stringResource(R.string.tg_call_captions_no))

    PageNote(stringResource(R.string.tg_call_timer))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0, 5, 15, 30).forEach { n ->
            MetroButton(if (n == 0) stringResource(R.string.tg_call_saving_never) else "$n", Modifier.weight(1f).testTag("calls:timer:$n"), if (o.timer == n) ButtonRole.Primary else ButtonRole.Normal) { set(o.copy(timer = n)) }
        }
    }
    Toggle(stringResource(R.string.tg_call_opt_simple), o.simple, "calls:simple", Modifier.fillMaxWidth()) { set(o.copy(simple = !o.simple)) }

    MetroText(stringResource(R.string.tg_call_diagnostics), size = 24.sp, modifier = Modifier.padding(top = 12.dp))
    val engine = Calls.engine()
    PageNote(
        listOf(
            stringResource(R.string.tg_call_diag_engine, engine?.versions?.joinToString(", ") ?: "-"),
            stringResource(R.string.tg_call_diag_network, CallAudio.networkType(context)),
            stringResource(R.string.tg_call_diag_last, CallPrefs.lastReport(context).ifEmpty { "-" }),
        ).joinToString("\n"),
        Modifier.testTag("calls:diag"),
    )
}
