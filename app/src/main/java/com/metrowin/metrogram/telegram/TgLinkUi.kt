package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.Loading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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

/** What an internal link leads to, once the person said yes to looking: TDLib reads it, and each answer has its own question (a set, a proxy, a chat) or says it is not supported. */
@Composable
internal fun InternalLinkDialog(link: String, s: TgSession, onOpenChat: (Long) -> Unit, onClose: () -> Unit) {
    val target by produceState<TgLinkTarget?>(null, link) { value = s.links.resolve(link) }
    val scope = rememberCoroutineScope()
    when (val t = target) {
        null -> DialogFrame(onClose, title = stringResource(R.string.tg_link_title)) { Loading(stringResource(R.string.tg_l20_loading), Modifier.testTag("tg:ilink:loading")) }
        is TgLinkTarget.Pack -> StickerSetDialog(t.set, s, onClose)
        is TgLinkTarget.Proxy -> ProxyAskDialog(t.input, s, onClose)
        is TgLinkTarget.Person -> LaunchedEffect(t) { onClose(); onOpenChat(t.chatId) }
        is TgLinkTarget.Invoice -> LaunchedEffect(t) { TgPay.ask(org.drinkless.tdlib.TdApi.InputInvoiceName(t.name)); onClose() }
        is TgLinkTarget.Theme -> LaunchedEffect(t) { TgThemes.ask(t.name, t.bytes); onClose() }
        is TgLinkTarget.WebApp -> {
            // Stays on screen until the page is closed: its result comes back here.
            val context = LocalContext.current
            val web = rememberWebApp(onClose)
            var asked by remember(t) { mutableStateOf(true) }
            if (asked) WebAskDialog(t.name, t.url, onOpen = { if (TgWebGuard.allowed(t.url)) { asked = false; web.launch(TgWebAppActivity.intent(context, t.name, t.url)) } }, onClose = onClose)
        }
        is TgLinkTarget.Game -> ChatPicker(stringResource(R.string.tg_forward_title), s.store.main.collectAsState().value, emptyList(), "tg:ilink:game", { picked ->
            picked.firstOrNull()?.let { to -> s.links.sendGame(to, t.botId, t.short); onOpenChat(to) }
        }, onClose)
        TgLinkTarget.Unsupported -> DialogFrame(onClose, title = stringResource(R.string.tg_link_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageNote(stringResource(R.string.tg_l21_unsupported), Modifier.testTag("tg:ilink:unsupported"))
                MetroButton(stringResource(R.string.tg_l20_done), Modifier.fillMaxWidth().testTag("tg:ilink:ok"), onClick = onClose)
            }
        }
    }
}

/** A proxy from a link: its server and what it is, and a warning that it sees where the traffic goes. It is added only by a button; "use" also switches it on. */
@Composable
private fun ProxyAskDialog(p: TgProxyInput, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    DialogFrame(onClose, title = stringResource(R.string.tg_l21_proxy_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote("${p.kind.name} · ${p.server}:${p.port}", Modifier.testTag("tg:iproxy:server"))
            PageNote(stringResource(R.string.tg_l21_proxy_note))
            MetroButton(stringResource(R.string.tg_l21_proxy_add), Modifier.fillMaxWidth().testTag("tg:iproxy:add")) { scope.launch { s.account.addProxy(p, false); onClose() } }
            MetroButton(stringResource(R.string.tg_l21_proxy_use), Modifier.fillMaxWidth().testTag("tg:iproxy:use"), ButtonRole.Primary) { scope.launch { s.account.addProxy(p, true); onClose() } }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:iproxy:no"), onClick = onClose)
        }
    }
}
