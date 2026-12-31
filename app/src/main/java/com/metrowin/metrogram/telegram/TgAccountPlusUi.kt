package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.Loading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

// ---- who is let through or kept out of one privacy choice

/** The people and groups let through, and the ones kept out, of the privacy choice [k]; each list is changed by ticking names among the chats. */
@Composable
internal fun PrivacyExceptionsDialog(k: TgPrivacy, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var ex by remember { mutableStateOf<TgExceptions?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    // 0: the lists; 1: choosing who is let through; 2: choosing who is kept out.
    var picking by remember { mutableIntStateOf(0) }
    LaunchedEffect(k) { s.plus.exceptions(k).let { ex = it.value ?: TgExceptions(); error = it.error } }
    val all by s.store.main.collectAsState()
    val now = ex
    fun save(next: TgExceptions) { scope.launch { error = s.plus.setExceptions(k, next); if (error == null) ex = next } }
    if (now == null) { DialogFrame(onClose, title = stringResource(R.string.tg_l22_exc)) { Loading(stringResource(R.string.tg_l20_loading)) }; return }
    val rows = all.filter { it.kind == TgChatKind.Private || it.kind == TgChatKind.Group }
    when (picking) {
        1 -> { ChatPicker(stringResource(R.string.tg_l22_exc_allow), rows.filter { it.id !in now.deny }, now.allow, "tg:pex:in", { save(TgExceptions(it, now.deny - it.toSet())) }) { picking = 0 }; return }
        2 -> { ChatPicker(stringResource(R.string.tg_l22_exc_deny), rows.filter { it.id !in now.allow }, now.deny, "tg:pex:out", { save(TgExceptions(now.allow - it.toSet(), it)) }) { picking = 0 }; return }
    }
    DialogFrame(onClose, title = stringResource(R.string.tg_l22_exc), modifier = Modifier.testTag("tg:pex")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_l22_exc_note))
            errorText(error)?.let { ErrorText(it, "tg:pex:error") }
            MetroText(stringResource(R.string.tg_l22_exc_allow), modifier = Modifier.semantics { heading() }, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            NameRows(now.allow, s, "tg:pex:allow") { id -> save(now.copy(allow = now.allow - id)) }
            MetroButton(stringResource(R.string.tg_l22_exc_add), Modifier.fillMaxWidth().testTag("tg:pex:add:allow")) { picking = 1 }
            MetroText(stringResource(R.string.tg_l22_exc_deny), modifier = Modifier.semantics { heading() }, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            NameRows(now.deny, s, "tg:pex:deny") { id -> save(now.copy(deny = now.deny - id)) }
            MetroButton(stringResource(R.string.tg_l22_exc_add), Modifier.fillMaxWidth().testTag("tg:pex:add:deny")) { picking = 2 }
        }
    }
}

@Composable
private fun NameRows(ids: List<Long>, s: TgSession, tag: String, onRemove: (Long) -> Unit) {
    if (ids.isEmpty()) PageNote(stringResource(R.string.tg_l22_exc_none), Modifier.testTag("$tag:none"))
    ids.forEach { id ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            MetroText(s.plus.label(id), Modifier.weight(1f).testTag("$tag:row"), size = 18.sp, weight = FontWeight.Normal, maxLines = 1)
            MetroText("✕", Modifier.metroPress(onClick = { onRemove(id) }).padding(8.dp).label(R.string.tg_a11y_remove).testTag("$tag:remove"), size = 18.sp, weight = FontWeight.SemiBold)
        }
    }
}

// ---- a new number

/** The new number, then the code Telegram sends to it. The number of the account changes only when the code is right. */
@Composable
internal fun ChangePhoneDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var number by remember { mutableStateOf("+") }
    var code by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<TdApi.AuthenticationCodeInfo?>(null) }
    var changed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<TgError?>(null) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l22_phone), modifier = Modifier.testTag("tg:phone:dialog")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                changed -> {
                    PageNote(stringResource(R.string.tg_l22_phone_done), Modifier.testTag("tg:phone:done"))
                    MetroButton(stringResource(R.string.tg_l20_done), Modifier.fillMaxWidth(), ButtonRole.Primary, onClick = onClose)
                }
                info == null -> {
                    PageNote(stringResource(R.string.tg_l22_phone_note))
                    MetroTextField(number, { number = it.take(24) }, stringResource(R.string.tg_phone_hint), Modifier.testTag("tg:phone:new"), keyboardType = KeyboardType.Phone)
                    errorText(error)?.let { ErrorText(it, "tg:phone:error") }
                    MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:phone:send"), ButtonRole.Primary) {
                        scope.launch { val r = s.plus.sendPhoneCode(number); error = r.error; info = r.value }
                    }
                }
                else -> {
                    PageNote(stringResource(R.string.tg_l22_phone_code, info?.phoneNumber.orEmpty()))
                    MetroTextField(code, { code = it.filter(Char::isDigit).take(12) }, stringResource(R.string.tg_code_hint), Modifier.testTag("tg:phone:code"), keyboardType = KeyboardType.Number)
                    errorText(error)?.let { ErrorText(it, "tg:phone:error") }
                    MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:phone:check"), ButtonRole.Primary) {
                        scope.launch { error = s.plus.checkPhoneCode(code); if (error == null) changed = true }
                    }
                    if (info?.nextType != null) MetroButton(stringResource(R.string.tg_resend), Modifier.fillMaxWidth().testTag("tg:phone:resend")) { scope.launch { error = s.plus.resendPhoneCode() } }
                }
            }
        }
    }
}

// ---- what comes in goes to the gallery

private val VIDEO_LIMITS = listOf(10L shl 20, 50L shl 20, 200L shl 20, 1000L shl 20)

/** For each kind of chat: the pictures and the videos (up to a size) that are written to the gallery as they come in. Off until the person turns it on. */
@Composable
internal fun AutosaveDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<TgAutosaveAll?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    LaunchedEffect(Unit) { s.plus.autosave().let { all = it.value; error = it.error } }
    val now = all
    DialogFrame(onClose, title = stringResource(R.string.tg_l22_auto), modifier = Modifier.testTag("tg:auto")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_l22_auto_note))
            errorText(error)?.let { ErrorText(it, "tg:auto:error") }
            if (now == null) Loading(stringResource(R.string.tg_l20_loading))
            else listOf(TgChatKind.Private to now.private, TgChatKind.Group to now.group, TgChatKind.Channel to now.channel).forEach { (kind, a) ->
                MetroText(stringResource(when (kind) { TgChatKind.Group -> R.string.tg_m_chat_group; TgChatKind.Channel -> R.string.tg_m_chat_channel; else -> R.string.tg_m_chat_private }), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
                fun put(next: TgAutosave) {
                    all = when (kind) { TgChatKind.Group -> now.copy(group = next); TgChatKind.Channel -> now.copy(channel = next); else -> now.copy(private = next) }
                    scope.launch { error = s.plus.setAutosave(kind, next) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Choice(stringResource(R.string.tg_m_cls_photo), a.photos, "tg:auto:${kind.name}:photos", Modifier.weight(1f)) { put(a.copy(photos = !a.photos)) }
                    Choice(stringResource(R.string.tg_m_cls_video), a.videos, "tg:auto:${kind.name}:videos", Modifier.weight(1f)) { put(a.copy(videos = !a.videos)) }
                }
                if (a.videos) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VIDEO_LIMITS.forEach { v -> Choice(sizeText(v), a.maxVideo == v, "tg:auto:${kind.name}:max:${v shr 20}", Modifier.weight(1f)) { put(a.copy(maxVideo = v)) } }
                }
            }
        }
    }
}

// ---- a sound for one chat

/** The sounds kept in the account, one to pick for this chat, or the default. A kept sound can also be taken out of the account here. */
@Composable
internal fun SoundDialog(chatId: Long, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var sounds by remember { mutableStateOf<List<TgSound>?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    var current by remember { mutableStateOf(s.plus.soundOf(chatId)) }
    LaunchedEffect(Unit) { s.plus.sounds().let { sounds = it.value ?: emptyList(); error = it.error } }
    DialogFrame(onClose, title = stringResource(R.string.tg_l22_sound), modifier = Modifier.testTag("tg:sound")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            errorText(error)?.let { ErrorText(it, "tg:sound:error") }
            AddSoundButton(s) { scope.launch { s.plus.sounds().let { sounds = it.value ?: sounds; error = it.error } } }
            Choice(stringResource(R.string.tg_l22_sound_default), current == 0L, "tg:sound:default") { scope.launch { error = s.plus.chatSound(chatId, 0); if (error == null) current = 0 } }
            if (sounds?.isEmpty() == true) PageNote(stringResource(R.string.tg_l22_sound_none), Modifier.testTag("tg:sound:none"))
            sounds.orEmpty().forEach { snd ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Choice(snd.title.ifBlank { "#" + snd.id } + " · " + durationText(snd.seconds), current == snd.id, "tg:sound:item", Modifier.weight(1f)) { scope.launch { error = s.plus.chatSound(chatId, snd.id); if (error == null) current = snd.id } }
                    MetroText("✕", Modifier.metroPress(onClick = { scope.launch { error = s.plus.removeSound(snd.id); if (error == null) sounds = sounds?.filter { it.id != snd.id } } }).padding(8.dp).label(R.string.tg_a11y_remove).testTag("tg:sound:remove"), size = 18.sp, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ---- a contact only for the person

/** A note and a photo that only the person sees for this contact; nothing of it goes to the contact. */
@Composable
internal fun ContactPrivateDialog(userId: Long, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var note by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(userId) { note = s.plus.note(userId) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val out = withContext(Dispatchers.IO) { TgOut.prepare(context, uri, false) }
            if (out == null || out.kind != OutKind.Photo) { error = TgError.Other; return@launch }
            error = s.plus.setPersonalPhoto(userId, out.file.path)
            TgOut.drop(out.file)
        }
    }
    DialogFrame(onClose, title = stringResource(R.string.tg_l22_private), modifier = Modifier.testTag("tg:private")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_l22_private_note))
            MetroTextField(note.orEmpty(), { note = it.take(TgAccountPlus.NOTE_MAX); saved = false }, stringResource(R.string.tg_l22_note_hint), Modifier.testTag("tg:private:note"), capital = KeyboardCapitalization.Sentences)
            if (saved) PageNote(stringResource(R.string.tg_l22_saved), Modifier.testTag("tg:private:saved"))
            errorText(error)?.let { ErrorText(it, "tg:private:error") }
            MetroButton(stringResource(R.string.tg_l22_note_save), Modifier.fillMaxWidth().testTag("tg:private:save"), ButtonRole.Primary) {
                scope.launch { error = s.plus.setNote(userId, note.orEmpty()); saved = error == null }
            }
            MetroButton(stringResource(R.string.tg_l22_photo_pick), Modifier.fillMaxWidth().testTag("tg:private:photo")) { pick.launch("image/*") }
            MetroButton(stringResource(R.string.tg_l22_photo_remove), Modifier.fillMaxWidth().testTag("tg:private:photo:remove")) { scope.launch { error = s.plus.setPersonalPhoto(userId, null) } }
            SuggestToContact(userId, s)
        }
    }
}

// ---- what Telegram suggests

private fun suggestionText(a: TdApi.SuggestedAction): Int? = when (a) {
    is TdApi.SuggestedActionCheckPassword -> R.string.tg_l22_sg_check_password
    is TdApi.SuggestedActionCheckPhoneNumber -> R.string.tg_l22_sg_check_phone
    is TdApi.SuggestedActionSetPassword -> R.string.tg_l22_sg_set_password
    is TdApi.SuggestedActionEnableArchiveAndMuteNewChats -> R.string.tg_l22_sg_archive
    is TdApi.SuggestedActionSetBirthdate -> R.string.tg_l22_sg_birthdate
    is TdApi.SuggestedActionSetProfilePhoto -> R.string.tg_l22_sg_photo
    is TdApi.SuggestedActionSetLoginEmailAddress -> R.string.tg_l22_sg_email
    else -> null
}

/** What Telegram suggests for the account, one line each, with a button to put it away. Nothing is done by itself. */
@Composable
internal fun SuggestionsBlock(s: TgSession) {
    val scope = rememberCoroutineScope()
    val list by s.store.suggested.collectAsState()
    val shown = list.mapNotNull { a -> suggestionText(a)?.let { a to it } }
    if (shown.isEmpty()) return
    Heading(stringResource(R.string.tg_l22_sg_h))
    shown.forEach { (a, text) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            PageNote(stringResource(text), Modifier.weight(1f).testTag("tg:sg:text"))
            MetroText("✕", Modifier.metroPress(onClick = { scope.launch { s.plus.hide(a) } }).padding(8.dp).label(R.string.tg_a11y_remove).testTag("tg:sg:hide"), size = 18.sp, weight = FontWeight.SemiBold)
        }
    }
}
