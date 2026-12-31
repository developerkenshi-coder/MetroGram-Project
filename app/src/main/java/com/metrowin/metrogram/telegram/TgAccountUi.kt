package com.metrowin.metrogram.telegram

import androidx.compose.ui.Alignment
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.featherRow
import com.metrowin.metrogram.ui.scrollIndicator
import com.metrowin.metrogram.ui.PageTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.Choice
import com.metrowin.metrogram.notify.Toggle
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.whenText
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import com.metrowin.metrogram.ui.currentLocale

/** The title and the column of an account page, in the manner of the page of the notifications. */
@Composable
internal fun AccountPage(title: Int, tag: String, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().scrollIndicator(scroll).verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageTitle(stringResource(title), Modifier.testTag("$tag:title"))
        // The title is there first, what is under it a moment after.
        Column(Modifier.fillMaxWidth().featherRow(2), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** A thing asked of TDLib once and again after a change: [reply] is null while it comes. */
private class Load<T>(private val scope: CoroutineScope, private val fetch: suspend () -> TgAnswer<T>) {
    var reply by mutableStateOf<TgAnswer<T>?>(null)
    fun reload() { scope.launch { reply = fetch() } }
}

@Composable
private fun <T> rememberLoad(fetch: suspend () -> TgAnswer<T>): Load<T> {
    val scope = rememberCoroutineScope()
    return remember { Load(scope, fetch).also { it.reload() } }
}

@Composable
private fun Failure(e: TgError?, tag: String) { errorText(e)?.let { ErrorText(it, tag) } }

/** "Are you sure?": the title, the words, and a red button that does it. */
@Composable
private fun Confirm(title: Int, text: Int, yes: Int, tag: String, onNo: () -> Unit, onYes: () -> Unit) {
    DialogFrame(onNo, title = stringResource(title), modifier = Modifier.testTag(tag)) {
        PageNote(stringResource(text))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetroButton(stringResource(yes), Modifier.weight(1f).testTag("$tag:yes"), ButtonRole.Danger, onClick = onYes)
            MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("$tag:no"), onClick = onNo)
        }
    }
}

// ---- sessions

@Composable
fun TgSessionsPage(s: TgSession, onLink: () -> Unit = {}, onCodes: (Long) -> Unit = {}) {
    val load = rememberLoad { s.account.sessions() }
    val sites = rememberLoad { s.account.sites() }
    val idle = rememberLoad { s.account.sessionTtl().let { TgAnswer(it, if (it == null) TgError.Other else null) } }
    var askSites by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    fun run(f: suspend () -> TgError?) { scope.launch { error = f(); load.reload() } }
    AccountPage(R.string.tg_sec_sessions, "tg:ses") {
        PageNote(stringResource(R.string.tg_acc_ses_note))
        MetroButton(stringResource(R.string.tg_lk_open), Modifier.fillMaxWidth().testTag("tg:ses:link"), onClick = onLink)
        MetroButton(stringResource(R.string.tg_l13_codes), Modifier.fillMaxWidth().testTag("tg:ses:codes")) { onCodes(TgScam.SERVICE_ID) }
        Failure(load.reply?.error ?: error, "tg:ses:error")
        val rows = load.reply?.value.orEmpty()
        rows.sortedByDescending { it.current }.forEach { r ->
            Column(Modifier.fillMaxWidth().testTag("tg:ses:row:${r.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MetroText(r.app.ifBlank { stringResource(R.string.tg_acc_ses_unknown) }, size = 20.sp, maxLines = 1)
                PageNote(listOf(r.device, r.place).filter { it.isNotBlank() }.joinToString(" · "))
                PageNote(if (r.current) stringResource(R.string.tg_acc_ses_this) else whenText(r.lastActive * 1000L))
                if (r.unconfirmed) {
                    PageNote(stringResource(R.string.tg_acc_ses_unconfirmed), Modifier.testTag("tg:ses:unconfirmed"))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetroButton(stringResource(R.string.tg_acc_ses_me), Modifier.testTag("tg:ses:confirm:${r.id}")) { run { s.account.confirm(r.id) } }
                        MetroButton(stringResource(R.string.tg_acc_ses_notme), Modifier.testTag("tg:ses:reject:${r.id}"), ButtonRole.Danger) { run { s.account.terminate(r.id) } }
                    }
                } else {
                    Toggle(stringResource(R.string.tg_l13_ses_secret), r.secret, "tg:ses:secret:${r.id}", Modifier.fillMaxWidth()) { run { s.account.setSessionSecret(r.id, !r.secret) } }
                    Toggle(stringResource(R.string.tg_l13_ses_calls), r.calls, "tg:ses:calls:${r.id}", Modifier.fillMaxWidth()) { run { s.account.setSessionCalls(r.id, !r.calls) } }
                }
                if (!r.unconfirmed && !r.current) MetroButton(stringResource(R.string.tg_acc_ses_end), Modifier.padding(top = 4.dp).testTag("tg:ses:end:${r.id}")) { ask = r.id }
            }
        }
        if (rows.any { !it.current }) MetroButton(stringResource(R.string.tg_acc_ses_endall), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:ses:endall"), ButtonRole.Danger) { ask = 0 }
        // Devices that nobody uses are ended by Telegram after this many days.
        PageNote(stringResource(R.string.tg_l13_idle), Modifier.padding(top = 8.dp))
        Choice(listOf(7 to R.string.tg_l13_idle_7, 30 to R.string.tg_l13_idle_30, 90 to R.string.tg_l13_idle_90, 180 to R.string.tg_l13_idle_180), idle.reply?.value, "tg:ses:idle") { d ->
            scope.launch { error = s.account.setSessionTtl(d); idle.reload() }
        }
        // The sites where the account logged in with Telegram.
        val siteRows = sites.reply?.value.orEmpty()
        if (siteRows.isNotEmpty()) {
            PageNote(stringResource(R.string.tg_l13_sites), Modifier.padding(top = 8.dp))
            siteRows.forEach { w ->
                Column(Modifier.fillMaxWidth().testTag("tg:site:${w.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MetroText(w.domain, size = 20.sp, maxLines = 1)
                    PageNote(listOf(w.how, w.place, whenText(w.lastActive * 1000L)).filter { it.isNotBlank() }.joinToString(" · "))
                    MetroButton(stringResource(R.string.tg_l13_site_out), Modifier.padding(top = 4.dp).testTag("tg:site:out:${w.id}")) { scope.launch { error = s.account.disconnectSite(w.id); sites.reload() } }
                }
            }
            MetroButton(stringResource(R.string.tg_l13_site_outall), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:site:outall"), ButtonRole.Danger) { askSites = true }
        }
    }
    if (askSites) Confirm(R.string.tg_l13_site_outall, R.string.tg_l13_site_outall_text, R.string.tg_l13_site_out, "tg:site:confirm", { askSites = false }) { askSites = false; scope.launch { error = s.account.disconnectAllSites(); sites.reload() } }
    ask?.let { id ->
        Confirm(
            R.string.tg_acc_ses_end_title, if (id == 0L) R.string.tg_acc_ses_endall_text else R.string.tg_acc_ses_end_text, R.string.tg_acc_ses_end, "tg:ses:confirmend", { ask = null },
        ) { ask = null; run { if (id == 0L) s.account.terminateOthers() else s.account.terminate(id) } }
    }
}

// ---- two steps

@Composable
fun TgTwoStepPage(s: TgSession) {
    val load = rememberLoad { s.account.password() }
    var form by remember { mutableStateOf<String?>(null) }
    val state = load.reply?.value
    AccountPage(R.string.tg_sec_twostep, "tg:two") {
        PageNote(stringResource(R.string.tg_acc_two_note))
        Failure(load.reply?.error, "tg:two:error")
        if (state != null) {
            if (state.hasPassword) {
                PageNote(stringResource(R.string.tg_acc_two_on) + if (state.passwordHint.isNotBlank()) "\n" + stringResource(R.string.tg_password_tip, state.passwordHint) else "", Modifier.testTag("tg:two:on"))
                if (state.recoveryEmailAddressCodeInfo != null) {
                    PageNote(stringResource(R.string.tg_acc_two_pending, state.recoveryEmailAddressCodeInfo.emailAddressPattern), Modifier.testTag("tg:two:pending"))
                    MetroButton(stringResource(R.string.tg_acc_two_code), Modifier.fillMaxWidth().testTag("tg:two:code")) { form = "code" }
                } else if (state.hasRecoveryEmailAddress) PageNote(stringResource(R.string.tg_acc_two_email_set))
                MetroButton(stringResource(R.string.tg_acc_two_change), Modifier.fillMaxWidth().testTag("tg:two:change")) { form = "change" }
                MetroButton(stringResource(R.string.tg_acc_two_remove), Modifier.fillMaxWidth().testTag("tg:two:remove"), ButtonRole.Danger) { form = "remove" }
            } else {
                PageNote(stringResource(R.string.tg_acc_two_off), Modifier.testTag("tg:two:off"))
                MetroButton(stringResource(R.string.tg_acc_two_set), Modifier.fillMaxWidth().testTag("tg:two:set"), ButtonRole.Primary) { form = "set" }
            }
            PasswordExtras(s, state) { load.reload() }
        }
    }
    form?.let { mode -> TwoStepForm(mode, s, state, onDone = { ok -> form = null; if (ok) load.reload() }) }
}

@Composable
private fun TwoStepForm(mode: String, s: TgSession, state: TdApi.PasswordState?, onDone: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<TgError?>(null) }
    var mismatch by remember { mutableStateOf(false) }
    val needsOld = mode == "change" || mode == "remove"
    val needsNew = mode == "set" || mode == "change"
    fun go() {
        mismatch = needsNew && (new.isEmpty() || new != again)
        if (mismatch) return
        scope.launch {
            val r = if (mode == "code") s.account.confirmEmail(code) else s.account.setPassword(old, if (needsNew) new else "", if (needsNew) hint else "", if (needsNew) email else "")
            if (r.ok) onDone(true) else error = r.error
        }
    }
    DialogFrame({ onDone(false) }, title = stringResource(when (mode) { "set" -> R.string.tg_acc_two_set; "change" -> R.string.tg_acc_two_change; "remove" -> R.string.tg_acc_two_remove; else -> R.string.tg_acc_two_code }), modifier = Modifier.testTag("tg:two:form")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mode == "remove") PageNote(stringResource(R.string.tg_acc_two_remove_text))
            if (mode == "code") MetroTextField(code, { code = it.filter(Char::isDigit).take(12); error = null }, stringResource(R.string.tg_code_hint), Modifier.testTag("tg:two:f:code"), keyboardType = KeyboardType.Number, onSearch = ::go)
            if (needsOld) MetroTextField(old, { old = it.take(256); error = null }, stringResource(R.string.tg_acc_two_old), Modifier.testTag("tg:two:f:old"), password = true)
            if (needsNew) {
                MetroTextField(new, { new = it.take(256); mismatch = false }, stringResource(R.string.tg_acc_two_new), Modifier.testTag("tg:two:f:new"), password = true)
                MetroTextField(again, { again = it.take(256); mismatch = false }, stringResource(R.string.tg_acc_two_again), Modifier.testTag("tg:two:f:again"), password = true)
                MetroTextField(hint, { hint = it.take(64) }, stringResource(R.string.tg_acc_two_hint), Modifier.testTag("tg:two:f:hint"), capital = KeyboardCapitalization.Sentences)
                MetroTextField(email, { email = it.take(128) }, stringResource(R.string.tg_acc_two_email), Modifier.testTag("tg:two:f:email"), plain = true, keyboardType = KeyboardType.Email, onSearch = ::go)
                PageNote(stringResource(R.string.tg_acc_two_email_note))
            }
            if (mismatch) ErrorText(stringResource(R.string.tg_sec_mismatch), "tg:two:f:mismatch")
            Failure(error, "tg:two:f:error")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(if (mode == "remove") R.string.tg_acc_two_remove else R.string.tg_sec_save), Modifier.weight(1f).testTag("tg:two:f:go"), if (mode == "remove") ButtonRole.Danger else ButtonRole.Primary, onClick = ::go)
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:two:f:cancel")) { onDone(false) }
            }
        }
    }
}

// ---- privacy and an idle account

@Composable
fun TgPrivacyPage(s: TgSession) {
    val scope = rememberCoroutineScope()
    val ttl = rememberLoad { s.account.ttlDays().let { TgAnswer(it, if (it == null) TgError.Other else null) } }
    var error by remember { mutableStateOf<TgError?>(null) }
    var resetAsk by remember { mutableStateOf(false) }
    var delStep by remember { mutableStateOf(0) }
    var exceptionsOf by remember { mutableStateOf<TgPrivacy?>(null) }
    var phoneOpen by remember { mutableStateOf(false) }
    exceptionsOf?.let { PrivacyExceptionsDialog(it, s) { exceptionsOf = null } }
    if (phoneOpen) ChangePhoneDialog(s) { phoneOpen = false }
    AccountPage(R.string.tg_sec_privacy, "tg:pri") {
        SuggestionsBlock(s)
        PageNote(stringResource(R.string.tg_acc_pri_note))
        Failure(error, "tg:pri:error")
        TgPrivacy.entries.forEach { k ->
            val load = rememberLoad { s.account.privacy(k) }
            PageNote(stringResource(when (k) { TgPrivacy.LastSeen -> R.string.tg_acc_pri_seen; TgPrivacy.Phone -> R.string.tg_acc_pri_phone; TgPrivacy.Photo -> R.string.tg_acc_pri_photo; TgPrivacy.Invites -> R.string.tg_acc_pri_invites; TgPrivacy.Birthdate -> R.string.tg_l13_pri_birth; TgPrivacy.Bio -> R.string.tg_l13_pri_bio; TgPrivacy.ForwardLink -> R.string.tg_l13_pri_fwd; TgPrivacy.FindByPhone -> R.string.tg_l13_pri_find; TgPrivacy.Calls -> R.string.tg_l13_pri_calls; TgPrivacy.Voice -> R.string.tg_prem_pri_voice; TgPrivacy.CallsDirect -> R.string.tg_call_pri_direct }), Modifier.padding(top = 4.dp))
            if (k == TgPrivacy.Voice && !isPremium()) PremiumNote(s.store, R.string.tg_why_voice)
            else if (load.reply?.error != null) Failure(load.reply?.error, "tg:pri:${k.name}:error")
            else Choice(
                listOf(TgWho.Everybody to R.string.tg_acc_who_all, TgWho.Contacts to R.string.tg_acc_who_contacts, TgWho.Nobody to R.string.tg_acc_who_nobody).filter { k != TgPrivacy.FindByPhone || it.first != TgWho.Nobody }, load.reply?.value, "tg:pri:${k.name}",
            ) { who -> scope.launch { error = s.account.setPrivacy(k, who); load.reload() } }
            if (k != TgPrivacy.Voice || isPremium()) MetroButton(stringResource(R.string.tg_l22_exc), Modifier.fillMaxWidth().testTag("tg:pri:${k.name}:exc")) { exceptionsOf = k }
        }
        PageNote(stringResource(R.string.tg_acc_pri_exceptions))
        PrivacyExtras(s)
        PageNote(stringResource(R.string.tg_sec_ttl), Modifier.padding(top = 8.dp))
        Choice(listOf(30 to R.string.tg_acc_ttl_1, 90 to R.string.tg_acc_ttl_3, 180 to R.string.tg_acc_ttl_6, 365 to R.string.tg_acc_ttl_12), ttl.reply?.value, "tg:pri:ttl") { d ->
            scope.launch { error = s.account.setTtlDays(d); ttl.reload() }
        }
        PageNote(stringResource(R.string.tg_acc_ttl_note))
        MetroButton(stringResource(R.string.tg_l22_phone), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:pri:phone")) { phoneOpen = true }
        MetroButton(stringResource(R.string.tg_l13_reset), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:pri:reset")) { resetAsk = true }
        MetroButton(stringResource(R.string.tg_l13_del_btn), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:pri:delete"), ButtonRole.Danger) { delStep = 1 }
    }
    if (resetAsk) Confirm(R.string.tg_l13_reset, R.string.tg_l13_reset_text, R.string.tg_l13_reset_yes, "tg:pri:resetask", { resetAsk = false }) { resetAsk = false; scope.launch { error = s.account.resetNotifications() } }
    if (delStep == 1) Confirm(R.string.tg_l13_del_btn, R.string.tg_l13_del_text, R.string.tg_l13_del_next, "tg:pri:del1", { delStep = 0 }) { delStep = 2 }
    if (delStep == 2) DeleteAccountDialog(s, onClose = { delStep = 0 })
}

/** The last step of deleting the account: the word typed by hand (and the password of the two steps), then Telegram deletes it, for good, and this session ends. */
@Composable
private fun DeleteAccountDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberLoad { s.account.password() }
    var typed by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<TgError?>(null) }
    val needsPassword = state.reply?.value?.hasPassword == true
    val word = stringResource(R.string.tg_l13_del_word)
    DialogFrame(onClose, title = stringResource(R.string.tg_l13_del_btn), modifier = Modifier.testTag("tg:pri:del2")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageNote(stringResource(R.string.tg_l13_del_final, word))
            MetroTextField(typed, { typed = it.take(32) }, word, Modifier.testTag("tg:pri:del:word"), plain = true)
            if (needsPassword) MetroTextField(password, { password = it.take(256); error = null }, stringResource(R.string.tg_acc_two_old), Modifier.testTag("tg:pri:del:password"), password = true)
            Failure(error, "tg:pri:del:error")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val ready = state.reply?.value != null && typed.trim().equals(word, ignoreCase = true) && (!needsPassword || password.isNotEmpty())
                MetroButton(stringResource(R.string.tg_l13_del_yes), Modifier.weight(1f).testTag("tg:pri:del:yes"), ButtonRole.Danger) { if (ready) scope.launch { error = s.account.deleteAccount(password) } }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:pri:del:no"), onClick = onClose)
            }
        }
    }
}

// ---- blocked people

@Composable
fun TgBlockedPage(s: TgSession) {
    val load = rememberLoad { s.account.blocked(0) }
    val scope = rememberCoroutineScope()
    AccountPage(R.string.tg_sec_blocked, "tg:blk") {
        Failure(load.reply?.error, "tg:blk:error")
        val rows = load.reply?.value
        if (rows != null && rows.isEmpty()) PageNote(stringResource(R.string.tg_acc_blk_none), Modifier.testTag("tg:blk:none"))
        rows.orEmpty().forEach { (id, name) ->
            Row(Modifier.fillMaxWidth().testTag("tg:blk:row:$id"), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                MetroText(name.ifBlank { stringResource(R.string.tg_acc_ses_unknown) }, Modifier.weight(1f), size = 20.sp, maxLines = 1)
                MetroButton(stringResource(R.string.tg_acc_blk_unblock), Modifier.testTag("tg:blk:unblock:$id")) { scope.launch { s.account.unblock(id); load.reload() } }
            }
        }
    }
}

// ---- proxy

@Composable
fun TgProxyPage(s: TgSession) {
    val load = rememberLoad { s.account.proxies() }
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(TgProxyKind.Mtproto) }
    var server by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    val context = LocalContext.current
    var rotate by remember { mutableStateOf(TgPrefs.rotateProxy(context)) }
    var sharing by remember { mutableStateOf<TgProxyInput?>(null) }
    fun fill(p: TgProxyInput) { kind = p.kind; server = p.server; port = p.port.toString(); secret = p.secret; user = p.user; pass = p.password; link = ""; result = null }
    // A QR code of a proxy in a picture (somebody shared it): read on this phone, and put in the boxes to be checked and added.
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val f = copyPicked(context, uri, "qr.jpg")
            val p = f?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { TgQrLogin.decodeFile(it.path) } }?.let(TgProxyLink::parse)
            f?.delete()
            if (p != null) { fill(p); result = R.string.tg_px_added } else result = R.string.tg_px_no_code
        }
    }
    fun input() = TgProxyInput(kind, server.trim(), port.toIntOrNull() ?: 0, secret.trim(), user, pass)
    AccountPage(R.string.tg_sec_proxy, "tg:prx") {
        PageNote(stringResource(R.string.tg_acc_prx_note))
        Failure(load.reply?.error ?: error, "tg:prx:error")
        val rows = load.reply?.value.orEmpty()
        if (rows.any { it.enabled }) MetroButton(stringResource(R.string.tg_acc_prx_off), Modifier.fillMaxWidth().testTag("tg:prx:off")) { scope.launch { error = s.account.disableProxy(); load.reload() } }
        rows.forEach { r ->
            Column(Modifier.fillMaxWidth().testTag("tg:prx:row:${r.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MetroText("${r.server}:${r.port}", size = 20.sp, maxLines = 1)
                PageNote(stringResource(if (r.kind == TgProxyKind.Mtproto) R.string.tg_acc_prx_mtproto else R.string.tg_acc_prx_socks) + if (r.enabled) " · " + stringResource(R.string.tg_acc_prx_in_use) else "")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!r.enabled) MetroButton(stringResource(R.string.tg_acc_prx_use), Modifier.testTag("tg:prx:use:${r.id}")) { scope.launch { error = s.account.enableProxy(r.id); load.reload() } }
                    if (r.kind != TgProxyKind.Other) MetroButton(stringResource(R.string.tg_px_share), Modifier.testTag("tg:prx:share:${r.id}")) { scope.launch { sharing = s.account.proxyInput(r.id) } }
                    MetroButton(stringResource(R.string.tg_acc_prx_remove), Modifier.testTag("tg:prx:remove:${r.id}"), ButtonRole.Danger) { scope.launch { error = s.account.removeProxy(r.id); load.reload() } }
                }
            }
        }
        Toggle(stringResource(R.string.tg_px_rotate), rotate, "tg:prx:rotate", Modifier.fillMaxWidth()) { rotate = !rotate; TgPrefs.chooseRotateProxy(context, rotate) }
        PageNote(stringResource(R.string.tg_px_rotate_note))
        PageNote(stringResource(R.string.tg_acc_prx_add), Modifier.padding(top = 8.dp))
        MetroButton(stringResource(R.string.tg_px_scan), Modifier.fillMaxWidth().testTag("tg:prx:scan")) { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        MetroTextField(link, { v ->
            link = v.take(512)
            TgProxyLink.parse(v)?.let { p -> kind = p.kind; server = p.server; port = p.port.toString(); secret = p.secret; user = p.user; pass = p.password; link = ""; result = null }
        }, stringResource(R.string.tg_acc_prx_link), Modifier.testTag("tg:prx:link"))
        Choice(listOf(TgProxyKind.Mtproto to R.string.tg_acc_prx_mtproto, TgProxyKind.Socks5 to R.string.tg_acc_prx_socks), kind, "tg:prx:kind") { kind = it; result = null }
        MetroTextField(server, { server = it.take(255); result = null }, stringResource(R.string.tg_acc_prx_server), Modifier.testTag("tg:prx:server"), plain = true)
        MetroTextField(port, { port = it.filter(Char::isDigit).take(5); result = null }, stringResource(R.string.tg_acc_prx_port), Modifier.testTag("tg:prx:port"), keyboardType = KeyboardType.Number)
        if (kind == TgProxyKind.Mtproto) MetroTextField(secret, { secret = it.take(256); result = null }, stringResource(R.string.tg_acc_prx_secret), Modifier.testTag("tg:prx:secret"), password = true)
        else {
            MetroTextField(user, { user = it.take(128); result = null }, stringResource(R.string.tg_acc_prx_user), Modifier.testTag("tg:prx:user"), plain = true)
            MetroTextField(pass, { pass = it.take(128); result = null }, stringResource(R.string.tg_acc_prx_pass), Modifier.testTag("tg:prx:pass"), password = true)
        }
        result?.let { r -> if (r == R.string.tg_acc_prx_works) PageNote(stringResource(r), Modifier.testTag("tg:prx:result")) else ErrorText(stringResource(r), "tg:prx:result") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetroButton(stringResource(R.string.tg_acc_prx_test), Modifier.weight(1f).testTag("tg:prx:test")) {
                result = if (TgProxyLink.valid(input())) R.string.tg_acc_prx_testing else R.string.tg_acc_prx_invalid
                if (TgProxyLink.valid(input())) scope.launch { result = if (s.account.testProxy(input()) == null) R.string.tg_acc_prx_works else R.string.tg_acc_prx_fails }
            }
            MetroButton(stringResource(R.string.tg_acc_prx_add_go), Modifier.weight(1f).testTag("tg:prx:add"), ButtonRole.Primary) {
                if (!TgProxyLink.valid(input())) result = R.string.tg_acc_prx_invalid
                else scope.launch {
                    error = s.account.addProxy(input(), true)
                    if (error == null) { server = ""; port = ""; secret = ""; user = ""; pass = ""; result = null }
                    load.reload()
                }
            }
        }
    }
    sharing?.let { ProxyShareDialog(it) { sharing = null } }
}

/** A proxy as a QR code and a link to share: the secret is in it, so the words say who can use it. */
@Composable
private fun ProxyShareDialog(p: TgProxyInput, onClose: () -> Unit) {
    val context = LocalContext.current
    val link = remember(p) { TgProxyLink.link(p) }
    DialogFrame(onClose, title = stringResource(R.string.tg_px_share_title), modifier = Modifier.testTag("tg:prx:sharebox")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageNote(stringResource(R.string.tg_px_share_note))
            QrCode(link, Modifier.fillMaxWidth().testTag("tg:prx:sharecode"))
            MetroButton(stringResource(R.string.tg_pe_share), Modifier.fillMaxWidth().testTag("tg:prx:shareit")) { shareText(context, link) }
            MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:prx:shareclose"), onClick = onClose)
        }
    }
}

// ---- data and space

@Composable
fun TgStoragePage(s: TgSession) {
    val context = LocalContext.current
    val load = rememberLoad { s.account.storage() }
    val kinds = rememberLoad { s.account.spaceByKind() }
    val traffic = rememberLoad { s.account.traffic().let { TgAnswer(it, if (it == null) TgError.Other else null) } }
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<TgError?>(null) }
    val chats = rememberLoad { s.account.spaceNamed() }
    var open by remember { mutableStateOf<TgSpaceOf?>(null) }
    var clearing by remember { mutableStateOf<List<TgAccount.TgChatSpace>?>(null) }
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)
    AccountPage(R.string.tg_sec_storage, "tg:sto") {
        Failure(load.reply?.error ?: error, "tg:sto:error")
        load.reply?.value?.let { st ->
            MetroText(size(st.filesBytes + st.databaseBytes), size = 36.sp, weight = FontWeight.Light, modifier = Modifier.testTag("tg:sto:total"))
            PageNote(stringResource(R.string.tg_acc_sto_files, size(st.filesBytes), st.fileCount), Modifier.testTag("tg:sto:files"))
            PageNote(stringResource(R.string.tg_acc_sto_db, size(st.databaseBytes)))
        }
        kinds.reply?.value?.forEach { (k, bytes) -> PageNote(stringResource(k.label) + ": " + size(bytes), Modifier.testTag("tg:sto:kind:${k.name}")) }
        val free = remember(load.reply) { context.filesDir.usableSpace }
        if (free in 1 until LOW_DISK) ErrorText(stringResource(R.string.tg_d_low_disk, size(free)), "tg:sto:low")
        traffic.reply?.value?.let { (sent, received) -> PageNote(stringResource(R.string.tg_acc_sto_traffic, size(sent), size(received)), Modifier.testTag("tg:sto:traffic")) }
        // Private chats, groups and channels, each with what it takes: a touch on the name shows its chats.
        val mine = chats.reply?.value.orEmpty()
        if (mine.isNotEmpty()) PageNote(stringResource(R.string.tg_sto_by_chat), Modifier.padding(top = 8.dp))
        listOf(TgSpaceOf.Private to R.string.tg_u_private, TgSpaceOf.Group to R.string.tg_u_groups, TgSpaceOf.Channel to R.string.tg_u_channels).forEach { (kind, name) ->
            val here = mine.filter { it.kind == kind }
            if (here.isEmpty()) return@forEach
            MetroButton(stringResource(name) + " · " + size(here.sumOf { it.size }), Modifier.fillMaxWidth().testTag("tg:sto:of:${kind.name}")) { open = if (open == kind) null else kind }
            if (open == kind) {
                MetroButton(stringResource(R.string.tg_sto_free_all), Modifier.fillMaxWidth().testTag("tg:sto:all:${kind.name}"), ButtonRole.Danger) { clearing = here }
                here.forEach { c ->
                    Row(Modifier.fillMaxWidth().metroPress(onClick = { clearing = listOf(c) }).padding(vertical = 10.dp).testTag("tg:sto:chat"), verticalAlignment = Alignment.CenterVertically) {
                        MetroText(c.title, Modifier.weight(1f), size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                        MetroText(size(c.size), Modifier.padding(horizontal = 8.dp), size = 14.sp, weight = FontWeight.SemiBold)
                        MarkIcon(Mark.Close, 16.dp, color = LocalMetroColors.current.subtle)
                    }
                }
            }
        }
        MetroButton(stringResource(R.string.tg_acc_sto_clear), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("tg:sto:clear")) { ask = true }
        PageNote(stringResource(R.string.tg_acc_sto_note))
        PageNote(stringResource(R.string.tg_acc_sto_where), Modifier.testTag("tg:sto:where"))
    }
    if (ask) Confirm(R.string.tg_acc_sto_clear, R.string.tg_acc_sto_clear_text, R.string.tg_acc_sto_clear_yes, "tg:sto:confirm", { ask = false }) {
        ask = false
        scope.launch { error = s.account.clearCache(); load.reload(); kinds.reload(); chats.reload() }
    }
    clearing?.let { list ->
        Confirm(R.string.tg_acc_sto_clear, R.string.tg_acc_sto_clear_text, R.string.tg_acc_sto_clear_yes, "tg:sto:chatconfirm", { clearing = null }) {
            clearing = null
            scope.launch { error = s.account.clearChats(list.map { it.chatId }); load.reload(); kinds.reload(); chats.reload() }
        }
    }
}
