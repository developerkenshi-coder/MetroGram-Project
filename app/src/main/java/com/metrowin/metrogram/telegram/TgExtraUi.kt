package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.rememberDeparture
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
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
import com.metrowin.metrogram.ui.whenText
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

@Composable
private fun Failed(e: TgError?, tag: String) { errorText(e)?.let { ErrorText(it, tag) } }

@Composable
private fun Head(text: Int) = MetroText(stringResource(text), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)

// ---- privacy page: default auto-delete, read time, who may write

private val AUTO_DELETE = listOf(0 to R.string.tg_d_off, 86_400 to R.string.tg_d_1d, 7 * 86_400 to R.string.tg_d_1w, 31 * 86_400 to R.string.tg_d_1m)

@Composable
internal fun PrivacyExtras(s: TgSession) {
    val scope = rememberCoroutineScope()
    var seconds by remember { mutableStateOf<Int?>(null) }
    var read by remember { mutableStateOf<Boolean?>(null) }
    var chats by remember { mutableStateOf<TdApi.NewChatPrivacySettings?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    LaunchedEffect(Unit) {
        seconds = s.extra.defaultAutoDelete().value
        read = s.extra.showReadDate().value
        chats = s.extra.newChats().value
    }
    Failed(error, "tg:d:pri:error")
    seconds?.let { now ->
        Head(R.string.tg_d_autodel)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AUTO_DELETE.forEach { (v, label) ->
                Choice(stringResource(label), now == v, "tg:d:autodel:$v", Modifier.weight(1f)) { scope.launch { error = s.extra.setDefaultAutoDelete(v); if (error == null) seconds = v } }
            }
        }
        PageNote(stringResource(R.string.tg_d_autodel_note))
    }
    read?.let { on ->
        Toggle(stringResource(R.string.tg_d_readdate), on, "tg:d:readdate", Modifier.fillMaxWidth()) { scope.launch { error = s.extra.setShowReadDate(!on); if (error == null) read = !on } }
        PageNote(stringResource(R.string.tg_d_readdate_note))
    }
    chats?.let { c ->
        Toggle(stringResource(R.string.tg_d_anyone), c.allowNewChatsFromUnknownUsers, "tg:d:anyone", Modifier.fillMaxWidth()) {
            val next = !c.allowNewChatsFromUnknownUsers
            scope.launch { error = s.extra.setUnknownMayWrite(next, c); if (error == null) chats = TdApi.NewChatPrivacySettings(next, c.incomingPaidMessageStarCount) }
        }
        PageNote(stringResource(R.string.tg_d_anyone_note))
        Head(R.string.tg_prem_price)
        PremiumOnly(s.store, R.string.tg_why_price) {
            var price by remember { mutableStateOf(c.incomingPaidMessageStarCount.takeIf { it > 0 }?.toString().orEmpty()) }
            MetroTextField(price, { price = it.filter(Char::isDigit).take(5) }, stringResource(R.string.tg_prem_price_hint), Modifier.testTag("tg:prem:price"), keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
            MetroButton(stringResource(R.string.tg_big_save), Modifier.fillMaxWidth().testTag("tg:prem:price:save"), mark = com.metrowin.metrogram.ui.Mark.Check) {
                val stars = price.toLongOrNull() ?: 0
                scope.launch { error = s.extra.setMessagePrice(stars, c); if (error == null) chats = TdApi.NewChatPrivacySettings(c.allowNewChatsFromUnknownUsers, stars) }
            }
        }
    }
}

// ---- two steps: login e-mail, forgotten password

@Composable
internal fun PasswordExtras(s: TgSession, state: TdApi.PasswordState, reload: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<TgError?>(null) }
    var login by remember { mutableStateOf(false) }
    var recovery by remember { mutableStateOf<String?>(null) }
    var askReset by remember { mutableStateOf(false) }
    var declined by remember { mutableIntStateOf(0) }
    Failed(error, "tg:d:two:error")
    if (!state.loginEmailAddressPattern.isNullOrEmpty()) {
        PageNote(stringResource(R.string.tg_d_login_is, state.loginEmailAddressPattern))
        MetroButton(stringResource(R.string.tg_d_login_change), Modifier.fillMaxWidth().testTag("tg:d:login"), mark = com.metrowin.metrogram.ui.Mark.Key) { login = true }
    }
    if (state.hasPassword) {
        if (state.hasRecoveryEmailAddress) MetroButton(stringResource(R.string.tg_d_forgot), Modifier.fillMaxWidth().testTag("tg:d:forgot"), mark = com.metrowin.metrogram.ui.Mark.Key) {
            scope.launch { val r = s.extra.requestRecovery(); error = r.error; recovery = r.value }
        }
        if (state.pendingResetDate > 0) {
            PageNote(stringResource(R.string.tg_d_reset_pending, whenText(state.pendingResetDate * 1000L)))
            MetroButton(stringResource(R.string.tg_d_reset_cancel), Modifier.fillMaxWidth().testTag("tg:d:reset:cancel"), mark = com.metrowin.metrogram.ui.Mark.Close) { scope.launch { error = s.extra.cancelReset(); reload() } }
        } else {
            if (declined > 0) PageNote(stringResource(R.string.tg_d_reset_later, whenText(declined * 1000L)))
            MetroButton(stringResource(R.string.tg_d_reset), Modifier.fillMaxWidth().testTag("tg:d:reset"), ButtonRole.Danger, mark = com.metrowin.metrogram.ui.Mark.Trash) { askReset = true }
        }
    }
    if (askReset) ConfirmDialog(stringResource(R.string.tg_d_reset), stringResource(R.string.tg_d_reset_text), stringResource(R.string.tg_d_reset), "tg:d:ask", {
        askReset = false
        scope.launch { val r = s.extra.resetPassword(); error = r.error; declined = r.value?.takeIf { it < 0 }?.let { -it } ?: 0; reload() }
    }, { askReset = false })
    if (login) LoginEmailDialog(s) { login = false; reload() }
    recovery?.let { pattern -> RecoverDialog(s, pattern) { recovery = null; reload() } }
}

@Composable
private fun LoginEmailDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<TgError?>(null) }
    DialogFrame(onClose, title = stringResource(R.string.tg_d_login_change)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!sent) {
                MetroTextField(email, { email = it.take(128); error = null }, stringResource(R.string.tg_d_email), Modifier.testTag("tg:d:login:mail"), plain = true, keyboardType = KeyboardType.Email)
                MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:d:login:send"), ButtonRole.Primary) {
                    if ('@' in email) scope.launch { error = s.extra.setLoginEmail(email); sent = error == null }
                }
            } else {
                MetroTextField(code, { code = it.take(12); error = null }, stringResource(R.string.tg_code_hint), Modifier.testTag("tg:d:login:code"), plain = true)
                MetroButton(stringResource(R.string.tg_next), Modifier.fillMaxWidth().testTag("tg:d:login:check"), ButtonRole.Primary) {
                    scope.launch { error = s.extra.checkLoginEmail(code); if (error == null) onClose() }
                }
            }
            Failed(error, "tg:d:login:error")
        }
    }
}

@Composable
private fun RecoverDialog(s: TgSession, pattern: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<TgError?>(null) }
    DialogFrame(onClose, title = stringResource(R.string.tg_d_forgot)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_d_code_sent, pattern))
            MetroTextField(code, { code = it.take(12); error = null }, stringResource(R.string.tg_code_hint), Modifier.testTag("tg:d:rec:code"), plain = true)
            MetroTextField(new, { new = it.take(256) }, stringResource(R.string.tg_acc_two_new), Modifier.testTag("tg:d:rec:new"), password = true)
            MetroTextField(hint, { hint = it.take(64) }, stringResource(R.string.tg_acc_two_hint), Modifier.testTag("tg:d:rec:hint"), capital = KeyboardCapitalization.Sentences)
            Failed(error, "tg:d:rec:error")
            // An empty new password would switch the two steps off: that has its own button, with its own question.
            MetroButton(stringResource(R.string.tg_sec_save), Modifier.fillMaxWidth().testTag("tg:d:rec:go"), ButtonRole.Primary) {
                if (code.isNotBlank() && new.isNotEmpty()) scope.launch { error = s.extra.recover(code, new, hint); if (error == null) onClose() }
            }
        }
    }
}

// ---- profile: personal channel, support

@Composable
internal fun ProfileExtras(s: TgSession, onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    var done by remember { mutableStateOf(false) }
    Failed(error, "tg:d:prof:error")
    MetroButton(stringResource(R.string.tg_d_channel), Modifier.fillMaxWidth().testTag("tg:d:channel"), mark = com.metrowin.metrogram.ui.Mark.Send) {
        scope.launch { val r = s.extra.personalChats(); error = r.error; list = r.value }
    }
    MetroButton(stringResource(R.string.tg_d_support), Modifier.fillMaxWidth().testTag("tg:d:support"), mark = com.metrowin.metrogram.ui.Mark.Chat) { scope.launch { s.extra.supportChat()?.let(onOpen) } }
    if (done) PageNote(stringResource(R.string.tg_l22_saved))
    list?.let { rows ->
        DialogFrame({ list = null }, title = stringResource(R.string.tg_d_channel)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rows.isEmpty()) PageNote(stringResource(R.string.tg_d_channel_none))
                (rows + (0L to stringResource(R.string.tg_d_channel_off))).forEach { (id, title) ->
                    MetroButton(title, Modifier.fillMaxWidth().testTag("tg:d:channel:$id"), mark = com.metrowin.metrogram.ui.Mark.Chat) { list = null; scope.launch { error = s.extra.setPersonalChat(id); done = error == null } }
                }
            }
        }
    }
}

// ---- contact: suggest a birthday or a photo (the contact gets a message and decides)

@Composable
internal fun SuggestToContact(userId: Long, s: TgSession) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    var sent by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { photo = copyPicked(context, uri, "suggest.jpg")?.path; if (photo == null) error = TgError.Other }
    }
    MetroButton(stringResource(R.string.tg_d_suggest_birth), Modifier.fillMaxWidth().testTag("tg:d:birth"), mark = com.metrowin.metrogram.ui.Mark.Calendar) { open = !open; sent = false }
    if (open) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(day, { day = it.filter(Char::isDigit).take(2) }, stringResource(R.string.tg_d_day), Modifier.weight(1f).testTag("tg:d:birth:day"), keyboardType = KeyboardType.Number)
            MetroTextField(month, { month = it.filter(Char::isDigit).take(2) }, stringResource(R.string.tg_d_month), Modifier.weight(1f).testTag("tg:d:birth:month"), keyboardType = KeyboardType.Number)
        }
        // Pressing this button is the yes: it sends a message to the contact.
        MetroButton(stringResource(R.string.tg_d_send_suggest), Modifier.fillMaxWidth().testTag("tg:d:birth:send"), ButtonRole.Primary) {
            scope.launch { error = s.extra.suggestBirthdate(userId, day.toIntOrNull() ?: 0, month.toIntOrNull() ?: 0, 0); sent = error == null; if (sent) open = false }
        }
    }
    MetroButton(stringResource(R.string.tg_d_suggest_photo), Modifier.fillMaxWidth().testTag("tg:d:photo"), mark = com.metrowin.metrogram.ui.Mark.Photo) { sent = false; pick.launch("image/*") }
    if (sent) PageNote(stringResource(R.string.tg_d_sent), Modifier.testTag("tg:d:sent"))
    Failed(error, "tg:d:suggest:error")
    photo?.let { path ->
        ConfirmDialog(stringResource(R.string.tg_d_suggest_photo), stringResource(R.string.tg_d_suggest_photo_text), stringResource(R.string.tg_d_send_suggest), "tg:d:ask", {
            photo = null; scope.launch { error = s.extra.suggestPhoto(userId, path); sent = error == null }
        }, { photo = null })
    }
}

// ---- a sound from a file of the phone

@Composable
internal fun AddSoundButton(s: TgSession, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var error by remember { mutableStateOf<TgError?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(context.contentResolver.getType(uri)) ?: "mp3"
            val f = copyPicked(context, uri, "sound.$ext")
            error = if (f == null) TgError.Other else s.extra.addSound(f.path)
            if (error == null) onDone()
        }
    }
    MetroButton(stringResource(R.string.tg_d_sound_add), Modifier.fillMaxWidth().testTag("tg:d:sound:add"), mark = com.metrowin.metrogram.ui.Mark.Speaker) { pick.launch("audio/*") }
    Failed(error, "tg:d:sound:error")
}

// ---- the custom tag of a member

@Composable
internal fun MemberTagEditor(chatId: Long, userId: Long, now: String, s: TgSession, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tag by remember(userId) { mutableStateOf(now) }
    var error by remember { mutableStateOf<TgError?>(null) }
    MetroTextField(tag, { tag = it.take(TgExtra.TAG_MAX) }, stringResource(R.string.tg_d_tag), Modifier.testTag("tg:d:tag"))
    MetroButton(stringResource(R.string.tg_d_tag_save), Modifier.fillMaxWidth().testTag("tg:d:tag:save")) { scope.launch { error = s.extra.setMemberTag(chatId, userId, tag); if (error == null) onDone() } }
    Failed(error, "tg:d:tag:error")
}

// ---- a forum as topics or as one chat

@Composable
internal fun ForumViewToggle(chatId: Long, s: TgSession) {
    val scope = rememberCoroutineScope()
    var on by remember(chatId) { mutableStateOf(s.extra.viewsAsTopics(chatId)) }
    var error by remember { mutableStateOf<TgError?>(null) }
    Toggle(stringResource(R.string.tg_d_as_topics), on, "tg:d:topics", Modifier.fillMaxWidth()) { scope.launch { error = s.extra.setViewAsTopics(chatId, !on); if (error == null) on = !on } }
    Failed(error, "tg:d:topics:error")
}

// ---- the mini app of a bot: asks first, then opens it in the guarded page

@Composable
internal fun BotAppButton(chatId: Long, botId: Long, name: String, s: TgSession) {
    if (!s.extra.hasApp(botId)) return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var ask by remember { mutableStateOf(false) }
    val web = rememberWebApp()
    MetroButton(stringResource(R.string.tg_d_app), Modifier.fillMaxWidth().testTag("tg:d:app"), mark = com.metrowin.metrogram.ui.Mark.Screen) { ask = true }
    if (ask) ConfirmDialog(name, stringResource(R.string.tg_d_app_text), stringResource(R.string.tg_d_app), "tg:d:ask", {
        ask = false
        scope.launch { s.extra.mainApp(chatId, botId)?.takeIf(TgWebGuard::allowed)?.let { web.launch(TgWebAppActivity.intent(context, name, it)) } }
    }, { ask = false })
}

// ---- the bar above a chat with a stranger

@Composable
internal fun StrangerBar(chatId: Long, s: TgSession) {
    // The lists are published again when the bar changes.
    @Suppress("UNUSED_VARIABLE") val rows by s.store.main.collectAsState()
    val bar = s.extra.bar(chatId) ?: return
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf<Int?>(null) }
    var report by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<TgError?>(null) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp).testTag("tg:d:bar"), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (bar.add) MetroButton(stringResource(R.string.tg_d_bar_add), Modifier.testTag("tg:d:bar:add")) { scope.launch { error = s.extra.addContact(bar.userId) } }
        if (bar.share) MetroButton(stringResource(R.string.tg_d_bar_share), Modifier.testTag("tg:d:bar:share")) { ask = R.string.tg_d_bar_share }
        if (bar.block) MetroButton(stringResource(R.string.tg_g_block), Modifier.testTag("tg:d:bar:block"), ButtonRole.Danger) { ask = R.string.tg_g_block }
        if (bar.report) MetroButton(stringResource(R.string.tg_a_report), Modifier.testTag("tg:d:bar:report")) { report = true }
        MetroText("✕", Modifier.metroPress(onClick = { scope.launch { error = s.extra.dismissBar(chatId) } }).padding(10.dp).label(R.string.tg_a11y_remove).testTag("tg:d:bar:close"), size = 18.sp, weight = FontWeight.SemiBold)
    }
    Failed(error, "tg:d:bar:error")
    ask?.let { what ->
        val block = what == R.string.tg_g_block
        ConfirmDialog(stringResource(what), stringResource(if (block) R.string.tg_g_block_text else R.string.tg_d_bar_share_text), stringResource(what), "tg:d:ask", {
            ask = null; scope.launch { if (block) s.info.block(bar.userId, true) else error = s.extra.sharePhone(bar.userId) }
        }, { ask = null })
    }
    if (report) ReportDialog(chatId, emptyList(), s) { report = false }
}

// ---- music on the profile

@Composable
internal fun ProfileMusic(s: TgSession) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<TgError?>(null) }
    val list by produceState(emptyList<TdApi.Audio>(), tick) { value = s.extra.profileMusic().value.orEmpty() }
    if (list.isEmpty()) return
    Head(R.string.tg_d_music)
    list.forEach { a ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MetroText(listOf(a.performer, a.title.ifBlank { a.fileName }).filter { it.isNotBlank() }.joinToString(" - "), Modifier.weight(1f), size = 16.sp, weight = FontWeight.Normal, maxLines = 1)
            MetroText("✕", Modifier.metroPress(onClick = { scope.launch { error = s.extra.removeProfileMusic(a.audio.id); tick++ } }).padding(8.dp).label(R.string.tg_a11y_remove).testTag("tg:d:music:remove"), size = 18.sp, weight = FontWeight.SemiBold)
        }
    }
    Failed(error, "tg:d:music:error")
}

// ---- own sticker packs

/** A picture of the phone made into a sticker: WebP with its longer side 512 pixels. */
private suspend fun stickerFile(context: android.content.Context, uri: Uri): String? = copyPicked(context, uri, "sticker-source")?.let { f ->
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 512) sample *= 2
        val source = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        f.delete()
        source?.let { b ->
            val k = 512f / maxOf(b.width, b.height)
            val out = java.io.File(f.parentFile, "sticker.webp")
            @Suppress("DEPRECATION")
            out.outputStream().use { android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true).compress(android.graphics.Bitmap.CompressFormat.WEBP, 90, it) }
            out.path
        }
    }
}

@Composable
internal fun OwnPacks(s: TgSession) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf("") }
    // The pack that gets the next picked picture; empty for a new one.
    var target by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<TdApi.StickerSetInfo?>(null) }
    var drop by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    val packs by produceState(emptyList<TdApi.StickerSetInfo>(), tick) { value = s.extra.ownPacks().value.orEmpty() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { picture = stickerFile(context, uri); if (picture == null) error = TgError.Other }
    }
    Head(R.string.tg_d_packs)
    MetroTextField(title, { title = it.take(64) }, stringResource(R.string.tg_d_pack_name), Modifier.testTag("tg:d:pack:name"), capital = KeyboardCapitalization.Sentences)
    MetroTextField(emoji, { emoji = it.take(8) }, stringResource(R.string.tg_d_pack_emoji), Modifier.testTag("tg:d:pack:emoji"), plain = true)
    MetroButton(stringResource(R.string.tg_d_pack_new), Modifier.fillMaxWidth().testTag("tg:d:pack:new"), mark = com.metrowin.metrogram.ui.Mark.Add) { if (title.isNotBlank()) { target = ""; pick.launch("image/*") } }
    packs.forEach { p ->
        MetroButton(p.title + " · " + p.size, Modifier.fillMaxWidth().testTag("tg:d:pack:item"), mark = com.metrowin.metrogram.ui.Mark.Smile) { open = p }
    }
    Failed(error, "tg:d:pack:error")
    open?.let { p ->
        val stickers by produceState(emptyList<TdApi.Sticker>(), p.id, tick) { value = s.extra.pack(p.id) }
        DialogFrame({ open = null }, title = p.title) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageNote(stringResource(R.string.tg_d_pack_tap))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    stickers.forEach { st ->
                        TgThumb(s.store.fileOfTd(st.thumbnail?.file ?: st.sticker), 72.dp, st.emoji.orEmpty(), Modifier.metroPress(onClick = { drop = st.sticker.id }).testTag("tg:d:pack:sticker"))
                    }
                }
                MetroButton(stringResource(R.string.tg_d_pack_add), Modifier.fillMaxWidth().testTag("tg:d:pack:add")) { target = p.name; pick.launch("image/*") }
            }
        }
    }
    drop?.let { id ->
        ConfirmDialog(stringResource(R.string.tg_d_pack_drop), stringResource(R.string.tg_d_pack_drop_text), stringResource(R.string.tg_d_pack_drop), "tg:d:ask", {
            drop = null; scope.launch { error = s.extra.removeFromPack(id); tick++ }
        }, { drop = null })
    }
    picture?.let { path ->
        // A pack is public: anyone with its link sees the pictures.
        ConfirmDialog(stringResource(R.string.tg_d_pack_publish), stringResource(R.string.tg_d_pack_publish_text), stringResource(R.string.tg_d_pack_publish), "tg:d:ask", {
            picture = null
            scope.launch { error = if (target.isEmpty()) s.extra.createPack(title, path, emoji) else s.extra.addToPack(target, path, emoji); if (error == null) { title = ""; tick++ } }
        }, { picture = null })
    }
}

// ---- instant view

/** Opens the article of a link in the app; null where there is no page to hold it. */
internal val LocalTgInstant = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }

@Composable
internal fun InstantViewDialog(url: String, s: TgSession, onBrowser: () -> Unit, onClose: () -> Unit, onLink: (String) -> Unit = {}) {
    var loading by remember(url) { mutableStateOf(true) }
    val blocks by produceState<List<TgBlock>?>(null, url) { value = s.extra.instantView(url); loading = false }
    DialogFrame(onClose, title = stringResource(R.string.tg_d_instant)) {
        Column(Modifier.testTag("tg:d:article"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (loading) com.metrowin.metrogram.ui.Loading(stringResource(R.string.tg_l20_loading))
            else if (blocks.isNullOrEmpty()) PageNote(stringResource(R.string.tg_g_nothing))
            blocks.orEmpty().forEach { b ->
                val p = b.photo
                if (p != null) p.shown()?.let { val path = downloaded(it.file); TgPicture(it.file.copy(path = path, done = path != null), p.mini, Modifier.fillMaxWidth().aspectRatio(if (p.w > 0 && p.h > 0) p.w.toFloat() / p.h else 1.5f), 960) }
                else {
                    val ink = if (b.kind == 4) LocalAccent.current else com.metrowin.metrogram.ui.LocalMetroColors.current.foreground
                    val size = when (b.kind) { 1 -> 24f; 2 -> 19f; 3 -> 13f; else -> 16f }
                    // Titles are bold as a whole; the rest keeps the marks of the article.
                    val spans = if (b.kind == 1 || b.kind == 2) b.spans + TgSpan(0, b.text.length, TgStyle.Bold) else b.spans
                    CompositionLocalProvider(LocalTgContent provides s.content) {
                        RichText(b.text, spans, ink, ink, { t -> (t as? TgTarget.Url)?.let { onLink(it.url) } }, size)
                    }
                }
            }
            MetroButton(stringResource(R.string.tg_d_browser), Modifier.fillMaxWidth().testTag("tg:d:article:web"), onClick = onBrowser)
        }
    }
}

// ---- custom emoji and the effect of a touch on an animated one

@Composable
internal fun CustomEmoji(id: Long, fallback: String, content: TgContent?, size: androidx.compose.ui.unit.Dp) {
    val s by produceState<TgSticker?>(null, id) { value = content?.customEmoji(id) }
    val now = s
    val still: @Composable () -> Unit = {
        if (now == null) MetroText(fallback, size = (size.value * 0.75f).sp, weight = FontWeight.Normal)
        else TgThumb(now.thumb ?: now.file, size, fallback, Modifier.testTag("tg:d:emoji"))
    }
    if (now == null || !now.animated || com.metrowin.metrogram.ui.LocalReduceMotion.current) still() else MovingSticker(now, size, still)
}

/** The path of [file] once it is whole; it is asked for when it is not down. */
@Composable
internal fun downloaded(file: TgFile): String? {
    val store = LocalTgStore.current
    var now by remember(file.id) { mutableStateOf(file) }
    SeenDownload(file, 8)
    LaunchedEffect(file.id) {
        var n = 0
        while (!now.done && n++ < 40) { kotlinx.coroutines.delay(250); now = store?.fileNow(now.id) ?: now }
    }
    return now.path?.takeIf { now.done }
}

/** An animated sticker or emoji of either kind (TGS or WebM), with [still] until it can play. */
@Composable
internal fun MovingSticker(s: TgSticker, size: androidx.compose.ui.unit.Dp, still: @Composable () -> Unit) {
    val path = downloaded(s.file) ?: return still()
    if (!s.tgs) return WebmSticker(path, size, still)
    val json by produceState<String?>(null, path) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tgsJson(path) } }
    json?.let { LottieSticker(it, s.emoji, size) } ?: still()
}

@Composable
internal fun AnimatedEmojiTouch(messageId: Long, content: @Composable () -> Unit) {
    val rich = LocalTgContent.current
    val chatId = LocalTgChatId.current
    val scope = rememberCoroutineScope()
    var effect by remember(messageId) { mutableStateOf<TgSticker?>(null) }
    var shots by remember(messageId) { mutableIntStateOf(0) }
    LaunchedEffect(shots) { if (effect != null) { kotlinx.coroutines.delay(3000); effect = null } }
    androidx.compose.foundation.layout.Box(Modifier.metroPress(onClick = { scope.launch { rich?.clickEmoji(chatId, messageId)?.let { effect = it; shots++ } } }).testTag("tg:d:bigemoji"), contentAlignment = Alignment.Center) {
        content()
        effect?.let { EffectPlayer(it) }
    }
}

@Composable
private fun EffectPlayer(s: TgSticker) = MovingSticker(s, 200.dp) {}

/** A Premium sticker: a touch plays its animation over it. */
@Composable
internal fun PremiumSticker(effect: TgFile, content: @Composable () -> Unit) {
    var shots by remember(effect.id) { mutableIntStateOf(0) }
    var on by remember(effect.id) { mutableStateOf(false) }
    LaunchedEffect(shots) { if (shots > 0) { on = true; kotlinx.coroutines.delay(3000); on = false } }
    androidx.compose.foundation.layout.Box(Modifier.metroPress(onClick = { shots++ }).testTag("tg:prem:sticker"), contentAlignment = Alignment.Center) {
        content()
        if (on) EffectPlayer(TgSticker(effect.id, 0, "", effect, null, true, 512, 512, true))
    }
}

// ---- hello stickers in an empty chat

@Composable
internal fun GreetingStickers(s: TgSession, modifier: Modifier = Modifier) {
    val list by produceState(emptyList<TgSticker>()) { value = s.content.greetingStickers() }
    if (list.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(24.dp).testTag("tg:d:greet"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageNote(stringResource(R.string.tg_d_greet))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            list.forEach { st -> TgThumb(st.thumb ?: st.file, 72.dp, st.emoji.ifEmpty { "👋" }, Modifier.metroPress(onClick = { s.content.sendSticker(st) }).testTag("tg:d:greet:item")) }
        }
    }
}

// ---- Saved messages: by source chat, by tag, by words

@Composable
internal fun SavedDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val topics by s.extra.saved.collectAsState()
    var topic by remember { mutableStateOf<TgSavedTopic?>(null) }
    var tag by remember { mutableStateOf<TgSavedTag?>(null) }
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<TgError?>(null) }
    var named by remember { mutableIntStateOf(0) }
    val tags by produceState(emptyList<TgSavedTag>(), named) { value = s.extra.tags() }
    LaunchedEffect(Unit) { s.extra.loadTopics() }
    val listing = topic != null || tag != null || query.isNotBlank()
    val found by produceState<List<TdApi.Message>?>(null, topic?.id, tag, query) {
        value = null
        if (topic != null || tag != null || query.isNotBlank()) {
            if (query.isNotBlank()) kotlinx.coroutines.delay(300)
            val r = s.extra.savedSearch(topic?.id ?: 0, tag?.tag, query); error = r.error; value = r.value
        }
    }
    @Composable
    fun name(t: TgSavedTopic) = if (t.chatId != 0L) s.extra.titleOf(t.chatId) else stringResource(if (t.mine) R.string.tg_d_notes else R.string.tg_d_hidden)
    DialogFrame(onClose, title = stringResource(R.string.tg_d_saved)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(query, { query = it.take(128) }, stringResource(R.string.tg_search_in), Modifier.testTag("tg:d:saved:q"), action = ImeAction.Search)
            if (tags.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                tags.forEach { g -> Choice(listOf(g.emoji, g.label, g.count.toString()).filter { it.isNotBlank() }.joinToString(" "), tag?.tag === g.tag, "tg:d:saved:tag") { tag = if (tag?.tag === g.tag) null else g } }
            }
            tag?.takeIf { isPremium() }?.let { g ->
                var label by remember(g.tag) { mutableStateOf(g.label) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MetroTextField(label, { label = it.take(12) }, stringResource(R.string.tg_prem_tag_name), Modifier.weight(1f).testTag("tg:prem:tag"))
                    MetroButton(stringResource(R.string.tg_big_save), Modifier.testTag("tg:prem:tag:save")) { scope.launch { error = s.extra.nameTag(g.tag, label); if (error == null) named++ } }
                }
            }
            topic?.let { t -> MetroButton("← " + name(t), Modifier.fillMaxWidth().testTag("tg:d:saved:back")) { topic = null } }
            Failed(error, "tg:d:saved:error")
            if (!listing) {
                if (topics.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:d:saved:none"))
                topics.forEach { t ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).metroPress(onClick = { topic = t }).padding(vertical = 4.dp).testTag("tg:d:saved:topic")) {
                            MetroText((if (t.pinned) "📌 " else "") + name(t), size = 18.sp, maxLines = 1)
                            val p = s.extra.preview(t.last)
                            MetroText(lineOf(p.kind, p.text), size = 14.sp, weight = FontWeight.Normal, maxLines = 1)
                        }
                        MetroButton(stringResource(if (t.pinned) R.string.tg_g_unpin else R.string.tg_d_pin), Modifier.testTag("tg:d:saved:pin")) { scope.launch { error = s.extra.pinTopic(t.id, !t.pinned) } }
                    }
                }
                if (topics.isNotEmpty()) MetroButton(stringResource(R.string.tg_d_more), Modifier.fillMaxWidth().testTag("tg:d:saved:more")) { scope.launch { s.extra.loadTopics() } }
            } else {
                if (found?.isEmpty() == true) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:d:saved:noresults"))
                found.orEmpty().forEach { m ->
                    val p = s.extra.preview(m)
                    val from = rememberDeparture()
                    Column(from.mark.fillMaxWidth().metroPress(onClick = { from.go("jump"); s.store.jumpTo(m.id); onClose() }).testTag("tg:d:saved:hit")) {
                        MetroText(whenText(m.date * 1000L), size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                        MetroText(lineOf(p.kind, wordsOf(m.content)?.text?.ifBlank { null } ?: p.text), size = 16.sp, weight = FontWeight.Normal)
                    }
                }
            }
        }
    }
}
