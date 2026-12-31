package com.metrowin.metrogram.telegram

import kotlinx.coroutines.delay
import androidx.compose.ui.text.input.ImeAction
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.panel
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.metrowin.metrogram.ui.CheckLine
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import java.util.Locale
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.metrowin.metrogram.ui.currentLocale

// Dialogs and bars of a conversation: delete, selection, forward, sponsored posts (split out of TgConversation.kt).

/** The question before messages go: for me, and for everybody where Telegram allows it for all of them (it knows the time limits). */
@Composable
internal fun DeleteDialog(ids: List<Long>, store: TgStore, onDone: () -> Unit, run: (() -> Unit) -> Unit = { it() }) {
    val forAll by produceState(false, ids) { value = store.canDeleteAll(ids) }
    DialogFrame(onDone, title = stringResource(R.string.tg_delete_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ids.size > 1) PageNote(stringResource(R.string.tg_c_delete_n, ids.size), Modifier.testTag("tg:del:count"))
            MetroButton(stringResource(R.string.tg_delete_me), Modifier.fillMaxWidth().testTag("tg:del:me"), ButtonRole.Danger) { run { store.delete(ids, false) }; onDone() }
            if (forAll) MetroButton(stringResource(R.string.tg_delete_all), Modifier.fillMaxWidth().testTag("tg:del:all"), ButtonRole.Danger) { run { store.delete(ids, true) }; onDone() }
            MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:del:no"), onClick = onDone)
        }
    }
}

/** The bar that takes the place of the box while messages are picked: what can be done to all of them. Nothing leaves a chat with protected content. */
@Composable
internal fun SelectionBar(count: Int, c: TgConv?, locked: Boolean, onForward: () -> Unit, onCopy: () -> Unit, onSave: () -> Unit, onDelete: () -> Unit, onCancel: () -> Unit, onMore: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().panel(controlShape(radius = 20.dp)).padding(12.dp).testTag("tg:selbar"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MetroText(count.toString(), Modifier.padding(end = 12.dp).clearAndSetSemantics { }, size = 48.sp, color = LocalAccent.current, maxLines = 1)
            MetroText(pluralStringResource(R.plurals.tg_c_picked, count, count), Modifier.weight(1f).testTag("tg:selbar:count"), size = 24.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText("✕", Modifier.metroPress(onClick = onCancel).padding(8.dp).label(R.string.tg_a11y_close).testTag("tg:selbar:cancel"), size = 18.sp, weight = FontWeight.SemiBold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!locked) MetroButton(stringResource(R.string.tg_forward), Modifier.weight(1f).testTag("tg:sel:forward"), mark = com.metrowin.metrogram.ui.Mark.Forward, onClick = onForward)
            if (!locked) MetroButton(stringResource(R.string.tg_copy), Modifier.weight(1f).testTag("tg:sel:copy"), mark = com.metrowin.metrogram.ui.Mark.Copy, onClick = onCopy)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!locked && c?.saved != true) MetroButton(stringResource(R.string.tg_c_save), Modifier.weight(1f).testTag("tg:sel:save"), mark = com.metrowin.metrogram.ui.Mark.Check, onClick = onSave)
            MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f).testTag("tg:sel:delete"), ButtonRole.Danger, mark = com.metrowin.metrogram.ui.Mark.Trash, onClick = onDelete)
        }
        MetroButton(stringResource(R.string.tg_act_more), Modifier.fillMaxWidth().testTag("tg:sel:more"), mark = com.metrowin.metrogram.ui.Mark.Down, onClick = onMore)
    }
}

/** The chats of the list to send a message to: as many as wanted, and "without the author" for a copy that does not say where it comes from. */
@Composable
internal fun ForwardDialog(store: TgStore, onSend: (List<Long>, Boolean, Boolean, Map<Long, Long>) -> Unit, onClose: () -> Unit) {
    var topics by remember { mutableStateOf(mapOf<Long, Long>()) }
    val rows by store.main.collectAsState()
    var picked by remember { mutableStateOf(listOf<Long>()) }
    var copy by remember { mutableStateOf(false) }
    var noCaption by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(listOf<TgChatRow>()) }
    LaunchedEffect(query) { if (query.isNotBlank()) delay(300); found = store.forwardTargets(query) }
    DialogFrame(onClose, title = stringResource(R.string.tg_forward_title)) {
        MetroTextField(query, { query = it.take(64) }, stringResource(R.string.tg_search), Modifier.padding(bottom = 8.dp).testTag("tg:fwd:search"), action = ImeAction.Search)
        LazyColumn(Modifier.heightIn(max = 300.dp).testTag("tg:fwd")) {
            itemsIndexed(if (query.isBlank()) rows else found, key = { _, r -> r.id }) { _, r ->
                Row(Modifier.fillMaxWidth().metroPress(onClick = { picked = if (r.id in picked) picked - r.id else picked + r.id }).padding(vertical = 8.dp).testTag("tg:fwd:chat"), verticalAlignment = Alignment.CenterVertically) {
                    TgAvatar(r.title, 36.dp, face = r.face)
                    Box(Modifier.size(10.dp))
                    MetroText(r.title, Modifier.weight(1f), size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                    if (r.id in picked) MetroText("✓", size = 20.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.testTag("tg:fwd:mark"))
                }
            }
        }
        picked.forEach { id -> TopicPick(id, store, topics[id]) { topics = topics + (id to it) } }
        CheckLine(stringResource(R.string.tg_g_noauthor), copy, Modifier.padding(top = 8.dp).testTag("tg:fwd:copy")) { copy = !copy }
        CheckLine(stringResource(R.string.tg_l11_nocaption), noCaption, Modifier.padding(top = 4.dp).testTag("tg:fwd:nocaption")) { noCaption = !noCaption }
        MetroButton(stringResource(R.string.tg_g_send_n, picked.size), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:fwd:send"), ButtonRole.Primary) { if (picked.isNotEmpty()) onSend(picked, copy, noCaption, topics) }
    }
}

/**
 * A sponsored message of a channel (the terms of the API of Telegram): it says "sponsored", it is told to Telegram as viewed when it is on the screen (once),
 * and only a touch followed by the "open" that confirms the address counts as a click. "Why am I seeing this" shows what the sponsor and Telegram say about it, and
 * the message can be reported, with the reasons the API offers. Nothing here hides, filters or shrinks it.
 */
@Composable
internal fun SponsoredCard(ad: TgSponsored, store: TgStore, onAd: (TgSponsored, Boolean) -> Unit) {
    val colors = LocalMetroColors.current
    LaunchedEffect(ad.id) { store.sponsoredShown(ad.id) }
    val url = safeUrl(ad.url)
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).panel(controlShape(radius = 20.dp)).padding(12.dp).testTag("tg:sponsored"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MetroText(stringResource(R.string.tg_g_sponsored).uppercase(currentLocale()), Modifier.weight(1f).testTag("tg:sponsored:label"), size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            MetroText(stringResource(R.string.tg_g_why), Modifier.metroPress(onClick = { onAd(ad, true) }).padding(4.dp).testTag("tg:sponsored:why"), size = 12.sp, weight = FontWeight.SemiBold, color = colors.subtle, maxLines = 1)
        }
        Column(Modifier.then(if (url != null) Modifier.metroPress(onClick = { onAd(ad, false) }) else Modifier).testTag("tg:sponsored:body")) {
            if (ad.title.isNotBlank()) MetroText(ad.title, size = 18.sp, weight = FontWeight.SemiBold)
            if (ad.text.isNotBlank()) MetroText(ad.text, size = 16.sp, weight = FontWeight.Normal)
            if (ad.button.isNotBlank() && url != null) MetroText(ad.button, Modifier.padding(top = 4.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
        }
    }
}

/** The two questions of a sponsored message, out of the list (a dialog inside a lazy list gets no height): the address before it is opened, and "why am I seeing this". [why] false is the address. */
@Composable
internal fun SponsoredDialog(ad: TgSponsored, why: Boolean, store: TgStore, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reasons by remember { mutableStateOf<TdApi.ReportSponsoredResult?>(null) }
    var answer by remember { mutableStateOf<Int?>(null) }
    val url = safeUrl(ad.url)
    if (!why && url != null) {
        DialogFrame(onClose, title = stringResource(R.string.tg_link_title)) {
            MetroText(url, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.padding(bottom = 12.dp).testTag("tg:sponsored:url"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_link_open), Modifier.weight(1f).testTag("tg:sponsored:open"), ButtonRole.Primary) {
                    onClose()
                    store.sponsoredClicked(ad.id)
                    openLink(context, url)
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:sponsored:no")) { onClose() }
            }
        }
    }
    if (why) {
        DialogFrame(onClose, title = stringResource(R.string.tg_g_why)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageNote(stringResource(R.string.tg_g_why_text))
                if (ad.sponsor.isNotBlank()) MetroText(ad.sponsor, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:sponsored:sponsor"))
                if (ad.why.isNotBlank()) MetroText(ad.why, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:sponsored:info"))
                answer?.let { PageNote(stringResource(it)) }
                val r = reasons
                if (r is TdApi.ReportSponsoredResultOptionRequired) {
                    MetroText(r.title.orEmpty(), size = 14.sp, weight = FontWeight.SemiBold)
                    r.options.orEmpty().filterNotNull().forEach { o ->
                        MetroButton(o.text.orEmpty(), Modifier.fillMaxWidth().testTag("tg:sponsored:reason")) {
                            scope.launch {
                                val x = store.sponsoredReport(ad.id, o.id)
                                reasons = null
                                if (x is TdApi.ReportSponsoredResultOk || x is TdApi.ReportSponsoredResultAdsHidden) { onClose() } else answer = R.string.tg_g_report_failed
                            }
                        }
                    }
                } else if (ad.canReport) MetroButton(stringResource(R.string.tg_g_report), Modifier.fillMaxWidth().testTag("tg:sponsored:report")) {
                    scope.launch {
                        val x = store.sponsoredReasons(ad.id)
                        when (x) {
                            is TdApi.ReportSponsoredResultOptionRequired -> reasons = x
                            is TdApi.ReportSponsoredResultOk, is TdApi.ReportSponsoredResultAdsHidden -> { onClose() }
                            is TdApi.ReportSponsoredResultPremiumRequired -> answer = R.string.tg_g_report_premium
                            else -> answer = R.string.tg_g_report_failed
                        }
                    }
                }
            }
        }
    }
}
