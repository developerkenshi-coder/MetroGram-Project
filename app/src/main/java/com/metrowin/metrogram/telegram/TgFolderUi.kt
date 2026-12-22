package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.Loading
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.launch

/** Chats in rows, each ticked or not; a touch asks [onToggle]. */
@Composable
private fun ChatTicks(rows: List<TgChatRow>, picked: List<Long>, tag: String, onToggle: (Long) -> Unit) {
    rows.forEach { r ->
        val on = r.id in picked
        MetroText(
            (if (on) "✓ " else "") + r.title, Modifier.fillMaxWidth().semantics { selected = on }.metroPress(onClick = { onToggle(r.id) }).padding(vertical = 8.dp).testTag(tag),
            size = 20.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Light, color = if (on) LocalAccent.current else LocalMetroColors.current.foreground, maxLines = 1,
        )
    }
}

private fun List<Long>.toggle(id: Long) = if (id in this) this - id else this + id

/** Chooses chats among [rows]; only the yes of "done" gives the choice back. */
@Composable
internal fun ChatPicker(title: String, rows: List<TgChatRow>, start: List<Long>, tag: String, onDone: (List<Long>) -> Unit, onClose: () -> Unit) {
    var picked by remember { mutableStateOf(start) }
    DialogFrame(onClose, title = title) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column { ChatTicks(rows, picked, "$tag:row") { picked = picked.toggle(it) } }
            MetroButton(stringResource(R.string.tg_l20_done), Modifier.fillMaxWidth().testTag("$tag:done"), ButtonRole.Primary) { onDone(picked); onClose() }
        }
    }
}

/** Makes ([id] 0) or changes a folder of the account: its name, the chats and kinds of chat it holds, and what it leaves out; it can also be shared or taken away from here. */
@Composable
internal fun FolderEditor(id: Int, s: TgSession, start: Int = 0, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf<TgFolderDraft?>(if (id == 0) TgFolderDraft() else null) }
    LaunchedEffect(id) { if (id != 0) draft = s.folders.load(id) }
    // 0: nothing open; 1: the chats of the folder; 2: the chats left out; 3: the links; 4: taking it away.
    var open by remember { mutableIntStateOf(start) }
    val all by s.store.main.collectAsState()
    val d = draft
    if (d == null) { DialogFrame(onClose, title = stringResource(R.string.tg_o_folders)) { Loading(stringResource(R.string.tg_l20_loading)) }; return }
    when (open) {
        1 -> { ChatPicker(stringResource(R.string.tg_l20_pick_in), all.filter { it.id !in d.excluded }, d.included, "tg:fed:in", { draft = d.copy(included = it, pinned = d.pinned.filter { p -> p in it }) }) { open = 0 }; return }
        2 -> { ChatPicker(stringResource(R.string.tg_l20_pick_out), all.filter { it.id !in d.included }, d.excluded, "tg:fed:out", { draft = d.copy(excluded = it) }) { open = 0 }; return }
        // Opened on the step from the menu of the folder: leaving that step closes the editor too.
        3 -> { if (d.canShare) { FolderShareDialog(id, d, s) { if (start == 3) onClose() else open = 0 }; return } else open = 0 }
        4 -> { FolderDeleteDialog(id, d.name, s, onDone = onClose) { if (start == 4) onClose() else open = 0 }; return }
    }
    DialogFrame(onClose, title = stringResource(if (id == 0) R.string.tg_l20_new else R.string.tg_l20_edit)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(d.name, { draft = d.copy(name = it.take(FOLDER_NAME_MAX)) }, stringResource(R.string.tg_l20_name), Modifier.testTag("tg:fed:name"), capital = KeyboardCapitalization.Words)
            MetroText(stringResource(R.string.tg_l20_include), modifier = Modifier.semantics { heading() }, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice(stringResource(R.string.tg_l20_contacts), d.contacts, "tg:fed:contacts", Modifier.weight(1f)) { draft = d.copy(contacts = !d.contacts) }
                Choice(stringResource(R.string.tg_l20_noncontacts), d.nonContacts, "tg:fed:noncontacts", Modifier.weight(1f)) { draft = d.copy(nonContacts = !d.nonContacts) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice(stringResource(R.string.tg_l20_groups), d.groups, "tg:fed:groups", Modifier.weight(1f)) { draft = d.copy(groups = !d.groups) }
                Choice(stringResource(R.string.tg_l20_channels), d.channels, "tg:fed:channels", Modifier.weight(1f)) { draft = d.copy(channels = !d.channels) }
                Choice(stringResource(R.string.tg_l20_bots), d.bots, "tg:fed:bots", Modifier.weight(1f)) { draft = d.copy(bots = !d.bots) }
            }
            MetroButton(stringResource(R.string.tg_l20_chats_n, d.included.size), Modifier.fillMaxWidth().testTag("tg:fed:in"), onClick = { open = 1 })
            MetroText(stringResource(R.string.tg_l20_leave_out), modifier = Modifier.semantics { heading() }, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice(stringResource(R.string.tg_l20_muted), d.excludeMuted, "tg:fed:muted", Modifier.weight(1f)) { draft = d.copy(excludeMuted = !d.excludeMuted) }
                Choice(stringResource(R.string.tg_l20_read), d.excludeRead, "tg:fed:read", Modifier.weight(1f)) { draft = d.copy(excludeRead = !d.excludeRead) }
                Choice(stringResource(R.string.tg_l20_archived), d.excludeArchived, "tg:fed:archived", Modifier.weight(1f)) { draft = d.copy(excludeArchived = !d.excludeArchived) }
            }
            MetroButton(stringResource(R.string.tg_l20_out_n, d.excluded.size), Modifier.fillMaxWidth().testTag("tg:fed:out"), onClick = { open = 2 })
            if (!d.valid) PageNote(stringResource(R.string.tg_l20_invalid), Modifier.testTag("tg:fed:invalid"))
            MetroButton(stringResource(R.string.tg_l20_save), Modifier.fillMaxWidth().testTag("tg:fed:save"), ButtonRole.Primary) {
                if (d.valid) scope.launch { if (s.folders.save(id, d)) onClose() }
            }
            if (id != 0) {
                if (d.canShare) MetroButton(stringResource(R.string.tg_l20_share), Modifier.fillMaxWidth().testTag("tg:fed:share")) { open = 3 }
                else PageNote(stringResource(R.string.tg_l20_cant_share))
                MetroButton(stringResource(R.string.tg_delete), Modifier.fillMaxWidth().testTag("tg:fed:delete"), ButtonRole.Danger) { open = 4 }
            }
        }
    }
}

/** Takes the folder away; its chats stay in the list unless the person ticks the ones to leave too (those only this folder keeps). */
@Composable
private fun FolderDeleteDialog(id: Int, name: String, s: TgSession, onDone: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val rows by produceState(emptyList<TgChatRow>(), id) { value = s.folders.toLeave(id) }
    var leave by remember { mutableStateOf(listOf<Long>()) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l20_delete_title, name)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_l20_delete_text))
            if (rows.isNotEmpty()) {
                PageNote(stringResource(R.string.tg_l20_leave_text), Modifier.testTag("tg:fdel:note"))
                Column { ChatTicks(rows, leave, "tg:fdel:row") { leave = leave.toggle(it) } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f).testTag("tg:fdel:yes"), ButtonRole.Danger) { scope.launch { if (s.folders.delete(id, leave)) { onClose(); onDone() } } }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:fdel:no"), onClick = onClose)
            }
        }
    }
}

/** The links that give this folder away: the ones made (copy, take away) and a new one for the ticked chats. */
@Composable
private fun FolderShareDialog(id: Int, d: TgFolderDraft, s: TgSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by s.store.main.collectAsState()
    var reload by remember { mutableIntStateOf(0) }
    val links by produceState(emptyList<TgFolderLink>(), reload) { value = s.folders.links(id) }
    val rows = all.filter { it.id in d.included && (it.kind == TgChatKind.Group || it.kind == TgChatKind.Channel) }
    var picked by remember { mutableStateOf(rows.map { it.id }) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l20_share)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_l20_share_note))
            links.forEach { l ->
                Column(Modifier.fillMaxWidth().testTag("tg:fshare:link"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MetroText(l.link, size = 16.sp, weight = FontWeight.Normal, maxLines = 2)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetroButton(stringResource(R.string.tg_l20_copy), Modifier.weight(1f).testTag("tg:fshare:copy")) { copy(context, l.link, sensitive = true) }
                        MetroButton(stringResource(R.string.tg_l20_unshare), Modifier.weight(1f).testTag("tg:fshare:remove"), ButtonRole.Danger) { scope.launch { if (s.folders.unshare(id, l.link)) reload++ } }
                    }
                }
            }
            if (rows.isEmpty()) PageNote(stringResource(R.string.tg_l20_share_none), Modifier.testTag("tg:fshare:none"))
            ChatTicks(rows, picked, "tg:fshare:row") { picked = picked.toggle(it) }
            if (picked.isNotEmpty()) MetroButton(stringResource(R.string.tg_l20_link_new), Modifier.fillMaxWidth().testTag("tg:fshare:new"), ButtonRole.Primary) {
                scope.launch { if (s.folders.share(id, d.name, picked) != null) reload++ }
            }
        }
    }
}

/** What a link to a shared folder adds: the person ticks the chats to join (all by default), and only the yes of the button adds anything. */
@Composable
internal fun FolderInviteDialog(link: String, inv: TgFolderInvite, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(inv.missing.map { it.id }) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l20_invite_title, inv.name)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(if (inv.missing.isEmpty()) R.string.tg_l20_invite_none else R.string.tg_l20_invite_note))
            Column { ChatTicks(inv.missing, picked, "tg:finv:row") { picked = picked.toggle(it) } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_l20_invite_add), Modifier.weight(1f).testTag("tg:finv:add"), ButtonRole.Primary) { scope.launch { s.folders.join(link, picked); onClose() } }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:finv:no"), onClick = onClose)
            }
        }
    }
}

/** The folders Telegram suggests; a touch on "add" makes one as it is (it can be changed afterwards). */
@Composable
internal fun FolderIdeasDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val ideas by produceState<List<TgFolderIdea>?>(null, reload) { value = s.folders.ideas() }
    val have by s.store.folders.collectAsState()
    DialogFrame(onClose, title = stringResource(R.string.tg_l20_ideas)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val list = ideas.orEmpty().filter { i -> have.items.none { it.name == i.draft.name } }
            if (ideas != null && list.isEmpty()) PageNote(stringResource(R.string.tg_l20_ideas_none), Modifier.testTag("tg:fideas:none"))
            list.forEach { i ->
                Column(Modifier.fillMaxWidth().testTag("tg:fideas:row"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MetroText(folderGlyph(i.draft.icon).let { if (it.isEmpty()) i.draft.name else "$it ${i.draft.name}" }, size = 20.sp, weight = FontWeight.SemiBold, maxLines = 1)
                    if (i.why.isNotBlank()) PageNote(i.why)
                    MetroButton(stringResource(R.string.tg_l20_add), Modifier.fillMaxWidth().testTag("tg:fideas:add"), ButtonRole.Primary) { scope.launch { if (s.folders.save(0, i.draft)) reload++ } }
                }
            }
        }
    }
}
