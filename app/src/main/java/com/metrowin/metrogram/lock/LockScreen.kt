package com.metrowin.metrogram.lock

import com.metrowin.metrogram.ui.PageTitle
import androidx.compose.ui.semantics.heading
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.duration
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalAppTitle
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroFrame
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.pageSide
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.metrowin.metrogram.ui.currentLocale

/** The way the person's fingerprint or face is asked for; the tests put a made-up one. */
internal var biometrics: Biometrics = FrameworkBiometrics

/**
 * The page that shows while the lock is closed: a keypad (or a field for a password), the wait after wrong tries, the sensor if the person turned it on, and a way out for who forgot the code.
 * Nothing of the account is on it; the pages under it are hidden from the screen and from the screen readers by [LockGate].
 */
@Composable
fun LockScreen(onUnlocked: () -> Unit, onForgot: () -> Unit) {
    val context = LocalContext.current
    val store = remember { AppLock.store(context) }
    val kind = remember { store.kind() }
    val scope = rememberCoroutineScope()
    var entry by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var waiting by remember { mutableIntStateOf(store.waitLeft()) }
    var broken by remember { mutableStateOf(kind == null) }
    var asking by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf(false) }
    val bio = remember { SecurityPrefs.biometric(context) && biometrics.available(context) }
    val title = stringResource(R.string.tg_lock_bio_title)
    val cancel = stringResource(android.R.string.cancel)

    LaunchedEffect(waiting) { if (waiting > 0) { delay(1000); waiting-- } }
    // The sensor is offered as soon as the page shows; the code is always there if it fails.
    LaunchedEffect(Unit) { if (bio && !broken && waiting == 0) biometrics.ask(context, title, cancel, onUnlocked) }

    fun submit() {
        if (entry.isEmpty() || asking || waiting > 0) return
        val secret = entry
        asking = true
        scope.launch {
            // The slow hash runs off the main thread.
            val r = withContext(Dispatchers.Default) { store.check(secret) }
            asking = false
            entry = ""
            when (r) {
                LockCheck.Ok -> onUnlocked()
                is LockCheck.Wrong -> { wrong = true; waiting = r.waitSeconds }
                is LockCheck.Wait -> { wrong = false; waiting = r.seconds }
                LockCheck.Broken -> broken = true
            }
        }
    }

    MetroFrame(ime = true, modifier = Modifier.testTag("tg:lock")) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageSide(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 640) LockClock()
            LocalAppTitle.current?.let {
                MetroText(it.uppercase(currentLocale()), size = MetroType.AppTitle, weight = FontWeight.SemiBold, maxLines = 1, letterSpacing = 1.sp, modifier = Modifier.padding(top = 12.dp))
            }
            PageTitle(stringResource(R.string.tg_lock_title), Modifier.padding(bottom = 8.dp), app = false)
            when {
                broken -> PageNote(stringResource(R.string.tg_lock_broken), Modifier.testTag("tg:lock:broken"))
                waiting > 0 -> MetroText(stringResource(R.string.tg_lock_wait, duration(waiting)), size = MetroType.Note, weight = FontWeight.Normal, color = Danger, modifier = Modifier.testTag("tg:lock:wait"))
                wrong -> MetroText(stringResource(R.string.tg_lock_wrong), size = MetroType.Note, weight = FontWeight.Normal, color = Danger, modifier = Modifier.testTag("tg:lock:wrong"))
                else -> PageNote(stringResource(if (kind == LockKind.Password) R.string.tg_lock_enter_password else R.string.tg_lock_enter))
            }
            if (!broken) {
                if (kind == LockKind.Password) {
                    MetroTextField(entry, { entry = it.take(64); wrong = false }, stringResource(R.string.tg_lock_password_hint), Modifier.testTag("tg:lock:password"), password = true, onSearch = ::submit)
                    MetroButton(stringResource(R.string.tg_lock_ok), Modifier.fillMaxWidth().testTag("tg:lock:ok"), ButtonRole.Primary, onClick = ::submit)
                } else {
                    Dots(entry.length)
                    Keypad({ if (entry.length < 16) { entry += it; wrong = false } }, { entry = entry.dropLast(1) }, ::submit)
                }
                if (bio) MetroButton(stringResource(R.string.tg_lock_bio), Modifier.fillMaxWidth().testTag("tg:lock:bio")) { biometrics.ask(context, title, cancel, onUnlocked) }
            }
            MetroButton(stringResource(R.string.tg_lock_forgot), Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp).testTag("tg:lock:forgot")) { forgot = true }
        }
    }
    if (forgot) {
        DialogFrame({ forgot = false }, title = stringResource(R.string.tg_lock_forgot_title), modifier = Modifier.testTag("tg:lock:forgot:dialog")) {
            PageNote(stringResource(R.string.tg_lock_forgot_text))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_lock_forgot_yes), Modifier.weight(1f).testTag("tg:lock:forgot:yes"), ButtonRole.Danger) { forgot = false; onForgot() }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:lock:forgot:no")) { forgot = false }
            }
        }
    }
}

/** The hour and the date, huge and thin, as on the lock screen of Windows Phone. */
@Composable
private fun LockClock() {
    val context = LocalContext.current
    var now by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - System.currentTimeMillis() % 60_000); now = System.currentTimeMillis() } }
    Column(Modifier.padding(top = 12.dp).testTag("tg:lock:clock")) {
        MetroText(android.text.format.DateFormat.getTimeFormat(context).format(now), size = 80.sp, lineHeight = 90.sp, maxLines = 1)
        MetroText(android.text.format.DateUtils.formatDateTime(context, now, android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_SHOW_DATE), size = 22.sp, maxLines = 1)
    }
}

/** One square for each digit typed, filled: how many is no secret to who looks over the shoulder, which digits they are is. */
@Composable
private fun Dots(n: Int) {
    val ink = LocalMetroColors.current.foreground
    val description = pluralStringResource(R.plurals.tg_lock_digits, n, n)
    Row(Modifier.fillMaxWidth().height(28.dp).semantics { contentDescription = description }.testTag("tg:lock:dots"), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(n) { Box(Modifier.size(14.dp).background(ink)) }
    }
}

@Composable
private fun Keypad(onDigit: (String) -> Unit, onDelete: () -> Unit, onOk: () -> Unit) {
    val delete = stringResource(R.string.tg_lock_delete)
    val ok = stringResource(R.string.tg_lock_ok)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("<", "0", ">")).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { k ->
                    when (k) {
                        "<" -> Key("←", Modifier.weight(1f).testTag("tg:lock:del"), delete) { onDelete() }
                        ">" -> Key(ok.lowercase(currentLocale()), Modifier.weight(1f).testTag("tg:lock:ok"), ok, primary = true) { onOk() }
                        else -> Key(k, Modifier.weight(1f).testTag("tg:lock:key:$k"), k) { onDigit(k) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Key(label: String, modifier: Modifier, description: String, primary: Boolean = false, onClick: () -> Unit) {
    val colors = LocalMetroColors.current
    Box(
        modifier.height(72.dp).metroPress(onClick = onClick).background(if (primary) LocalAccent.current else colors.surface).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { MetroText(label, size = 28.sp, weight = FontWeight.Light, color = if (primary) com.metrowin.metrogram.ui.onAccent() else colors.foreground) }
}

/** A dialog or a popup is a window of its own, which would lie over the lock: it is not there while the app is locked. */
@Composable
fun Unlocked(content: @Composable () -> Unit) {
    val locked by AppLock.locked.collectAsState()
    if (!locked) content()
}

/**
 * Wraps the account: while the lock is closed the page under it stays composed (the open chat is where it was) but is drawn nowhere and is not in the tree of the screen readers,
 * and [LockScreen] covers all. Nothing under it can be touched.
 */
@Composable
fun LockGate(onForgot: (Context) -> Unit, content: @Composable () -> Unit) {
    val locked by AppLock.locked.collectAsState()
    val context = LocalContext.current
    Box(Modifier.fillMaxSize()) {
        Box(if (locked) Modifier.fillMaxSize().alpha(0f).clearAndSetSemantics { } else Modifier.fillMaxSize()) { content() }
        if (locked) LockScreen(onUnlocked = AppLock::unlock, onForgot = { onForgot(context) })
    }
}
