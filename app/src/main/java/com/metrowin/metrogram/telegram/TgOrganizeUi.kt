package com.metrowin.metrogram.telegram

import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.drawscope.rotate
import com.metrowin.metrogram.ui.drawMark
import com.metrowin.metrogram.ui.onAccent
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawBehind
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.Mark
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.CalmRules
import com.metrowin.metrogram.notify.NotifyChannels
import com.metrowin.metrogram.notify.TgReminders
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlin.math.roundToInt

internal fun labelColor(index: Int): Color = MetroAccents[index.coerceIn(0, MetroAccents.lastIndex)]

internal fun swipeLabel(s: TgSwipe): Int = when (s) {
    TgSwipe.None -> R.string.tg_o_swipe_none
    TgSwipe.Archive -> R.string.tg_o_archive
    TgSwipe.Mute -> R.string.tg_o_swipe_mute
    TgSwipe.Pin -> R.string.tg_o_pin_chat
    TgSwipe.Read -> R.string.tg_o_swipe_read
}

/** The chats' list as a view: all of them, one folder of the account, or the chats that carry one label of this phone. */
internal data class TgView(val folder: Int = 0, val label: Int = 0)

/** The folders of the account and the labels of this phone, one line of words to touch; nothing shows when there are none. */
@Composable
internal fun ChatFilters(folders: TgFolders, labels: List<TgLabel>, view: TgView, onFolderMenu: (Int) -> Unit = {}, unread: Map<Int, Int> = emptyMap(), onNew: (() -> Unit)? = null, onView: (TgView) -> Unit) {
    if (folders.items.isEmpty() && labels.isEmpty()) return
    val tabs = folders.items.toMutableList().also { it.add(folders.mainAt.coerceIn(0, it.size), TgFolder(0, "")) }
    val subtle = LocalMetroColors.current.subtle
    val newFolder = stringResource(R.string.tg_l20_new)
    // Where each folder is, so that the line under the chosen one can slide to it.
    val places = remember { androidx.compose.runtime.mutableStateMapOf<Int, Pair<Float, Float>>() }
    val here = if (view.label == 0) places[view.folder] else null
    val at by androidx.compose.animation.core.animateFloatAsState(here?.first ?: 0f, label = "folder")
    val wide by androidx.compose.animation.core.animateFloatAsState(here?.second ?: 0f, label = "folderwidth")
    val line = LocalAccent.current
    // The row goes along with the choice (a swipe on the list, too): the chosen folder comes to the start.
    val scroll = rememberScrollState()
    androidx.compose.runtime.LaunchedEffect(view, here?.first) { here?.let { scroll.animateScrollTo(it.first.toInt()) } }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 24.dp).padding(bottom = 4.dp).drawBehind { if (wide > 0f) drawRect(line, androidx.compose.ui.geometry.Offset(at + 24.dp.toPx() * 0, size.height - 3.dp.toPx()), androidx.compose.ui.geometry.Size(wide, 3.dp.toPx())) }.testTag("tg:filters"), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        tabs.forEach { f ->
            val on = view.label == 0 && view.folder == f.id
            // The picture Telegram gave the folder comes first, and the number of chats with something unread (not silenced) after the name.
            val glyph = folderGlyph(f.icon).let { if (it.isEmpty()) "" else "$it " }
            val count = unread[f.id]?.takeIf { it > 0 }
            Row(
                Modifier.onGloballyPositioned { places[f.id] = it.positionInParent().x to it.size.width.toFloat() }.metroPress(onClick = { onView(TgView(f.id, 0)) }, onLongClick = { if (folders.items.isNotEmpty()) onFolderMenu(f.id) }).padding(vertical = 8.dp).semantics(mergeDescendants = true) { selected = on }.testTag("tg:filter:f${f.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MetroText(if (f.id == 0) stringResource(R.string.tg_o_all) else glyph + f.name, size = listSp(20), weight = if (on) FontWeight.SemiBold else FontWeight.Light, color = if (on) LocalAccent.current else subtle, maxLines = 1)
                count?.let { Box(Modifier.padding(start = 6.dp).background(if (on) line else subtle).padding(horizontal = 5.dp)) { MetroText("$it", size = 13.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else LocalMetroColors.current.background, maxLines = 1) } }
            }
        }
        // A new folder from the list itself (the same editor as in the settings).
        if (onNew != null) Box(Modifier.size(40.dp).metroPress(onClick = onNew).semantics { contentDescription = newFolder }.testTag("tg:filter:new"), contentAlignment = Alignment.Center) { MarkIcon(Mark.Add, 20.dp, color = LocalAccent.current) }
        labels.forEach { l ->
            val on = view.label == l.id
            MetroText(
                "#" + l.name, Modifier.metroPress(onClick = { onView(TgView(0, l.id)) }).padding(vertical = 8.dp).semantics { selected = on }.testTag("tg:filter:l${l.id}"),
                size = listSp(20), weight = if (on) FontWeight.SemiBold else FontWeight.Light, color = labelColor(l.color), maxLines = 1,
            )
        }
    }
}

/**
 * The folders after [id] (0: the list of all chats) moved one place by [d]: their ids and the place of all chats among them; null when it cannot move.
 * Only Premium accounts may move the list of all chats; for the others it keeps its place.
 */
internal fun movedFolders(ids: List<Int>, mainAt: Int, id: Int, d: Int, premium: Boolean): Pair<List<Int>, Int>? {
    val all = if (premium) ids.toMutableList().also { it.add(mainAt.coerceIn(0, it.size), 0) } else ids.toMutableList()
    val i = all.indexOf(id)
    if (i < 0 || i + d !in all.indices) return null
    all.add(i + d, all.removeAt(i))
    return if (premium) all.filter { it != 0 } to all.indexOf(0) else all to mainAt
}

/** Moves the folder [id] (0: the list of all chats) one place by [d] among the folders of the account. */
internal fun moveFolder(store: TgStore, folders: TgFolders, id: Int, d: Int) {
    movedFolders(folders.items.map { it.id }, folders.mainAt, id, d, TgPremium.on.value)?.let { (ids, at) -> store.reorderFolders(ids, at) }
}

/** What a long touch on a folder of the list offers: move it one place, make it the one shown when the person comes back. */
@Composable
internal fun FolderMenu(id: Int, store: TgStore, folders: TgFolders, favorite: Int, onRead: () -> Unit = {}, onEdit: ((Int, Int) -> Unit)? = null, onClose: () -> Unit) {
    val name = if (id == 0) stringResource(R.string.tg_o_all) else folders.items.firstOrNull { it.id == id }?.name.orEmpty()
    DialogFrame(onClose, title = name) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var ordering by remember { mutableStateOf(false) }
            if (folders.items.size > 1) MetroButton(stringResource(R.string.tg_reorder), Modifier.fillMaxWidth().testTag("tg:folmenu:order")) { ordering = true }
            if (ordering) ReorderDialog(folders.items.map { it.id to it.name }, { store.reorderFolders(it, folders.mainAt) }, { ordering = false; onClose() })
            MetroButton(stringResource(R.string.tg_l11_read_all), Modifier.fillMaxWidth().testTag("tg:folmenu:read")) { onRead(); onClose() }
            val premium = isPremium()
            fun can(d: Int) = movedFolders(folders.items.map { it.id }, folders.mainAt, id, d, premium) != null
            if (can(-1)) MetroButton(stringResource(R.string.tg_fol_left), Modifier.fillMaxWidth().testTag("tg:folmenu:left")) { moveFolder(store, folders, id, -1); onClose() }
            if (can(1)) MetroButton(stringResource(R.string.tg_fol_right), Modifier.fillMaxWidth().testTag("tg:folmenu:right")) { moveFolder(store, folders, id, 1); onClose() }
            // Change it, share it by a link, take it away: the folder editor opens on that step.
            if (id != 0 && onEdit != null) {
                MetroButton(stringResource(R.string.tg_l20_edit), Modifier.fillMaxWidth().testTag("tg:folmenu:edit")) { onClose(); onEdit(id, 0) }
                MetroButton(stringResource(R.string.tg_l20_share), Modifier.fillMaxWidth().testTag("tg:folmenu:share")) { onClose(); onEdit(id, 3) }
                MetroButton(stringResource(R.string.tg_delete), Modifier.fillMaxWidth().testTag("tg:folmenu:delete"), ButtonRole.Danger) { onClose(); onEdit(id, 4) }
            }
            MetroButton(stringResource(if (favorite == id) R.string.tg_fol_unfav else R.string.tg_fol_fav), Modifier.fillMaxWidth().testTag("tg:folmenu:fav"), ButtonRole.Primary) {
                store.local.setFavoriteFolder(if (favorite == id) 0 else id); onClose()
            }
        }
    }
}

/** What a touch on "organize" can open from a line of the list or from the information of a chat. */
internal sealed interface OrgDialog {
    val id: Long
    val title: String

    data class Note(override val id: Long, override val title: String) : OrgDialog
    data class Labels(override val id: Long, override val title: String) : OrgDialog
    data class Exceptions(override val id: Long, override val title: String) : OrgDialog

    /** The background of one chat (idea 42). */
    data class Background(override val id: Long, override val title: String) : OrgDialog

    /** Put a chat aside ([messageId] 0) or one message of it. */
    data class Later(override val id: Long, override val title: String, val messageId: Long = 0) : OrgDialog
}

/** The four things kept only on this phone for a chat; a touch asks [onPick] to show the dialog. */
@Composable
internal fun OrgButtons(id: Long, title: String, onPick: (OrgDialog) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroButton(stringResource(R.string.tg_o_note), Modifier.fillMaxWidth().testTag("tg:org:note"), mark = com.metrowin.metrogram.ui.Mark.Text) { onPick(OrgDialog.Note(id, title)) }
        MetroButton(stringResource(R.string.tg_o_labels_pick), Modifier.fillMaxWidth().testTag("tg:org:labels"), mark = com.metrowin.metrogram.ui.Mark.Tag) { onPick(OrgDialog.Labels(id, title)) }
        MetroButton(stringResource(R.string.tg_o_exc), Modifier.fillMaxWidth().testTag("tg:org:exc"), mark = com.metrowin.metrogram.ui.Mark.Bell) { onPick(OrgDialog.Exceptions(id, title)) }
        MetroButton(stringResource(R.string.tg_o_later_add), Modifier.fillMaxWidth().testTag("tg:org:later"), mark = com.metrowin.metrogram.ui.Mark.Clock) { onPick(OrgDialog.Later(id, title)) }
        MetroButton(stringResource(R.string.tg_l7_bg_chat), Modifier.fillMaxWidth().testTag("tg:org:bg"), mark = com.metrowin.metrogram.ui.Mark.Photo) { onPick(OrgDialog.Background(id, title)) }
    }
}

/** The dialog [d] stands for (nothing for null). */
@Composable
internal fun OrgDialogs(d: OrgDialog?, local: TgLocal, onClose: () -> Unit) {
    when (d) {
        null -> {}
        is OrgDialog.Note -> NoteDialog(d, local, onClose)
        is OrgDialog.Labels -> LabelsDialog(d, local, onClose)
        is OrgDialog.Exceptions -> ExceptionsDialog(d, local, onClose)
        is OrgDialog.Background -> ChatBackgroundDialog(d, local, onClose)
        is OrgDialog.Later -> {
            val context = LocalContext.current
            SchedulePicker(
                0, false,
                onPick = { at -> TgReminders.schedule(context, local.readLater(d.id, d.messageId, at, d.title), System.currentTimeMillis()); onClose() },
                onOnline = {}, onClose = onClose,
            )
        }
    }
}

/** The private note of a chat or a person: kept on this phone only, sealed, never sent. */
@Composable
private fun NoteDialog(d: OrgDialog.Note, local: TgLocal, onClose: () -> Unit) {
    var text by remember { mutableStateOf(local.note(d.id)) }
    DialogFrame(onClose, title = stringResource(R.string.tg_o_note)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(d.title, size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            PageNote(stringResource(R.string.tg_o_note_help))
            MetroTextField(text, { text = it.take(TgLocal.MAX_NOTE) }, stringResource(R.string.tg_o_note_hint), Modifier.testTag("tg:note:field"), capital = KeyboardCapitalization.Sentences, singleLine = false)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_o_save), Modifier.weight(1f).testTag("tg:note:save"), ButtonRole.Primary) { local.setNote(d.id, text); onClose() }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:note:no"), onClick = onClose)
            }
        }
    }
}

/** The 21 colours of Windows Phone, to pick one for a label. */
@Composable
internal fun ColorRow(selected: Int, tag: String, onPick: (Int) -> Unit) {
    MetroAccents.chunked(7).forEachIndexed { row, colours ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            colours.forEachIndexed { i, c ->
                val index = row * 7 + i
                Box(Modifier.weight(1f).height(32.dp).background(c).metroPress(onClick = { onPick(index) }).semantics { this.selected = index == selected }.testTag("$tag:$index"), contentAlignment = Alignment.Center) {
                    if (index == selected) Box(Modifier.size(10.dp).background(Color.White))
                }
            }
        }
    }
}

/** A name and a colour make a new label. */
@Composable
private fun LabelAdder(local: TgLocal, tag: String) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableIntStateOf(0) }
    MetroTextField(name, { name = it.take(24) }, stringResource(R.string.tg_o_label_name), Modifier.testTag("$tag:name"), capital = KeyboardCapitalization.Words)
    ColorRow(color, "$tag:color") { color = it }
    MetroButton(stringResource(R.string.tg_o_label_add), Modifier.fillMaxWidth().testTag("$tag:add")) { if (local.addLabel(name, color) != null) name = "" }
}

/** The labels of this phone, each on or off for the chat; a new one can be made here. */
@Composable
private fun LabelsDialog(d: OrgDialog.Labels, local: TgLocal, onClose: () -> Unit) {
    val data by local.data.collectAsState()
    DialogFrame(onClose, title = stringResource(R.string.tg_o_labels_pick)) {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(d.title, size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            PageNote(stringResource(R.string.tg_o_labels_note))
            data.labels.forEach { l ->
                val on = l.id in data.chatLabels[d.id].orEmpty()
                MetroText(
                    (if (on) "✓ " else "") + l.name, Modifier.fillMaxWidth().metroPress(onClick = { local.toggleLabel(d.id, l.id) }).semantics { selected = on }.padding(vertical = 10.dp).testTag("tg:lab:pick:${l.id}"),
                    size = 20.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = labelColor(l.color), maxLines = 1,
                )
            }
            LabelAdder(local, "tg:lab:new")
            MetroButton(stringResource(R.string.tg_c_done), Modifier.fillMaxWidth().testTag("tg:lab:done"), onClick = onClose)
        }
    }
}

@Composable
private fun TriRow(label: Int, value: Int, tag: String, onPick: (Int) -> Unit) {
    PageNote(stringResource(label))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0 to R.string.tg_o_exc_default, 1 to R.string.tg_o_exc_on, 2 to R.string.tg_o_exc_off).forEach { (v, t) -> Choice(stringResource(t), value == v, "$tag:$v", Modifier.weight(1f)) { onPick(v) } }
    }
}

/** The sound and the vibration of one person: a tone of the system and one of the patterns; a plain choice takes the channel away. */
@Composable
private fun PersonalRows(d: OrgDialog.Exceptions, local: TgLocal, per: TgPersonal) {
    val context = LocalContext.current
    var full by remember { mutableStateOf(false) }
    fun set(p: TgPersonal) {
        full = !local.setPersonal(d.id, p.copy(name = d.title))
        NotifyChannels.prune(context, local.data.value.personal)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data ?: return@rememberLauncherForActivityResult
        if (r.resultCode == android.app.Activity.RESULT_OK) set(per.copy(sound = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)?.toString().orEmpty()))
    }
    PageNote(stringResource(R.string.tg_l9_person))
    PageNote(stringResource(R.string.tg_l9_person_note))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MetroButton(stringResource(R.string.tg_l9_person_sound_pick), Modifier.weight(1f).testTag("tg:exc:sound:pick")) {
            runCatching {
                pick.launch(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, per.sound.takeIf { it.isNotEmpty() }?.let(Uri::parse)),
                )
            }
        }
        MetroButton(stringResource(R.string.tg_l9_person_sound_default), Modifier.weight(1f).testTag("tg:exc:sound:default")) { set(per.copy(sound = "")) }
    }
    PageNote(stringResource(R.string.tg_l9_person_vib))
    CalmRules.PATTERNS.indices.toList().chunked(3).forEach { r ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            r.forEach { i -> Choice(stringResource(patternName(i)), per.vib == i, "tg:exc:pat:$i", Modifier.weight(1f)) { set(per.copy(vib = i)) } }
        }
    }
    if (full) PageNote(stringResource(R.string.tg_l9_person_full, CalmRules.MAX_PERSONAL), Modifier.testTag("tg:exc:full"))
}

private fun patternName(i: Int) = when (i) { 1 -> R.string.tg_l9_pat_1; 2 -> R.string.tg_l9_pat_2; 3 -> R.string.tg_l9_pat_3; 4 -> R.string.tg_l9_pat_4; 5 -> R.string.tg_l9_pat_5; else -> R.string.tg_l9_pat_0 }

/** What differs for this chat: the sound, the words of the notification, the vibration. The silence itself is Telegram's setting (the chat actions and the information have it). */
@Composable
private fun ExceptionsDialog(d: OrgDialog.Exceptions, local: TgLocal, onClose: () -> Unit) {
    val data by local.data.collectAsState()
    val p = data.prefs[d.id] ?: TgChatPref()
    DialogFrame(onClose, title = stringResource(R.string.tg_o_exc)) {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MetroText(d.title, size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
            PageNote(stringResource(R.string.tg_o_exc_help))
            TriRow(R.string.tg_o_exc_sound, p.sound, "tg:exc:sound") { local.setPref(d.id, p.copy(sound = it)) }
            TriRow(R.string.tg_o_exc_preview, p.preview, "tg:exc:preview") { local.setPref(d.id, p.copy(preview = it)) }
            TriRow(R.string.tg_o_exc_vibration, p.vibration, "tg:exc:vibration") { local.setPref(d.id, p.copy(vibration = it)) }
            // L9: a VIP chat passes the focus and the quiet; a person has a sound and a vibration of their own (one channel of Android each).
            PageNote(stringResource(R.string.tg_l9_vip_chat))
            Choice(stringResource(if (d.id in data.vips) R.string.tg_o_exc_on else R.string.tg_o_exc_off), d.id in data.vips, "tg:exc:vip", Modifier.fillMaxWidth()) { local.setVip(d.id, d.id !in data.vips) }
            if (d.id > 0) PersonalRows(d, local, data.personal[d.id] ?: TgPersonal())
            MetroButton(stringResource(R.string.tg_c_done), Modifier.fillMaxWidth().padding(top = 6.dp).testTag("tg:exc:done"), onClick = onClose)
        }
    }
}

/** What a long touch on a line of the list offers: read or unread, pin, silence, archive, and what is kept on this phone only. */
@Composable
internal fun ChatActions(row: TgChatRow, inArchive: Boolean, store: TgStore, onOrg: (OrgDialog) -> Unit, onClose: () -> Unit, onDelete: ((Long) -> Unit)? = null, onSelect: (() -> Unit)? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var muting by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val group = row.kind == TgChatKind.Group || row.kind == TgChatKind.Channel
    if (deleting && onDelete != null) {
        ConfirmDialog(stringResource(if (group) R.string.tg_l27_leave else R.string.tg_l27_del_chat), stringResource(if (group) R.string.tg_l27_leave_text else R.string.tg_l27_del_chat_text), stringResource(if (group) R.string.tg_l27_leave else R.string.tg_l27_del_chat), "tg:chatact:del", { onClose(); onDelete(row.id) }, { deleting = false })
        return
    }
    val unread = row.unread > 0 || row.markedUnread
    DialogFrame(onClose, title = row.title) {
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).testTag("tg:chatact"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var ordering by remember { mutableStateOf(false) }
            val pinnedRows = (if (inArchive) store.archive else store.main).collectAsState().value.filter { it.pinned }
            if (row.pinned && pinnedRows.size > 1) MetroButton(stringResource(R.string.tg_reorder), Modifier.fillMaxWidth().testTag("tg:chatact:order")) { ordering = true }
            if (ordering) ReorderDialog(pinnedRows.map { it.id to it.title }, { store.orderPinned(it, inArchive) }, { ordering = false; onClose() })
            if (onSelect != null) MetroButton(stringResource(R.string.tg_u_select), Modifier.fillMaxWidth().testTag("tg:chatact:select")) { onClose(); onSelect() }
            // An answer, or a voice message, without opening the chat first.
            if (!row.saved && row.kind != TgChatKind.Channel) {
                var quick by remember { mutableStateOf("") }
                MetroTextField(quick, { quick = it.take(TgStore.MAX_TEXT) }, stringResource(R.string.tg_cp_quick), Modifier.testTag("tg:chatact:quick"))
                if (quick.isNotBlank()) MetroButton(stringResource(R.string.tg_send), Modifier.fillMaxWidth().testTag("tg:chatact:send"), ButtonRole.Primary) { store.send(quick, to = row.id); onClose() }
                if (voiceSupported()) MetroButton(stringResource(R.string.tg_cp_voice_msg), Modifier.fillMaxWidth().testTag("tg:chatact:voice")) { onClose(); com.metrowin.metrogram.notify.TgOpen.voice.value = row.id; com.metrowin.metrogram.notify.TgOpen.go(row.id, 0) }
            }
            MetroButton(stringResource(if (unread) R.string.tg_o_mark_read else R.string.tg_o_mark_unread), Modifier.fillMaxWidth().testTag("tg:chatact:read")) { onClose(); if (unread) store.markRead(row.id) else store.markUnread(row.id) }
            MetroButton(stringResource(if (row.pinned) R.string.tg_o_unpin_chat else R.string.tg_o_pin_chat), Modifier.fillMaxWidth().testTag("tg:chatact:pin")) { onClose(); store.pinChat(row.id, !row.pinned, inArchive) }
            MetroButton(stringResource(if (inArchive) R.string.tg_o_unarchive else R.string.tg_o_archive), Modifier.fillMaxWidth().testTag("tg:chatact:archive")) { onClose(); store.archive(row.id, !inArchive); com.metrowin.metrogram.ui.MetroToast.undo(context, R.string.tg_u_archived, R.string.tg_u_undo) { store.archive(row.id, inArchive) } }
            if (row.muted) MetroButton(stringResource(R.string.tg_g_mute_off), Modifier.fillMaxWidth().testTag("tg:chatact:unmute")) { onClose(); store.mute(row.id, 0) }
            else if (!muting) MetroButton(stringResource(R.string.tg_o_mute), Modifier.fillMaxWidth().testTag("tg:chatact:mute")) { muting = true }
            else TgMute.choices.chunked(3).forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.forEach { sec -> Choice(stringResource(muteLabel(sec)), false, "tg:chatact:mute:$sec", Modifier.weight(1f)) { onClose(); store.mute(row.id, sec) } }
                    repeat(3 - r.size) { Box(Modifier.weight(1f)) }
                }
            }
            OrgButtons(row.id, row.title) { onClose(); onOrg(it) }
            if (onDelete != null && !row.saved) MetroButton(stringResource(if (group) R.string.tg_l27_leave else R.string.tg_l27_del_chat), Modifier.fillMaxWidth().testTag("tg:chatact:delete"), ButtonRole.Danger) { deleting = true }
        }
    }
}

// ---- the pages

/**
 * A line that follows the finger sideways and, let go past [LIMIT] dp, does what the person chose for that side. A side with no action is left to whoever is above (the pivot turns): the touch
 * is not taken until it goes the way of a side that has an action.
 */
@Composable
internal fun Modifier.swipeRow(left: Boolean, right: Boolean, onLeft: () -> Unit, onRight: () -> Unit, leftMark: Mark? = null, rightMark: Mark? = null, leftWord: String? = null, rightWord: String? = null): Modifier {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    if (!left && !right) return this
    val limit = with(LocalDensity.current) { LIMIT.dp.toPx() }
    var dx by remember { mutableFloatStateOf(0f) }
    val band = LocalAccent.current
    val goLeft by rememberUpdatedState(onLeft)
    val goRight by rememberUpdatedState(onRight)
    return this.pointerInput(left, right) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var taken = false
            val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> if (over > 0 && right || over < 0 && left) { taken = true; change.consume(); dx = over } }
            if (first != null && taken) {
                // Own loop: another handler above (the pager) may have taken a move, and the line must still follow the finger to its end.
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                    if (!change.pressed) break
                    dx = (dx + change.positionChange().x).coerceIn(-limit * 1.4f, limit * 1.4f)
                    change.consume()
                }
                if (dx <= -limit && left) goLeft() else if (dx >= limit && right) goRight()
            }
            dx = 0f
        }
    }.drawBehind {
        // The room the line leaves fills with the accent: deeper once letting go does it.
        if (dx != 0f) drawRect(swipeColour(if (dx < 0) leftMark else rightMark, band).copy(alpha = if (kotlin.math.abs(dx) >= limit) 1f else 0.45f), androidx.compose.ui.geometry.Offset(if (dx < 0) size.width + dx else 0f, 0f), androidx.compose.ui.geometry.Size(kotlin.math.abs(dx), size.height))
        val sign = if (dx < 0) leftMark else rightMark
        if (sign != null && kotlin.math.abs(dx) > 32.dp.toPx()) {
            val at = androidx.compose.ui.geometry.Offset(if (dx < 0) size.width + dx / 2 else dx / 2, size.height / 2)
            // The arrow of an answer turns into place as the line is pulled.
            val turn = if (sign == Mark.Reply) -90f * (1f - kotlin.math.abs(dx) / limit).coerceIn(0f, 1f) else 0f
            val word = if (dx < 0) leftWord else rightWord
            val said = word?.takeIf { kotlin.math.abs(dx) >= 56.dp.toPx() && size.height >= 56.dp.toPx() }?.let { measurer.measure(it, androidx.compose.ui.text.TextStyle(color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp)) }
            val lift = if (said != null) androidx.compose.ui.geometry.Offset(0f, 8.dp.toPx()) else androidx.compose.ui.geometry.Offset.Zero
            rotate(turn, at - lift) { drawMark(sign, at - lift, 24.dp.toPx(), androidx.compose.ui.graphics.Color.White) }
            said?.let { drawText(it, topLeft = androidx.compose.ui.geometry.Offset(at.x - it.size.width / 2f, at.y + 6.dp.toPx())) }
        }
    }.offset { IntOffset(dx.roundToInt(), 0) }
}

private const val LIMIT = 72

/** Each thing a swipe does has its own colour (of the palette of Windows Phone), so that it is known before letting go. */
private fun swipeColour(mark: Mark?, accent: androidx.compose.ui.graphics.Color) = when (mark) {
    Mark.Archive -> com.metrowin.metrogram.ui.MetroAccents[16]
    Mark.Moon -> com.metrowin.metrogram.ui.MetroAccents[18]
    Mark.Pin -> com.metrowin.metrogram.ui.MetroAccents[12]
    Mark.Check -> com.metrowin.metrogram.ui.MetroAccents[2]
    Mark.Trash -> com.metrowin.metrogram.ui.Danger
    else -> accent
}

/** The choices of the list of chats: what a swipe does, the rule of the archive, and the doors to the folders, the labels and the things to read later. */
@Composable
internal fun TgOrganizePage(s: TgSession, onRoute: (TgRoute) -> Unit) {
    val data by s.store.local.data.collectAsState()
    AccountPage(R.string.tg_o_organize_title, "tg:org") {
        PageNote(stringResource(R.string.tg_o_organize_note))
        PageNote(stringResource(R.string.tg_o_swipe_left))
        SwipeChoices(data.swipeLeft, "tg:org:left") { s.store.local.setSwipe(it, data.swipeRight) }
        PageNote(stringResource(R.string.tg_o_swipe_right))
        SwipeChoices(data.swipeRight, "tg:org:right") { s.store.local.setSwipe(data.swipeLeft, it) }
        PageNote(stringResource(R.string.tg_o_swipe_help))
        Choice(stringResource(R.string.tg_o_archive_rule), data.archiveRule, "tg:org:rule", Modifier.fillMaxWidth()) {
            s.store.local.setArchiveRule(!data.archiveRule)
            if (!data.archiveRule) s.store.applyArchiveRule()
        }
        PageNote(stringResource(R.string.tg_o_archive_rule_note))
        // The rules that Telegram keeps for the account (the same on every device).
        var rules by remember { mutableStateOf<TgArchiveRules?>(null) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { rules = s.lists.archiveRules() }
        rules?.let { r ->
            PageNote(stringResource(R.string.tg_l11_ar_title))
            Choice(stringResource(R.string.tg_l11_ar_new), r.newFromStrangers, "tg:org:ar:new", Modifier.fillMaxWidth()) { val n = r.copy(newFromStrangers = !r.newFromStrangers); scope.launch { if (s.lists.setArchiveRules(n)) rules = n } }
            Choice(stringResource(R.string.tg_l11_ar_unmuted), r.keepUnmuted, "tg:org:ar:unmuted", Modifier.fillMaxWidth()) { val n = r.copy(keepUnmuted = !r.keepUnmuted); scope.launch { if (s.lists.setArchiveRules(n)) rules = n } }
            Choice(stringResource(R.string.tg_l11_ar_folders), r.keepFolders, "tg:org:ar:folders", Modifier.fillMaxWidth()) { val n = r.copy(keepFolders = !r.keepFolders); scope.launch { if (s.lists.setArchiveRules(n)) rules = n } }
        }
        MetroButton(stringResource(R.string.tg_o_folders), Modifier.fillMaxWidth().testTag("tg:org:folders")) { onRoute(TgRoute.Folders) }
        MetroButton(stringResource(R.string.tg_o_labels), Modifier.fillMaxWidth().testTag("tg:org:labelspage")) { onRoute(TgRoute.Labels) }
        MetroButton(stringResource(R.string.tg_o_later), Modifier.fillMaxWidth().testTag("tg:org:laterpage")) { onRoute(TgRoute.Later) }
    }
}

@Composable
private fun SwipeChoices(now: TgSwipe, tag: String, onPick: (TgSwipe) -> Unit) {
    TgSwipe.entries.chunked(3).forEach { r ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            r.forEach { sw -> Choice(stringResource(swipeLabel(sw)), now == sw, "$tag:${sw.name}", Modifier.weight(1f)) { onPick(sw) } }
            repeat(3 - r.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** The folders of the account in their order, which can be changed here: Telegram keeps the order, so it is the same on every device. */
@Composable
internal fun TgFoldersPage(s: TgSession) {
    val f by s.store.folders.collectAsState()
    val tabs = f.items.toMutableList().also { it.add(f.mainAt.coerceIn(0, it.size), TgFolder(0, "")) }
    fun move(i: Int, d: Int) = moveFolder(s.store, f, tabs[i].id, d)
    // The folder being made (0) or changed; the suggested folders.
    var editing by remember { mutableStateOf<Int?>(null) }
    var ideas by remember { mutableStateOf(false) }
    editing?.let { FolderEditor(it, s) { editing = null } }
    if (ideas) FolderIdeasDialog(s) { ideas = false }
    AccountPage(R.string.tg_o_folders, "tg:fol") {
        PageNote(stringResource(R.string.tg_o_folders_note))
        if (f.items.isEmpty()) PageNote(stringResource(R.string.tg_o_folders_none), Modifier.testTag("tg:fol:none"))
        tabs.forEachIndexed { i, t ->
            if (f.items.isNotEmpty()) Row(Modifier.fillMaxWidth().testTag("tg:fol:row"), verticalAlignment = Alignment.CenterVertically) {
                MetroText(
                    if (t.id == 0) stringResource(R.string.tg_o_all) else t.name,
                    Modifier.weight(1f).then(if (t.id == 0) Modifier else Modifier.metroPress(onClick = { editing = t.id }).testTag("tg:fol:edit")), size = 22.sp, weight = FontWeight.Light, maxLines = 1,
                )
                if (t.id != 0) {
                    MetroButton("↑", Modifier.size(56.dp, 48.dp).label(R.string.tg_a11y_up).testTag("tg:fol:up"), onClick = { move(i, -1) })
                    MetroButton("↓", Modifier.padding(start = 6.dp).size(56.dp, 48.dp).label(R.string.tg_a11y_down).testTag("tg:fol:down"), onClick = { move(i, 1) })
                }
            }
        }
        MetroButton(stringResource(R.string.tg_l20_new), Modifier.fillMaxWidth().testTag("tg:fol:new"), ButtonRole.Primary) { editing = 0 }
        MetroButton(stringResource(R.string.tg_l20_ideas), Modifier.fillMaxWidth().testTag("tg:fol:ideas")) { ideas = true }
    }
}

/** The labels of this phone: made, recoloured and taken away here; they stay on this phone. */
@Composable
internal fun TgLabelsPage(s: TgSession) {
    val data by s.store.local.data.collectAsState()
    AccountPage(R.string.tg_o_labels, "tg:labs") {
        PageNote(stringResource(R.string.tg_o_labels_note))
        if (data.labels.isEmpty()) PageNote(stringResource(R.string.tg_o_labels_none), Modifier.testTag("tg:labs:none"))
        data.labels.forEach { l ->
            Column(Modifier.fillMaxWidth().testTag("tg:labs:row"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetroText("#" + l.name, size = 22.sp, weight = FontWeight.SemiBold, color = labelColor(l.color), maxLines = 1)
                ColorRow(l.color, "tg:labs:c${l.id}") { s.store.local.recolorLabel(l.id, it) }
                MetroButton(stringResource(R.string.tg_delete), Modifier.fillMaxWidth().testTag("tg:labs:remove"), ButtonRole.Danger) { s.store.local.removeLabel(l.id) }
            }
        }
        LabelAdder(s.store.local, "tg:labs:new")
    }
}

/** The chats and messages put aside for later, soonest first: open one, or tick it off (its reminder goes). */
@Composable
internal fun TgLaterPage(s: TgSession, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val data by s.store.local.data.collectAsState()
    AccountPage(R.string.tg_o_later, "tg:later") {
        PageNote(stringResource(R.string.tg_o_later_note))
        if (data.later.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:later:none"))
        data.later.forEach { l ->
            val msg by produceState<TgBubble?>(null, l.id) { value = if (l.messageId != 0L) s.organize.preview(l.chatId, l.messageId) else null }
            val due = l.at * 1000 <= System.currentTimeMillis()
            Column(Modifier.fillMaxWidth().testTag("tg:later:row"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MetroText(l.title.ifBlank { stringResource(R.string.app_name) }, size = 20.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                if (l.messageId >= 0) MetroText(stringResource(if (msg?.outgoing == true) R.string.tg_o_wait_them else R.string.tg_o_wait_me), size = 12.sp, weight = FontWeight.SemiBold, maxLines = 1)
                msg?.let { MetroText(lineOf(it.kind, it.text), Modifier.testTag("tg:later:text"), size = 16.sp, weight = FontWeight.Normal, maxLines = 3) }
                MetroText(
                    (if (due) stringResource(R.string.tg_o_later_due) + " · " else "") + DateUtils.formatDateTime(context, l.at * 1000, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL),
                    Modifier.testTag("tg:later:when"), size = 12.sp, weight = FontWeight.SemiBold, color = if (due) LocalAccent.current else LocalMetroColors.current.subtle, maxLines = 1,
                )
                fun opened() { onOpen(l.chatId); if (l.messageId > 0) s.store.jumpWhenOpen(l.chatId, l.messageId) }
                fun later(seconds: Long) { TgReminders.schedule(context, s.store.local.readLater(l.chatId, l.messageId, System.currentTimeMillis() / 1000 + seconds, l.title)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetroButton(stringResource(R.string.tg_o_later_open), Modifier.weight(1f).testTag("tg:later:open"), ButtonRole.Primary) { opened() }
                    MetroButton(stringResource(R.string.tg_o_later_done), Modifier.weight(1f).testTag("tg:later:done")) { TgReminders.cancel(context, l.id); s.store.local.doneLater(l.id) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetroButton(stringResource(R.string.tg_o_later_hour), Modifier.weight(1f).testTag("tg:later:hour")) { later(3_600) }
                    MetroButton(stringResource(R.string.tg_o_later_tomorrow), Modifier.weight(1f).testTag("tg:later:tomorrow")) { later(86_400) }
                }
            }
        }
    }
}
