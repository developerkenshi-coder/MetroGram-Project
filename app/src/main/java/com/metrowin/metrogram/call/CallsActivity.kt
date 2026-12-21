package com.metrowin.metrogram.call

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
    var page by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroText(stringResource(R.string.tg_call_page), size = 40.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.tg_call_page_history, R.string.tg_call_page_options).forEachIndexed { i, label ->
                MetroButton(stringResource(label), Modifier.weight(1f).testTag("calls:tab:$i"), if (page == i) ButtonRole.Primary else ButtonRole.Normal) { page = i }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (page == 0) History(s) else Options()
        }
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
    Toggle(stringResource(R.string.tg_call_only_missed), onlyMissed, "calls:missed", Modifier.fillMaxWidth()) { onlyMissed = !onlyMissed }
    if (rows?.isEmpty() == true) PageNote(stringResource(R.string.tg_call_none), Modifier.testTag("calls:none"))
    rows.orEmpty().forEach { r ->
        val kind = stringResource(if (r.missed) R.string.tg_call_row_missed else if (r.outgoing) R.string.tg_call_row_out else R.string.tg_call_row_in)
        val time = DateUtils.getRelativeDateTimeString(context, r.date * 1000L, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0).toString()
        Column(Modifier.fillMaxWidth().testTag("calls:row")) {
            MetroText(r.name, size = 22.sp, maxLines = 1, color = if (r.missed) LocalAccent.current else LocalMetroColors.current.foreground)
            MetroText(
                listOfNotNull(kind, time, r.duration.takeIf { it > 0 }?.let { talkTime(it.toDouble().roundToLong()) }).joinToString(" · "),
                size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.tg_call_back), Modifier.testTag("calls:back")) { Calls.place(context, r.chatId, r.video) }
                MetroButton(stringResource(R.string.tg_call_delete), Modifier.testTag("calls:delete")) { deleting = r }
            }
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
