package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.chip
import com.metrowin.metrogram.ui.ThemeStyle
import com.metrowin.metrogram.ui.LocalStyle
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.titled
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.Mark
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the user picked and has not sent yet: places to read ([uris]) or a photo just taken ([shot]); [fixedFile] when it can only go as a file. */
private data class Picked(val uris: List<Uri>, val shot: File?, val fixedFile: Boolean, val ready: TgOutgoing? = null)

/** The attach button of the conversation: [open] shows the list of what can be sent, [dialogs] draws the lists and questions that follow. */
internal class Attach(val open: () -> Unit, val dialogs: @Composable () -> Unit, val replace: (Long) -> Unit = {}, /** Files dropped on the conversation: they go to the same question as the ones of the gallery. */ val drop: (List<Uri>) -> Unit = {})

/**
 * Sending things other than words: photos and videos from the gallery (the picker of the system, so no permission for the storage), a file (the document
 * picker), a photo from the camera app, the place of the phone, a contact. Each goes through [TgOut], which keeps copies only in the private cache.
 * The permission for the place is asked at the first use, after a touch, and the place is sent only after the user saw it and said yes.
 */
@Composable
internal fun rememberAttach(store: TgStore, replyTo: () -> Long, privateChat: () -> Boolean = { false }, kind: () -> TgChatKind? = { null }, boxText: () -> String = { "" }, boxSent: () -> Unit = {}, bots: () -> List<Pair<String, () -> Unit>> = { emptyList() }, insert: (String) -> Unit = {}, replace: (String) -> Unit = {}): Attach {
    val context = LocalContext.current
    val content = LocalTgContent.current
    var pollOpen by remember { mutableStateOf(false) }
    var checkOpen by remember { mutableStateOf(false) }
    var emojiOpen by remember { mutableStateOf(false) }
    var aiOpen by remember { mutableStateOf(false) }
    var richOpen by remember { mutableStateOf(false) }
    var diceOpen by remember { mutableStateOf(false) }
    var liveMode by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Picked?>(null) }
    var caption by remember { mutableStateOf("") }
    var asFile by remember { mutableStateOf(false) }
    var spoiler by remember { mutableStateOf(false) }
    var once by remember { mutableStateOf(false) }
    var above by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TgOutgoing?>(null) }
    var replacing by remember { mutableStateOf(0L) }
    var working by remember { mutableStateOf(false) }
    var inCamera by remember { mutableStateOf<File?>(null) }
    var trimming by remember { mutableStateOf<Uri?>(null) }
    var note by remember { mutableStateOf<Int?>(null) }
    var place by remember { mutableStateOf<Location?>(null) }
    var contacts by remember { mutableStateOf(false) }
    var shot by remember { mutableStateOf<File?>(null) }
    // What was already written in the box becomes the caption, and leaves the box (and the draft) when it is sent.
    var fromBox by remember { mutableStateOf(false) }
    LaunchedEffect(picked != null) {
        if (picked == null) return@LaunchedEffect
        val box = boxText().takeIf { it.length <= TgStore.MAX_CAPTION }.orEmpty()
        fromBox = caption.isEmpty() && box.isNotEmpty()
        if (fromBox) caption = box
    }
    LaunchedEffect(note) { note?.let { com.metrowin.metrogram.ui.MetroToast.show(context, it); note = null } }

    val fetchPlace = {
        note = R.string.tg_loc_wait
        TgOut.place(context) { loc -> if (loc == null) note = R.string.tg_loc_none else place = loc }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) { picked = Picked(uris, null, false); caption = ""; asFile = false; spoiler = false; once = false; above = false }
    }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { picked = Picked(listOf(uri), null, true); caption = ""; asFile = true; spoiler = false; once = false; above = false }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = shot
        shot = null
        if (ok && f != null) { picked = Picked(emptyList(), f, false); caption = ""; asFile = false; spoiler = false; once = false; above = false } else f?.let(TgOut::drop)
    }
    val replacer = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = replacing
        replacing = 0
        if (uri != null && id != 0L) scope.launch {
            val out = withContext(Dispatchers.IO) { TgOut.prepare(context, uri, false) }
            if (out == null || out.kind == OutKind.Doc) { out?.let { TgOut.drop(it.file) }; note = R.string.tg_m_replace_failed } else store.replaceMedia(id, out)
        }
    }
    var recordRound by remember { mutableStateOf<java.io.File?>(null) }
    val micForRound = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) recordRound = TgOut.roundTarget(context) else com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_mic_denied)
    }
    val withCamera = rememberCameraGate { note = R.string.tg_call_cam_denied }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) fetchPlace() else note = R.string.tg_loc_denied
    }
    val explainPlace = com.metrowin.metrogram.ui.rememberExplained(R.string.tg_wp2_perm_place) { locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }

    fun cancelPick() { picked?.shot?.let(TgOut::drop); picked?.ready?.let { TgOut.drop(it.file) }; picked = null }
    fun isPhoto(p: Picked): Boolean = p.shot != null || p.ready != null ||
        p.uris.singleOrNull()?.let { context.contentResolver.getType(it)?.let { m -> m.startsWith("image/") && m != "image/gif" } } == true

    val dialogs: @Composable () -> Unit = {
        if (menu) DialogFrame({ menu = false }, title = stringResource(R.string.tg_attach)) {
            RecentPhotos { uris -> menu = false; picked = Picked(uris, null, false); caption = ""; asFile = false; spoiler = false; once = false; above = false }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 3) {
                AttachTile(stringResource(R.string.tg_att_gallery), Modifier.weight(1f).testTag("tg:att:gallery"), Mark.Photo) {
                    menu = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                AttachTile(stringResource(R.string.tg_att_file), Modifier.weight(1f).testTag("tg:att:file"), Mark.File) { menu = false; documents.launch(arrayOf("*/*")) }
                AttachTile(stringResource(R.string.tg_att_camera), Modifier.weight(1f).testTag("tg:att:camera"), Mark.Camera) {
                    menu = false
                    withCamera {
                        val f = TgOut.cameraTarget(context)
                        shot = f
                        if (cameraFacing(context, false) != null) inCamera = f
                        else runCatching { camera.launch(FileProvider.getUriForFile(context, TgOut.authority(context), f)) }.onFailure { shot = null; TgOut.drop(f); note = R.string.tg_no_app }
                    }
                }
                // Recorded here (front camera first, at most a minute); it goes as a round message with no tags or times.
                AttachTile(stringResource(R.string.tg_m_att_round), Modifier.weight(1f).testTag("tg:att:round"), Mark.Round) {
                    menu = false
                    withCamera {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) recordRound = TgOut.roundTarget(context)
                        else micForRound.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
                AttachTile(stringResource(R.string.tg_att_place), Modifier.weight(1f).testTag("tg:att:place"), Mark.Place) {
                    menu = false
                    liveMode = false
                    val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (ok) fetchPlace() else explainPlace()
                }
                // The place that goes on being sent for a while: the permission is asked now, at this touch, and the service shows a notification with a button to stop.
                if (content != null && kind() != TgChatKind.Secret) AttachTile(stringResource(R.string.tg_r_att_live), Modifier.weight(1f).testTag("tg:att:live"), Mark.Live) {
                    menu = false
                    liveMode = true
                    val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (ok) fetchPlace() else explainPlace()
                }
                if (content != null && kind() != TgChatKind.Secret) AttachTile(stringResource(R.string.tg_r_att_poll), Modifier.weight(1f).testTag("tg:att:poll"), Mark.Poll) { menu = false; pollOpen = true }
                if (content != null && kind() != TgChatKind.Secret) AttachTile(stringResource(R.string.tg_l23_att_check), Modifier.weight(1f).testTag("tg:att:check"), Mark.Tasks) { menu = false; checkOpen = true }
                if (content != null && kind() != TgChatKind.Secret) AttachTile(stringResource(R.string.tg_l23_dice), Modifier.weight(1f).testTag("tg:att:dice"), Mark.Die) { menu = false; diceOpen = true }
                if (content != null && kind() != TgChatKind.Secret) AttachTile(stringResource(R.string.tg_prem_emoji), Modifier.weight(1f).testTag("tg:att:emoji"), Mark.Add) { menu = false; emojiOpen = true }
                if (content != null && kind() != TgChatKind.Secret) AttachTile(stringResource(R.string.tg_prem_ai), Modifier.weight(1f).testTag("tg:att:ai"), Mark.Add) { menu = false; aiOpen = true }
                if (content != null && kind() != TgChatKind.Secret) AttachTile(stringResource(R.string.tg_prem_rich), Modifier.weight(1f).testTag("tg:att:rich"), Mark.Add) { menu = false; richOpen = true }
                if (kind() != TgChatKind.Secret) bots().forEach { (name, open) -> AttachTile(name, Modifier.weight(1f).testTag("tg:att:bot"), Mark.Add) { menu = false; open() } }
                AttachTile(stringResource(R.string.tg_att_contact), Modifier.weight(1f).testTag("tg:att:contact"), Mark.Person) { menu = false; contacts = true }
                AttachTile(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:att:no"), Mark.Close) { menu = false }
            }
        }
        recordRound?.let { raw ->
            RoundScreen(raw) { shot ->
                recordRound = null
                if (shot == null) TgOut.drop(raw) else scope.launch {
                    val out = withContext(Dispatchers.IO) { TgOut.prepareRound(context, shot) }
                    if (out == null) note = R.string.tg_m_round_failed else store.sendMedia(listOf(out), "", replyTo())
                }
            }
        }
        inCamera?.let { f ->
            CameraScreen(f) { ok ->
                inCamera = null
                shot = null
                if (ok != null) { picked = Picked(emptyList(), ok, false); caption = ""; asFile = false; spoiler = false; once = false; above = false } else TgOut.drop(f)
            }
        }
        picked?.let { p ->
            val count = if (p.shot != null || p.ready != null) 1 else p.uris.size
            DialogFrame(::cancelPick, title = stringResource(R.string.tg_send_title)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetroText(pluralText(count), size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:send:count"))
                    val whole = p.ready?.file ?: p.shot
                    if (whole != null) rememberFileImage(whole.path, 800)?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxWidth().heightIn(max = 220.dp).testTag("tg:send:preview"), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
                    else androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(p.uris.size) { i ->
                            phoneThumb(p.uris[i], 600)?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.size(if (p.uris.size == 1) 220.dp else 96.dp).testTag("tg:send:preview"), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
                        }
                    }
                    if (!p.fixedFile) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(false to R.string.tg_send_compressed, true to R.string.tg_send_asfile).forEach { (file, label) ->
                            val on = asFile == file
                            Box(
                                Modifier.weight(1f).semantics { selected = on }.metroPress(onClick = { asFile = file }).chip(on, LocalAccent.current, LocalMetroColors.current.foreground).padding(vertical = 8.dp).testTag(if (file) "tg:send:asfile" else "tg:send:compressed"),
                                contentAlignment = Alignment.Center,
                            ) { MetroText(stringResource(label), size = 14.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else LocalMetroColors.current.foreground) }
                        }
                    }
                    // A document cannot be hidden: the toggle is for pictures and videos only.
                    if (!asFile && !p.fixedFile) Box(
                        Modifier.fillMaxWidth().metroPress(onClick = { spoiler = !spoiler; if (spoiler) once = false }).chip(spoiler, LocalAccent.current, LocalMetroColors.current.foreground).padding(vertical = 8.dp).testTag("tg:send:spoiler"),
                        contentAlignment = Alignment.Center,
                    ) { MetroText(stringResource(R.string.tg_spoiler), size = 14.sp, weight = FontWeight.SemiBold, color = if (spoiler) onAccent() else LocalMetroColors.current.foreground) }
                    if (!asFile && !p.fixedFile && isPhoto(p)) MetroButton(stringResource(R.string.tg_m_ed_edit), Modifier.fillMaxWidth().testTag("tg:send:edit")) {
                        if (working) return@MetroButton
                        working = true
                        scope.launch {
                            val out = withContext(Dispatchers.IO) {
                                p.ready ?: if (p.shot != null) TgOut.prepareCamera(context, p.shot, false) else TgOut.prepare(context, p.uris.single(), false)
                            }
                            working = false
                            if (out == null) note = R.string.tg_send_failed else { picked = Picked(emptyList(), null, false, out); editing = out }
                        }
                    }
                    if (!asFile && !p.fixedFile && p.uris.singleOrNull()?.let { context.contentResolver.getType(it)?.startsWith("video/") } == true) MetroButton(stringResource(R.string.tg_trim), Modifier.fillMaxWidth().testTag("tg:send:trim")) { trimming = p.uris.single() }
                    // Seen once: private chats only, alone, and not together with the spoiler (the one is stronger).
                    if (!asFile && !p.fixedFile && count == 1 && privateChat()) Column {
                        Box(
                            Modifier.fillMaxWidth().metroPress(onClick = { once = !once; if (once) spoiler = false }).chip(once, LocalAccent.current, LocalMetroColors.current.foreground).padding(vertical = 8.dp).testTag("tg:send:once"),
                            contentAlignment = Alignment.Center,
                        ) { MetroText(stringResource(R.string.tg_m_once), size = 14.sp, weight = FontWeight.SemiBold, color = if (once) onAccent() else LocalMetroColors.current.foreground) }
                        if (once) MetroText(stringResource(R.string.tg_m_once_note), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                    }
                    MetroTextField(caption, { caption = it.take(TgStore.MAX_CAPTION) }, stringResource(R.string.tg_send_caption), Modifier.testTag("tg:send:caption"), capital = KeyboardCapitalization.Sentences)
                    // The words over the picture or video (a document has no picture to put them over).
                    if (!asFile && !p.fixedFile) Box(
                        Modifier.fillMaxWidth().metroPress(onClick = { above = !above }).chip(above, LocalAccent.current, LocalMetroColors.current.foreground).padding(vertical = 8.dp).testTag("tg:send:above"),
                        contentAlignment = Alignment.Center,
                    ) { MetroText(stringResource(R.string.tg_l11_cap_above), size = 14.sp, weight = FontWeight.SemiBold, color = if (above) onAccent() else LocalMetroColors.current.foreground) }
                    MetroText(stringResource(R.string.tg_send_exif), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetroButton(stringResource(R.string.tg_send), Modifier.weight(1f).testTag("tg:send:go"), ButtonRole.Primary) {
                            if (working) return@MetroButton
                            working = true
                            scope.launch {
                                val outs = withContext(Dispatchers.IO) {
                                    if (p.ready != null) listOf(p.ready) else if (p.shot != null) listOfNotNull(TgOut.prepareCamera(context, p.shot, asFile)) else p.uris.mapNotNull { TgOut.prepare(context, it, asFile || p.fixedFile) }
                                }
                                working = false
                                picked = null
                                if (outs.size < count) note = R.string.tg_send_failed
                                if (outs.isNotEmpty()) store.sendMedia(outs.map { it.hidden(spoiler && !asFile).once(once && !asFile && privateChat()) }, caption, replyTo(), captionAbove = above && !asFile)
                                if (outs.isNotEmpty() && fromBox) boxSent()
                            }
                        }
                        MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:send:no"), onClick = ::cancelPick)
                    }
                }
            }
        }
        trimming?.let { uri ->
            TrimDialog(uri, onDone = { cut ->
                trimming = null
                if (cut == null) note = R.string.tg_trim_failed else picked = picked?.copy(uris = listOf(FileProvider.getUriForFile(context, TgOut.authority(context), cut)))
            }, onClose = { trimming = null })
        }
        editing?.let { out ->
            TgPhotoEditor(
                out.file,
                onDone = { e ->
                    editing = null
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            if (!e.changed) out else {
                                val to = TgOut.target(context, "send", "photo.jpg")
                                val dims = TgPhotoEdit.save(out.file, to, e)
                                if (dims == null) { TgOut.drop(to); null } else { TgOut.drop(out.file); TgOutgoing(to, OutKind.Photo, dims.first, dims.second, 0) }
                            }
                        }
                        if (saved == null) note = R.string.tg_send_failed else picked = Picked(emptyList(), null, false, saved)
                    }
                },
                onCancel = { editing = null },
            )
        }
        if (emojiOpen && content != null) PremiumEmojiDialog(store, content, insert) { emojiOpen = false }
        if (aiOpen && content != null) PremiumAiDialog(store, boxText(), content.language(), replace) { aiOpen = false }
        if (richOpen) PremiumRichDialog(store, boxText(), { store.sendContent(it, replyTo()); boxSent() }) { richOpen = false }
        if (checkOpen && content != null) ChecklistDialog(onSend = { d -> content.sendChecklist(d, replyTo()) }, onClose = { checkOpen = false })
        if (diceOpen && content != null) DiceDialog(onThrow = { e -> content.throwDie(e, replyTo()) }, onClose = { diceOpen = false })
        if (pollOpen && content != null) PollDialog(kind() == TgChatKind.Channel, onSend = { d -> content.sendPoll(d, replyTo()) }, onClose = { pollOpen = false })
        place?.takeIf { liveMode && content != null }?.let { loc ->
            LiveDialog(
                String.format(Locale.ROOT, "%.5f, %.5f", loc.latitude, loc.longitude),
                onStart = { seconds ->
                    place = null
                    liveMode = false
                    scope.launch {
                        if (content?.startLive(seconds, loc.latitude, loc.longitude, loc.accuracy.toDouble()) == true) runCatching { ContextCompat.startForegroundService(context, android.content.Intent(context, TgLiveService::class.java)) }
                        else note = R.string.tg_r_live_failed
                    }
                },
                onClose = { place = null; liveMode = false },
            )
        }
        place?.takeIf { !liveMode || content == null }?.let { loc ->
            DialogFrame({ place = null }, title = stringResource(R.string.tg_place_title)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetroText(String.format(Locale.ROOT, "%.5f, %.5f", loc.latitude, loc.longitude), size = 18.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:place:here"))
                    MetroText(stringResource(R.string.tg_place_ask), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetroButton(stringResource(R.string.tg_send), Modifier.weight(1f).testTag("tg:place:send"), ButtonRole.Primary) { store.sendLocation(loc.latitude, loc.longitude); place = null }
                        MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:place:no")) { place = null }
                    }
                }
            }
        }
        if (contacts) {
            val list by store.contacts.collectAsState()
            LaunchedEffect(Unit) { store.loadContacts() }
            DialogFrame({ contacts = false }, title = stringResource(R.string.tg_att_contact)) {
                var find by remember { mutableStateOf("") }
                MetroTextField(find, { find = it.take(60) }, stringResource(R.string.tg_search), Modifier.padding(bottom = 8.dp).testTag("tg:contactpick:find"), action = ImeAction.Search)
                val withPhone = list.orEmpty().filter { it.phone.isNotBlank() && (it.name.contains(find.trim(), true) || it.phone.contains(find.trim())) }
                if (withPhone.isEmpty()) MetroText(stringResource(R.string.tg_no_results), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                LazyColumn(Modifier.heightIn(max = 360.dp).testTag("tg:contactpick")) {
                    items(withPhone, key = { it.id }) { c ->
                        Row(Modifier.fillMaxWidth().metroPress(onClick = { contacts = false; store.sendContact(c.id) }).padding(vertical = 8.dp).testTag("tg:contactpick:item"), verticalAlignment = Alignment.CenterVertically) {
                            TgAvatar(c.name, 36.dp, face = c.face)
                            Box(Modifier.size(10.dp))
                            Column {
                                MetroText(c.name, size = 18.sp, weight = FontWeight.Light, maxLines = 1)
                                MetroText(c.phone, size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
    return Attach({ menu = true }, dialogs, { id -> replacing = id; replacer.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) { uris ->
        if (uris.isNotEmpty() && picked == null) { picked = Picked(uris, null, false); caption = ""; asFile = false; spoiler = false; once = false; above = false }
    }
}

/** The manifest declares CAMERA (video calls), so Android now refuses the camera app's intents until it is granted: asked here at the first use. */
@Composable
internal fun rememberCameraGate(denied: () -> Unit): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var then by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) then?.invoke() else denied(); then = null }
    val explainCamera = com.metrowin.metrogram.ui.rememberExplained(R.string.tg_wp2_perm_cam) { ask.launch(Manifest.permission.CAMERA) }
    return { run ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) run() else { then = run; explainCamera() }
    }
}

@Composable
private fun pluralText(n: Int): String = if (n == 1) stringResource(R.string.tg_send_one) else stringResource(R.string.tg_send_many, n)

/**
 * The microphone button: hold it to record, slide to the left to cancel, let go to send. The permission for the microphone is asked at the first touch only (that touch
 * does not record). A recording under a second, or one that is not OGG with Opus, is thrown away. [onRecording] tells the box whether it records and whether a let go would cancel.
 */
@Composable
internal fun MicButton(recorder: VoiceRecorder, onVoice: (TgVoice) -> Unit, onRecording: (Boolean, Boolean) -> Unit, modifier: Modifier = Modifier, onLocked: () -> Unit = {}, word: String? = null) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_mic_denied)
    }
    val explain = com.metrowin.metrogram.ui.rememberExplained(R.string.tg_wp2_perm_mic) { permission.launch(Manifest.permission.RECORD_AUDIO) }
    val accent = LocalAccent.current
    val label = word ?: stringResource(R.string.tg_att_voice)
    var held by remember { mutableStateOf(false) }
    var loud by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(held) { while (held) { loud = recorder.level(); delay(80) }; loud = 0f }
    val swell = androidx.compose.animation.core.animateFloatAsState(if (held) 0.25f + loud * 0.75f else 0f, label = "voice")
    Box(
        modifier.size(48.dp).drawBehind { if (swell.value > 0f) drawCircle(accent.copy(alpha = 0.3f), size.minDimension / 2 * (1f + swell.value)) }.border(2.dp, accent, com.metrowin.metrogram.ui.controlShape(radius = 26.dp)).semantics { contentDescription = label }.pointerInput(recorder) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    explain()
                    waitForUpOrCancellation()
                    return@awaitEachGesture
                }
                if (!recorder.start()) {
                    com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_mic_failed)
                    waitForUpOrCancellation()
                    return@awaitEachGesture
                }
                onRecording(true, false)
                held = true
                var cancel = false
                var lock = false
                while (true) {
                    val event = awaitPointerEvent()
                    val at = event.changes.first().position
                    cancel = at.x - down.position.x < -80.dp.toPx()
                    // Slide up to go on without holding: the recording is kept open and its bar has pause, stop and cancel.
                    if (at.y - down.position.y < -80.dp.toPx() && !cancel) lock = true
                    onRecording(true, cancel)
                    event.changes.forEach { it.consume() }
                    if (event.changes.none { it.pressed }) break
                }
                held = false
                onRecording(false, false)
                // A tap records nothing worth sending: it says how to do it.
                if (cancel) recorder.cancel() else if (lock) onLocked() else recorder.stop()?.let(onVoice) ?: com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_u_hold)
            }
        }.testTag(if (word == null) "tg:mic" else "tg:walkie"),
        contentAlignment = Alignment.Center,
    ) {
        // While held: the lock above the finger, where sliding up keeps the recording going.
        if (held && word == null) MarkIcon(Mark.Lock, 24.dp, Modifier.offset(y = (-64).dp).testTag("tg:mic:lock"), accent)
        if (word == null) MarkIcon(Mark.Mic, 24.dp, color = accent)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MarkIcon(Mark.Mic, 32.dp, color = accent)
            MetroText(word.lowercase(), size = 22.sp, color = accent, maxLines = 1)
        }
    }
}

/** What the box of the conversation says while it records: the time and how to cancel. */
@Composable
internal fun RecordingBar(cancelling: Boolean, modifier: Modifier = Modifier, paused: Boolean = false, hint: Boolean = true, level: () -> Float = { 0f }, /** Asked to the recorder, so that locking does not start the count again. */ spoken: () -> Long = { 0L }) {
    var seconds by remember { mutableStateOf((spoken() / 1000).toInt()) }
    LaunchedEffect(Unit) { while (true) { delay(100); seconds = (spoken() / 1000).toInt() } }
    val heard = remember { androidx.compose.runtime.mutableStateListOf<Float>() }
    LaunchedEffect(paused) { while (!paused) { delay(100); heard.add(level()); if (heard.size > 24) heard.removeAt(0) } }
    val ink = com.metrowin.metrogram.ui.Danger
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("tg:recording"), verticalAlignment = Alignment.CenterVertically) {
        val still = com.metrowin.metrogram.ui.LocalReduceMotion.current
        val beat = if (paused || still) 1f else androidx.compose.animation.core.rememberInfiniteTransition(label = "rec").animateFloat(1f, 0.35f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "rec").value
        MetroText((if (paused) "❚❚ " else "● ") + durationText(seconds), Modifier.graphicsLayer { alpha = beat }, size = 18.sp, weight = FontWeight.SemiBold, color = com.metrowin.metrogram.ui.Danger)
        // On hold the locked bar needs the room for its word.
        if (!paused) androidx.compose.foundation.Canvas(Modifier.padding(start = 10.dp).width(if (hint) 72.dp else 40.dp).height(28.dp)) {
            val step = size.width / 24
            heard.toList().forEachIndexed { i, v -> val h = maxOf(2.dp.toPx(), v * size.height); drawRect(ink, androidx.compose.ui.geometry.Offset(i * step, (size.height - h) / 2), androidx.compose.ui.geometry.Size(step * 0.6f, h)) }
        }
        if (paused) MetroText(stringResource(R.string.tg_m_rec_paused), Modifier.padding(start = 12.dp).testTag("tg:recording:paused"), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
        else if (hint) Column(Modifier.padding(start = 12.dp)) {
            MetroText(
                "‹ " + stringResource(if (cancelling) R.string.tg_rec_release else R.string.tg_rec_slide), Modifier.testTag("tg:recording:hint"),
                size = 14.sp, weight = FontWeight.Normal, color = if (cancelling) com.metrowin.metrogram.ui.Danger else LocalMetroColors.current.subtle, maxLines = 1,
            )
            if (!cancelling) Row(verticalAlignment = Alignment.CenterVertically) {
                MarkIcon(Mark.Lock, 14.dp, Modifier.padding(end = 4.dp), LocalMetroColors.current.subtle)
                MetroText(stringResource(R.string.tg_m_rec_lock), Modifier.testTag("tg:recording:lock"), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
            }
        }
    }
}

/** One thing that can be attached: a tile in the accent with its sign and its name. */
@Composable
private fun AttachTile(label: String, modifier: Modifier, mark: Mark, onClick: () -> Unit) {
    val name = label.titled()
    val press = modifier.metroPress(onClick = onClick)
    when (LocalStyle.current) {
        ThemeStyle.Classic -> Column(modifier.height(96.dp).background(LocalAccent.current).metroPress(onClick = onClick).padding(8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { MarkIcon(mark, 32.dp, color = onAccent()) }
            MetroText(name, size = 13.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 2)
        }
        // iOS: a round button in a colour of its own for each, the name under it.
        ThemeStyle.Glass -> Column(press.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val tint = IOS_TINTS[mark.ordinal % IOS_TINTS.size]
            Box(Modifier.size(60.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) { MarkIcon(mark, 28.dp, color = Color.White) }
            MetroText(name, size = 12.sp, weight = FontWeight.Normal, maxLines = 2, textAlign = TextAlign.Center)
        }
        ThemeStyle.Droid -> Column(press.height(92.dp).background(LocalAccent.current.copy(alpha = 0.18f), controlShape(radius = 28.dp)).padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            MarkIcon(mark, 30.dp, color = LocalAccent.current)
            MetroText(name, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private val IOS_TINTS = listOf(Color(0xFF007AFF), Color(0xFF34C759), Color(0xFFFF9500), Color(0xFFFF2D55), Color(0xFFAF52DE), Color(0xFF00A9C0))
