package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.Choice
import com.metrowin.metrogram.notify.Toggle
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/**
 * More notification settings of the account (lot L14): who is told of reactions, for each kind of chat the silence for some hours, the mentions and the pinned messages, and the list of the chats
 * whose notifications differ from the default (a touch opens the chat, "reset" puts it back). Telegram keeps all of it, so it is the same on every device.
 */
@Composable
internal fun TgNotifyMorePage(s: TgSession, onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<TgError?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    var rules by remember { mutableStateOf<Map<TgNotifyScope, TdApi.ScopeNotificationSettings>>(emptyMap()) }
    var exceptions by remember { mutableStateOf<List<TgNotifyException>?>(null) }
    LaunchedEffect(tick) {
        rules = TgNotifyScope.entries.mapNotNull { k -> s.notify.scope(k)?.let { k to it } }.toMap()
        val e = s.notify.exceptions()
        exceptions = e.value; if (e.error != null) error = e.error
    }
    fun run(f: suspend () -> TgError?) { scope.launch { error = f(); tick++ } }
    AccountPage(R.string.tg_l14_title, "tg:nm") {
        errorText(error)?.let { ErrorText(it, "tg:nm:error") }
        // Reactions: who is told. Telegram says it once at the start; until then there is nothing to change.
        s.notify.reactions()?.let { (who, preview) ->
            PageNote(stringResource(R.string.tg_l14_react))
            Choice(listOf(TgReactionWho.Nobody to R.string.tg_l14_react_none, TgReactionWho.Contacts to R.string.tg_l14_react_contacts, TgReactionWho.Everybody to R.string.tg_l14_react_all), who, "tg:nm:react") { run { s.notify.setReactions(it, preview) } }
            Toggle(stringResource(R.string.tg_l14_react_preview), preview, "tg:nm:reactpreview", Modifier.fillMaxWidth()) { run { s.notify.setReactions(who, !preview) } }
        }
        TgNotifyScope.entries.forEach { k ->
            val r = rules[k] ?: return@forEach
            PageNote(stringResource(when (k) { TgNotifyScope.Private -> R.string.tg_l14_kind_private; TgNotifyScope.Group -> R.string.tg_l14_kind_group; TgNotifyScope.Channel -> R.string.tg_l14_kind_channel }), Modifier.padding(top = 8.dp))
            val hours = when { r.muteFor <= 0 -> 0; r.muteFor <= 3600 -> 1; r.muteFor <= 8 * 3600 -> 8; r.muteFor <= 24 * 3600 -> 24; else -> -1 }
            Choice(listOf(0 to R.string.tg_l14_mute_off, 1 to R.string.tg_l14_mute_1h, 8 to R.string.tg_l14_mute_8h, 24 to R.string.tg_l14_mute_24h), hours.takeIf { it >= 0 }, "tg:nm:mute:${k.name}") { h -> run { s.notify.muteScope(k, h) } }
            Toggle(stringResource(R.string.tg_l14_mentions), !r.disableMentionNotifications, "tg:nm:mentions:${k.name}", Modifier.fillMaxWidth()) { run { s.notify.change(k) { it.disableMentionNotifications = !it.disableMentionNotifications } } }
            Toggle(stringResource(R.string.tg_l14_pinned), !r.disablePinnedMessageNotifications, "tg:nm:pinned:${k.name}", Modifier.fillMaxWidth()) { run { s.notify.change(k) { it.disablePinnedMessageNotifications = !it.disablePinnedMessageNotifications } } }
        }
        PageNote(stringResource(R.string.tg_l14_mentions_note))
        PageNote(stringResource(R.string.tg_l14_exceptions), Modifier.padding(top = 8.dp))
        val list = exceptions
        if (list != null && list.isEmpty()) PageNote(stringResource(R.string.tg_l14_exceptions_none), Modifier.testTag("tg:nm:none"))
        list.orEmpty().forEach { e ->
            Row(Modifier.fillMaxWidth().testTag("tg:nm:exc:${e.id}"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).metroPress(onClick = { onOpen(e.id) })) {
                    MetroText(e.title, size = 20.sp, weight = FontWeight.Light, maxLines = 1)
                    PageNote(stringResource(if (e.muted) R.string.tg_l14_exc_muted else if (e.loud) R.string.tg_l14_exc_loud else R.string.tg_l14_exc_custom))
                }
                MetroButton(stringResource(R.string.tg_l14_exc_reset), Modifier.testTag("tg:nm:reset:${e.id}")) { run { s.notify.reset(e.id) } }
            }
        }
    }
}
