package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.scrollIndicator
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.AppBar
import com.metrowin.metrogram.ui.AppBarItem
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private enum class MemberAsk { Ban, Restrict, Promote, Demote }

/** A line with a person: the photo, the name and, at the right, what Telegram says the person is in the group. */
@Composable
private fun PersonRow(name: String, face: TgFace?, note: String?, modifier: Modifier, mark: Boolean = false) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TgAvatar(name, 44.dp, face = face)
        Box(Modifier.size(10.dp))
        MetroText(name, Modifier.weight(1f), size = 20.sp, maxLines = 1)
        if (mark) MetroText("✓", size = 22.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, modifier = Modifier.padding(end = 8.dp))
        note?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1) }
    }
}

/**
 * The members of a group, by pages as the list is scrolled, with a search by name. Who may restrict or promote gets a menu on a tap (each change asks first),
 * who may invite gets the "add" button, which lists the contacts to pick from. Nothing is kept: the page asks Telegram each time.
 */
@Composable
internal fun TgMembersPage(chatId: Long, s: TgSession, onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    val rights = remember(chatId) { s.store.rightsIn(chatId) }
    var query by remember { mutableStateOf("") }
    var members by remember { mutableStateOf<List<TgMember>>(emptyList()) }
    var atEnd by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var which by remember { mutableStateOf(TgMemberFilter.Recent) }
    var handOver by remember { mutableStateOf<TgMember?>(null) }
    val big = remember(chatId) { s.store.chatOf(chatId)?.type is TdApi.ChatTypeSupergroup }
    var busy by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    var menu by remember { mutableStateOf<TgMember?>(null) }
    var confirm by remember { mutableStateOf<Pair<TgMember, MemberAsk>?>(null) }
    var banFor by remember { mutableStateOf<TgMember?>(null) }
    var banConfirm by remember { mutableStateOf<Pair<TgMember, Int>?>(null) }
    var permsOf by remember { mutableStateOf<TgMember?>(null) }
    var reporting by remember { mutableStateOf<Long?>(null) }
    val contacts by s.store.contacts.collectAsState()

    LaunchedEffect(query, reload, which) {
        loaded = false; atEnd = false; members = emptyList()
        if (query.isNotBlank()) delay(300)
        members = s.info.members(chatId, query, 0, which)
        atEnd = members.size < TgInfo.PAGE
        loaded = true
    }
    LaunchedEffect(adding) { if (adding) s.store.loadContacts() }
    fun more() {
        if (busy || atEnd || !loaded) return
        busy = true
        scope.launch {
            val next = s.info.members(chatId, query, members.size, which)
            members = members + next.filter { n -> members.none { it.userId == n.userId } }
            if (next.size < TgInfo.PAGE) atEnd = true
            busy = false
        }
    }

    var org by remember { mutableStateOf<OrgDialog?>(null) }
    Box(Modifier.fillMaxSize()) {
        OrgDialogs(org, s.store.local) { org = null }
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
                MetroText(stringResource(if (adding) R.string.tg_g_add_members else R.string.tg_g_members).lowercase(), size = 36.sp, modifier = Modifier.testTag("tg:members:title"))
                NoticeLine(s.store)
                if (!adding) MetroTextField(query, { query = it }, stringResource(R.string.tg_g_search_members), Modifier.padding(vertical = 6.dp).testTag("tg:members:search"), action = ImeAction.Search)
                // Who to list: only a supergroup or channel can be asked by kind (a small group comes whole); the banned and the restricted are for who may restrict.
                if (!adding && big) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TgMemberFilter.entries.filter { (it != TgMemberFilter.Restricted && it != TgMemberFilter.Banned) || rights.canRestrict }.forEach { k ->
                        Choice(stringResource(memberFilterLabel(k)), which == k, "tg:members:f:${k.name}") { which = k }
                    }
                }
            }
            if (adding) {
                val list_list = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.weight(1f).padding(horizontal = 24.dp).scrollIndicator(list_list).testTag("tg:add:list"), state = list_list) {
                    items(contacts.orEmpty().filter { c -> members.none { it.userId == c.id } }, key = { it.id }) { c ->
                        PersonRow(c.name, c.face, null, Modifier.metroPress(onClick = { picked = if (c.id in picked) picked - c.id else picked + c.id }).testTag("tg:add:contact"), mark = c.id in picked)
                    }
                }
                MetroButton(stringResource(R.string.tg_g_add_n, picked.size), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).testTag("tg:add:go"), ButtonRole.Primary) {
                    if (picked.isNotEmpty()) scope.launch { if (s.info.addMembers(chatId, picked.toList())) { adding = false; picked = emptySet(); reload++ } }
                }
            } else {
                if (loaded && members.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.padding(horizontal = 24.dp).testTag("tg:members:empty"))
                val list_members = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.weight(1f).padding(horizontal = 24.dp).scrollIndicator(list_members).testTag("tg:members"), state = list_members) {
                    items(members, key = { it.userId }) { m ->
                        val note = roleText(m.role) ?: m.tag.takeIf { it.isNotBlank() }
                        val canAct = (rights.canRestrict || rights.canPromote) && m.role != TgRole.Owner
                        PersonRow(m.name, m.face, note, Modifier.metroPress(onClick = { menu = m }).testTag(if (canAct) "tg:member:act" else "tg:member"))
                    }
                    item(key = "more") { LaunchedEffect(members.size, loaded) { more() } }
                }
            }
            if (rights.canInvite && !adding) AppBar(listOf(AppBarItem(Mark.Add, stringResource(R.string.tg_g_add_members)) { adding = true }))
            else if (adding) AppBar(listOf(AppBarItem(Mark.Search, stringResource(R.string.tg_g_members)) { adding = false; picked = emptySet() }))
        }
        menu?.let { m ->
            DialogFrame({ menu = null }, title = m.name) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    roleText(m.role)?.let { PageNote(it) }
                    MetroButton(stringResource(R.string.tg_g_open_chat), Modifier.fillMaxWidth().testTag("tg:member:chat")) { menu = null; scope.launch { s.store.privateChat(m.userId)?.let(onOpen) } }
                    // A private note about the person: kept on this phone, under the id of the user (the same note shows in the private chat with them).
                    MetroButton(stringResource(R.string.tg_o_note), Modifier.fillMaxWidth().testTag("tg:member:note")) { menu = null; org = OrgDialog.Note(m.userId, m.name) }
                    if (m.userId != s.store.meId()) MetroButton(stringResource(R.string.tg_a_report), Modifier.fillMaxWidth().testTag("tg:member:report")) { menu = null; scope.launch { s.store.privateChat(m.userId)?.let { reporting = it } } }
                    if (m.role != TgRole.Owner) {
                        if (rights.canRestrict) {
                            if (m.role != TgRole.Banned && m.role != TgRole.Admin) {
                                MetroButton(stringResource(R.string.tg_a_ban_for), Modifier.fillMaxWidth().testTag("tg:member:banfor"), ButtonRole.Danger) { menu = null; banFor = m }
                                MetroButton(stringResource(R.string.tg_a_perms), Modifier.fillMaxWidth().testTag("tg:member:perms")) { menu = null; permsOf = m }
                            }
                            if (m.role == TgRole.Banned) MetroButton(stringResource(R.string.tg_g_unban), Modifier.fillMaxWidth().testTag("tg:member:unban")) { menu = null; scope.launch { if (s.info.setMember(chatId, m.userId, TgMemberAction.Unban)) reload++ } }
                            else MetroButton(stringResource(R.string.tg_g_ban), Modifier.fillMaxWidth().testTag("tg:member:ban"), ButtonRole.Danger) { menu = null; confirm = m to MemberAsk.Ban }
                            if (m.role == TgRole.Restricted) MetroButton(stringResource(R.string.tg_g_unrestrict), Modifier.fillMaxWidth().testTag("tg:member:unrestrict")) { menu = null; scope.launch { if (s.info.setMember(chatId, m.userId, TgMemberAction.Unrestrict)) reload++ } }
                            else if (m.role != TgRole.Banned) MetroButton(stringResource(R.string.tg_g_restrict), Modifier.fillMaxWidth().testTag("tg:member:restrict"), ButtonRole.Danger) { menu = null; confirm = m to MemberAsk.Restrict }
                        }
                        if (rights.canPromote) {
                            if (m.role == TgRole.Admin) MetroButton(stringResource(R.string.tg_g_demote), Modifier.fillMaxWidth().testTag("tg:member:demote"), ButtonRole.Danger) { menu = null; confirm = m to MemberAsk.Demote }
                            else if (m.role == TgRole.Member) MetroButton(stringResource(R.string.tg_g_promote), Modifier.fillMaxWidth().testTag("tg:member:promote"), ButtonRole.Danger) { menu = null; confirm = m to MemberAsk.Promote }
                        }
                        if (rights.role == TgRole.Owner && m.userId != s.store.meId() && m.role != TgRole.Banned && m.role != TgRole.Left) MetroButton(stringResource(R.string.tg_l25_owner), Modifier.fillMaxWidth().testTag("tg:member:owner"), ButtonRole.Danger) { menu = null; handOver = m }
                    }
                }
            }
        }
        banFor?.let { m -> BanForDialog(m.name, { secs -> banFor = null; banConfirm = m to secs }, { banFor = null }) }
        banConfirm?.let { (m, secs) ->
            ConfirmDialog(
                m.name, stringResource(R.string.tg_a_ban_for_text, m.name, timeText(secs, R.string.tg_a_t_forever)), stringResource(R.string.tg_g_ban), "tg:member:ask",
                { banConfirm = null; scope.launch { if (s.admin.banFor(chatId, m.userId, secs)) reload++ } }, { banConfirm = null },
            )
        }
        handOver?.let { m -> OwnerDialog(chatId, m, s) { done -> handOver = null; if (done) reload++ } }
        permsOf?.let { m -> PermsDialog(chatId, m, s, { permsOf = null; reload++ }, { permsOf = null }) }
        reporting?.let { id -> ReportDialog(id, emptyList(), s) { reporting = null } }
        confirm?.let { (m, what) ->
            val text = when (what) {
                MemberAsk.Ban -> R.string.tg_g_ban_text
                MemberAsk.Restrict -> R.string.tg_g_restrict_text
                MemberAsk.Promote -> R.string.tg_g_promote_text
                MemberAsk.Demote -> R.string.tg_g_demote_text
            }
            val label = when (what) { MemberAsk.Ban -> R.string.tg_g_ban; MemberAsk.Restrict -> R.string.tg_g_restrict; MemberAsk.Promote -> R.string.tg_g_promote; MemberAsk.Demote -> R.string.tg_g_demote }
            val action = when (what) { MemberAsk.Ban -> TgMemberAction.Ban; MemberAsk.Restrict -> TgMemberAction.Restrict; MemberAsk.Promote -> TgMemberAction.Promote; MemberAsk.Demote -> TgMemberAction.Demote }
            ConfirmDialog(m.name, stringResource(text), stringResource(label), "tg:member:ask", { confirm = null; scope.launch { if (s.info.setMember(chatId, m.userId, action)) reload++ } }, { confirm = null })
        }
    }
}

private fun memberFilterLabel(k: TgMemberFilter) = when (k) {
    TgMemberFilter.Recent -> R.string.tg_l25_f_recent
    TgMemberFilter.Admins -> R.string.tg_l25_f_admins
    TgMemberFilter.Bots -> R.string.tg_l25_f_bots
    TgMemberFilter.Contacts -> R.string.tg_l25_f_contacts
    TgMemberFilter.Restricted -> R.string.tg_l25_f_restricted
    TgMemberFilter.Banned -> R.string.tg_l25_f_banned
}

/**
 * Hands the chat to another person. It cannot be undone by this account: the new owner may take it away. Telegram asks for the password of the account (checked there, never kept here) and
 * says no to an account whose password or session is too new.
 */
@Composable
private fun OwnerDialog(chatId: Long, m: TgMember, s: TgSession, onDone: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var can by remember { mutableStateOf<TgOwnerCheck?>(null) }
    var password by remember { mutableStateOf("") }
    LaunchedEffect(chatId) { can = s.info.canTransfer() }
    DialogFrame({ onDone(false) }, title = m.name) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (can) {
                null -> PageNote(stringResource(R.string.tg_l10_working))
                TgOwnerCheck.Ok -> {
                    PageNote(stringResource(R.string.tg_l25_owner_text, m.name), Modifier.testTag("tg:owner:text"))
                    MetroTextField(password, { password = it.take(256) }, stringResource(R.string.tg_password_hint), Modifier.testTag("tg:owner:password"), password = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetroButton(stringResource(R.string.tg_l25_owner), Modifier.weight(1f).testTag("tg:owner:yes"), ButtonRole.Danger) { if (password.isNotEmpty()) scope.launch { onDone(s.info.transfer(chatId, m.userId, password)) } }
                        MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:owner:no")) { onDone(false) }
                    }
                }
                else -> {
                    PageNote(stringResource(when (can) { TgOwnerCheck.NoPassword -> R.string.tg_l25_owner_nopass; TgOwnerCheck.PasswordFresh -> R.string.tg_l25_owner_freshpass; TgOwnerCheck.SessionFresh -> R.string.tg_l25_owner_freshsession; else -> R.string.tg_l25_owner_failed }), Modifier.testTag("tg:owner:why"))
                    MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:owner:ok")) { onDone(false) }
                }
            }
        }
    }
}

/** The page that makes a group (with the contacts picked) or a channel (private, or public with a name that Telegram says is free). */
@Composable
internal fun TgCreatePage(s: TgSession, onDone: (Long) -> Unit, onMine: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var channel by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    var taken by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val contacts by s.store.contacts.collectAsState()
    LaunchedEffect(Unit) { s.store.loadContacts() }
    val list_create = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp).scrollIndicator(list_create).testTag("tg:create"), state = list_create) {
        item {
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MetroText(stringResource(R.string.tg_g_new_title).lowercase(), size = 36.sp, modifier = Modifier.testTag("tg:create:title"))
                NoticeLine(s.store)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { ChoiceBox(stringResource(R.string.tg_g_kind_group), !channel, "tg:create:group") { channel = false } }
                    Box(Modifier.weight(1f)) { ChoiceBox(stringResource(R.string.tg_g_kind_channel), channel, "tg:create:channel") { channel = true } }
                }
                MetroTextField(title, { title = it.take(TgInfo.MAX_TITLE) }, stringResource(R.string.tg_g_name_hint), Modifier.testTag("tg:create:name"), capital = KeyboardCapitalization.Words)
                if (channel) {
                    MetroTextField(about, { about = it.take(TgInfo.MAX_DESCRIPTION) }, stringResource(R.string.tg_g_about_hint), Modifier.testTag("tg:create:about"), capital = KeyboardCapitalization.Sentences)
                    MetroTextField(username, { username = it.filter { c -> c.isLetterOrDigit() || c == '_' }.take(32); taken = false }, stringResource(R.string.tg_g_username_hint), Modifier.testTag("tg:create:username"), plain = true)
                    PageNote(stringResource(R.string.tg_g_username_note))
                    if (taken) ErrorText(stringResource(R.string.tg_err_badlink), "tg:create:taken")
                } else PageNote(stringResource(R.string.tg_g_pick_note))
            }
        }
        if (!channel) items(contacts.orEmpty(), key = { it.id }) { c ->
            PersonRow(c.name, c.face, null, Modifier.metroPress(onClick = { picked = if (c.id in picked) picked - c.id else picked + c.id }).testTag("tg:create:contact"), mark = c.id in picked)
        }
        item {
            MetroButton(stringResource(R.string.tg_l17_mine_btn), Modifier.fillMaxWidth().padding(top = 16.dp).testTag("tg:create:mine"), onClick = onMine)
            MetroButton(stringResource(R.string.tg_g_create), Modifier.fillMaxWidth().padding(vertical = 16.dp).testTag("tg:create:go"), ButtonRole.Primary) {
                if (title.isBlank() || working) return@MetroButton
                working = true
                scope.launch {
                    val id = if (channel) {
                        if (!s.info.nameFree(username)) { taken = true; null } else s.info.createChannel(title, about, username)
                    } else s.info.createGroup(title, picked.toList())
                    working = false
                    id?.let(onDone)
                }
            }
        }
    }
}

@Composable
private fun ChoiceBox(text: String, on: Boolean, tag: String, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val ink = LocalMetroColors.current.foreground
    Box(
        Modifier.fillMaxWidth().semantics { selected = on }.metroPress(onClick = onClick).border(2.dp, if (on) accent else ink).background(if (on) accent else Color.Transparent).padding(vertical = 10.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { MetroText(text, size = 16.sp, weight = FontWeight.SemiBold, color = if (on) onAccent() else ink) }
}

/**
 * A `t.me` link that was touched (in a message, or sent to the app by the system): nothing is opened or joined by itself. First the address as it is, a question;
 * then, for a link of invitation, what it leads to (name, size) and a second question to join. The link is never followed in the background.
 */
@Composable
internal fun TgLinkDialog(link: TgTme, shown: String, s: TgSession, onOpenChat: (Long) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var card by remember { mutableStateOf<TdApi.ChatInviteLinkInfo?>(null) }
    var working by remember { mutableStateOf(false) }
    val c = card
    // `?startgroup`: the bot found by the name waits for the group to be chosen.
    var addBot by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val adding = addBot
    // A link to a shared folder: what it adds is asked only after the first yes.
    var folder by remember { mutableStateOf<TgFolderInvite?>(null) }
    val inv = folder
    // An internal link (a set of stickers, a proxy, a phone number): TDLib reads it after the first yes, and the answer has its own question.
    var internal by remember { mutableStateOf(false) }
    if (internal && link is TgTme.Internal) {
        InternalLinkDialog(link.link, s, onOpenChat, onClose)
    } else if (inv != null && link is TgTme.Folder) {
        FolderInviteDialog(link.link, inv, s, onClose)
    } else if (adding != null) {
        AddBotDialog(adding.first, adding.second, s, onOpenChat, onClose)
    } else if (c == null) {
        DialogFrame(onClose, title = stringResource(R.string.tg_link_title)) {
            MetroText(shown, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.padding(bottom = 4.dp).testTag("tg:tme:url"))
            PageNote(stringResource(R.string.tg_g_link_note))
            (link as? TgTme.Name)?.let { n ->
                if (n.startGroup != null) PageNote(stringResource(R.string.tg_l18_group_note), Modifier.testTag("tg:tme:groupnote"))
                else if (n.start != null) PageNote(stringResource(R.string.tg_l18_start_note, n.start), Modifier.testTag("tg:tme:startnote"))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_link_open), Modifier.weight(1f).testTag("tg:tme:ok"), ButtonRole.Primary) {
                    if (working) return@MetroButton
                    working = true
                    scope.launch {
                        when (link) {
                            is TgTme.Name -> {
                                val id = s.store.publicChat(link.name)
                                working = false
                                val bot = id?.let(s.bots::botOf) ?: 0L
                                when {
                                    id == null -> onClose()
                                    bot != 0L && link.startGroup != null -> addBot = bot to link.startGroup
                                    else -> {
                                        // The words of the link are the only thing sent, and only after the yes of this dialog.
                                        if (bot != 0L && link.start != null) s.bots.start(bot, id, link.start)
                                        onClose(); onOpenChat(id)
                                    }
                                }
                            }
                            is TgTme.Invite -> { card = s.info.check(link.link); working = false; if (card == null) onClose() }
                            is TgTme.Internal -> { internal = true; working = false }
                            is TgTme.Folder -> { folder = s.folders.check(link.link); working = false; if (folder == null) onClose() }
                        }
                    }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:tme:no"), onClick = onClose)
            }
        }
    } else {
        DialogFrame(onClose, title = c.title.orEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroText(pluralStringResource(R.plurals.tg_g_members_n, c.memberCount, c.memberCount), size = 14.sp, weight = FontWeight.Normal, color = LocalAccent.current, modifier = Modifier.testTag("tg:tme:count"))
                if (c.description.orEmpty().isNotBlank()) MetroText(c.description, size = 16.sp, weight = FontWeight.Normal)
                if (c.createsJoinRequest) PageNote(stringResource(R.string.tg_g_join_request))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroButton(stringResource(R.string.tg_g_join), Modifier.weight(1f).testTag("tg:tme:join"), ButtonRole.Primary) {
                        if (working) return@MetroButton
                        working = true
                        scope.launch {
                            val id = if (c.chatId != 0L) c.chatId else (link as? TgTme.Invite)?.let { s.info.joinByLink(it.link) }
                            working = false
                            onClose()
                            id?.let(onOpenChat)
                        }
                    }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:tme:cancel"), onClick = onClose)
                }
            }
        }
    }
}

/** The links that Android hands to the app (a tap on a `t.me` address elsewhere): kept until the account is ready and the person is asked. Never joined by themselves. */
object TgIncoming {
    private val _link = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val link: kotlinx.coroutines.flow.StateFlow<String?> = _link

    /** Only the addresses that [tmeOf] knows are kept; anything else the system sends is dropped. */
    fun offer(raw: String?) { if (raw != null && tmeOf(raw) != null) _link.value = raw }
    fun clear() { _link.value = null }
}

/** The topics of a forum: a tap chooses one and the conversation shows only its messages (and sends to it). The title opens the information of the group. */
@Composable
internal fun TgTopicsPage(chatId: Long, s: TgSession, onPick: (Long) -> Unit, onInfo: () -> Unit) {
    var topics by remember { mutableStateOf<List<TgTopicRow>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<TgTopicRow?>(null) }
    // The name of a topic being made (id 0) or changed.
    var naming by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var deleting by remember { mutableStateOf<TgTopicRow?>(null) }
    val scope = rememberCoroutineScope()
    val title = s.store.chatOf(chatId)?.title.orEmpty()
    val manage = s.store.rightsIn(chatId).canTopics
    val canNew = s.organize.canCreateTopic(chatId)
    // The topics are asked again when the forum says something changed (a message came, a topic was read).
    val tick by s.store.topicsTick.collectAsState()
    LaunchedEffect(chatId, reload, tick) { topics = s.store.topics(chatId) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().metroPress(onClick = onInfo).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp).testTag("tg:topics:titlebar")) {
            MetroText(title.lowercase(), size = 36.sp, maxLines = 1, modifier = Modifier.testTag("tg:topics:title"))
            MetroText(stringResource(R.string.tg_g_topics), size = 14.sp, weight = FontWeight.Normal, color = LocalAccent.current)
        }
        NoticeLine(s.store, Modifier.padding(horizontal = 24.dp))
        val list = topics
        if (list != null && list.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.padding(horizontal = 24.dp).testTag("tg:topics:empty"))
        val list_topics = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(Modifier.weight(1f).padding(horizontal = 24.dp).scrollIndicator(list_topics).testTag("tg:topics"), state = list_topics) {
            items(list.orEmpty(), key = { it.id }) { t ->
                Row(Modifier.fillMaxWidth().metroPress(onClick = { onPick(t.id.toLong()) }, onLongClick = { menu = t }).padding(vertical = 8.dp).testTag("tg:topic"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        MetroText(t.name, size = 22.sp, weight = if (t.unread > 0) FontWeight.SemiBold else FontWeight.Light, maxLines = 1)
                        t.preview?.let { MetroText(lineOf(it.kind, it.text), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1) }
                    }
                    if (t.muted) MarkIcon(Mark.Moon, 14.dp, Modifier.padding(end = 6.dp).testTag("tg:topic:muted"), LocalMetroColors.current.subtle)
                    if (t.closed) MetroText(stringResource(R.string.tg_g_closed), Modifier.padding(end = 6.dp), size = 12.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle)
                    if (t.unread > 0) Badge(t.unread)
                }
            }
        }
        if (canNew) AppBar(listOf(AppBarItem(Mark.Add, stringResource(R.string.tg_o_topic_new)) { naming = 0 to "" }))
    }
    // A long touch on a topic: change its name or close it (administrators who manage topics), silence it (anyone).
    menu?.let { t ->
        DialogFrame({ menu = null }, title = t.name) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (manage) {
                    MetroButton(stringResource(R.string.tg_o_topic_rename), Modifier.fillMaxWidth().testTag("tg:topic:rename")) { menu = null; naming = t.id to t.name }
                    MetroButton(stringResource(if (t.closed) R.string.tg_o_topic_reopen else R.string.tg_o_topic_close), Modifier.fillMaxWidth().testTag("tg:topic:close")) {
                        menu = null; scope.launch { if (s.organize.closeTopic(chatId, t.id, !t.closed)) reload++ }
                    }
                    MetroButton(stringResource(if (t.pinned) R.string.tg_l17_unpin else R.string.tg_l17_pin), Modifier.fillMaxWidth().testTag("tg:topic:pin")) {
                        menu = null; scope.launch { if (s.organize.pinTopic(chatId, t.id, !t.pinned)) reload++ }
                    }
                    if (t.pinned) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetroButton(stringResource(R.string.tg_l17_up), Modifier.weight(1f).testTag("tg:topic:up")) { menu = null; scope.launch { if (s.organize.movePinned(chatId, topics.orEmpty(), t.id, true)) reload++ } }
                        MetroButton(stringResource(R.string.tg_l17_down), Modifier.weight(1f).testTag("tg:topic:down")) { menu = null; scope.launch { if (s.organize.movePinned(chatId, topics.orEmpty(), t.id, false)) reload++ } }
                    }
                    if (t.general) MetroButton(stringResource(if (t.hidden) R.string.tg_l25_general_show else R.string.tg_l25_general_hide), Modifier.fillMaxWidth().testTag("tg:topic:hide")) { menu = null; scope.launch { if (s.organize.hideGeneral(chatId, !t.hidden)) reload++ } }
                    else MetroButton(stringResource(R.string.tg_l17_topic_delete), Modifier.fillMaxWidth().testTag("tg:topic:delete"), ButtonRole.Danger) { menu = null; deleting = t }
                }
                MetroButton(stringResource(if (t.muted) R.string.tg_g_mute_off else R.string.tg_o_topic_mute), Modifier.fillMaxWidth().testTag("tg:topic:mute")) {
                    menu = null; scope.launch { if (s.organize.muteTopic(chatId, t.id, !t.muted)) reload++ }
                }
            }
        }
    }
    deleting?.let { t ->
        val close = { deleting = null }
        ConfirmDialog(stringResource(R.string.tg_l17_topic_delete), stringResource(R.string.tg_l17_topic_delete_text, t.name), stringResource(R.string.tg_l17_topic_delete), "tg:ask", { close(); scope.launch { if (s.organize.deleteTopic(chatId, t.id)) reload++ } }, close)
    }
    naming?.let { (id, start) ->
        var name by remember { mutableStateOf(start) }
        var color by remember { mutableIntStateOf(TgOrganize.TOPIC_COLOR) }
        DialogFrame({ naming = null }, title = stringResource(if (id == 0) R.string.tg_o_topic_new else R.string.tg_o_topic_rename)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroTextField(name, { name = it.take(128) }, stringResource(R.string.tg_o_topic_name), Modifier.testTag("tg:topic:name"), capital = KeyboardCapitalization.Words)
                // The colour is for a new topic only (Telegram does not change it afterwards).
                if (id == 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TgOrganize.TOPIC_COLORS.forEach { c -> Box(Modifier.weight(1f).height(36.dp).background(Color(0xFF000000.toInt() or c)).border(if (c == color) 3.dp else 0.dp, LocalMetroColors.current.foreground).metroPress(onClick = { color = c }).testTag("tg:topic:color:${c.toString(16)}")) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MetroButton(stringResource(R.string.tg_o_save), Modifier.weight(1f).testTag("tg:topic:save"), ButtonRole.Primary) {
                        naming = null
                        scope.launch { if (if (id == 0) s.organize.createTopic(chatId, name, color) else s.organize.renameTopic(chatId, id, name)) reload++ }
                    }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:topic:no")) { naming = null }
                }
            }
        }
    }
    }
}
