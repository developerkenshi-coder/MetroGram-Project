package com.metrowin.metrogram.telegram

import androidx.compose.ui.text.input.KeyboardCapitalization
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.TgBirthdayAlarm
import com.metrowin.metrogram.notify.Toggle
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import java.io.File
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A picture the person chose, copied into the private cache so that TDLib or the reader of QR codes can open it; the caller deletes it. */
internal suspend fun copyPicked(context: Context, uri: Uri, name: String): File? = withContext(Dispatchers.IO) {
    runCatching {
        val out = File(context.cacheDir, "camera").apply { mkdirs() }.let { File(it, name) }
        context.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } } ?: return@runCatching null
        out
    }.getOrNull()
}

// ---- own profile (36)

/** The own profile: the photos (the first is the one everybody sees), the name, the few words about you, the public name and the birthday. Telegram checks every change. */
@Composable
fun TgProfilePage(s: TgSession) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = s.store
    // A face is made again at each change of the lists: its file may have come down since.
    @Suppress("UNUSED_VARIABLE") val tick by store.main.collectAsState()
    var data by remember { mutableStateOf<TgMyProfile?>(null) }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var day by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    var deleting by remember { mutableStateOf<Long?>(null) }
    fun load() {
        scope.launch {
            val r = s.profile.load()
            if (r.error != null) error = r.error
            r.value?.let { p ->
                data = p; first = p.first; last = p.last; bio = p.bio; user = p.username
                day = p.birthdate?.day?.toString().orEmpty(); month = p.birthdate?.month?.toString().orEmpty(); year = p.birthdate?.year?.takeIf { it != 0 }?.toString().orEmpty()
            }
        }
    }
    LaunchedEffect(Unit) { load() }
    fun run(f: suspend () -> TgError?) { scope.launch { val e = f(); error = e; note = if (e == null) R.string.tg_pf_saved else null; load() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val f = copyPicked(context, uri, "profile.jpg")
            if (f == null) error = TgError.Other else {
                error = s.profile.addPhoto(f.path)
                note = if (error == null) R.string.tg_pf_saved else null
                f.delete()
            }
            load()
        }
    }
    val photoDesc = stringResource(R.string.tg_pf_photo_desc)
    AccountPage(R.string.tg_pf_title, "tg:pf") {
        error?.let { e -> errorText(if (e is TgError.BadLink) TgError.BadLink else e)?.let { ErrorText(it, "tg:pf:error") } }
        note?.let { PageNote(stringResource(it), Modifier.testTag("tg:pf:note")) }
        PageNote(stringResource(R.string.tg_pf_photos))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            data?.photos.orEmpty().forEach { p ->
                TgAvatar(first, 72.dp, Modifier.metroPress(onClick = { deleting = p.id }).semantics { contentDescription = photoDesc }.testTag("tg:pf:photo:${p.id}"), face = store.faceOfPhoto(p))
            }
        }
        MetroButton(stringResource(R.string.tg_pf_add_photo), Modifier.fillMaxWidth().testTag("tg:pf:add")) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        MetroTextField(first, { first = it.take(64) }, stringResource(R.string.tg_pf_first), Modifier.testTag("tg:pf:first"), capital = KeyboardCapitalization.Words)
        MetroTextField(last, { last = it.take(64) }, stringResource(R.string.tg_pf_last), Modifier.testTag("tg:pf:last"), capital = KeyboardCapitalization.Words)
        MetroButton(stringResource(R.string.tg_pf_save), Modifier.fillMaxWidth().testTag("tg:pf:name")) { run { s.profile.setName(first, last) } }
        MetroTextField(bio, { bio = it.take(TgProfile.MAX_BIO) }, stringResource(R.string.tg_pf_bio), Modifier.testTag("tg:pf:bio"), capital = KeyboardCapitalization.Sentences)
        PageNote(stringResource(R.string.tg_pf_bio_note))
        MetroButton(stringResource(R.string.tg_pf_save), Modifier.fillMaxWidth().testTag("tg:pf:biosave")) { run { s.profile.setBio(bio) } }
        MetroTextField(user, { user = it.take(33) }, stringResource(R.string.tg_pf_username), Modifier.testTag("tg:pf:user"), plain = true)
        PageNote(stringResource(R.string.tg_pf_username_note))
        MetroButton(stringResource(R.string.tg_pf_save), Modifier.fillMaxWidth().testTag("tg:pf:usersave")) { run { s.profile.setUsername(user) } }
        // The public names of the account, when there is more than one: the order of the active ones is the one people see, and a name can be switched off.
        val names = data?.names
        if (names != null && names.activeUsernames.orEmpty().size + names.disabledUsernames.orEmpty().size > 1) {
            PageNote(stringResource(R.string.tg_l12_un_title))
            val active = names.activeUsernames.orEmpty().toList()
            active.forEachIndexed { i, n ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetroText("@$n", Modifier.weight(1f), size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                    if (i > 0) MetroButton(stringResource(R.string.tg_l12_un_up), Modifier.testTag("tg:pf:un:up:$n")) { run { s.profile.reorderUsernames(active.toMutableList().also { it.add(i - 1, it.removeAt(i)) }) } }
                    if (n != names.editableUsername) MetroButton(stringResource(R.string.tg_l12_un_off), Modifier.testTag("tg:pf:un:off:$n")) { run { s.profile.setUsernameActive(n, false) } }
                }
            }
            names.disabledUsernames.orEmpty().forEach { n ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetroText("@$n", Modifier.weight(1f), size = 18.sp, weight = FontWeight.Light, color = LocalMetroColors.current.subtle, maxLines = 1)
                    MetroButton(stringResource(R.string.tg_l12_un_on), Modifier.testTag("tg:pf:un:on:$n")) { run { s.profile.setUsernameActive(n, true) } }
                }
            }
            PageNote(stringResource(R.string.tg_l12_un_note))
        }
        PageNote(stringResource(R.string.tg_pf_birthday))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(day, { day = it.filter(Char::isDigit).take(2) }, stringResource(R.string.tg_pf_day), Modifier.weight(1f).testTag("tg:pf:day"), keyboardType = KeyboardType.Number)
            MetroTextField(month, { month = it.filter(Char::isDigit).take(2) }, stringResource(R.string.tg_pf_month), Modifier.weight(1f).testTag("tg:pf:month"), keyboardType = KeyboardType.Number)
            MetroTextField(year, { year = it.filter(Char::isDigit).take(4) }, stringResource(R.string.tg_pf_year), Modifier.weight(1.4f).testTag("tg:pf:year"), keyboardType = KeyboardType.Number)
        }
        PageNote(stringResource(R.string.tg_pf_birthday_note))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetroButton(stringResource(R.string.tg_pf_save), Modifier.weight(1f).testTag("tg:pf:birthsave")) {
                val d = TgDate(day.toIntOrNull() ?: 0, month.toIntOrNull() ?: 0, year.toIntOrNull() ?: 0)
                if (TgDates.valid(d)) run { s.profile.setBirthdate(d) } else { note = null; error = TgError.Other }
            }
            MetroButton(stringResource(R.string.tg_pf_birthday_remove), Modifier.weight(1f).testTag("tg:pf:birthremove")) { run { s.profile.setBirthdate(null) } }
        }
    }
    deleting?.let { id ->
        ConfirmDialog(stringResource(R.string.tg_pf_delete), stringResource(R.string.tg_pf_photo_desc), stringResource(R.string.tg_pf_delete), "tg:pf:confirm", onYes = { deleting = null; run { s.profile.deletePhoto(id) } }, onNo = { deleting = null })
    }
}

// ---- birthdays (98)

private fun dateText(d: TgDate) = d.day.toString() + " " + Month.of(d.month).getDisplayName(TextStyle.FULL, Locale.getDefault())

/**
 * The birthdays of the contacts that come in the next 30 days, with a button that opens the chat with a greeting already in the box (never sent: the person sends it), and the switch of the
 * daily reminder (off until turned on). The dates are kept on this phone, sealed, and wiped with the rest.
 */
@Composable
fun TgBirthdaysPage(s: TgSession, onOpen: (Long) -> Unit, today: () -> LocalDate = { LocalDate.now() }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val local by s.store.local.data.collectAsState()
    var scanning by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Int?>(null) }
    val template = stringResource(R.string.tg_bd_message)
    val next = TgBirthdays.upcoming(local.birthdays, today())
    AccountPage(R.string.tg_bd_title, "tg:bd") {
        PageNote(stringResource(R.string.tg_bd_note))
        Toggle(stringResource(R.string.tg_bd_remind), local.birthdayRemind, "tg:bd:remind", Modifier.fillMaxWidth()) {
            s.store.local.setBirthdayRemind(!local.birthdayRemind)
            TgBirthdayAlarm.arm(context)
        }
        MetroButton(stringResource(R.string.tg_bd_scan), Modifier.fillMaxWidth().testTag("tg:bd:scan")) {
            if (!scanning) { scanning = true; scope.launch { found = s.birthdays.scan(); scanning = false } }
        }
        if (scanning) PageNote(stringResource(R.string.tg_bd_scanning), Modifier.testTag("tg:bd:scanning"))
        found?.let { PageNote(stringResource(R.string.tg_bd_found, it), Modifier.testTag("tg:bd:found")) }
        if (next.isEmpty()) PageNote(stringResource(R.string.tg_bd_none), Modifier.testTag("tg:bd:none"))
        next.forEach { b ->
            Row(Modifier.fillMaxWidth().testTag("tg:bd:row:${b.userId}"), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    MetroText(b.name, size = 20.sp, maxLines = 1)
                    PageNote(dateText(b.date) + (b.turning?.let { " · " + stringResource(R.string.tg_bd_turning, it) } ?: ""))
                }
                MetroText(if (b.daysLeft == 0) stringResource(R.string.tg_bd_today) else stringResource(R.string.tg_bd_in, b.daysLeft), Modifier.padding(end = 8.dp).testTag("tg:bd:when:${b.userId}"), size = 14.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle)
                MetroButton(stringResource(R.string.tg_bd_write), Modifier.testTag("tg:bd:write:${b.userId}"), ButtonRole.Primary) {
                    scope.launch { s.birthdays.prepareGreeting(b.userId, TgBirthdays.greeting(template, b.name))?.let(onOpen) }
                }
            }
        }
    }
}

// ---- accounts (37)

/** The accounts of this phone: tap one to open it, add another. Each has its own database and key; notifications come for the open one only. */
@Composable
internal fun AccountsSection() {
    val context = LocalContext.current
    val data by remember { TgAccountBook.of(context) }.data.collectAsState()
    var full by remember { mutableStateOf(false) }
    PageNote(stringResource(R.string.tg_ac_title))
    data.slots.forEach { slot ->
        Choice(slot.name.ifBlank { stringResource(R.string.tg_ac_new) }, slot.slot == data.active, "tg:acc:${slot.slot}", Modifier.fillMaxWidth()) { Telegram.switchTo(context, slot.slot) }
    }
    MetroButton(stringResource(R.string.tg_ac_add), Modifier.fillMaxWidth().testTag("tg:acc:add")) { full = !Telegram.addAccount(context) }
    if (full) PageNote(stringResource(R.string.tg_ac_full), Modifier.testTag("tg:acc:full"))
    PageNote(stringResource(R.string.tg_ac_note))
}

// ---- another device (49)

/**
 * Lets another device sign in by its QR code: the person photographs the code (with the camera app) or picks a picture of it, or pastes the link. The code is read on
 * this phone. Nothing is sent before the explicit yes of the question, which says what it means.
 */
@Composable
fun TgLinkDevicePage(s: TgSession) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf<String?>(null) }
    var pasted by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf<Int?>(null) }
    var done by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    var shot by remember { mutableStateOf<File?>(null) }
    fun read(f: File) { scope.launch { val text = withContext(Dispatchers.Default) { TgQrLogin.decodeFile(f.path) }; f.delete(); val l = text?.let(TgQrLogin::clean); if (l == null) bad = R.string.tg_lk_no_code else { bad = null; link = l } } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val f = shot; shot = null; if (ok && f != null) read(f) else f?.let(TgOut::drop) }
    val withCamera = rememberCameraGate { bad = R.string.tg_call_cam_denied }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) scope.launch { copyPicked(context, uri, "qr.jpg")?.let(::read) ?: run { bad = R.string.tg_lk_no_code } } }
    AccountPage(R.string.tg_lk_title, "tg:lk") {
        PageNote(stringResource(R.string.tg_lk_note))
        MetroButton(stringResource(R.string.tg_lk_photo), Modifier.fillMaxWidth().testTag("tg:lk:photo")) {
            withCamera {
                val f = TgOut.cameraTarget(context)
                shot = f
                runCatching { camera.launch(FileProvider.getUriForFile(context, TgOut.authority(context), f)) }.onFailure { shot = null; TgOut.drop(f); bad = R.string.tg_lk_no_app }
            }
        }
        MetroButton(stringResource(R.string.tg_lk_pick), Modifier.fillMaxWidth().testTag("tg:lk:pick")) { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        PageNote(stringResource(R.string.tg_lk_paste))
        MetroTextField(pasted, { v -> pasted = v.take(512); TgQrLogin.clean(v)?.let { link = it; pasted = ""; bad = null } }, "tg://login?token=…", Modifier.testTag("tg:lk:paste"), plain = true)
        bad?.let { ErrorText(stringResource(it), "tg:lk:bad") }
        error?.let { e -> ErrorText(if (e is TgError.CodeExpired || e is TgError.BadLink) stringResource(R.string.tg_lk_expired) else errorText(e).orEmpty(), "tg:lk:error") }
        done?.let { PageNote(stringResource(R.string.tg_lk_done, it), Modifier.testTag("tg:lk:done")) }
    }
    link?.let { l ->
        ConfirmDialog(stringResource(R.string.tg_lk_confirm_title), stringResource(R.string.tg_lk_confirm_text), stringResource(R.string.tg_lk_confirm_yes), "tg:lk:confirm", onYes = {
            link = null
            scope.launch {
                val r = s.account.confirmQr(l)
                error = r.error
                done = r.value?.let { listOf(it.app, it.device).filter(String::isNotBlank).joinToString(" · ") }
            }
        }, onNo = { link = null })
    }
}
