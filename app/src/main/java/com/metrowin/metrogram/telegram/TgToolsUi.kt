package com.metrowin.metrogram.telegram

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
        MetroText(stringResource(R.string.tg_l10_title).lowercase(currentLocale()), size = MetroType.Pivot, modifier = Modifier.semantics { heading() }.testTag("tg:tools:title"))
        PageNote(stringResource(R.string.tg_l10_intro))
        MetroButton(stringResource(R.string.tg_l10_sa_title), Modifier.fillMaxWidth().testTag("tg:tools:search")) { onRoute(TgRoute.SearchAll) }
        MetroButton(stringResource(R.string.tg_l10_act_title), Modifier.fillMaxWidth().testTag("tg:tools:activity")) { onRoute(TgRoute.Activity) }
        MetroButton(stringResource(R.string.tg_l10_diag_title), Modifier.fillMaxWidth().testTag("tg:tools:diag")) { onRoute(TgRoute.Diag) }
        MetroButton(stringResource(R.string.tg_l10_int_title), Modifier.fillMaxWidth().testTag("tg:tools:integrations")) { onRoute(TgRoute.Integrations) }
        MetroButton(stringResource(R.string.tg_l10_backup_title), Modifier.fillMaxWidth().testTag("tg:tools:backup")) { onRoute(TgRoute.Backup) }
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
    val files = io(
        { ok -> busy = false; status = if (ok) R.string.tg_l10_backup_saved else R.string.tg_l10_backup_not_saved },
        { bytes ->
            if (bytes == null) { busy = false; status = R.string.tg_l10_backup_unreadable } else scope.launch {
                val r = withContext(Dispatchers.Default) { TgBackup.restore(context, local, bytes, pass) }
                busy = false
                status = when (r) { TgRestore.Restored -> R.string.tg_l10_backup_restored; TgRestore.WrongPassphrase -> R.string.tg_l10_backup_wrong; TgRestore.NotABackup -> R.string.tg_l10_backup_not }
            }
        },
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroText(stringResource(R.string.tg_l10_backup_title).lowercase(currentLocale()), size = MetroType.Pivot, modifier = Modifier.semantics { heading() }.testTag("tg:bak:title"))
        PageNote(stringResource(R.string.tg_l10_backup_intro))
        PageNote(stringResource(R.string.tg_l10_backup_what))
        MetroTextField(pass, { pass = it.take(128); status = null }, stringResource(R.string.tg_l10_pass_hint), Modifier.testTag("tg:bak:pass"), password = true)
        if (pass.isNotEmpty() && !PassCrypt.acceptable(pass)) PageNote(pluralStringResource(R.plurals.tg_l10_pass_short, PassCrypt.MIN_PASSPHRASE, PassCrypt.MIN_PASSPHRASE), Modifier.testTag("tg:bak:short"))
        val ok = PassCrypt.acceptable(pass) && !busy
        MetroButton(stringResource(R.string.tg_l10_backup_save), Modifier.fillMaxWidth().testTag("tg:bak:save")) {
            if (ok) scope.launch {
                busy = true; status = R.string.tg_l10_working
                val sealed = withContext(Dispatchers.Default) { TgBackup.seal(context, local, pass, now()) }
                files.save("metrogram.${TgBackup.EXTENSION}", sealed)
            }
        }
        MetroButton(stringResource(R.string.tg_l10_backup_restore), Modifier.fillMaxWidth().testTag("tg:bak:restore")) { if (ok) { busy = true; status = R.string.tg_l10_working; files.pick() } }
        status?.let { PageNote(stringResource(it), Modifier.testTag("tg:bak:status")) }
        PageNote(stringResource(R.string.tg_l10_backup_lost))
    }
}
