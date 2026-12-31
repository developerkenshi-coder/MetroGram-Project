package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.PageTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.PassCrypt
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.metrowin.metrogram.ui.currentLocale

/** The page of data and integrations (L10): the doors to the search in all chats, the statistics, the diagnostics, the backup and what the app offers to other apps and to the launcher. */
@Composable
internal fun TgToolsPage(onRoute: (TgRoute) -> Unit, extra: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle(stringResource(R.string.tg_l10_title), Modifier.testTag("tg:tools:title"))
        PageNote(stringResource(R.string.tg_l10_intro))
        MetroButton(stringResource(R.string.tg_l10_sa_title), Modifier.fillMaxWidth().testTag("tg:tools:search")) { onRoute(TgRoute.SearchAll) }
        MetroButton(stringResource(R.string.tg_ch_feed), Modifier.fillMaxWidth().testTag("tg:tools:channels")) { onRoute(TgRoute.ChannelFeed) }
        MetroButton(stringResource(R.string.tg_l10_act_title), Modifier.fillMaxWidth().testTag("tg:tools:activity")) { onRoute(TgRoute.Activity) }
        MetroButton(stringResource(R.string.tg_l10_diag_title), Modifier.fillMaxWidth().testTag("tg:tools:diag")) { onRoute(TgRoute.Diag) }
        MetroButton(stringResource(R.string.tg_l10_int_title), Modifier.fillMaxWidth().testTag("tg:tools:integrations")) { onRoute(TgRoute.Integrations) }
        MetroButton(stringResource(R.string.tg_l10_backup_title), Modifier.fillMaxWidth().testTag("tg:tools:backup")) { onRoute(TgRoute.Backup) }
        MetroButton(stringResource(R.string.tg_d_mine), Modifier.fillMaxWidth().testTag("tg:tools:mydata")) { onRoute(TgRoute.MyData) }
        MetroButton(stringResource(R.string.tg_x_desk), Modifier.fillMaxWidth().testTag("tg:tools:desk")) { onRoute(TgRoute.Desk) }
        extra()
    }
}

/**
 * The backup of the choices (idea 65): a passphrase, a button to save the file wherever the person wants and one to put a file back. [io] makes the file chooser (the tests give their own).
 * The passphrase stays in this page only while it is typed; nothing says it back and nothing keeps it.
 */
@Composable
internal fun TgBackupPage(local: TgLocal, now: () -> Long = { System.currentTimeMillis() / 1000 }, io: @Composable (onSaved: (Boolean) -> Unit, onPicked: (ByteArray?) -> Unit) -> TgIo = { a, b -> rememberTgIo(TgBackup.MIME, a, b) }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Pair<ByteArray, TgBackupInfo>?>(null) }
    var last by remember { mutableStateOf(TgBackup.lastSaved(context)) }
    val confirm = stringResource(R.string.tg_d_confirm_export)
    val cancel = stringResource(android.R.string.cancel)
    val files = io(
        { ok -> busy = false; status = if (ok) R.string.tg_l10_backup_saved else R.string.tg_l10_backup_not_saved; if (ok) { last = now(); TgBackup.saved(context, last) } },
        { bytes ->
            if (bytes == null) { busy = false; status = R.string.tg_l10_backup_unreadable } else scope.launch {
                val info = withContext(Dispatchers.Default) { TgBackup.preview(bytes, pass) }
                busy = false
                // What does not open changes nothing and says why; what opens is shown first.
                if (info != null) { found = bytes to info; status = null }
                else status = if (withContext(Dispatchers.Default) { TgBackup.restore(context, local, bytes, pass) } == TgRestore.WrongPassphrase) R.string.tg_l10_backup_wrong else R.string.tg_l10_backup_not
            }
        },
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle(stringResource(R.string.tg_l10_backup_title), Modifier.testTag("tg:bak:title"))
        PageNote(stringResource(R.string.tg_l10_backup_intro))
        PageNote(stringResource(R.string.tg_l10_backup_what))
        MetroTextField(pass, { pass = it.take(128); status = null }, stringResource(R.string.tg_l10_pass_hint), Modifier.testTag("tg:bak:pass"), password = true)
        if (pass.isNotEmpty() && !PassCrypt.acceptable(pass)) PageNote(pluralStringResource(R.plurals.tg_l10_pass_short, PassCrypt.MIN_PASSPHRASE, PassCrypt.MIN_PASSPHRASE), Modifier.testTag("tg:bak:short"))
        if (PassCrypt.acceptable(pass)) PageNote(stringResource(listOf(R.string.tg_d_pass_weak, R.string.tg_d_pass_fair, R.string.tg_d_pass_strong)[passStrength(pass)]), Modifier.testTag("tg:bak:strength"))
        if (last > 0) PageNote(stringResource(R.string.tg_d_bak_last, java.text.DateFormat.getDateInstance().format(java.util.Date(last * 1000))) + if (now() - last > 30 * 86_400L) " " + stringResource(R.string.tg_d_bak_old) else "", Modifier.testTag("tg:bak:last"))
        val ok = PassCrypt.acceptable(pass) && !busy
        MetroButton(stringResource(R.string.tg_l10_backup_save), Modifier.fillMaxWidth().testTag("tg:bak:save")) {
            if (ok) askOwner(context, confirm, cancel) { scope.launch {
                busy = true; status = R.string.tg_l10_working
                val sealed = withContext(Dispatchers.Default) { TgBackup.seal(context, local, pass, now()) }
                files.save("metrogram.${TgBackup.EXTENSION}", sealed)
            } }
        }
        MetroButton(stringResource(R.string.tg_l10_backup_restore), Modifier.fillMaxWidth().testTag("tg:bak:restore")) { if (ok) { busy = true; status = R.string.tg_l10_working; files.pick() } }
        status?.let { PageNote(stringResource(it), Modifier.testTag("tg:bak:status")) }
        PageNote(stringResource(R.string.tg_l10_backup_lost))
    }
    val here by local.data.collectAsState()
    found?.let { (bytes, info) ->
        val text = stringResource(R.string.tg_d_bak_preview, java.text.DateFormat.getDateInstance().format(java.util.Date(info.at * 1000)), info.local.notes.size, here.notes.size, info.local.labels.size, here.labels.size, info.templates)
        ConfirmDialog(stringResource(R.string.tg_l10_backup_restore), text, stringResource(R.string.tg_l10_backup_restore), "tg:bak:confirm", onNo = { found = null }, onYes = {
            found = null; busy = true; status = R.string.tg_l10_working
            scope.launch {
                val r = withContext(Dispatchers.Default) { TgBackup.restore(context, local, bytes, pass) }
                // The notifications follow the restored choice at once, not at the next start.
                if (r == TgRestore.Restored) com.metrowin.metrogram.notify.NotifyControl.apply(context)
                busy = false
                status = when (r) { TgRestore.Restored -> R.string.tg_l10_backup_restored; TgRestore.WrongPassphrase -> R.string.tg_l10_backup_wrong; TgRestore.NotABackup -> R.string.tg_l10_backup_not }
            }
        })
    }
}
