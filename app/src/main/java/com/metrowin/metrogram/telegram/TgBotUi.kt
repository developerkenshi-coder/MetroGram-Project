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
import androidx.compose.runtime.produceState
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
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.launch

/** What a bot says in a chat where nothing was written yet, and the button to start it (as the other clients of Telegram do). */
@Composable
internal fun BotIntro(botId: Long, chatId: Long, s: TgSession, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val text by produceState("", botId) { value = s.bots.intro(botId) }
    var working by remember(chatId) { mutableStateOf(false) }
    Column(modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()).testTag("tg:botintro"), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        if (text.isNotBlank()) {
            MetroText(stringResource(R.string.tg_l18_bot_what), modifier = Modifier.semantics { heading() }, size = 20.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            MetroText(text, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:botintro:text"))
        }
        MetroButton(stringResource(R.string.tg_l18_bot_start), Modifier.fillMaxWidth().testTag("tg:botintro:start"), ButtonRole.Primary) {
            if (working) return@MetroButton
            working = true
            scope.launch { s.bots.start(botId, chatId, ""); working = false }
        }
    }
}

/** The groups where the person may add people: one touch adds the bot (or starts it there with the parameter of the link) and opens the group. */
@Composable
internal fun AddBotDialog(botId: Long, param: String, s: TgSession, onOpenChat: (Long) -> Unit, onClose: () -> Unit) {
    val groups = remember { s.bots.groupsToAdd() }
    val scope = rememberCoroutineScope()
    DialogFrame(onClose, title = stringResource(R.string.tg_l18_group_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (groups.isEmpty()) PageNote(stringResource(R.string.tg_l18_group_none), Modifier.testTag("tg:addbot:none"))
            groups.forEach { g ->
                MetroText(
                    g.title, Modifier.fillMaxWidth().metroPress(onClick = { scope.launch { val ok = s.bots.addToGroup(botId, g.id, param); onClose(); if (ok) onOpenChat(g.id) } }).padding(vertical = 8.dp).testTag("tg:addbot:row"),
                    size = 20.sp, weight = FontWeight.Light, maxLines = 1,
                )
            }
        }
    }
}

/** The people (up to what the bot asks) or the chat that a button of the keyboard of a bot asks for: the person ticks, and only the yes of the button gives them to the bot. */
@Composable
internal fun ShareToBotDialog(chatId: Long, messageId: Long, ask: TgAsk, s: TgSession, onClose: () -> Unit) {
    val rows = remember(ask) { s.bots.choices(ask) }
    var picked by remember { mutableStateOf(listOf<Long>()) }
    val scope = rememberCoroutineScope()
    DialogFrame(onClose, title = stringResource(if (ask.chats) R.string.tg_l18_ask_chat else R.string.tg_l18_ask_users)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (rows.isEmpty()) PageNote(stringResource(R.string.tg_l18_ask_none), Modifier.testTag("tg:askbot:none"))
                rows.forEach { r ->
                    val on = r.id in picked
                    MetroText(
                        (if (on) "✓ " else "") + r.title,
                        Modifier.fillMaxWidth().metroPress(onClick = { picked = if (on) picked - r.id else if (ask.chats) listOf(r.id) else (picked + r.id).takeLast(ask.max) }).padding(vertical = 8.dp).testTag("tg:askbot:row"),
                        size = 20.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Light, color = if (on) LocalAccent.current else LocalMetroColors.current.foreground, maxLines = 1,
                    )
                }
            }
            if (picked.isNotEmpty()) MetroButton(stringResource(R.string.tg_l18_ask_send), Modifier.fillMaxWidth().testTag("tg:askbot:send"), ButtonRole.Primary) {
                scope.launch { s.bots.share(chatId, messageId, ask, picked); onClose() }
            }
        }
    }
}
