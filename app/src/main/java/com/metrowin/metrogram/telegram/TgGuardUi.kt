package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.heading
import android.os.Build
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.Toggle
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalResources
import com.metrowin.metrogram.ui.currentLocale

/** The chat on the screen (0 outside a conversation): the privacy screen keeps which messages were uncovered by chat. */
internal val LocalTgChatId = compositionLocalOf { 0L }

/** What a page does when a file is tapped: asks first when the file looks dangerous. Null where no question can be shown, the file then opens as before. */
internal val LocalTgFileGuard = compositionLocalOf<((TgMedia.Doc, () -> Unit) -> Unit)?> { null }

/** The privacy screen (idea 69): the content is blurred (Android 12 and later) or not drawn at all (before), and a screen reader hears that it is hidden. */
@Composable
internal fun Modifier.covered(on: Boolean, label: String = stringResource(R.string.tg_l8_priv_hidden)): Modifier {
    if (!on) return this
    val hide = if (Build.VERSION.SDK_INT >= 31) Modifier.blur(14.dp) else Modifier.drawWithContent { }
    return this.then(hide).testTag("tg:covered").clearAndSetSemantics { contentDescription = label }
}

// ---- the page

@Composable
internal fun TgGuardPage(s: TgSession, onRequests: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val data by s.store.box.data.collectAsState()
    var newParam by remember { mutableStateOf("") }
    var badParam by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf<Int?>(null) }
    AccountPage(R.string.tg_l8_title, "tg:guard") {
        PageNote(stringResource(R.string.tg_l8_intro))

        Heading(stringResource(R.string.tg_l8_priv_h))
        Switch(stringResource(R.string.tg_l8_priv), TgSafe.privacy, "tg:guard:priv") { TgSafe.choosePrivacy(context, it); TgCover.hideAll() }
        PageNote(stringResource(R.string.tg_l8_priv_note))

        Heading(stringResource(R.string.tg_l8_link_h))
        Switch(stringResource(R.string.tg_l8_link_clean), TgSafe.cleanLinks, "tg:guard:clean") { TgSafe.chooseCleanLinks(context, it) }
        PageNote(stringResource(R.string.tg_l8_link_note))
        TgSafe.trackers.forEach { name ->
            Row(Modifier.fillMaxWidth().testTag("tg:guard:param"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MetroText(name, Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal)
                MetroButton("✕", Modifier.testTag("tg:guard:param:remove").semantics { contentDescription = resources.getString(R.string.tg_l8_link_remove, name) }) { TgSafe.removeTracker(context, name) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MetroTextField(newParam, { newParam = it.take(40); badParam = false }, stringResource(R.string.tg_l8_link_add_hint), Modifier.weight(1f).testTag("tg:guard:param:new"), plain = true)
            MetroButton(stringResource(R.string.tg_l8_link_add), Modifier.testTag("tg:guard:param:add")) { if (TgSafe.addTracker(context, newParam)) newParam = "" else badParam = true }
        }
        if (badParam) ErrorText(stringResource(R.string.tg_sec_invalid), "tg:guard:param:bad")
        MetroButton(stringResource(R.string.tg_l8_link_reset), Modifier.fillMaxWidth().testTag("tg:guard:param:reset")) { TgSafe.resetTrackers(context) }

        Heading(stringResource(R.string.tg_l8_file_h))
        Switch(stringResource(R.string.tg_l8_file_warn), TgSafe.fileWarn, "tg:guard:file") { TgSafe.chooseFileWarn(context, it) }
        PageNote(stringResource(R.string.tg_l8_file_note))

        Heading(stringResource(R.string.tg_f1_ghost_h))
        Switch(stringResource(R.string.tg_f1_ghost), TgSafe.ghost, "tg:guard:ghost") { TgSafe.chooseGhost(context, it) }
        PageNote(stringResource(R.string.tg_f1_ghost_note))

        Heading(stringResource(R.string.tg_l8_scam_h))
        Switch(stringResource(R.string.tg_l8_scam), TgSafe.scamAlarm, "tg:guard:scam") { TgSafe.chooseScamAlarm(context, it) }
        PageNote(stringResource(R.string.tg_l8_scam_note))

        Heading(stringResource(R.string.tg_l8_req_h))
        Switch(stringResource(R.string.tg_l8_req_switch), TgSafe.requests, "tg:guard:req") { TgSafe.chooseRequests(context, it) }
        PageNote(stringResource(R.string.tg_l8_req_note))
        if (TgSafe.requests) MetroButton(stringResource(R.string.tg_l8_req_h), Modifier.fillMaxWidth().testTag("tg:guard:req:open"), onClick = onRequests)

        Heading(stringResource(R.string.tg_l8_sens_h))
        Switch(stringResource(R.string.tg_l8_sens), TgSafe.sensitive, "tg:guard:sens") { TgSafe.chooseSensitive(context, it) }
        PageNote(stringResource(R.string.tg_l8_sens_note))

        Heading(stringResource(R.string.tg_l8_clip_h))
        PageNote(stringResource(R.string.tg_l8_clip))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TgSafe.CLIP_CHOICES.forEach { sec ->
                Toggle(if (sec == 0) stringResource(R.string.tg_l8_clip_off) else stringResource(R.string.tg_l8_clip_s, sec), TgSafe.clipSeconds == sec, "tg:guard:clip:$sec", Modifier.weight(1f)) { TgSafe.chooseClip(context, sec) }
            }
        }
        PageNote(stringResource(R.string.tg_l8_clip_note))

        Heading(stringResource(R.string.tg_l8_forget_h))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TgSpace.FORGET_DAYS.forEach { d ->
                val label = when (d) { 0 -> stringResource(R.string.tg_l8_forget_off); 1 -> stringResource(R.string.tg_l8_forget_day); else -> stringResource(R.string.tg_l8_forget_days, d) }
                Toggle(label, data.spaceDays == d, "tg:guard:forget:$d", Modifier.weight(1f)) { s.store.box.setSpace(d, data.keepFavorites) }
            }
        }
        Switch(stringResource(R.string.tg_l8_forget_keep), data.keepFavorites, "tg:guard:forget:keep") { s.store.box.setSpace(data.spaceDays, it) }
        MetroButton(stringResource(R.string.tg_l8_forget_now), Modifier.fillMaxWidth().testTag("tg:guard:forget:now")) {
            scope.launch {
                val failed = s.account.cleanOlderThan(0, if (data.keepFavorites) data.favorites else emptySet()) != null
                if (!failed) TgForget.cleanCache(context.cacheDir, 0, System.currentTimeMillis())
                forgot = if (failed) R.string.tg_l8_forget_failed else R.string.tg_l8_forget_done
            }
        }
        forgot?.let { PageNote(stringResource(it), Modifier.testTag("tg:guard:forget:status")) }
        PageNote(stringResource(R.string.tg_l8_forget_note))

        Heading(stringResource(R.string.tg_l8_panic_h))
        Switch(stringResource(R.string.tg_l8_panic), TgSafe.panic, "tg:guard:panic") { TgSafe.choosePanic(context, it) }
        Switch(stringResource(R.string.tg_l8_panic_confirm), TgSafe.panicConfirm, "tg:guard:panic:confirm") { TgSafe.choosePanicConfirm(context, it) }
        PageNote(stringResource(R.string.tg_l8_panic_note))
        MetroButton(stringResource(R.string.tg_l8_panic_now), Modifier.fillMaxWidth().testTag("tg:guard:panic:now"), ButtonRole.Danger) { TgPanic.trigger(context, force = true) }
    }
}

// ---- the panic question, over every page and over the lock

@Composable
fun TgPanicHost() {
    val context = LocalContext.current
    val asking by TgPanic.asking.collectAsState()
    if (!asking) return
    DialogFrame(TgPanic::cancel, title = stringResource(R.string.tg_l8_panic_title), modifier = Modifier.testTag("tg:panic")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageNote(stringResource(R.string.tg_l8_panic_ask))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_l8_panic_yes), Modifier.weight(1f).testTag("tg:panic:yes"), ButtonRole.Danger) { TgPanic.wipe(context) }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:panic:no"), onClick = TgPanic::cancel)
            }
        }
    }
}

// ---- links (71)

private fun warnText(w: TgLinkWarn): Int = when (w) {
    TgLinkWarn.Shortener -> R.string.tg_l8_w_short
    TgLinkWarn.Punycode -> R.string.tg_l8_w_puny
    TgLinkWarn.Userinfo -> R.string.tg_l8_w_user
    TgLinkWarn.IpAddress -> R.string.tg_l8_w_ip
    TgLinkWarn.NotSecure -> R.string.tg_l8_w_http
    TgLinkWarn.Lookalike -> R.string.tg_l8_w_look
}

/** The question before an address opens: the real site, the address without its tracking, what is odd about it, and a way to open the address as it was. */
@Composable
internal fun LinkAsk(url: String, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val info = remember(url, TgSafe.trackers, TgSafe.cleanLinks) { TgLinkClean.inspect(url, TgSafe.trackers, TgSafe.cleanLinks) }
    DialogFrame(onClose, title = stringResource(R.string.tg_link_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (info.host.isNotEmpty()) MetroText(stringResource(R.string.tg_l8_real_site, info.host), size = 18.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.testTag("tg:link:host"))
            // The whole address, as it will open: the text that was tapped may say something else.
            MetroText(info.url, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:link:url"))
            if (info.removed.isNotEmpty()) PageNote(stringResource(R.string.tg_l8_removed, info.removed.joinToString(", ")), Modifier.testTag("tg:link:removed"))
            info.warnings.forEach { w -> ErrorText(if (w == TgLinkWarn.Lookalike) stringResource(warnText(w), info.imitates.orEmpty()) else stringResource(warnText(w)), "tg:link:warn:${w.name}") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_link_open), Modifier.weight(1f).testTag("tg:link:ok"), ButtonRole.Primary) { onOpen(info.url) }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:link:no"), onClick = onClose)
            }
            if (info.removed.isNotEmpty()) MetroButton(stringResource(R.string.tg_l8_open_orig), Modifier.fillMaxWidth().testTag("tg:link:orig")) { onOpen(url) }
        }
    }
}

// ---- files (73)

private fun fileText(r: TgFileRisk): Int = when (r) {
    TgFileRisk.Apk -> R.string.tg_l8_f_apk
    TgFileRisk.Executable -> R.string.tg_l8_f_exec
    TgFileRisk.DoubleExtension -> R.string.tg_l8_f_double
    TgFileRisk.Disguised -> R.string.tg_l8_f_disg
    TgFileRisk.Mismatch -> R.string.tg_l8_f_mism
}

@Composable
internal fun FileAsk(name: String, risks: List<TgFileRisk>, onOpen: () -> Unit, onClose: () -> Unit) {
    DialogFrame(onClose, title = stringResource(R.string.tg_l8_file_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(name, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.testTag("tg:file:name"))
            risks.forEach { ErrorText(stringResource(fileText(it)), "tg:file:risk:${it.name}") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_l8_file_no), Modifier.weight(1f).testTag("tg:file:no"), ButtonRole.Primary, onClick = onClose)
                MetroButton(stringResource(R.string.tg_l8_file_open), Modifier.weight(1f).testTag("tg:file:open"), onClick = onOpen)
            }
        }
    }
}

// ---- scams (74)

internal fun scamText(r: TgScamReason): Int = when (r) {
    TgScamReason.Imitates -> R.string.tg_l8_sc_imitates
    TgScamReason.OfficialName -> R.string.tg_l8_sc_official
    TgScamReason.BankLink -> R.string.tg_l8_sc_bank
    TgScamReason.LinkMismatch -> R.string.tg_l8_sc_mismatch
    TgScamReason.Phrases -> R.string.tg_l8_sc_phrases
}

/** The line under a message that may be a fraud. */
@Composable
internal fun ScamLine(reasons: List<TgScamReason>, color: androidx.compose.ui.graphics.Color) {
    val names = reasons.map { stringResource(scamText(it)) }
    MetroText("⚠ " + stringResource(R.string.tg_l8_scam_line, names.joinToString(", ")), Modifier.padding(top = 4.dp).testTag("tg:scam"), size = 13.sp, weight = FontWeight.SemiBold, color = color)
}

// ---- sensitive data (77)

@Composable
internal fun SensitiveAsk(kinds: Set<TgSensitive>, onSend: () -> Unit, onClose: () -> Unit) {
    val names = kinds.map {
        stringResource(when (it) { TgSensitive.Iban -> R.string.tg_l8_sens_iban; TgSensitive.Card -> R.string.tg_l8_sens_card; TgSensitive.Password -> R.string.tg_l8_sens_pw })
    }
    val what = names.joinToString(", ")
    DialogFrame(onClose, title = stringResource(R.string.tg_l8_sens_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MetroText(stringResource(R.string.tg_l8_sens_ask, what), size = 15.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:sens:text"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_l8_sens_edit), Modifier.weight(1f).testTag("tg:sens:no"), ButtonRole.Primary, onClick = onClose)
                MetroButton(stringResource(R.string.tg_l8_sens_send), Modifier.weight(1f).testTag("tg:sens:yes"), onClick = onSend)
            }
        }
    }
}

// ---- the preview of a chat (70)

@Composable
internal fun PeekDialog(chatId: Long, title: String, store: TgStore, onOpen: () -> Unit, onClose: () -> Unit) {
    val messages by produceState<List<TgBubble>?>(null, chatId) { value = store.peek(chatId) }
    var shown by remember { mutableStateOf(setOf<Long>()) }
    DialogFrame(onClose, title = title) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).testTag("tg:peek"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_l8_peek_note), Modifier.testTag("tg:peek:note"))
            val list = messages
            if (list != null && list.isEmpty()) PageNote(stringResource(R.string.tg_l8_peek_empty), Modifier.testTag("tg:peek:empty"))
            list?.forEach { b ->
                val hidden = TgSafe.privacy && b.id !in shown
                MetroText(
                    (if (b.outgoing) "→ " else "") + lineOf(b.kind, b.text), Modifier.fillMaxWidth().testTag("tg:peek:line").metroPress(onClick = { shown = shown + b.id }).covered(hidden),
                    size = 15.sp, weight = FontWeight.Normal, maxLines = 4,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_l8_peek_open), Modifier.weight(1f).testTag("tg:peek:open"), ButtonRole.Primary, onClick = onOpen)
                MetroButton(stringResource(R.string.tg_l8_peek_close), Modifier.weight(1f).testTag("tg:peek:close"), onClick = onClose)
            }
        }
    }
}

// ---- message requests (76)

@Composable
internal fun TgRequestsPage(s: TgSession, onOpen: (Long) -> Unit) {
    val rows by s.store.main.collectAsState()
    val scope = rememberCoroutineScope()
    val requests = rows.filter { it.request != 0L }
    var peeking by remember { mutableStateOf<TgChatRow?>(null) }
    var dropping by remember { mutableStateOf<TgChatRow?>(null) }
    AccountPage(R.string.tg_l8_req_h, "tg:req") {
        if (requests.isEmpty()) PageNote(stringResource(R.string.tg_l8_req_empty), Modifier.testTag("tg:req:empty"))
        requests.forEach { r ->
            Column(Modifier.fillMaxWidth().testTag("tg:req:row"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().metroPress(onClick = { onOpen(r.id) }), verticalAlignment = Alignment.CenterVertically) {
                    TgAvatar(r.title, 40.dp, face = r.face)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        MetroText(r.title, size = 20.sp, weight = FontWeight.Light, maxLines = 1)
                        MetroText(lineOf(r.preview.kind, r.preview.text), Modifier.covered(TgSafe.privacy), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetroButton(stringResource(R.string.tg_l8_req_accept), Modifier.weight(1f).testTag("tg:req:accept")) { s.store.acceptRequest(r.request) }
                    MetroButton(stringResource(R.string.tg_l8_req_peek), Modifier.weight(1f).testTag("tg:req:peek")) { peeking = r }
                    MetroButton(stringResource(R.string.tg_l8_req_block), Modifier.weight(1f).testTag("tg:req:block"), ButtonRole.Danger) { scope.launch { s.info.block(r.request, true) } }
                }
                MetroButton(stringResource(R.string.tg_l25_drop), Modifier.fillMaxWidth().testTag("tg:req:drop"), ButtonRole.Danger) { dropping = r }
            }
        }
    }
    dropping?.let { r -> ConfirmDialog(r.title, stringResource(R.string.tg_l25_drop_text, r.title), stringResource(R.string.tg_l25_drop), "tg:req:drop:ask", { dropping = null; scope.launch { s.info.deleteAndBlock(r.id, r.request) } }, { dropping = null }) }
    peeking?.let { r -> PeekDialog(r.id, r.title, s.store, onOpen = { peeking = null; onOpen(r.id) }, onClose = { peeking = null }) }
}

// ---- the card of risk (75)

@Composable
internal fun RiskCard(risk: TgRisk) {
    val context = LocalContext.current
    val now = System.currentTimeMillis() / 1000
    val level = risk.level(now)
    fun day(seconds: Int) = DateUtils.formatDateTime(context, seconds * 1000L, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)
    val locale = currentLocale()
    Column(Modifier.fillMaxWidth().testTag("tg:risk"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MetroText(stringResource(R.string.tg_l8_risk_title), modifier = Modifier.semantics { heading() }, size = 18.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
        MetroText(
            stringResource(when (level) { TgRiskLevel.Low -> R.string.tg_l8_risk_low; TgRiskLevel.Medium -> R.string.tg_l8_risk_med; TgRiskLevel.High -> R.string.tg_l8_risk_high }),
            Modifier.testTag("tg:risk:level"), size = 24.sp, weight = FontWeight.Light, color = if (level == TgRiskLevel.High) Danger else LocalMetroColors.current.foreground,
        )
        val facts = buildList {
            if (risk.scam) add(stringResource(R.string.tg_l8_risk_scam))
            if (risk.fake) add(stringResource(R.string.tg_l8_risk_fake))
            if (risk.restricted) add(stringResource(R.string.tg_l8_risk_restricted))
            add(if (risk.regYear > 0) stringResource(R.string.tg_l8_risk_since, YearMonth.of(risk.regYear, risk.regMonth.coerceIn(1, 12)).format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))) else stringResource(R.string.tg_l8_risk_since_none))
            add(stringResource(R.string.tg_l8_risk_common, risk.inCommon))
            if (risk.country.isNotBlank()) add(stringResource(R.string.tg_l8_risk_country, runCatching { Locale.Builder().setRegion(risk.country).build().getDisplayCountry(locale) }.getOrDefault("").ifBlank { risk.country }))
            if (risk.firstMessage > 0) add(stringResource(R.string.tg_l8_risk_first, day(risk.firstMessage)))
            if (risk.nameChanged > 0) add(stringResource(R.string.tg_l8_risk_name, day(risk.nameChanged)))
            if (risk.photoChanged > 0) add(stringResource(R.string.tg_l8_risk_photo, day(risk.photoChanged)))
            if (risk.canReport) add(stringResource(R.string.tg_l8_risk_report))
        }
        facts.forEach { MetroText("· $it", Modifier.testTag("tg:risk:fact"), size = 14.sp, weight = FontWeight.Normal) }
        PageNote(stringResource(R.string.tg_l8_risk_note))
    }
}

/** A toast that names the time a copied code stays in the clipboard (nothing when the choice is off or the text is no code). */
internal fun codeCopied(context: android.content.Context, text: String) {
    if (TgSafe.clipSeconds > 0 && TgCodeText.isCode(text)) Toast.makeText(context, context.resources.getQuantityString(R.plurals.tg_l8_clip_toast, TgSafe.clipSeconds, TgSafe.clipSeconds), Toast.LENGTH_SHORT).show()
}
