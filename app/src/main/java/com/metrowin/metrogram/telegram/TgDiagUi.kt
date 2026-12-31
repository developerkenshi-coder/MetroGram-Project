package com.metrowin.metrogram.telegram

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.metrowin.metrogram.BuildConfig
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi

/** The facts of the page, read now: the numbers come from the store, the connection from the log, the version and the proxy from TDLib (the kind of proxy only, never its address). */
internal suspend fun diagInfoOf(s: TgSession, network: String): TgDiagInfo {
    val tdlib = (s.store.callTd(TdApi.GetOption("version")) as? TdApi.OptionValueString)?.value.orEmpty().ifBlank { "?" }
    val proxy = (s.store.callTd(TdApi.GetProxies()) as? TdApi.AddedProxies)?.proxies.orEmpty().filterNotNull().firstOrNull { it.isEnabled }?.proxy?.type?.let { if (it is TdApi.ProxyTypeMtproto) "MTProto" else "SOCKS5" } ?: "none"
    val out = s.store.outbox.value
    val tr = s.store.transfers.value
    val rows = s.store.main.value
    return TgDiagInfo(
        BuildConfig.VERSION_NAME + (if (BuildConfig.DEBUG) " debug" else ""), "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", "${Build.MANUFACTURER} ${Build.MODEL}", tdlib,
        s.diag.connection.ifEmpty { "?" }, s.diag.authorization.ifEmpty { "?" }, network, proxy,
        out.size, out.count { it.failed }, tr.count { it.state == TgTState.Running }, tr.count { it.state == TgTState.Waiting }, tr.count { it.state == TgTState.Paused }, tr.count { it.state == TgTState.Failed },
        s.store.drafts.value.size, rows.size, rows.count { it.unread > 0 || it.markedUnread }, s.diag.entries(), ConnLog.lines(),
    )
}

/**
 * The diagnostics page (idea 96): the connection, the server (always Telegram's own; the kind of proxy if one is on), the queues (outbox, downloads, drafts) and the last lines of the log. The
 * button to copy or share gives text with the same numbers and no content (see [TgDiag]); it is only sent where the person chooses, through the share sheet of the system.
 */
@Composable
internal fun TgDiagPage(s: TgSession, network: () -> String = { "?" }, share: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    var info by remember { mutableStateOf<TgDiagInfo?>(null) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        (s.store.callTd(TdApi.GetStorageStatisticsFast()) as? TdApi.StorageStatisticsFast)?.let { s.diag.log("storage MB: files ${it.filesSize shr 20}, database ${it.databaseSize shr 20}, log ${it.logSize shr 20}") }
        while (true) { info = diagInfoOf(s, network()); delay(2_000) }
    }
    AccountPage(R.string.tg_l10_diag_title, "tg:diag") {
        PageNote(stringResource(R.string.tg_l10_diag_intro))
        val i = info
        if (i == null) { PageNote(stringResource(R.string.tg_l10_working)); return@AccountPage }
        fun row(label: Int, value: String, tag: String) = Pair(label, value to tag)
        listOf(
            row(R.string.tg_l10_diag_connection, i.connection, "connection"), row(R.string.tg_l10_diag_server, "Telegram" + (if (i.proxy != "none") " · proxy ${i.proxy}" else ""), "server"),
            row(R.string.tg_l10_diag_network, i.network, "network"), row(R.string.tg_l10_diag_account, i.authorization, "auth"), row(R.string.tg_l10_diag_tdlib, i.tdlib, "tdlib"),
        ).forEach { (label, v) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetroText(stringResource(label), Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal)
                MetroText(v.first, Modifier.testTag("tg:diag:${v.second}"), size = 16.sp, weight = FontWeight.SemiBold)
            }
        }
        PageNote(stringResource(R.string.tg_l10_diag_queues))
        MetroText(stringResource(R.string.tg_l10_diag_outbox, i.outbox, i.outboxFailed), Modifier.testTag("tg:diag:outbox"), size = 16.sp, weight = FontWeight.Normal)
        MetroText(stringResource(R.string.tg_l10_diag_downloads, i.downloadsRunning, i.downloadsWaiting, i.downloadsPaused, i.downloadsFailed), Modifier.testTag("tg:diag:downloads"), size = 16.sp, weight = FontWeight.Normal)
        MetroText(stringResource(R.string.tg_l10_diag_drafts, i.drafts), Modifier.testTag("tg:diag:drafts"), size = 16.sp, weight = FontWeight.Normal)
        PageNote(stringResource(R.string.tg_l10_diag_log))
        i.log.takeLast(8).reversed().forEachIndexed { n, e -> MetroText(e.text, Modifier.testTag("tg:diag:log:$n"), size = 13.sp, weight = FontWeight.Normal, maxLines = 2) }
        if (i.log.isEmpty()) PageNote(stringResource(R.string.tg_l10_diag_log_empty), Modifier.testTag("tg:diag:log:none"))
        if (i.net.isNotEmpty()) PageNote(stringResource(R.string.tg_l10_diag_net))
        i.net.takeLast(20).reversed().forEachIndexed { n, line -> MetroText(line, Modifier.testTag("tg:diag:net:$n"), size = 13.sp, weight = FontWeight.Normal, maxLines = 2) }
        PageNote(stringResource(R.string.tg_l10_diag_note))
        MetroButton(stringResource(R.string.tg_l10_diag_copy), Modifier.fillMaxWidth().testTag("tg:diag:copy")) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("MetroGram", TgDiagReport.text(i)))
            copied = true
        }
        MetroButton(stringResource(R.string.tg_l10_diag_share), Modifier.fillMaxWidth().testTag("tg:diag:share")) { (share ?: { t: String -> shareReport(context, t) })(TgDiagReport.text(i)) }
        if (copied) PageNote(stringResource(R.string.tg_l10_diag_copied), Modifier.testTag("tg:diag:copied"))
    }
}

private fun shareReport(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
