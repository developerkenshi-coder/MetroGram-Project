package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.PageTitle
import com.metrowin.metrogram.ui.metroPress
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import com.metrowin.metrogram.ui.onAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.Look
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.Mark
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.telephony.TelephonyManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAppTitle
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroFrame
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroType
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.pageSide
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalResources
import com.metrowin.metrogram.ui.currentLocale

/** The access to Telegram, step by step as TDLib asks for it, and once connected the chats, the contacts and the settings (see [TgHome]). [open] gives the session, a new one after a log out. */
@Composable
fun TelegramScreen(open: () -> TgSession) {
    var session by remember { mutableStateOf(open()) }
    val state by session.state.collectAsState()
    val offline by session.waitingForNetwork.collectAsState()
    val connecting by session.connecting.collectAsState()
    // After a log out the client is gone: the next one is made at once, to sign in again.
    LaunchedEffect(state) { if (state is TgAuth.Closed) session = open() }
    val context = LocalContext.current
    val accounts by remember { TgAccountBook.of(context) }.data.collectAsState()
    // Nothing remembered by the pages of one account (the open chat, a text being written) is shown with another.
    androidx.compose.runtime.key(accounts.active) { TelegramPage(state, offline, session, connecting) }
}

@Composable
internal fun TelegramPage(state: TgAuth, offline: Boolean, s: TgSession, connecting: Boolean = false) {
    // The choices of the first start are offered only to who has just signed in here.
    var signedIn by rememberSaveable { mutableStateOf(false) }
    if (state is TgAuth.Phone || state is TgAuth.Code || state is TgAuth.Qr) signedIn = true
    when (state) {
        TgAuth.MissingKeys -> MissingKeysPage(offline, s)
        TgAuth.NoKeystore -> Page(R.string.tg_title_error, offline) { PageNote(stringResource(R.string.tg_nokeystore)) }
        TgAuth.Failed -> Page(R.string.tg_title_error, offline) { MetroText(":(", size = 96.sp, maxLines = 1); PageNote(stringResource(R.string.tg_failed)); TgStartAgain(s) }
        TgAuth.Unsupported -> Page(R.string.tg_title_error, offline) { PageNote(stringResource(R.string.tg_unsupported)) }
        TgAuth.Starting, TgAuth.Closed -> Page(R.string.tg_title_ready, offline) { PageNote(stringResource(R.string.tg_starting)) }
        TgAuth.LoggingOut -> Page(R.string.tg_title_ready, offline) { PageNote(stringResource(R.string.tg_logging_out)) }
        is TgAuth.Phone -> PhonePage(state, offline, s)
        is TgAuth.Code -> CodePage(state, offline, s)
        is TgAuth.Password -> PasswordPage(state, offline, s)
        is TgAuth.Register -> RegisterPage(state, offline, s)
        is TgAuth.Email -> EmailPage(state, offline, s)
        is TgAuth.EmailCode -> EmailCodePage(state, offline, s)
        is TgAuth.Qr -> QrPage(state, offline, s)
        is TgAuth.Ready -> TgHome(state, offline, connecting, s)
    }
    // After the home, so that it is drawn over it and not left unseen behind.
    if (state is TgAuth.Ready && signedIn) Welcome { signedIn = false }
}

@Composable
private fun MissingKeysPage(offline: Boolean, s: TgSession) {
    var apiIdText by rememberSaveable { mutableStateOf("") }
    var apiHashText by rememberSaveable { mutableStateOf("") }
    var errorTextStr by rememberSaveable { mutableStateOf<String?>(null) }
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val resources = LocalResources.current

    Page(R.string.tg_title_missing, offline) {
        PageNote(stringResource(R.string.tg_missing_text), Modifier.testTag("tg:missing"))
        MetroButton(
            stringResource(R.string.tg_open_my_telegram),
            Modifier.fillMaxWidth().testTag("tg:open_my_telegram"),
        ) {
            runCatching { uriHandler.openUri("https://my.telegram.org") }
        }
        // Both values copied together (or one after the other) are found in the clipboard: a number for the id, 32 hex letters for the hash.
        MetroButton(stringResource(R.string.tg_paste_keys), Modifier.fillMaxWidth().testTag("tg:paste_keys")) {
            val clip = context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            Regex("\\b\\d{5,12}\\b").find(clip)?.let { apiIdText = it.value }
            Regex("\\b[0-9a-fA-F]{32}\\b").find(clip)?.let { apiHashText = it.value }
            errorTextStr = null
        }
        MetroTextField(
            apiIdText,
            { apiIdText = it.filter(Char::isDigit).take(12); errorTextStr = null },
            stringResource(R.string.tg_api_id_hint),
            Modifier.testTag("tg:input_api_id"),
            keyboardType = KeyboardType.Number,
        )
        MetroTextField(
            apiHashText,
            { apiHashText = it.trim().take(64); errorTextStr = null },
            stringResource(R.string.tg_api_hash_hint),
            Modifier.testTag("tg:input_api_hash"), plain = true,
        )
        errorTextStr?.let { ErrorText(it, tag = "tg:keys_error") }
        MetroButton(
            stringResource(R.string.tg_save_keys),
            Modifier.fillMaxWidth().testTag("tg:save_keys"),
            ButtonRole.Primary,
        ) {
            val parsedId = apiIdText.toIntOrNull()
            val parsedHash = apiHashText.trim()
            if (parsedId != null && parsedId > 0 && parsedHash.isNotBlank()) {
                errorTextStr = null
                TgPrefs.saveApiKeys(context, parsedId, parsedHash)
                s.close()
            } else {
                errorTextStr = resources.getString(R.string.tg_err_invalid_keys)
            }
        }
    }
}

/** On every step of the sign in of one more account: the way back to the one before, by the button or the back key. It stays after a restart of the app. */
@Composable
private fun TgBackToAccount() {
    val context = LocalContext.current
    val data by remember { TgAccountBook.of(context) }.data.collectAsState()
    val slot = data.returnSlot() ?: return
    androidx.activity.compose.BackHandler { Telegram.cancelSignIn(context) }
    val name = data.of(slot)?.name?.takeIf { it.isNotBlank() }
    MetroButton(name?.let { stringResource(R.string.tg_ac_back_to, it) } ?: stringResource(R.string.tg_ac_back), Modifier.fillMaxWidth().testTag("tg:acc:back"), mark = Mark.Close) { Telegram.cancelSignIn(context) }
}

/** The page of every step: the name of the app in small capitals, a large lower case title, the steps, and the line Telegram asks for. */
@Composable
private fun Page(title: Int, offline: Boolean, content: @Composable ColumnScope.() -> Unit) {
    MetroFrame(ime = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).pageSide(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LocalAppTitle.current?.let {
                MetroText(it.uppercase(currentLocale()), size = MetroType.AppTitle, weight = FontWeight.SemiBold, maxLines = 1, letterSpacing = 1.sp, modifier = Modifier.padding(top = 12.dp))
            }
            PageTitle(stringResource(title), Modifier.padding(bottom = 8.dp), app = false)
            SignInSteps(title)
            if (offline) ErrorText(stringResource(R.string.tg_no_network), "tg:offline")
            content()
            TgBackToAccount()
            PageNote(stringResource(R.string.tg_unofficial), Modifier.padding(top = 16.dp, bottom = 24.dp).testTag("tg:unofficial"))
        }
    }
}

@Composable
internal fun ErrorText(text: String, tag: String = "tg:error", modifier: Modifier = Modifier) {
    MetroText(text, size = MetroType.Note, weight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color.White, modifier = modifier.background(Danger).drawBehind {
        // A ring with an exclamation mark, at the left of the words.
        val r = 8.dp.toPx(); val c = androidx.compose.ui.geometry.Offset(16.dp.toPx(), size.height / 2); val white = androidx.compose.ui.graphics.Color.White
        drawCircle(white, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        drawLine(white, c.copy(y = c.y - r * 0.55f), c.copy(y = c.y + r * 0.1f), 2.dp.toPx()); drawCircle(white, 1.2.dp.toPx(), c.copy(y = c.y + r * 0.5f))
    }.padding(start = 30.dp, end = 10.dp, top = 6.dp, bottom = 6.dp).testTag(tag))
}

@Composable
internal fun errorText(e: TgError?): String? = when (e) {
    null -> null
    TgError.InvalidPhone -> stringResource(R.string.tg_err_phone)
    TgError.WrongCode -> stringResource(R.string.tg_err_code)
    TgError.CodeExpired -> stringResource(R.string.tg_err_expired)
    TgError.WrongPassword -> stringResource(R.string.tg_err_password)
    is TgError.FloodWait -> if (e.seconds > 0) stringResource(R.string.tg_err_flood, duration(e.seconds)) else stringResource(R.string.tg_err_flood0)
    is TgError.Forbidden -> stringResource(R.string.tg_err_forbidden, e.code)
    TgError.Privacy -> stringResource(R.string.tg_err_privacy)
    TgError.BadLink -> stringResource(R.string.tg_err_badlink)
    is TgError.PinLimit -> if (e.max > 0) pluralStringResource(R.plurals.tg_l11_pin_limit, e.max, e.max) else stringResource(R.string.tg_l11_pin_limit0)
    TgError.Other -> stringResource(R.string.tg_err_other)
    TgError.NeedsPremium -> stringResource(R.string.tg_prem_needed)
    TgError.Limit -> stringResource(if (isPremium()) R.string.tg_prem_limit_top else R.string.tg_prem_limit)
    is TgError.Rejected -> rejectedText(e)
}

/** "45 s", "12:05" (minutes and seconds), "2:03:09" (hours): a wait that Telegram asks for. */
internal fun duration(seconds: Int): String = when {
    seconds < 60 -> "$seconds s"
    seconds < 3600 -> "%d:%02d".format(seconds / 60, seconds % 60)
    else -> "%d:%02d:%02d".format(seconds / 3600, seconds % 3600 / 60, seconds % 60)
}

@Composable
private fun PhonePage(state: TgAuth.Phone, offline: Boolean, s: TgSession) {
    var phone by rememberSaveable { mutableStateOf("+") }
    val context = LocalContext.current
    // The country of the SIM or the network gives the prefix; no permission needed, and what the person already typed is kept.
    LaunchedEffect(Unit) {
        val tm = context.getSystemService(TelephonyManager::class.java)
        val iso = tm?.simCountryIso.orEmpty().ifBlank { tm?.networkCountryIso.orEmpty() }
        if (iso.isNotBlank()) s.callingPrefix(iso)?.let { if (phone == "+") phone = it }
    }
    Page(R.string.tg_title_phone, offline) {
        PageNote(stringResource(R.string.tg_phone_note))
        MetroTextField(phone, { phone = it.take(24) }, stringResource(R.string.tg_phone_hint), Modifier.testTag("tg:phone"), keyboardType = KeyboardType.Phone, onSearch = { s.submitPhone(phone) })
        errorText(state.error)?.let { ErrorText(it) }
        MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:next"), ButtonRole.Primary) { s.submitPhone(phone) }
        MetroButton(stringResource(R.string.tg_use_qr), Modifier.fillMaxWidth().testTag("tg:qr")) { s.requestQr() }
    }
}

@Composable
private fun CodePage(state: TgAuth.Code, offline: Boolean, s: TgSession) {
    var code by rememberSaveable { mutableStateOf("") }
    val info = state.info
    // The time until Telegram lets the code be asked for again, counted down on the screen.
    var left by remember(info) { mutableIntStateOf(info.timeout) }
    LaunchedEffect(info) { while (left > 0) { delay(1000); left-- } }
    Page(R.string.tg_title_code, offline) {
        PageNote(
            when (info.via) {
                CODE_APP -> stringResource(R.string.tg_code_app)
                CODE_SMS -> stringResource(R.string.tg_code_sms, info.phone)
                CODE_CALL -> stringResource(R.string.tg_code_call, info.phone)
                else -> stringResource(R.string.tg_code_other, info.phone)
            },
            Modifier.testTag("tg:via"),
        )
        MetroTextField(code, { code = it.filter(Char::isDigit).take(12) }, stringResource(R.string.tg_code_hint), Modifier.testTag("tg:code"), keyboardType = KeyboardType.Number, onSearch = { s.submitCode(code) })
        errorText(state.error)?.let { ErrorText(it) }
        MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:next"), ButtonRole.Primary) { s.submitCode(code) }
        if (info.canResend) {
            if (left > 0) PageNote(stringResource(R.string.tg_resend_in, duration(left)), Modifier.testTag("tg:wait"))
            else MetroButton(stringResource(R.string.tg_resend), Modifier.fillMaxWidth().testTag("tg:resend")) { s.resendCode() }
        }
        MetroButton(stringResource(R.string.tg_wrong_number), Modifier.fillMaxWidth().testTag("tg:back")) { s.backToPhone() }
    }
}

@Composable
private fun PasswordPage(state: TgAuth.Password, offline: Boolean, s: TgSession) {
    var password by rememberSaveable { mutableStateOf("") }
    Page(R.string.tg_title_password, offline) {
        PageNote(stringResource(R.string.tg_password_note))
        if (state.hint.isNotBlank()) PageNote(stringResource(R.string.tg_password_tip, state.hint), Modifier.testTag("tg:hint"))
        MetroTextField(password, { password = it.take(256) }, stringResource(R.string.tg_password_hint), Modifier.testTag("tg:password"), password = true, onSearch = { s.submitPassword(password) })
        errorText(state.error)?.let { ErrorText(it) }
        MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:next"), ButtonRole.Primary) { s.submitPassword(password) }
    }
}

@Composable
private fun EmailPage(state: TgAuth.Email, offline: Boolean, s: TgSession) {
    var address by rememberSaveable { mutableStateOf("") }
    Page(R.string.tg_l22_email_title, offline) {
        PageNote(stringResource(R.string.tg_l22_email_note))
        MetroTextField(address, { address = it.take(128) }, stringResource(R.string.tg_l22_email_hint), Modifier.testTag("tg:email"), plain = true, keyboardType = KeyboardType.Email, onSearch = { if (address.contains('@')) s.submitEmail(address) })
        errorText(state.error)?.let { ErrorText(it) }
        MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:next"), ButtonRole.Primary) { if (address.contains('@')) s.submitEmail(address) }
    }
}

@Composable
private fun EmailCodePage(state: TgAuth.EmailCode, offline: Boolean, s: TgSession) {
    var code by rememberSaveable { mutableStateOf("") }
    Page(R.string.tg_l22_emailcode_title, offline) {
        PageNote(stringResource(R.string.tg_l22_emailcode_note, state.pattern), Modifier.testTag("tg:emailvia"))
        MetroTextField(code, { code = it.filter(Char::isDigit).take(12) }, stringResource(R.string.tg_code_hint), Modifier.testTag("tg:code"), keyboardType = KeyboardType.Number, onSearch = { s.submitEmailCode(code) })
        errorText(state.error)?.let { ErrorText(it) }
        MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:next"), ButtonRole.Primary) { s.submitEmailCode(code) }
        MetroButton(stringResource(R.string.tg_resend), Modifier.fillMaxWidth().testTag("tg:resend")) { s.resendEmailCode() }
    }
}

@Composable
private fun RegisterPage(state: TgAuth.Register, offline: Boolean, s: TgSession) {
    var first by rememberSaveable { mutableStateOf("") }
    var last by rememberSaveable { mutableStateOf("") }
    Page(R.string.tg_title_register, offline) {
        PageNote(stringResource(R.string.tg_register_note))
        // The terms of service of Telegram are shown to the person who makes the account.
        if (state.terms.isNotBlank()) PageNote(state.terms, Modifier.testTag("tg:terms"))
        MetroTextField(first, { first = it.take(64) }, stringResource(R.string.tg_first_hint), Modifier.testTag("tg:first"), capital = KeyboardCapitalization.Words)
        MetroTextField(last, { last = it.take(64) }, stringResource(R.string.tg_last_hint), Modifier.testTag("tg:last"), capital = KeyboardCapitalization.Words)
        errorText(state.error)?.let { ErrorText(it) }
        MetroButton(stringResource(R.string.tg_register_go), Modifier.fillMaxWidth().testTag("tg:next"), ButtonRole.Primary) { if (first.isNotBlank()) s.register(first, last) }
    }
}

@Composable
private fun QrPage(state: TgAuth.Qr, offline: Boolean, s: TgSession) {
    Page(R.string.tg_title_qr, offline) {
        PageNote(stringResource(R.string.tg_qr_note))
        QrCode(state.link, Modifier.widthIn(max = 280.dp).fillMaxWidth().testTag("tg:qrcode"))
        MetroButton(stringResource(R.string.tg_use_phone), Modifier.fillMaxWidth().testTag("tg:back")) { s.backToPhone() }
    }
}

/** The link of the login as a QR code (zxing, as the wallet): black on a white card, which a scanner needs in every theme. */
@Composable
internal fun QrCode(link: String, modifier: Modifier) {
    val matrix = remember(link) {
        QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L))
    }
    val description = stringResource(R.string.tg_qr_desc)
    Canvas(modifier.aspectRatio(1f).background(Color.White).semantics { contentDescription = description }) {
        val cell = size.width / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.6f, cell + 0.6f))
        }
    }
}

/** What a refusal of Telegram says: a plain line when the code is a known one, and always the code, what Telegram said and the call, so that it can be told what went wrong. */
@Composable
private fun rejectedText(e: TgError.Rejected): String {
    val d = e.detail
    val hint = when {
        d.contains("MESSAGE_TOO_LONG", true) -> R.string.tg_err_toolong
        d.contains("MESSAGE_ID_INVALID", true) || d.contains("MESSAGE_NOT_MODIFIED", true) || d.contains("EDIT_TIME", true) || d.contains("not found", true) -> R.string.tg_err_gone
        e.code == 500 || d.contains("timeout", true) || d.contains("aborted", true) || d.contains("connection", true) || d.contains("network", true) -> R.string.tg_err_net
        else -> null
    }
    val detail = listOf(e.where, "${e.code} $d".trim()).filter { it.isNotEmpty() }.joinToString(": ")
    return (hint?.let { stringResource(it) + " " } ?: stringResource(R.string.tg_err_rejected_head) + " ") + stringResource(R.string.tg_err_rejected_code, detail)
}

/** A drawing and the steps over the pages that sign in: which one is this, of three. */
@Composable
private fun SignInSteps(title: Int) {
    val (step, mark) = when (title) {
        R.string.tg_title_error, R.string.tg_title_ready -> return
        else -> (if (title == R.string.tg_title_phone) 0 else if (title == R.string.tg_title_code) 1 else 2) to (if (title == R.string.tg_title_phone) Mark.Phone else if (title == R.string.tg_title_code) Mark.Send else Mark.Lock)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(88.dp).background(LocalAccent.current, controlShape(radius = 28.dp)), contentAlignment = Alignment.Center) { MarkIcon(mark, 48.dp, color = onAccent()) }
        Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { Box(Modifier.size(if (it == step) 24.dp else 8.dp, 8.dp).background(if (it <= step) LocalAccent.current else LocalMetroColors.current.subtle)) }
        }
    }
}

/** Theme, colour and notices, one after the other. */
@Composable
private fun Welcome(onDone: () -> Unit) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableStateOf(0) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { onDone() }
    DialogFrame(onDone, title = stringResource(R.string.tg_wel_title)) {
        Column(Modifier.testTag("tg:welcome"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PageNote(stringResource(R.string.tg_wel_text))
            when (step) {
                0 -> StyleChooser("tg:welcome:style")
                1 -> listOf(Look.SYSTEM to R.string.ui_theme_system, Look.DARK to R.string.ui_theme_dark, Look.LIGHT to R.string.ui_theme_light).forEach { (mode, label) ->
                    MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag("tg:welcome:theme:$mode"), if (Look.theme == mode) ButtonRole.Primary else ButtonRole.Normal) { Look.chooseTheme(context, mode) }
                }
                2 -> MetroAccents.chunked(7).forEachIndexed { row, colours ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        colours.forEachIndexed { i, c -> Box(Modifier.weight(1f).height(44.dp).background(c).metroPress(onClick = { Look.chooseAccent(context, row * 7 + i) }).testTag("tg:welcome:accent:${row * 7 + i}"), contentAlignment = Alignment.Center) { if (Look.accent == row * 7 + i) MarkIcon(Mark.Check, 20.dp, color = onAccent()) } }
                    }
                }
                else -> MetroButton(stringResource(R.string.tg_wel_notify), Modifier.fillMaxWidth().testTag("tg:welcome:notify"), mark = Mark.Check) {
                    if (android.os.Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) else onDone()
                }
            }
            MetroButton(stringResource(if (step < 3) R.string.tg_wel_next else R.string.tg_wel_done), Modifier.fillMaxWidth().testTag("tg:welcome:next"), ButtonRole.Primary) { if (step < 3) step++ else onDone() }
        }
    }
}
