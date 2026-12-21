package com.metrowin.metrogram.call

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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroTextField(reason, { reason = it.take(200) }, stringResource(R.string.tg_call_reason_hint), Modifier.testTag("call:reason:text"))
        MetroButton(stringResource(R.string.tg_call_with_reason), Modifier.fillMaxWidth().testTag("call:reason:go")) {
            val text = reason.trim()
            if (text.isNotEmpty()) Calls.run { CallExtras.message(s, userId, text) }
            Calls.place(context, userId, false)
        }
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
        MetroTextField(secret, { secret = it.take(200); s.store.local.setSecret(userId, secret) }, stringResource(R.string.tg_call_secret_hint), Modifier.testTag("call:secret:text"))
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
