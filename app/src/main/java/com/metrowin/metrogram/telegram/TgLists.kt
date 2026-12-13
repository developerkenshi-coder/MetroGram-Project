package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.launch

/** Every text left unsent, in one list (Telegram keeps each as the draft of its chat): a touch opens the chat with the text in the box, or the draft is thrown away. */
@Composable
internal fun TgDraftsPage(s: TgSession, onOpen: (Long) -> Unit) {
    val drafts by s.store.drafts.collectAsState()
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    AccountPage(R.string.tg_c_drafts, "tg:drafts") {
        PageNote(stringResource(R.string.tg_c_drafts_note))
        if (drafts.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:drafts:none"))
        else MetroButton(stringResource(R.string.tg_l18_drafts_clear), Modifier.fillMaxWidth().testTag("tg:drafts:clear"), ButtonRole.Danger) { ask = true }
        if (ask) ConfirmDialog(stringResource(R.string.tg_l18_drafts_clear), stringResource(R.string.tg_l18_drafts_clear_text), stringResource(R.string.tg_l18_drafts_clear), "tg:drafts:clearask", { ask = false; scope.launch { s.bots.clearDrafts() } }, { ask = false })
        drafts.forEach { r ->
            Column(Modifier.fillMaxWidth().testTag("tg:drafts:row"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.fillMaxWidth().metroPress(onClick = { onOpen(r.id) }).testTag("tg:drafts:open")) {
                    MetroText(r.title, size = 20.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                    MetroText(r.draft.orEmpty().replace('\n', ' '), size = 16.sp, weight = FontWeight.Normal, maxLines = 3)
                }
                MetroButton(stringResource(R.string.tg_c_discard), Modifier.fillMaxWidth().testTag("tg:drafts:discard"), ButtonRole.Danger) { s.store.discardDraft(r.id) }
            }
        }
    }
}

/**
 * What this account has sent that has not gone yet or did not go, from every chat (as seen since the app opened): send it again, change the words and send them anew (the message
 * goes back into the box as a draft), or drop it. Nothing here hides that a message was not delivered.
 */
@Composable
internal fun TgOutboxPage(s: TgSession, onOpen: (Long) -> Unit) {
    val items by s.store.outbox.collectAsState()
    val scope = rememberCoroutineScope()
    AccountPage(R.string.tg_c_outbox, "tg:outbox") {
        PageNote(stringResource(R.string.tg_c_outbox_note))
        if (items.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:outbox:none"))
        items.forEach { m ->
            Column(Modifier.fillMaxWidth().testTag("tg:outbox:row"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MetroText(m.title, size = 20.sp, weight = FontWeight.SemiBold, maxLines = 1)
                MetroText(lineOf(m.kind, m.text), size = 16.sp, weight = FontWeight.Normal, maxLines = 3)
                MetroText(
                    stringResource(if (m.failed) R.string.tg_not_sent else R.string.tg_sending) + (m.why?.let { " · $it" } ?: ""), Modifier.testTag("tg:outbox:state"),
                    size = 12.sp, weight = FontWeight.SemiBold, color = if (m.failed) com.metrowin.metrogram.ui.Danger else LocalMetroColors.current.subtle, maxLines = 2,
                )
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (m.failed) MetroButton(stringResource(R.string.tg_retry), Modifier.weight(1f).testTag("tg:outbox:retry"), ButtonRole.Primary) { s.store.retry(m.chatId, m.id) }
                    if (m.failed && m.kind == TgKind.Text) MetroButton(stringResource(R.string.tg_c_edit), Modifier.weight(1f).testTag("tg:outbox:change")) { scope.launch { if (s.store.reopenAsDraft(m)) onOpen(m.chatId) } }
                    MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f).testTag("tg:outbox:drop"), ButtonRole.Danger) { s.store.discardOutgoing(m.chatId, m.id) }
                }
            }
        }
    }
}
