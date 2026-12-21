package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

/** The export of one chat to a file: the format, the passphrase if the file is to be sealed, and a button; the file goes where the person chooses through [io]. */
@Composable
internal fun TgExportPage(chatId: Long, s: TgSession, io: @Composable (onSaved: (Boolean) -> Unit, onPicked: (ByteArray?) -> Unit) -> TgIo = { a, b -> rememberTgIo("*/*", a, b) }) {
    val scope = rememberCoroutineScope()
    val title = s.store.chatOf(chatId)?.title.orEmpty()
    var format by remember { mutableStateOf(TgExportFormat.Text) }
    var seal by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<Int?>(null) }
    var read by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val files = io({ ok -> busy = false; status = if (ok) R.string.tg_l10_export_done else R.string.tg_l10_backup_not_saved }, {})
    val me = stringResource(R.string.tg_l10_export_me)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroText(stringResource(R.string.tg_l10_export_title).lowercase(currentLocale()), size = MetroType.Pivot, modifier = Modifier.semantics { heading() }.testTag("tg:xp:title"))
        MetroText(title, Modifier.testTag("tg:xp:chat"))
        PageNote(stringResource(R.string.tg_l10_export_intro))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TgExportFormat.entries.forEach { f -> Toggle(f.ext.uppercase(), format == f, "tg:xp:f:${f.ext}", Modifier.weight(1f)) { format = f } }
        }
        Toggle(stringResource(R.string.tg_l10_export_seal), seal, "tg:xp:seal", Modifier.fillMaxWidth()) { seal = !seal }
        if (seal) {
            MetroTextField(pass, { pass = it.take(128) }, stringResource(R.string.tg_l10_pass_hint), Modifier.testTag("tg:xp:pass"), password = true)
            if (!PassCrypt.acceptable(pass)) PageNote(pluralStringResource(R.plurals.tg_l10_pass_short, PassCrypt.MIN_PASSPHRASE, PassCrypt.MIN_PASSPHRASE), Modifier.testTag("tg:xp:short"))
            PageNote(stringResource(R.string.tg_l10_backup_lost))
        }
        val ready = !busy && (!seal || PassCrypt.acceptable(pass))
        MetroButton(stringResource(R.string.tg_l10_export_go), Modifier.fillMaxWidth().testTag("tg:xp:go")) {
            if (ready) scope.launch {
                busy = true; status = R.string.tg_l10_working; read = 0
                val r = s.export.read(chatId, me) { read = it }
                if (r.refused) { busy = false; status = R.string.tg_l10_export_refused; return@launch }
                val bytes = withContext(Dispatchers.Default) { TgExport.file(format, title, chatId, r.lines, if (seal) pass else null) }
                if (r.truncated) status = R.string.tg_l10_export_cut
                files.save(TgExport.fileName(title, format, seal), bytes)
                if (r.truncated) status = R.string.tg_l10_export_cut
            }
        }
        if (busy) PageNote(pluralStringResource(R.plurals.tg_l10_export_progress, read, read), Modifier.testTag("tg:xp:progress"))
        status?.let { PageNote(stringResource(it), Modifier.testTag("tg:xp:status")) }
        PageNote(stringResource(R.string.tg_l10_export_note))
    }
}
