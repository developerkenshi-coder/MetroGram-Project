package com.metrowin.metrogram.call

import androidx.compose.ui.text.input.KeyboardCapitalization
import org.drinkless.tdlib.TdApi
import com.metrowin.metrogram.telegram.Toggle
import com.metrowin.metrogram.telegram.TgContactCall
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote

/** Under the call buttons of a person: call with a reason, be reminded, be told when they are online, and the secret question for them. */
@Composable
fun CallContact(s: TgSession, userId: Long, name: String) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    MetroButton(stringResource(R.string.tg_call_more), Modifier.fillMaxWidth().testTag("call:more")) { open = !open }
    if (!open) return
    var reason by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf(s.store.local.data.value.secrets[userId].orEmpty()) }
    var waiting by remember { mutableStateOf(Calls.waitingFor == userId) }
    var reminded by remember { mutableStateOf(false) }
    val there by produceState<String?>(null, userId) { value = (s.store.callTd(TdApi.GetUser(userId)) as? TdApi.User)?.phoneNumber?.let(::hourThere) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroTextField(reason, { reason = it.take(200) }, stringResource(R.string.tg_call_reason_hint), Modifier.testTag("call:reason:text"), capital = KeyboardCapitalization.Sentences)
        MetroButton(stringResource(R.string.tg_call_with_reason), Modifier.fillMaxWidth().testTag("call:reason:go")) {
            val text = reason.trim()
            if (text.isNotEmpty()) Calls.run { CallExtras.message(s, userId, text) }
            Calls.place(context, userId, false)
        }
        there?.let { PageNote(stringResource(R.string.tg_call_hour_there, it), Modifier.testTag("call:there")) }
        Todos(s, userId)
        var todo by remember { mutableStateOf("") }
        MetroTextField(todo, { todo = it.take(200) }, stringResource(R.string.tg_call_todo_hint), capital = KeyboardCapitalization.Sentences)
        MetroButton(stringResource(R.string.tg_call_todo_add), Modifier.fillMaxWidth().testTag("call:todo:add")) { s.store.local.addTodo(userId, todo); todo = "" }
        val usual = stringResource(R.string.tg_call_times_text)
        var times by remember { mutableStateOf(usual) }
        MetroTextField(times, { times = it.take(300) }, stringResource(R.string.tg_call_times), capital = KeyboardCapitalization.Sentences)
        MetroButton(stringResource(R.string.tg_call_times), Modifier.fillMaxWidth().testTag("call:times")) { val t = times.trim(); if (t.isNotEmpty()) { Calls.run { CallExtras.message(s, userId, t) }; times = "" } }
        val mine = s.store.local.data.collectAsState().value.calls[userId] ?: TgContactCall()
        Toggle(stringResource(R.string.tg_call_nudge), mine.nudgeDays > 0, "call:nudge", Modifier.fillMaxWidth()) {
            s.store.local.editCall(userId) { it.copy(nudgeDays = if (it.nudgeDays > 0) 0 else 14) }
            CallExtras.nudge(context, s, userId, name)
        }
        Toggle(stringResource(R.string.tg_call_emergency), mine.emergency, "call:emergency", Modifier.fillMaxWidth()) { s.store.local.editCall(userId) { it.copy(emergency = !it.emergency) } }
        PageNote(stringResource(R.string.tg_call_remind))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.tg_call_in_hour to 3_600L, R.string.tg_call_tonight to 4 * 3_600L, R.string.tg_call_tomorrow to 24 * 3_600L).forEach { (label, seconds) ->
                MetroButton(stringResource(label), Modifier.weight(1f)) { CallExtras.remind(context, s, userId, name, seconds); reminded = true }
            }
        }
        if (reminded) PageNote(stringResource(R.string.tg_call_reminded), Modifier.testTag("call:reminded"))
        MetroButton(stringResource(R.string.tg_call_when_online), Modifier.fillMaxWidth().testTag("call:online"), if (waiting) ButtonRole.Primary else ButtonRole.Normal) {
            waiting = !waiting
            Calls.waitingFor = if (waiting) userId else 0
        }
        MetroTextField(secret, { secret = it.take(200); s.store.local.setSecret(userId, secret) }, stringResource(R.string.tg_call_secret_hint), Modifier.testTag("call:secret:text"), capital = KeyboardCapitalization.Sentences)
        PageNote(stringResource(R.string.tg_call_secret_note))
    }
}

/** The line at the top of the app while a call goes on elsewhere: a touch brings its page back. */
@Composable
fun CallBanner(call: CallUi?) {
    val context = LocalContext.current
    if (call == null || call.phase == CallPhase.Ended) return
    MetroButton(stringResource(R.string.tg_call_return), Modifier.fillMaxWidth().navigationBarsPadding().testTag("call:banner"), ButtonRole.Primary) { context.startActivity(CallActivity.intent(context)) }
}
