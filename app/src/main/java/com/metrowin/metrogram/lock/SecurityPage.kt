package com.metrowin.metrogram.lock

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.Choice
import com.metrowin.metrogram.notify.Toggle
import com.metrowin.metrogram.telegram.ErrorText
import com.metrowin.metrogram.telegram.TgRoute
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import java.util.Locale
import com.metrowin.metrogram.ui.currentLocale

/** What the lock of the app and the window of the app do, and the way to the pages about the account: sessions, two steps, privacy, blocked, proxy, storage. */
@Composable
fun SecurityPage(onOpen: (TgRoute) -> Unit) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(AppLock.store(context).kind()) }
    var asking by remember { mutableStateOf<LockKind?>(null) }
    var auto by remember { mutableStateOf(SecurityPrefs.autoLock(context)) }
    var bio by remember { mutableStateOf(SecurityPrefs.biometric(context)) }
    var content by remember { mutableStateOf(SecurityPrefs.notifyContent(context)) }
    var quick by remember { mutableStateOf(SecurityPrefs.quickReply(context)) }
    var secure by remember { mutableStateOf(SecurityPrefs.secure(context)) }
    val sensor = remember { biometrics.available(context) }
    val lockOn = kind != null

    // A box, so that the dialog lies over the page: after a column that fills the screen it would have no room.
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroText(stringResource(R.string.tg_sec_title).lowercase(currentLocale()), size = MetroType.Pivot, modifier = Modifier.semantics { heading() }.testTag("tg:sec:title"))

        PageNote(stringResource(R.string.tg_sec_lock))
        Choice(
            listOf(null to R.string.tg_sec_lock_off, LockKind.Pin to R.string.tg_sec_lock_pin, LockKind.Password to R.string.tg_sec_lock_password), kind, "tg:sec:lock",
        ) { pick ->
            if (pick == null) { AppLock.disable(context); kind = null } else asking = pick
        }
        PageNote(
            when (kind) { LockKind.Pin -> stringResource(R.string.tg_sec_lock_on_pin); LockKind.Password -> stringResource(R.string.tg_sec_lock_on_password); null -> stringResource(R.string.tg_sec_lock_note) },
            Modifier.testTag("tg:sec:locknote"),
        )
        if (lockOn) {
            PageNote(stringResource(R.string.tg_sec_lock_note))
            MetroButton(stringResource(R.string.tg_sec_lock_now), Modifier.fillMaxWidth().testTag("tg:sec:locknow")) { AppLock.lockNow(context) }
            PageNote(stringResource(R.string.tg_sec_auto), Modifier.padding(top = 4.dp))
            Choice(
                listOf(AutoLock.Now to R.string.tg_sec_auto_now, AutoLock.Minute to R.string.tg_sec_auto_1, AutoLock.Five to R.string.tg_sec_auto_5, AutoLock.Hour to R.string.tg_sec_auto_60), auto, "tg:sec:auto",
            ) { auto = it; SecurityPrefs.setAutoLock(context, it) }
            PageNote(stringResource(R.string.tg_sec_auto_note))
            if (sensor) {
                Toggle(stringResource(R.string.tg_sec_bio), bio, "tg:sec:bio", Modifier.fillMaxWidth()) { bio = !bio; SecurityPrefs.setBiometric(context, bio) }
                PageNote(stringResource(R.string.tg_sec_bio_note))
            }
            Toggle(stringResource(R.string.tg_sec_notify_content), content, "tg:sec:notifycontent", Modifier.fillMaxWidth()) { content = !content; SecurityPrefs.setNotifyContent(context, content) }
            Toggle(stringResource(R.string.tg_sec_quick_reply), quick, "tg:sec:quickreply", Modifier.fillMaxWidth()) { quick = !quick; SecurityPrefs.setQuickReply(context, quick) }
            PageNote(stringResource(R.string.tg_sec_notify_note))
        }

        Toggle(stringResource(R.string.tg_sec_secure), secure, "tg:sec:secure", Modifier.fillMaxWidth().padding(top = 4.dp)) {
            secure = !secure
            SecurityPrefs.setSecure(context, secure)
            ScreenGuard.changed()
        }
        PageNote(stringResource(R.string.tg_sec_secure_note))

        listOf(
            R.string.tg_l8_title to TgRoute.Guard, R.string.tg_sec_sessions to TgRoute.Sessions, R.string.tg_sec_twostep to TgRoute.TwoStep, R.string.tg_sec_privacy to TgRoute.Privacy,
            R.string.tg_sec_blocked to TgRoute.Blocked, R.string.tg_sec_proxy to TgRoute.Proxy, R.string.tg_sec_storage to TgRoute.Storage,
        ).forEachIndexed { i, (label, route) ->
            MetroButton(stringResource(label), Modifier.fillMaxWidth().padding(top = if (i == 0) 8.dp else 0.dp).testTag("tg:sec:go:${route.encode()}")) { onOpen(route) }
        }
    }
    asking?.let { k -> SetCodeDialog(k, onDone = { ok -> asking = null; if (ok) kind = k }) }
    }
}

/** Two fields, the code and the code again; kept only when valid and equal, as a salted slow hash (see [LockStore]). */
@Composable
private fun SetCodeDialog(kind: LockKind, onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    fun save() {
        error = when {
            !LockRules.valid(kind, first) -> R.string.tg_sec_invalid
            first != second -> R.string.tg_sec_mismatch
            !AppLock.set(context, kind, first) -> R.string.tg_sec_save_failed
            else -> null
        }
        if (error == null) onDone(true)
    }
    val pad = if (kind == LockKind.Pin) KeyboardType.Number else KeyboardType.Text
    DialogFrame({ onDone(false) }, title = stringResource(if (kind == LockKind.Pin) R.string.tg_sec_new_pin else R.string.tg_sec_new_password), modifier = Modifier.testTag("tg:sec:set")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(if (kind == LockKind.Pin) R.string.tg_sec_new_pin_note else R.string.tg_sec_new_password_note))
            MetroTextField(first, { first = it.take(64); error = null }, stringResource(R.string.tg_sec_code_hint), Modifier.testTag("tg:sec:set:first"), password = true, keyboardType = pad)
            MetroTextField(second, { second = it.take(64); error = null }, stringResource(R.string.tg_sec_again_hint), Modifier.testTag("tg:sec:set:second"), password = true, keyboardType = pad, onSearch = ::save)
            error?.let { ErrorText(stringResource(it), "tg:sec:set:error") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_sec_save), Modifier.weight(1f).testTag("tg:sec:set:save"), ButtonRole.Primary, onClick = ::save)
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:sec:set:cancel")) { onDone(false) }
            }
        }
    }
}
