package com.metrowin.metrogram.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.PageNote
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The two windows Telegram asks every app to show: a service message (with "sign out" when the key of the session was dropped) and new terms of service. */
@Composable
internal fun TgNotices(s: TgSession) {
    val notice by s.serviceNotice.collectAsState()
    val terms by s.terms.collectAsState()
    val scope = rememberCoroutineScope()
    @Composable
    fun window(title: Int, text: String, close: () -> Unit, buttons: @Composable () -> Unit) = DialogFrame(close, title = stringResource(title)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) { PageNote(text, Modifier.testTag("tg:notice")) }
            buttons()
        }
    }
    notice?.let { n ->
        val close = { s.serviceNotice.value = null }
        window(R.string.tg_service_title, (n.content as? TdApi.MessageText)?.text?.text ?: previewOf(n.content).text, close) {
            if (n.type.startsWith("AUTH_KEY_DROP_")) MetroButton(stringResource(R.string.tg_logout), Modifier.fillMaxWidth(), ButtonRole.Primary) {
                close(); scope.launch { s.store.callTd(TdApi.Destroy()) }
            }
            MetroButton(stringResource(R.string.tg_lock_ok), Modifier.fillMaxWidth().testTag("tg:notice_ok"), onClick = close)
        }
    } ?: terms?.let { t ->
        // Closing without a yes only puts it off: Telegram asks again at the next start.
        window(R.string.tg_tos_title, t.termsOfService.text.text, { s.terms.value = null }) {
            MetroButton(stringResource(R.string.tg_l8_req_accept), Modifier.fillMaxWidth().testTag("tg:terms_ok"), ButtonRole.Primary) {
                s.terms.value = null; scope.launch { s.store.callTd(TdApi.AcceptTermsOfService(t.termsOfServiceId)) }
            }
        }
    }
}
