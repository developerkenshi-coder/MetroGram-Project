package com.metrowin.metrogram.telegram

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Kept(val tag: String, val label: Int, val files: List<File>, val delete: suspend () -> Unit)

/** What the app keeps on this phone outside Telegram's own database: each kind with its size, and a button that deletes that kind alone, after a yes. */
@Composable
internal fun TgMyDataPage(s: TgSession, onStorage: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var round by remember { mutableIntStateOf(0) }
    var ask by remember { mutableStateOf<Kept?>(null) }
    fun own(name: String) = File(app.noBackupFilesDir, name)
    val kinds = listOf(
        Kept("notes", R.string.tg_d_notes_labels, listOf(TgAccountBook.dataFile(app, TgLocalBook.FILE))) {
            com.metrowin.metrogram.notify.TgReminders.cancelAll(app)
            com.metrowin.metrogram.notify.TgBirthdayAlarm.cancel(app)
            s.store.local.wipe()
        },
        Kept("media", R.string.tg_d_media, listOf(TgAccountBook.dataFile(app, TgMediaBoxBook.FILE))) { s.store.box.wipe() },
        Kept("activity", R.string.tg_l10_act_title, listOf(TgAccountBook.dataFile(app, TgActivityBook.FILE))) { TgActivityBook.of(app).erase() },
        Kept("rich", R.string.tg_d_rich, listOf(TgAccountBook.dataFile(app, TgRichBook.FILE))) { TgLiveService.stop(app); TgRichBook.of(app).wipe() },
        Kept("templates", R.string.tg_d_templates, listOf(own("templates.dat"))) { listOf("", ".prev", ".tmp", ".bad").forEach { own("templates.dat$it").delete() } },
        Kept("temp", R.string.tg_d_temp, listOf(app.cacheDir)) { withContext(Dispatchers.IO) { app.cacheDir.listFiles()?.forEach { it.deleteRecursively() } } },
        Kept("crash", R.string.tg_d_crash, listOf(own(TgCrash.FILE))) { own(TgCrash.FILE).delete() },
    )
    val sizes by produceState(emptyMap<String, Long>(), round) {
        value = withContext(Dispatchers.IO) { kinds.associate { k -> k.tag to k.files.sumOf { f -> f.walk().filter { it.isFile }.sumOf { it.length() } } } }
    }
    AccountPage(R.string.tg_d_mine, "tg:mine") {
        PageNote(stringResource(R.string.tg_d_mine_note))
        kinds.forEach { k ->
            val size = sizes[k.tag] ?: 0L
            Row(Modifier.fillMaxWidth().testTag("tg:mine:${k.tag}"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    MetroText(stringResource(k.label), size = 18.sp, weight = FontWeight.Light)
                    MetroText(Formatter.formatShortFileSize(context, size), size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
                }
                if (size > 0) MetroButton(stringResource(R.string.tg_d_delete), Modifier.testTag("tg:mine:${k.tag}:delete")) { ask = k }
            }
        }
        MetroButton(stringResource(R.string.tg_sec_storage), Modifier.fillMaxWidth().testTag("tg:mine:storage"), onClick = onStorage)
    }
    ask?.let { k ->
        ConfirmDialog(stringResource(k.label), stringResource(R.string.tg_d_delete_text), stringResource(R.string.tg_d_delete), "tg:mine:confirm", onNo = { ask = null }, onYes = {
            ask = null
            scope.launch { k.delete(); round++ }
        })
    }
}

/** The way out when TDLib does not open its database: set it aside (kept on the phone) and sign in again. Only after a yes. */
@Composable
internal fun TgStartAgain(s: TgSession) {
    val context = LocalContext.current
    var ask by remember { mutableStateOf(false) }
    MetroButton(stringResource(R.string.tg_d_again), Modifier.fillMaxWidth().testTag("tg:again")) { ask = true }
    if (ask) ConfirmDialog(stringResource(R.string.tg_d_again), stringResource(R.string.tg_d_again_text), stringResource(R.string.tg_d_again), "tg:again:confirm", onNo = { ask = false }, onYes = {
        ask = false
        val app = context.applicationContext
        val root = TgAccountBook.dir(app.noBackupFilesDir, TgAccountBook.of(app).active())
        // Registered before the screen asks for a new session, so the folder has moved when that one opens it.
        s.closed.invokeOnCompletion { setAsideDatabase(root) }
        s.close()
    })
}
