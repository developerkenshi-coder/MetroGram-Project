package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.Loading
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.whenText
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import kotlinx.coroutines.launch

/**
 * The page "Edit" of a group or a channel (lot L16): the name, the picture, the words about it and the switches that Telegram gives its administrators. Each switch is asked of Telegram
 * when it is touched and the page is read again, so what it shows is what the chat has; what the person may not change is not shown.
 */
@Composable
internal fun TgGroupEditPage(chatId: Long, s: TgSession) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var d by remember { mutableStateOf<TgGroupEdit?>(null) }
    var title by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var rooms by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    fun reload() { scope.launch { d = s.groups.load(chatId) } }
    LaunchedEffect(chatId) { s.groups.load(chatId)?.let { d = it; title = it.title; about = it.description } }
    fun change(f: suspend () -> Boolean) { scope.launch { if (f()) reload() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val f = copyPicked(context, uri, "group.jpg")
            if (f != null) { s.groups.setPhoto(chatId, f.path); f.delete() }
        }
    }
    AccountPage(R.string.tg_l16_title, "tg:ge") {
        NoticeLine(s.store)
        val x = d
        if (x == null) Loading(stringResource(R.string.tg_g_loading)) else {
            if (x.canInfo) {
                MetroTextField(title, { title = it.take(MAX_GROUP_TITLE) }, stringResource(R.string.tg_l16_name), Modifier.fillMaxWidth().testTag("tg:ge:name"), capital = KeyboardCapitalization.Words)
                MetroButton(stringResource(R.string.tg_l16_name_save), Modifier.fillMaxWidth().testTag("tg:ge:name:save")) { change { s.groups.setTitle(chatId, title) } }
                MetroTextField(about, { about = it.take(MAX_GROUP_DESCRIPTION) }, stringResource(R.string.tg_l16_about), Modifier.fillMaxWidth().testTag("tg:ge:about"), capital = KeyboardCapitalization.Sentences)
                MetroButton(stringResource(R.string.tg_l16_about_save), Modifier.fillMaxWidth().testTag("tg:ge:about:save")) { change { s.groups.setDescription(chatId, about) } }
                MetroButton(stringResource(R.string.tg_l16_photo), Modifier.fillMaxWidth().testTag("tg:ge:photo")) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            }
            x.perms?.let { p ->
                PageNote(stringResource(R.string.tg_l16_perms), Modifier.padding(top = 6.dp))
                val set = { n: TgPerms -> change { s.groups.setPerms(chatId, n) } }
                PermRow(R.string.tg_a_p_messages, p.messages, "messages") { set(p.copy(messages = it)) }
                PermRow(R.string.tg_a_p_media, p.media, "media") { set(p.copy(media = it)) }
                PermRow(R.string.tg_a_p_polls, p.polls, "polls") { set(p.copy(polls = it)) }
                PermRow(R.string.tg_a_p_other, p.other, "other") { set(p.copy(other = it)) }
                PermRow(R.string.tg_a_p_links, p.links, "links") { set(p.copy(links = it)) }
                PermRow(R.string.tg_a_p_invite, p.invite, "invite") { set(p.copy(invite = it)) }
                PermRow(R.string.tg_a_p_pin, p.pin, "pin") { set(p.copy(pin = it)) }
                PermRow(R.string.tg_a_p_info, p.info, "info") { set(p.copy(info = it)) }
            }
            val any = listOf(x.sign, x.hidden, x.antispam, x.byRequest, x.joinToSend, x.history, x.locked, x.forum).any { it != null }
            if (any) PageNote(stringResource(R.string.tg_l16_switches), Modifier.padding(top = 6.dp))
            Flip(R.string.tg_l16_sign, x.sign, "sign") { v -> change { s.groups.setSign(chatId, v) } }
            Flip(R.string.tg_l16_hidden, x.hidden, "hidden") { v -> change { s.groups.setHidden(chatId, v) } }
            Flip(R.string.tg_l16_antispam, x.antispam, "antispam") { v -> change { s.groups.setAntispam(chatId, v) } }
            Flip(R.string.tg_l16_request, x.byRequest, "request") { v -> change { s.groups.setByRequest(chatId, v) } }
            Flip(R.string.tg_l16_jointosend, x.joinToSend, "jointosend") { v -> change { s.groups.setJoinToSend(chatId, v) } }
            Flip(R.string.tg_l16_history, x.history, "history") { v -> change { s.groups.setHistory(chatId, v) } }
            Flip(R.string.tg_l16_locked, x.locked, "locked") { v -> change { s.groups.setLocked(chatId, v) } }
            Flip(R.string.tg_l17_forum, x.forum, "forum") { v -> change { s.groups.setForum(chatId, v) } }
            if (x.canInfo) {
                PageNote(stringResource(R.string.tg_l16_reactions), Modifier.padding(top = 6.dp))
                val r = x.reactions
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(stringResource(R.string.tg_l16_r_all), r == null, "tg:ge:r:all", Modifier.weight(1f)) { change { s.groups.setReactions(chatId, null) } }
                    Choice(stringResource(R.string.tg_l16_r_none), r != null && r.isEmpty(), "tg:ge:r:none", Modifier.weight(1f)) { change { s.groups.setReactions(chatId, emptyList()) } }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GROUP_REACTIONS.forEach { e ->
                        Choice(e, r?.contains(e) == true, "tg:ge:r:$e", Modifier.weight(1f)) { change { s.groups.setReactions(chatId, if (r == null) listOf(e) else if (e in r) r - e else r + e) } }
                    }
                }
            }
            x.stickers?.let { now ->
                PageNote(stringResource(R.string.tg_l21_group_stickers), Modifier.padding(top = 6.dp))
                PageNote(stringResource(R.string.tg_l21_group_stickers_note))
                val own by produceState(emptyList<TgStickerSet>(), chatId) { value = s.content.installedSets() }
                Choice(stringResource(R.string.tg_l16_r_none), now == 0L, "tg:ge:stk:0", Modifier.fillMaxWidth()) { change { s.groups.setStickers(chatId, 0) } }
                own.forEach { set -> Choice(set.title, now == set.id, "tg:ge:stk:${set.id}", Modifier.fillMaxWidth()) { change { s.groups.setStickers(chatId, set.id) } } }
            }
            x.discussion?.let { linked ->
                PageNote(stringResource(R.string.tg_l16_discussion), Modifier.padding(top = 6.dp))
                PageNote(stringResource(R.string.tg_l16_discussion_note))
                LaunchedEffect(chatId) { rooms = s.groups.discussionChoices() }
                Choice(stringResource(R.string.tg_l16_r_none), linked == 0L, "tg:ge:disc:0", Modifier.fillMaxWidth()) { change { s.groups.setDiscussion(chatId, 0) } }
                rooms.orEmpty().forEach { (id, name) -> Choice(name, linked == id, "tg:ge:disc:$id", Modifier.fillMaxWidth()) { change { s.groups.setDiscussion(chatId, id) } } }
            }
        }
    }
}

/** A switch of the page: not shown when [on] is null, else one tap asks [set] for the opposite. */
@Composable
private fun ColumnScope.Flip(label: Int, on: Boolean?, tag: String, set: (Boolean) -> Unit) {
    if (on != null) PermRow(label, on, "ge:$tag") { set(it) }
}

/** Who came in through a link of invitation and when (idea 89). */
@Composable
internal fun LinkMembersDialog(chatId: Long, link: String, s: TgSession, onClose: () -> Unit) {
    var list by remember { mutableStateOf<List<Pair<String, Int>>?>(null) }
    LaunchedEffect(link) { list = s.admin.linkMembers(chatId, link) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l17_who)) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val l = list
            if (l == null) Loading(stringResource(R.string.tg_g_loading))
            else if (l.isEmpty()) PageNote(stringResource(R.string.tg_l17_who_none), Modifier.testTag("tg:linkwho:empty"))
            else l.forEach { (name, date) ->
                Column(Modifier.fillMaxWidth().testTag("tg:linkwho:item")) {
                    MetroText(name, size = 16.sp, weight = FontWeight.Normal, maxLines = 1)
                    MetroText(whenText(date * 1000L), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                }
            }
        }
    }
}

/** The public chats of this account and the idle ones, which can be left to make room (ideas 92 and 93). A touch on a line opens the chat. */
@Composable
internal fun TgGroupsMinePage(s: TgSession, onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var idle by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var leaving by remember { mutableStateOf<Pair<Long, String>?>(null) }
    LaunchedEffect(Unit) { open = s.groups.publicOnes(); idle = s.groups.inactive() }
    AccountPage(R.string.tg_l17_mine_title, "tg:mine") {
        NoticeLine(s.store)
        PageNote(stringResource(R.string.tg_l17_public))
        open.let { l -> if (l == null) Loading(stringResource(R.string.tg_g_loading)) else if (l.isEmpty()) PageNote(stringResource(R.string.tg_l17_none), Modifier.testTag("tg:mine:public:none")) else l.forEach { (id, name) ->
            MetroText(name, Modifier.fillMaxWidth().metroPress(onClick = { onOpen(id) }).padding(vertical = 6.dp).testTag("tg:mine:public"), size = 18.sp, weight = FontWeight.Normal, maxLines = 1)
        } }
        PageNote(stringResource(R.string.tg_l17_idle), Modifier.padding(top = 6.dp))
        PageNote(stringResource(R.string.tg_l17_idle_note))
        idle.let { l -> if (l == null) Loading(stringResource(R.string.tg_g_loading)) else if (l.isEmpty()) PageNote(stringResource(R.string.tg_l17_none), Modifier.testTag("tg:mine:idle:none")) else l.forEach { c ->
            Row(Modifier.fillMaxWidth().testTag("tg:mine:idle"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroText(c.second, Modifier.weight(1f).metroPress(onClick = { onOpen(c.first) }).padding(vertical = 6.dp), size = 18.sp, weight = FontWeight.Normal, maxLines = 1)
                MetroButton(stringResource(R.string.tg_g_leave), Modifier.testTag("tg:mine:leave"), ButtonRole.Danger) { leaving = c }
            }
        } }
    }
    leaving?.let { c ->
        val close = { leaving = null }
        ConfirmDialog(stringResource(R.string.tg_g_leave_title), stringResource(R.string.tg_g_leave_text), stringResource(R.string.tg_g_leave_yes), "tg:ask",
            { close(); scope.launch { if (s.info.leave(c.first)) idle = idle?.filter { it.first != c.first } } }, close)
    }
}
