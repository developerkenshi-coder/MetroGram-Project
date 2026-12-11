package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Share with MetroGram" (idea 47): what another app shared, and the chats to send it to. A touch on a chat asks once ("send to ..."); only then does anything go. The page leaves the shared
 * item in memory only while it is open. Files are copied to the private cache as the app does for its own attachments ([TgOut]: pictures drawn again, no tags, no position).
 */
@Composable
internal fun TgSharePage(item: TgShareItem, s: TgSession, onSent: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { TgShare.clear() } }
    val rows by s.store.main.collectAsState()
    var query by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(item.chat.takeIf { it != 0L }) }
    var busy by remember { mutableStateOf(false) }
    var asFile by remember { mutableStateOf(false) }
    val title = target?.let { id -> rows.firstOrNull { it.id == id }?.title ?: s.store.chatOf(id)?.title }
    fun send(id: Long) {
        if (busy) return
        busy = true
        scope.launch {
            val prepared = withContext(Dispatchers.IO) { item.files.mapNotNull { TgOut.prepare(context, it, asFile) } }
            val ok = s.store.sendShared(id, item.text, prepared)
            busy = false
            if (ok) { TgShare.clear(); onSent(id) }
        }
    }
    AccountPage(R.string.tg_l10_share_title, "tg:share") {
        NoticeLine(s.store)
        PageNote(stringResource(R.string.tg_l10_share_what, item.files.size, item.text.length), Modifier.testTag("tg:share:what"))
        if (item.files.isNotEmpty()) Toggle(stringResource(R.string.tg_l10_share_asfile), asFile, "tg:share:asfile", Modifier.fillMaxWidth()) { asFile = !asFile }
        val id = target
        if (id != null) {
            PageNote(stringResource(R.string.tg_l10_share_ask, title ?: id.toString()), Modifier.testTag("tg:share:ask"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_send), Modifier.weight(1f).testTag("tg:share:ok"), ButtonRole.Primary) { send(id) }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:share:no")) { target = null }
            }
        } else {
            MetroTextField(query, { query = it.take(60) }, stringResource(R.string.tg_search), Modifier.testTag("tg:share:search"))
            rows.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }.take(60).forEach { r ->
                MetroText(r.title.ifBlank { r.id.toString() }, Modifier.fillMaxWidth().padding(vertical = 8.dp).metroPress(onClick = { target = r.id }).testTag("tg:share:chat:${r.id}"), size = 20.sp, weight = FontWeight.Normal, maxLines = 1)
            }
        }
        MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:share:cancel")) { TgShare.clear() }
    }
}
