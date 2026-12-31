package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.ScreenGuard
import com.metrowin.metrogram.notify.Choice
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import kotlinx.coroutines.launch

@Composable
private fun timerLabel(seconds: Int): String = when (seconds) {
    0 -> stringResource(R.string.tg_sc_timer_off)
    5 -> stringResource(R.string.tg_sc_timer_5s)
    60 -> stringResource(R.string.tg_sc_timer_1m)
    3600 -> stringResource(R.string.tg_sc_timer_1h)
    86400 -> stringResource(R.string.tg_sc_timer_1d)
    604800 -> stringResource(R.string.tg_sc_timer_1w)
    else -> duration(seconds)
}

/**
 * What the top of a secret chat says: where it is (waiting, ready, closed) and the timer if one is set. A secret chat keeps the window out of screenshots and of the recent apps,
 * whatever the choice in the security page says ([ScreenGuard.Force]).
 */
@Composable
internal fun SecretBanner(c: TgConv, s: TgSession) {
    ScreenGuard.Force()
    LaunchedEffect(c.chatId) { s.secret.refresh(c.chatId) }
    Column(Modifier.padding(horizontal = 24.dp).testTag("tg:secret"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PageNote(
            stringResource(when (c.secret) { TgSecretState.Ready -> R.string.tg_sc_ready; TgSecretState.Closed -> R.string.tg_sc_closed; else -> R.string.tg_sc_pending }),
            Modifier.testTag("tg:secret:state"),
        )
        if (c.autoDelete > 0) PageNote(stringResource(R.string.tg_sc_timer) + ": " + timerLabel(c.autoDelete), Modifier.testTag("tg:secret:timer"))
    }
}

/** The part of the info page that belongs to a secret chat: the state, the key to compare with the other phone, and the self-destruct timer. */
@Composable
internal fun SecretSection(chatId: Long, s: TgSession) {
    val scope = rememberCoroutineScope()
    val conv by s.store.conv.collectAsState()
    LaunchedEffect(chatId) { s.secret.refresh(chatId) }
    val state = conv?.takeIf { it.chatId == chatId }?.secret ?: s.secret.state(chatId)
    var timer by remember(chatId) { mutableIntStateOf(s.store.chatOf(chatId)?.messageAutoDeleteTime ?: 0) }
    val shown = conv?.takeIf { it.chatId == chatId }?.autoDelete ?: timer
    PageNote(stringResource(R.string.tg_sc_start_text), Modifier.padding(top = 8.dp).testTag("tg:secret:about"))
    PageNote(stringResource(when (state) { TgSecretState.Ready -> R.string.tg_sc_ready; TgSecretState.Closed -> R.string.tg_sc_closed; else -> R.string.tg_sc_pending }), Modifier.testTag("tg:secret:state"))
    PageNote(stringResource(R.string.tg_sc_key), Modifier.padding(top = 8.dp))
    val key = s.secret.key(chatId)
    // The key is read out by two people over the phone: a plain face, big enough, one line per four groups.
    if (key.isEmpty()) PageNote(stringResource(R.string.tg_sc_key_none), Modifier.testTag("tg:secret:key"))
    else MetroText(key, size = 18.sp, weight = FontWeight.Normal, lineHeight = 26.sp, modifier = Modifier.testTag("tg:secret:key"))
    PageNote(stringResource(R.string.tg_sc_key_note))
    if (key.isNotEmpty()) {
        var qr by remember(chatId) { androidx.compose.runtime.mutableStateOf(false) }
        com.metrowin.metrogram.ui.MetroButton(stringResource(R.string.tg_cp_qr_key), Modifier.fillMaxWidth().testTag("tg:secret:qr"), mark = com.metrowin.metrogram.ui.Mark.Qr) { qr = !qr }
        if (qr) QrCode(key, Modifier.fillMaxWidth().testTag("tg:secret:qrcode"))
    }
    PageNote(stringResource(R.string.tg_cp_secret_shots))
    if (state != TgSecretState.Closed) {
        PageNote(stringResource(R.string.tg_sc_timer), Modifier.padding(top = 8.dp))
        Choice(
            listOf(0 to R.string.tg_sc_timer_off, 5 to R.string.tg_sc_timer_5s, 60 to R.string.tg_sc_timer_1m, 3600 to R.string.tg_sc_timer_1h, 86400 to R.string.tg_sc_timer_1d, 604800 to R.string.tg_sc_timer_1w),
            shown, "tg:secret:set",
        ) { seconds -> scope.launch { if (s.secret.setTimer(chatId, seconds)) timer = seconds } }
        PageNote(stringResource(R.string.tg_sc_timer_note))
    }
}
