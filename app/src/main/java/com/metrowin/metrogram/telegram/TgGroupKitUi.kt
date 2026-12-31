package com.metrowin.metrogram.telegram

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.os.Build
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.TgReminders
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.MetroToast
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.metroPress
import java.text.DateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private fun whenText(seconds: Int) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(seconds * 1000L))
private fun now() = (System.currentTimeMillis() / 1000).toInt()

/** What the bubbles of a group need from the choices of this phone. */
internal class TgGroupView(val pref: TgGroupPref, private val newIds: Set<Long>, private val admins: List<TgMember>, val onMember: (Long, String) -> Unit) {
    private val adminNames = admins.map { it.name }
    private val adminIds = admins.map { it.userId }.toSet()

    @Composable
    fun nameOf(b: TgBubble): String? = b.sender?.let { who ->
        val name = pref.peer(b.senderId).nick.ifBlank { who }
        if (b.senderId in newIds) name + " · " + stringResource(R.string.tg_gk_new) else name
    }

    /** A line under a message: somebody who has just joined sends a link, or a name that copies the one of an admin. */
    @Composable
    fun warningFor(b: TgBubble, all: List<TgBubble>): String? {
        if (b.outgoing || b.senderId == 0L || b.kind == TgKind.Service || b.senderId in adminIds) return null
        val who = b.sender ?: all.firstOrNull { it.senderId == b.senderId }?.sender ?: return null
        val copied = remember(who, adminNames) { imitates(who, adminNames) }
        if (copied != null) return stringResource(R.string.tg_gk_imitates, copied)
        return if (b.senderId in newIds && (b.link != null || b.spans.any { it.style == TgStyle.Link })) stringResource(R.string.tg_gk_new_link) else null
    }
}

internal val LocalTgGroup = androidx.compose.runtime.compositionLocalOf<TgGroupView?> { null }

/** Seconds before this account may write again in a group in slow mode (0: now). */
internal suspend fun TgStore.slowModeLeft(chatId: Long): Int {
    val id = (chatOf(chatId)?.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: return 0
    val full = callTd(TdApi.GetSupergroupFullInfo(id)) as? TdApi.SupergroupFullInfo ?: return 0
    return kotlin.math.ceil(full.slowModeDelayExpiresIn).toInt()
}

/** The messages of one person in the group, newest first. */
internal suspend fun TgStore.messagesOf(chatId: Long, userId: Long): List<TgBubble> {
    val r = searchMessagesOf(chatId, null, "", TdApi.MessageSenderUser(userId), 0, 50, null) as? TdApi.FoundChatMessages ?: return emptyList()
    return bubblesOf(r.messages.orEmpty().filterNotNull(), chatId)
}

internal suspend fun TgStore.matching(chatId: Long, query: String, filter: TdApi.SearchMessagesFilter?): List<TgBubble> {
    val r = searchMessagesOf(chatId, null, query, null, 0, 50, filter) as? TdApi.FoundChatMessages ?: return emptyList()
    return bubblesOf(r.messages.orEmpty().filterNotNull(), chatId)
}

/** The first message written since midnight, or 0. */
internal suspend fun TgStore.firstOfToday(chatId: Long): Long {
    val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond().toInt()
    val before = (callTd(TdApi.GetChatMessageByDate(chatId, midnight - 1)) as? TdApi.Message)?.id ?: 1L shl 20
    val page = callTd(TdApi.GetChatHistory(chatId, before, -20, 21, false)) as? TdApi.Messages ?: return 0
    return page.messages.orEmpty().filterNotNull().filter { it.date >= midnight }.minOfOrNull { it.id } ?: 0
}

/** When the person joined (seconds), and until when they are restricted (0: not, or for ever). */
internal suspend fun TgStore.memberTimes(chatId: Long, userId: Long): Pair<Int, Int> {
    val m = callTd(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))) as? TdApi.ChatMember ?: return 0 to 0
    return m.joinedChatDate to ((m.status as? TdApi.ChatMemberStatusRestricted)?.restrictedUntilDate ?: 0)
}

internal const val NEW_MEMBER_DAYS = 3
internal fun isNewMember(joined: Int) = joined > 0 && now() - joined < NEW_MEMBER_DAYS * 86_400

/** A reminder of this chat at [at] (seconds): the same kind as "read later". */
internal fun remindAt(context: Context, store: TgStore, chatId: Long, message: Long, at: Int, title: String) {
    TgReminders.schedule(context, store.local.readLater(chatId, message, at.toLong(), title))
    MetroToast.show(context, R.string.tg_gk_reminder_set)
}

internal fun addToCalendar(context: Context, at: LocalDateTime, title: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, at.atZone(ZoneId.systemDefault()).toEpochSecond() * 1000)
                .putExtra(CalendarContract.Events.TITLE, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

@Composable
private fun Lines(items: List<TgBubble>, onGo: (Long) -> Unit, limit: Int = 40) {
    if (items.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:gk:none"))
    items.take(limit).forEach { b -> MessageLine(b, Modifier.metroPress(onClick = { onGo(b.id) }).testTag("tg:gk:line")) }
}

@Composable
private fun Head(text: String) = MetroText(text, Modifier.padding(top = 8.dp), size = 16.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)

@Composable
private fun Wide(label: Int, tag: String, role: ButtonRole = ButtonRole.Normal, onClick: () -> Unit) =
    MetroButton(stringResource(label), Modifier.fillMaxWidth().testTag("tg:gk:$tag"), role, onClick = onClick)

/** What this phone knows about one member of a group and can do with them: opened by a long press on their face. */
@Composable
internal fun MemberCard(chatId: Long, userId: Long, name: String, s: TgSession, onGo: (Long) -> Unit, onClose: () -> Unit) {
    val store = s.store
    val context = LocalContext.current
    val data by store.local.data.collectAsState()
    val peer = data.groups[chatId]?.peer(userId) ?: TgPeer()
    fun edit(f: (TgPeer) -> TgPeer) { store.local.editGroup(chatId) { it.with(userId, f(it.peer(userId))) } }
    val times by produceState(0 to 0, userId) { value = store.memberTimes(chatId, userId) }
    var list by remember { mutableStateOf<List<TgBubble>?>(null) }
    val scope = rememberCoroutineScope()
    var nick by remember { mutableStateOf(peer.nick) }
    DialogFrame(onClose, title = peer.nick.ifBlank { name }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            list?.let {
                Lines(it, { id -> onClose(); onGo(id) })
                Wide(android.R.string.cancel, "back") { list = null }
                return@Column
            }
            if (peer.nick.isNotBlank()) PageNote(name)
            if (times.first > 0) PageNote(stringResource(R.string.tg_gk_joined, whenText(times.first)) + if (isNewMember(times.first)) " · " + stringResource(R.string.tg_gk_new) else "")
            if (times.second > 0) {
                PageNote(stringResource(R.string.tg_gk_restricted_until, whenText(times.second)), Modifier.testTag("tg:gk:until"))
                Wide(R.string.tg_gk_remind_end, "remindend") { remindAt(context, store, chatId, -userId, times.second, name) }
            }
            if (peer.warns > 0) PageNote(stringResource(R.string.tg_gk_warns, peer.warns))
            if (peer.banReason.isNotBlank()) PageNote(stringResource(R.string.tg_gk_ban_reason) + ": " + peer.banReason)
            Wide(R.string.tg_gk_their_messages, "theirs") { scope.launch { list = store.messagesOf(chatId, userId) } }
            Toggle(stringResource(R.string.tg_gk_collapse), peer.muted, "tg:gk:mute", Modifier.fillMaxWidth()) { edit { it.copy(muted = !it.muted) } }
            Toggle(stringResource(R.string.tg_gk_highlight), peer.marked, "tg:gk:mark", Modifier.fillMaxWidth()) { edit { it.copy(marked = !it.marked) } }
            Head(stringResource(R.string.tg_gk_name_colour))
            MetroAccents.indices.chunked(7).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { i ->
                        Box(Modifier.weight(1f).height(if (peer.color == i) 40.dp else 28.dp).background(MetroAccents[i], controlShape(radius = 8.dp)).metroPress(onClick = { edit { it.copy(color = if (it.color == i) -1 else i) } }).testTag("tg:gk:colour:$i"))
                    }
                }
            }
            MetroTextField(nick, { nick = it.take(40); edit { p -> p.copy(nick = nick.trim()) } }, stringResource(R.string.tg_gk_nick), Modifier.testTag("tg:gk:nick"))
        }
    }
}

/** A list of people to choose from: members of the group, not bots. */
@Composable
private fun rememberMembers(chatId: Long, s: TgSession, which: TgMemberFilter = TgMemberFilter.Recent): List<TgMember> {
    val v by produceState(emptyList<TgMember>(), chatId, which) { value = s.info.members(chatId, "", 0, which) }
    return v
}

private enum class Kit { Menu, Filter, Collect, Play, Mention, Rules, Notify, Admin, Online }

/** The tools of one group, all kept on this phone. [put] writes into the box of the chat, [onGo] jumps to a message. */
@Composable
internal fun GroupKitDialog(
    chatId: Long, s: TgSession, title: String, only: TgOnly, onOnly: (TgOnly) -> Unit, put: (String) -> Unit, onGo: (Long) -> Unit, onClose: () -> Unit, online: Boolean = false,
) {
    val store = s.store
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by store.local.data.collectAsState()
    val p = data.groups[chatId] ?: TgGroupPref()
    fun edit(f: (TgGroupPref) -> TgGroupPref) { store.local.editGroup(chatId, f) }
    var page by remember { mutableStateOf(if (online) Kit.Online else Kit.Menu) }
    val rights = remember(chatId) { store.rightsIn(chatId) }
    val admin = rights.role == TgRole.Admin || rights.role == TgRole.Owner
    fun send(text: String) { store.send(text); onClose() }
    DialogFrame(onClose, title = stringResource(R.string.tg_gk_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (page) {
                Kit.Menu -> {
                    Wide(R.string.tg_gk_filter, "filter") { page = Kit.Filter }
                    Wide(R.string.tg_gk_today, "today") { scope.launch { val id = store.firstOfToday(chatId); if (id != 0L) { onClose(); onGo(id) } else MetroToast.show(context, R.string.tg_g_nothing) } }
                    Wide(R.string.tg_gk_collect, "collect") { page = Kit.Collect }
                    Wide(R.string.tg_gk_together, "play") { page = Kit.Play }
                    Wide(R.string.tg_gk_mention, "mention") { page = Kit.Mention }
                    Wide(R.string.tg_gk_rules, "rules") { page = Kit.Rules }
                    Wide(R.string.tg_gk_notify, "notify") { page = Kit.Notify }
                    if (admin) Wide(R.string.tg_gk_admin, "admin") { page = Kit.Admin }
                }
                Kit.Filter -> {
                    TgOnly.entries.forEach { k ->
                        Choice(stringResource(when (k) { TgOnly.All -> R.string.tg_gk_only_all; TgOnly.Admins -> R.string.tg_gk_only_admins; TgOnly.Replies -> R.string.tg_gk_only_replies; TgOnly.Media -> R.string.tg_gk_only_media }), only == k, "tg:gk:only:${k.name}", Modifier.fillMaxWidth()) { onOnly(k); onClose() }
                    }
                    Toggle(stringResource(R.string.tg_gk_hide_service), p.hideService, "tg:gk:hideservice", Modifier.fillMaxWidth()) { edit { it.copy(hideService = !it.hideService) } }
                    Toggle(stringResource(R.string.tg_gk_join_lines), !p.joinsSeparate, "tg:gk:joins", Modifier.fillMaxWidth()) { edit { it.copy(joinsSeparate = !it.joinsSeparate) } }
                    Toggle(stringResource(R.string.tg_gk_hide_suspicious), p.hideSuspicious, "tg:gk:suspicious", Modifier.fillMaxWidth()) { edit { it.copy(hideSuspicious = !it.hideSuspicious) } }
                    Toggle(stringResource(R.string.tg_gk_auto_accent), p.autoAccent, "tg:gk:accent", Modifier.fillMaxWidth()) { edit { it.copy(autoAccent = !it.autoAccent) } }
                    Toggle(stringResource(R.string.tg_gk_confirm_send), p.confirmBig, "tg:gk:confirm", Modifier.fillMaxWidth()) { edit { it.copy(confirmBig = !it.confirmBig) } }
                    Head(stringResource(R.string.tg_gk_autodownload))
                    (0..TgAuto.entries.size).forEach { i ->
                        val label = if (i == 0) R.string.tg_gk_auto_app else when (TgAuto.entries[i - 1]) { TgAuto.Tap -> R.string.tg_gk_auto_tap; TgAuto.Wifi -> R.string.tg_gk_auto_wifi; TgAuto.Always -> R.string.tg_gk_auto_always; TgAuto.Photos -> R.string.tg_gk_auto_photos }
                        Choice(stringResource(label), p.auto == i, "tg:gk:auto:$i", Modifier.fillMaxWidth()) { edit { it.copy(auto = i) } }
                    }
                }
                Kit.Collect -> Collections(chatId, s, onGo = { onClose(); onGo(it) })
                Kit.Play -> {
                    val members = rememberMembers(chatId, s).filter { it.userId != store.meId() }
                    val here = stringResource(R.string.tg_gk_are_you_in)
                    val yes = stringResource(R.string.tg_gk_yes)
                    val no = stringResource(R.string.tg_gk_no)
                    Wide(R.string.tg_gk_poll_here, "here") {
                        val problem = s.content.sendPoll(TgPollDraft(here, listOf(yes, no), anonymous = false))
                        if (problem == null) onClose() else MetroToast.show(context, R.string.tg_err_other)
                    }
                    Head(stringResource(R.string.tg_gk_timer))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5, 15, 30, 60).forEach { m ->
                            val at = now() + m * 60
                            val words = stringResource(R.string.tg_gk_timer_text, m, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at * 1000L)))
                            MetroButton("$m'", Modifier.weight(1f).testTag("tg:gk:timer:$m")) { remindAt(context, store, chatId, -m.toLong(), now() + m * 60, title); send(words) }
                        }
                    }
                    var drawn by remember { mutableStateOf("") }
                    Wide(R.string.tg_gk_draw, "draw") { drawn = members.randomOrNull()?.name.orEmpty() }
                    if (drawn.isNotBlank()) {
                        MetroText(drawn, Modifier.testTag("tg:gk:drawn"), size = 24.sp, color = LocalAccent.current)
                        Wide(R.string.tg_gk_write_it, "drawput") { put("🎲 $drawn"); onClose() }
                    }
                    Head(stringResource(R.string.tg_gk_rota))
                    var rota by remember { mutableStateOf(p.rota.joinToString(", ")) }
                    MetroTextField(rota, { rota = it.take(1000); edit { g -> g.copy(rota = rota.split(',').map(String::trim).filter(String::isNotEmpty)) } }, stringResource(R.string.tg_gk_rota_hint), Modifier.testTag("tg:gk:rota"))
                    if (p.rota.isNotEmpty()) {
                        val turn = p.rota[p.rotaAt.mod(p.rota.size)]
                        PageNote(stringResource(R.string.tg_gk_turn_of, turn))
                        Wide(R.string.tg_gk_next, "next") { edit { it.copy(rotaAt = (it.rotaAt + 1).mod(it.rota.size)) } }
                        Wide(R.string.tg_gk_write_it, "rotaput") { put("🔁 $turn"); onClose() }
                    }
                }
                Kit.Mention -> {
                    val members = rememberMembers(chatId, s).filter { it.userId != store.meId() }
                    var picked by remember { mutableStateOf(setOf<Long>()) }
                    var name by remember { mutableStateOf("") }
                    fun mentions() = members.filter { it.userId in picked }.joinToString(" ") { m ->
                        store.userOf(m.userId)?.usernames?.editableUsername?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "[${m.name.replace("]", "")}](tg://user?id=${m.userId})"
                    }
                    p.squads.forEach { (squad, words) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MetroButton(squad, Modifier.weight(1f).testTag("tg:gk:squad")) { put("$words "); onClose() }
                            MetroButton("✕", Modifier.testTag("tg:gk:squad:del")) { edit { it.copy(squads = it.squads - squad) } }
                        }
                    }
                    members.forEach { m -> Choice(m.name, m.userId in picked, "tg:gk:pick", Modifier.fillMaxWidth()) { picked = if (m.userId in picked) picked - m.userId else picked + m.userId } }
                    if (picked.isNotEmpty()) {
                        Wide(R.string.tg_gk_write_it, "mentionput") { put(mentions() + " "); onClose() }
                        MetroTextField(name, { name = it.take(30) }, stringResource(R.string.tg_gk_squad_name), Modifier.testTag("tg:gk:squadname"))
                        if (name.isNotBlank()) Wide(R.string.tg_gk_squad_save, "squadsave") { edit { it.copy(squads = it.squads + (name.trim() to mentions())) }; name = ""; picked = emptySet() }
                    }
                }
                Kit.Rules -> {
                    val info by produceState<TgInfoData?>(null, chatId) { value = s.info.info(chatId) }
                    Head(stringResource(R.string.tg_gk_rules))
                    PageNote(info?.description?.ifBlank { null } ?: stringResource(R.string.tg_g_nothing), Modifier.testTag("tg:gk:about"))
                    Head(stringResource(R.string.tg_o_note))
                    var note by remember { mutableStateOf(store.local.note(chatId)) }
                    MetroTextField(note, { note = it.take(TgLocal.MAX_NOTE); store.local.setNote(chatId, note) }, stringResource(R.string.tg_o_note), Modifier.testTag("tg:gk:note"))
                }
                Kit.Notify -> {
                    val morning = stringResource(R.string.tg_gk_morning)
                    Toggle(stringResource(R.string.tg_gk_until_morning), false, "tg:gk:morning", Modifier.fillMaxWidth()) {
                        val at = LocalDateTime.now().let { n -> n.toLocalDate().atTime(7, 0).let { if (it > n) it else it.plusDays(1) } }
                        store.mute(chatId, java.time.Duration.between(LocalDateTime.now(), at).seconds.toInt())
                        MetroToast.show(context, morning)
                    }
                    Toggle(stringResource(R.string.tg_gk_admin_only_ping), p.adminMentionsOnly, "tg:gk:adminping", Modifier.fillMaxWidth()) { edit { it.copy(adminMentionsOnly = !it.adminMentionsOnly) } }
                    Toggle(stringResource(R.string.tg_gk_no_joins), p.noJoinPoll, "tg:gk:nojoin", Modifier.fillMaxWidth()) { edit { it.copy(noJoinPoll = !it.noJoinPoll) } }
                    Toggle(stringResource(R.string.tg_gk_digest), p.digest, "tg:gk:digest", Modifier.fillMaxWidth()) {
                        edit { it.copy(digest = !it.digest) }
                        // What is kept back is told by the summary of the morning, so that is turned on with it.
                        val calm = com.metrowin.metrogram.notify.CalmPrefs.load(context)
                        if (!p.digest && !calm.morning) { com.metrowin.metrogram.notify.CalmPrefs.save(context, calm.copy(morning = true)); com.metrowin.metrogram.notify.MorningAlarm.arm(context) }
                    }
                    Head(stringResource(R.string.tg_gk_after_n))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0, 5, 10, 25).forEach { n -> Choice(if (n == 0) "1" else "$n", p.minUnread == n, "tg:gk:n:$n", Modifier.weight(1f)) { edit { it.copy(minUnread = n) } } }
                    }
                    Head(stringResource(R.string.tg_gk_quiet_hours))
                    listOf(-1 to -1, 22 * 60 to 7 * 60, 9 * 60 to 18 * 60, 13 * 60 to 15 * 60).forEach { (a, b) ->
                        val label = if (a < 0) stringResource(R.string.tg_gk_off) else "%02d:00 – %02d:00".format(a / 60, b / 60)
                        Choice(label, p.quietFrom == a && p.quietTo == b, "tg:gk:quiet:$a", Modifier.fillMaxWidth()) { edit { it.copy(quietFrom = a, quietTo = b) } }
                    }
                }
                Kit.Admin -> {
                    var reports by remember { mutableStateOf<List<TgBubble>?>(null) }
                    Wide(R.string.tg_gk_reports, "reports") { scope.launch { reports = store.matching(chatId, "@admin", null) } }
                    reports?.let { Lines(it, { id -> onClose(); onGo(id) }) }
                    if (rights.canRestrict) {
                        val closed by produceState<Boolean?>(null, chatId) { value = s.groups.load(chatId)?.perms?.let { !it.media } }
                        closed?.let { off ->
                            Wide(if (off) R.string.tg_gk_media_open else R.string.tg_gk_media_close, "media", ButtonRole.Danger) {
                                scope.launch { s.groups.load(chatId)?.perms?.let { s.groups.setPerms(chatId, it.copy(media = off)) }; onClose() }
                            }
                        }
                    }
                    val header = stringResource(R.string.tg_gk_export_head)
                    Wide(R.string.tg_gk_export, "export") {
                        scope.launch {
                            // Names and public usernames only: no number, no id.
                            val all = ArrayList<TgMember>()
                            while (all.size < 2000) { val next = s.info.members(chatId, "", all.size); all += next; if (next.size < TgInfo.PAGE) break }
                            val rows = all.distinctBy { it.userId }.joinToString("\n") { m -> m.name + (store.userOf(m.userId)?.usernames?.editableUsername?.takeIf { it.isNotBlank() }?.let { ", @$it" } ?: "") }
                            shareText(context, "$header: $title\n$rows")
                        }
                    }
                }
                Kit.Online -> {
                    Head(stringResource(R.string.tg_g_online))
                    val on = rememberMembers(chatId, s).filter { it.online }
                    if (on.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing))
                    on.forEach { m -> MetroText(m.name, Modifier.testTag("tg:gk:online"), size = 17.sp, weight = FontWeight.Normal) }
                }
            }
        }
    }
}

/** Polls, lists, places, contacts, links by site, files by type and the numbers of the group, from its last 1000 messages. */
@Composable
private fun Collections(chatId: Long, s: TgSession, onGo: (Long) -> Unit) {
    val all by produceState<List<TgBubble>?>(null, chatId) { value = s.store.history(chatId, 1000) }
    val bubbles = all
    if (bubbles == null) { PageNote(stringResource(R.string.tg_l10_working)); return }
    val got = remember(bubbles) { collect(bubbles) }
    var open by remember { mutableStateOf<Pair<String, List<TgBubble>>?>(null) }
    open?.let { (name, list) ->
        Head(name)
        Lines(list, onGo, 100)
        Wide(android.R.string.cancel, "back") { open = null }
        return
    }
    val me = stringResource(R.string.tg_o_from_me)
    @Composable
    fun drawer(label: String, list: List<TgBubble>) { if (list.isNotEmpty()) MetroButton("$label · ${list.size}", Modifier.fillMaxWidth().testTag("tg:gk:drawer")) { open = label to list } }
    PageNote(stringResource(R.string.tg_gk_collect_note, bubbles.size))
    drawer(stringResource(R.string.tg_gk_open_polls), got.polls)
    drawer(stringResource(R.string.tg_gk_tasks), got.tasks)
    drawer(stringResource(R.string.tg_gk_places), got.places)
    drawer(stringResource(R.string.tg_gk_contacts), got.contacts)
    drawer(stringResource(R.string.tg_gk_top_week), remember(bubbles) { mostReacted(bubbles, now()) })
    if (got.links.isNotEmpty()) Head(stringResource(R.string.tg_gk_links))
    got.links.entries.sortedByDescending { it.value.size }.take(20).forEach { drawer(it.key, it.value) }
    if (got.files.isNotEmpty()) Head(stringResource(R.string.tg_gk_files))
    got.files.entries.sortedByDescending { it.value.size }.take(20).forEach { drawer(".${it.key}", it.value) }
    val ranking = remember(bubbles) { reactionRanking(bubbles, me) }
    if (ranking.isNotEmpty()) Head(stringResource(R.string.tg_gk_ranking))
    ranking.forEach { (who, n) -> PageNote("$who · $n") }
    Head(stringResource(R.string.tg_gk_my_numbers))
    val mine = remember(bubbles) { bubbles.filter { it.outgoing && it.kind != TgKind.Service } }
    PageNote(stringResource(R.string.tg_gk_my_line, mine.size, mine.sumOf { b -> b.reactions.sumOf { it.count } }, busiestHour(mine.map { it.date })?.let { "%02d:00".format(it) } ?: "–"))
}

/** What can be done with the picked messages beyond forwarding them as they are. */
@Composable
internal fun SelectionExtras(
    picked: List<TgBubble>, locked: Boolean, s: TgSession, title: String, onForwardText: (String) -> Unit, onReply: (String, TgBubble) -> Unit, put: (String) -> Unit, onClose: () -> Unit, onCompare: (() -> Unit)? = null, onPrint: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val me = stringResource(R.string.tg_o_from_me)
    var blur by remember { mutableStateOf(true) }
    fun text() = transcript(picked, me, ::whenText)
    fun saved(ok: Boolean) { MetroToast.show(context, if (ok) R.string.tg_gk_image_saved else R.string.tg_err_other); onClose() }
    // Before Android 10 a file cannot be added to the gallery without a permission this app does not ask for: the user picks the place instead.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) saved(writeImage(context, uri) { conversationImage(picked, me, blur, ::whenText) })
    }
    DialogFrame(onClose, title = stringResource(R.string.tg_act_more)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // A chat with protected content lets nothing out.
            if (!locked) {
                Wide(R.string.tg_gk_copy_names, "copynames") { TgClip.copy(context, text()); onClose() }
                Wide(R.string.tg_gk_forward_text, "forwardtext") { onForwardText(text().take(TgStore.MAX_TEXT)); onClose() }
                Toggle(stringResource(R.string.tg_gk_blur_names), blur, "tg:gk:blur", Modifier.fillMaxWidth()) { blur = !blur }
                Wide(R.string.tg_gk_save_image, "image") {
                    val file = "chat-${System.currentTimeMillis()}.png"
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) picker.launch(file) else {
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, file)
                            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        }
                        val uri = runCatching { context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
                        saved(uri != null && writeImage(context, uri) { conversationImage(picked, me, blur, ::whenText) })
                    }
                }
            }
            onCompare?.let { Wide(R.string.tg_cp_compare, "compare", onClick = it) }
            onPrint?.let { Wide(R.string.tg_cp_m_print, "print", onClick = it) }
            Wide(R.string.tg_gk_reply_all, "replyall") {
                val quoted = picked.joinToString("\n") { b -> "> " + (b.sender ?: me) + ": " + b.text.lineSequence().firstOrNull().orEmpty().take(120) }
                onReply("$quoted\n", picked.first()); onClose()
            }
            val paid = picked.map { (if (it.outgoing) me else it.sender ?: title) to amountsIn(it.text) }.filter { it.second > 0 }
            if (paid.isNotEmpty()) {
                val gets = stringResource(R.string.tg_gk_gets)
                val owes = stringResource(R.string.tg_gk_owes)
                val lines = splitExpenses(paid).joinToString("\n") { (who, c) -> "$who: ${if (c >= 0) gets else owes} %.2f".format(kotlin.math.abs(c) / 100.0) }
                Head(stringResource(R.string.tg_gk_split))
                PageNote(lines, Modifier.testTag("tg:gk:split"))
                Wide(R.string.tg_gk_write_it, "splitput") { put(lines); onClose() }
            }
        }
    }
}

private fun writeImage(context: Context, uri: android.net.Uri, draw: () -> android.graphics.Bitmap): Boolean = runCatching {
    context.contentResolver.openOutputStream(uri)!!.use { draw().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
}.getOrDefault(false)

/** The picked messages drawn as a picture; with [blur] the names are bars. */
private fun conversationImage(picked: List<TgBubble>, me: String, blur: Boolean, time: (Int) -> String): android.graphics.Bitmap {
    val width = 1080
    val pad = 48
    val name = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f; isFakeBoldText = true; color = 0xFF1BA1E2.toInt() }
    val words = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 42f; color = 0xFFFFFFFF.toInt() }
    val blocks = picked.take(60).map { b ->
        val who = if (b.outgoing) me else b.sender.orEmpty()
        val layout = android.text.StaticLayout.Builder.obtain(b.text.ifBlank { "📎" }, 0, b.text.ifBlank { "📎" }.length, words, width - pad * 2).build()
        Triple(who, time(b.date), layout)
    }
    val height = pad * 2 + blocks.sumOf { it.third.height + 44 + 28 }
    val bitmap = android.graphics.Bitmap.createBitmap(width, height.coerceAtMost(12_000), android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(0xFF101010.toInt())
    var y = pad.toFloat()
    blocks.forEach { (who, at, layout) ->
        // A hidden name is a bar of one width, so that not even its length tells who it was.
        if (blur) {
            canvas.drawRect(pad.toFloat(), y + 6, pad + 220f, y + 38, android.graphics.Paint().apply { color = 0xFF777777.toInt() })
            canvas.drawText(at, pad + 240f, y + 34, name)
        } else canvas.drawText("$who · $at", pad.toFloat(), y + 34, name)
        y += 44
        canvas.save(); canvas.translate(pad.toFloat(), y); layout.draw(canvas); canvas.restore()
        y += layout.height + 28
    }
    return bitmap
}

/** The rows of the menu of one message of a group: event, poll, read mark, warning. */
@Composable
internal fun GroupMessageRows(b: TgBubble, c: TgConv, s: TgSession, row: @Composable (Int, String, () -> Unit) -> Unit, put: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val store = s.store
    val sent = LocalDateTime.ofInstant(java.time.Instant.ofEpochSecond(b.date.toLong()), ZoneId.systemDefault())
    val event = remember(b.id, b.text) { eventTime(b.text, sent) }
    if (event != null) row(R.string.tg_gk_calendar, "calendar") { onClose(); addToCalendar(context, event, b.text.take(80)) }
    (b.media as? TgMedia.Poll)?.takeIf { !it.closed && it.closeDate > now() }?.let { poll ->
        row(R.string.tg_gk_remind_poll, "remindpoll") { onClose(); remindAt(context, store, c.chatId, b.id, maxOf(now() + 30, poll.closeDate - 600), c.title) }
    }
    if (b.id > 0) row(R.string.tg_gk_read_to_here, "readhere") { onClose(); store.view(listOf(b.id)) }
    if (c.rights.canRestrict && !b.outgoing && b.senderId != 0L) {
        val n = store.local.groupPref(c.chatId).peer(b.senderId).warns + 1
        val words = stringResource(R.string.tg_gk_warn_text, b.sender.orEmpty(), n)
        row(R.string.tg_gk_warn, "warn") {
            onClose()
            store.local.editGroup(c.chatId) { it.with(b.senderId, it.peer(b.senderId).copy(warns = n)) }
            // Written in the box, not sent: the administrator decides.
            put(words)
        }
    }
}
