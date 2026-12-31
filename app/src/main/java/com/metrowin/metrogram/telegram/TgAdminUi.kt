package com.metrowin.metrogram.telegram

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.foundation.horizontalScroll
import com.metrowin.metrogram.ui.scrollIndicator
import com.metrowin.metrogram.ui.Loading
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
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
import com.metrowin.metrogram.ui.whenText
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.metrowin.metrogram.ui.currentLocale

/** The words for a number of seconds: the ones the app has for the choices, or minutes and seconds; [zero] says what 0 means where it is used (off, no limit, for good). */
@Composable
internal fun timeText(seconds: Int, zero: Int): String = when (seconds) {
    0 -> stringResource(zero)
    10 -> stringResource(R.string.tg_a_t_10s)
    30 -> stringResource(R.string.tg_a_t_30s)
    60 -> stringResource(R.string.tg_a_t_1m)
    300 -> stringResource(R.string.tg_a_t_5m)
    900 -> stringResource(R.string.tg_a_t_15m)
    3600 -> stringResource(R.string.tg_a_t_1h)
    86_400 -> stringResource(R.string.tg_a_t_1d)
    7 * 86_400 -> stringResource(R.string.tg_a_t_1w)
    30 * 86_400, 31 * 86_400 -> stringResource(R.string.tg_a_t_1mo)
    else -> duration(seconds)
}

/** Choices in rows of [perRow]; the one equal to [current] is filled. */
@Composable
private fun ChoiceRows(values: List<Int>, current: Int, tag: String, zero: Int, perRow: Int = 3, onPick: (Int) -> Unit) {
    values.chunked(perRow).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { v -> Choice(timeText(v, zero), v == current, "$tag:$v", Modifier.weight(1f)) { onPick(v) } }
            repeat(perRow - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

private fun dateText(seconds: Int): String = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(seconds * 1000L))

/**
 * The tools of the info page that are not for everybody: the time after which messages disappear, slow mode, and the doors to requests, the log of actions and the statistics, each only
 * where the rights say so; and the report, which any member may make ([onReport] opens its dialog, which the page shows outside its scrolling column). [onChanged] says the page must ask again.
 */
@Composable
internal fun AdminTools(d: TgInfoData, chatId: Long, s: TgSession, onRoute: (TgRoute) -> Unit, onReport: () -> Unit, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    if (autoDeleteAllowed(d.kind, d.rights)) {
        PageNote(stringResource(R.string.tg_a_auto_title), Modifier.padding(top = 6.dp))
        PageNote(stringResource(R.string.tg_a_auto_note))
        ChoiceRows(TgAdminChoices.autoDelete + listOfNotNull(d.autoDelete.takeIf { it !in TgAdminChoices.autoDelete && it > 0 }), d.autoDelete, "tg:auto", R.string.tg_a_t_off) { v ->
            scope.launch { if (s.admin.setAutoDelete(chatId, v)) onChanged() }
        }
    }
    if (d.supergroup && d.kind == TgChatKind.Group && d.rights.canRestrict) {
        PageNote(stringResource(R.string.tg_a_slow_title), Modifier.padding(top = 6.dp))
        PageNote(stringResource(R.string.tg_a_slow_note))
        ChoiceRows(TgAdminChoices.slowMode, d.slowMode, "tg:slow", R.string.tg_a_t_off, perRow = 4) { v -> scope.launch { if (s.admin.setSlowMode(chatId, v)) onChanged() } }
    }
    val admin = d.rights.role == TgRole.Admin || d.rights.role == TgRole.Owner
    val requests = d.rights.canLinks && (d.kind == TgChatKind.Group || d.kind == TgChatKind.Channel)
    val log = d.supergroup && admin
    val edit = (d.kind == TgChatKind.Group || d.kind == TgChatKind.Channel) && (d.rights.canChangeInfo || d.rights.canRestrict)
    if (requests || log || d.canStats || edit) PageNote(stringResource(R.string.tg_a_tools), Modifier.padding(top = 6.dp))
    if (edit) MetroButton(stringResource(R.string.tg_l16_btn), Modifier.fillMaxWidth().testTag("tg:admin:edit"), mark = com.metrowin.metrogram.ui.Mark.Gear) { onRoute(TgRoute.GroupEdit(chatId)) }
    if (requests) MetroButton(stringResource(R.string.tg_a_req_btn, d.pendingRequests), Modifier.fillMaxWidth().testTag("tg:admin:requests"), mark = com.metrowin.metrogram.ui.Mark.Person) { onRoute(TgRoute.Requests(chatId)) }
    if (log) MetroButton(stringResource(R.string.tg_a_log_btn), Modifier.fillMaxWidth().testTag("tg:admin:log"), mark = com.metrowin.metrogram.ui.Mark.Tasks) { onRoute(TgRoute.EventLog(chatId)) }
    if (d.canStats) MetroButton(stringResource(R.string.tg_a_stats_btn), Modifier.fillMaxWidth().testTag("tg:admin:stats"), mark = com.metrowin.metrogram.ui.Mark.Chart) { onRoute(TgRoute.Stats(chatId)) }
    if (d.canReport) MetroButton(stringResource(R.string.tg_a_report), Modifier.fillMaxWidth().testTag("tg:info:report"), onClick = onReport, mark = com.metrowin.metrogram.ui.Mark.Shield)
}

/**
 * A report, one question at a time as Telegram asks (the reasons are Telegram's own, in its words). It is never sent without a tap on a reason, and the words of the person go only to Telegram.
 * [messageIds] are the messages it is about (none: the chat or the person).
 */
@Composable
internal fun ReportDialog(chatId: Long, messageIds: List<Long>, s: TgSession, onClose: () -> Unit) {
    var step by remember { mutableStateOf<TgReport?>(null) }
    var text by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(chatId) { step = s.admin.report(chatId, ByteArray(0), messageIds) }
    fun go(option: ByteArray, words: String = "") { step = null; scope.launch { step = s.admin.report(chatId, option, messageIds, words) } }
    DialogFrame(onClose, title = stringResource(R.string.tg_a_rp_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NoticeLine(s.store)
            when (val st = step) {
                null -> PageNote(stringResource(R.string.tg_a_rp_wait), Modifier.testTag("tg:report:wait"))
                is TgReport.Options -> {
                    if (st.title.isNotBlank()) PageNote(st.title, Modifier.testTag("tg:report:title"))
                    st.options.forEach { o -> MetroButton(o.text, Modifier.fillMaxWidth().testTag("tg:report:option")) { go(o.id) } }
                }
                is TgReport.Text -> {
                    MetroTextField(text, { text = it.take(TgAdmin.MAX_REPORT_TEXT) }, stringResource(R.string.tg_a_rp_text_hint), Modifier.testTag("tg:report:text"), capital = KeyboardCapitalization.Sentences)
                    if (st.optional) PageNote(stringResource(R.string.tg_a_rp_optional))
                    MetroButton(stringResource(R.string.tg_a_rp_send), Modifier.fillMaxWidth().testTag("tg:report:send"), ButtonRole.Primary) { if (st.optional || text.isNotBlank()) go(st.option, text) }
                }
                TgReport.Messages -> PageNote(stringResource(R.string.tg_a_rp_messages), Modifier.testTag("tg:report:messages"))
                TgReport.Done -> PageNote(stringResource(R.string.tg_a_rp_done), Modifier.testTag("tg:report:done"))
                TgReport.Failed -> PageNote(stringResource(R.string.tg_a_rp_failed), Modifier.testTag("tg:report:failed"))
            }
            val over = step is TgReport.Done || step is TgReport.Messages || step is TgReport.Failed
            MetroButton(stringResource(if (over) android.R.string.ok else android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:report:close"), onClick = onClose)
        }
    }
}

/** Who the person posts as in a chat (himself, the group, a channel): the choice goes to Telegram and stays for the chat. A choice that needs Premium is shown and cannot be taken. */
@Composable
internal fun SendAsDialog(chatId: Long, s: TgSession, onClose: () -> Unit) {
    var list by remember { mutableStateOf<List<TgSender>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(chatId) { list = s.admin.senders(chatId) }
    DialogFrame(onClose, title = stringResource(R.string.tg_a_as_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_a_as_note))
            NoticeLine(s.store)
            if (list == null) Loading(stringResource(R.string.tg_g_loading))
            list?.forEach { x ->
                Choice(if (x.premium) x.name + " (" + stringResource(R.string.tg_a_as_premium) + ")" else x.name, x.current, "tg:sendas:item", Modifier.fillMaxWidth()) {
                    if (!x.premium) scope.launch { if (s.admin.setSender(chatId, x)) onClose() }
                }
            }
        }
    }
}

/** A new link of invitation with a time and a limit, or one that asks for approval. The link goes to the clipboard, marked sensitive, as the others do. */
@Composable
internal fun NewLinkDialog(chatId: Long, s: TgSession, onClose: () -> Unit, edit: TgInvite? = null, onMade: () -> Unit) {
    // Editing: the time left counts from now, so the link keeps what it had unless a choice is touched.
    val left = edit?.expires?.let { it - (System.currentTimeMillis() / 1000).toInt() }?.takeIf { it > 0 } ?: 0
    var name by remember { mutableStateOf(edit?.name.orEmpty()) }
    var expire by remember { mutableIntStateOf(left) }
    var limit by remember { mutableIntStateOf(edit?.limit ?: 0) }
    var approve by remember { mutableStateOf(edit?.request == true) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DialogFrame(onClose, title = stringResource(if (edit == null) R.string.tg_a_link_title else R.string.tg_l17_link_edit)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NoticeLine(s.store)
            MetroTextField(name, { name = it.take(TgAdmin.MAX_LINK_NAME) }, stringResource(R.string.tg_a_link_name), Modifier.testTag("tg:newlink:name"), capital = KeyboardCapitalization.Words)
            PageNote(stringResource(R.string.tg_a_link_expire))
            ChoiceRows(TgAdminChoices.linkExpire + listOfNotNull(left.takeIf { it > 0 }), expire, "tg:newlink:expire", R.string.tg_a_t_never, perRow = 4) { expire = it }
            Choice(stringResource(R.string.tg_a_link_approve), approve, "tg:newlink:approve", Modifier.fillMaxWidth()) { approve = !approve }
            if (!approve) {
                PageNote(stringResource(R.string.tg_a_link_limit))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (TgAdminChoices.linkLimit + listOfNotNull(limit.takeIf { it > 0 && it !in TgAdminChoices.linkLimit })).forEach { v ->
                        Choice(if (v == 0) stringResource(R.string.tg_a_t_never) else stringResource(R.string.tg_a_limit_n, v), v == limit, "tg:newlink:limit:$v", Modifier.weight(1f)) { limit = v }
                    }
                }
            }
            MetroButton(stringResource(if (edit == null) R.string.tg_a_link_make else R.string.tg_l17_link_save), Modifier.fillMaxWidth().testTag("tg:newlink:make"), ButtonRole.Primary) {
                scope.launch {
                    if (edit != null) { if (s.admin.editInvite(chatId, edit.link, name, expire, limit, approve)) onMade() }
                    else s.admin.createInvite(chatId, name, expire, limit, approve)?.let { copy(context, it, sensitive = true); onMade() }
                }
            }
        }
    }
}

/** What a link of invitation is limited by, in a line: its time, its limit, the approval, who waits. */
@Composable
internal fun inviteDetail(i: TgInvite): String = listOfNotNull(
    i.expires.takeIf { it > 0 }?.let { stringResource(R.string.tg_a_link_expires, dateText(it)) },
    i.limit.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.tg_a_link_limited, it, it) },
    stringResource(R.string.tg_a_link_request).takeIf { i.request },
    i.pending.takeIf { it > 0 }?.let { stringResource(R.string.tg_a_link_waiting, it) },
).joinToString(" · ")

/** The people who wait to join: accept or refuse one at a time, or all at once after a question. */
@Composable
internal fun TgRequestsPage(chatId: Long, s: TgSession) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<TgJoinRequest>?>(null) }
    var atEnd by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(chatId) { val r = s.admin.requests(chatId); list = r; atEnd = r.size < TgInfo.PAGE }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(stringResource(R.string.tg_a_req_title).lowercase(), size = 36.sp, modifier = Modifier.testTag("tg:requests:title"))
            NoticeLine(s.store)
            val l = list
            if (l == null) Loading(stringResource(R.string.tg_g_loading))
            else if (l.isEmpty()) PageNote(stringResource(R.string.tg_a_req_none), Modifier.testTag("tg:requests:empty"))
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.tg_a_req_all_yes), Modifier.weight(1f).testTag("tg:requests:allyes")) { ask = true }
                MetroButton(stringResource(R.string.tg_a_req_all_no), Modifier.weight(1f).testTag("tg:requests:allno"), ButtonRole.Danger) { ask = false }
            }
        }
        val list_requests = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(Modifier.weight(1f).scrollIndicator(list_requests).testTag("tg:requests"), state = list_requests) {
            items(list.orEmpty(), key = { it.userId }) { r ->
                val no = { scope.launch { if (s.admin.answerRequest(chatId, r.userId, false)) list = list?.filter { it.userId != r.userId } }; Unit }
                val yes = { scope.launch { if (s.admin.answerRequest(chatId, r.userId, true)) list = list?.filter { it.userId != r.userId } }; Unit }
                Column(Modifier.fillMaxWidth().swipeRow(true, true, no, yes, leftWord = stringResource(R.string.tg_a_req_no), rightWord = stringResource(R.string.tg_a_req_yes)).padding(vertical = 8.dp).testTag("tg:request")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TgAvatar(r.name, 44.dp, face = r.face)
                        Box(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            MetroText(r.name, size = 20.sp, maxLines = 1)
                            MetroText(whenText(r.date * 1000L), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                        }
                    }
                    if (r.bio.isNotBlank()) MetroText(r.bio, size = 14.sp, weight = FontWeight.Normal, maxLines = 3)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetroButton(stringResource(R.string.tg_a_req_yes), Modifier.weight(1f).testTag("tg:request:yes"), ButtonRole.Primary) {
                            scope.launch { if (s.admin.answerRequest(chatId, r.userId, true)) list = list?.filter { it.userId != r.userId } }
                        }
                        MetroButton(stringResource(R.string.tg_a_req_no), Modifier.weight(1f).testTag("tg:request:no")) {
                            scope.launch { if (s.admin.answerRequest(chatId, r.userId, false)) list = list?.filter { it.userId != r.userId } }
                        }
                    }
                }
            }
            item(key = "more") {
                if (!atEnd && !list.isNullOrEmpty()) MetroButton(stringResource(R.string.tg_g_more), Modifier.fillMaxWidth().testTag("tg:requests:more")) {
                    scope.launch { val next = s.admin.requests(chatId, list?.lastOrNull()); list = list.orEmpty() + next.filter { n -> list.orEmpty().none { it.userId == n.userId } }; if (next.size < TgInfo.PAGE) atEnd = true }
                }
            }
        }
    }
    ask?.let { yes ->
        ConfirmDialog(
            stringResource(R.string.tg_a_req_title), stringResource(if (yes) R.string.tg_a_req_all_yes_text else R.string.tg_a_req_all_no_text),
            stringResource(if (yes) R.string.tg_a_req_all_yes else R.string.tg_a_req_all_no), "tg:requests:ask",
            { ask = null; scope.launch { if (s.admin.answerAll(chatId, yes)) list = emptyList() } }, { ask = null },
        )
    }
}

@Composable
private fun eventText(e: TgEvent): String {
    val on = stringResource(R.string.tg_a_on)
    val off = stringResource(R.string.tg_a_off)
    fun state() = if (e.number == 1) on else off
    return when (e.kind) {
        TgEventKind.Edited -> stringResource(R.string.tg_a_ev_edited, e.who)
        TgEventKind.Deleted -> stringResource(R.string.tg_a_ev_deleted, e.who, e.subject)
        TgEventKind.Pinned -> stringResource(R.string.tg_a_ev_pinned, e.who)
        TgEventKind.Unpinned -> stringResource(R.string.tg_a_ev_unpinned, e.who)
        TgEventKind.PollStopped -> stringResource(R.string.tg_a_ev_poll, e.who)
        TgEventKind.Joined -> stringResource(R.string.tg_a_ev_joined, e.who)
        TgEventKind.JoinedLink -> stringResource(R.string.tg_a_ev_joined_link, e.who)
        TgEventKind.JoinedRequest -> stringResource(R.string.tg_a_ev_joined_req, e.who, e.subject)
        TgEventKind.Invited -> stringResource(R.string.tg_a_ev_invited, e.who, e.subject)
        TgEventKind.Left -> stringResource(R.string.tg_a_ev_left, e.who)
        TgEventKind.Promoted -> stringResource(if (e.number == TgRole.Admin.ordinal || e.number == TgRole.Owner.ordinal) R.string.tg_a_ev_promoted else R.string.tg_a_ev_demoted, e.who, e.subject)
        TgEventKind.Restricted -> when (e.number) {
            TgRole.Banned.ordinal -> stringResource(R.string.tg_a_ev_banned, e.who, e.subject) + (e.detail.toIntOrNull()?.takeIf { it > 0 }?.let { " " + stringResource(R.string.tg_a_ev_banned_until, dateText(it)) } ?: "")
            TgRole.Restricted.ordinal -> stringResource(R.string.tg_a_ev_restricted, e.who, e.subject)
            else -> stringResource(R.string.tg_a_ev_unrestricted, e.who, e.subject)
        }
        TgEventKind.Title -> stringResource(R.string.tg_a_ev_title, e.who)
        TgEventKind.Description -> stringResource(R.string.tg_a_ev_description, e.who)
        TgEventKind.Username -> stringResource(R.string.tg_a_ev_username, e.who)
        TgEventKind.Photo -> stringResource(R.string.tg_a_ev_photo, e.who)
        TgEventKind.Permissions -> stringResource(R.string.tg_a_ev_permissions, e.who)
        TgEventKind.SlowMode -> stringResource(R.string.tg_a_ev_slow, e.who, timeText(e.number, R.string.tg_a_t_off))
        TgEventKind.AutoDelete -> stringResource(R.string.tg_a_ev_auto, e.who, timeText(e.number, R.string.tg_a_t_off))
        TgEventKind.Protected -> stringResource(R.string.tg_a_ev_setting, e.who, stringResource(R.string.tg_a_set_protected), state())
        TgEventKind.Invites -> stringResource(R.string.tg_a_ev_setting, e.who, stringResource(R.string.tg_a_set_invites), state())
        TgEventKind.SignMessages -> stringResource(R.string.tg_a_ev_setting, e.who, stringResource(R.string.tg_a_set_sign), state())
        TgEventKind.History -> stringResource(R.string.tg_a_ev_setting, e.who, stringResource(R.string.tg_a_set_history), state())
        TgEventKind.LinkEdit -> stringResource(R.string.tg_a_ev_link, e.who)
        TgEventKind.LinkRevoke -> stringResource(R.string.tg_a_ev_link_revoked, e.who)
        TgEventKind.LinkDelete -> stringResource(R.string.tg_a_ev_link_deleted, e.who)
        TgEventKind.VideoChat -> stringResource(R.string.tg_a_ev_video, e.who)
        TgEventKind.Forum -> stringResource(R.string.tg_a_ev_forum, e.who)
        TgEventKind.Other -> stringResource(R.string.tg_a_ev_other, e.who)
    }
}

/** What the administrators did, newest first, by group (messages, members, settings) and by a word searched. Telegram keeps the log for two days. */
@Composable
internal fun TgEventLogPage(chatId: Long, s: TgSession) {
    val scope = rememberCoroutineScope()
    var group by remember { mutableStateOf(TgEventGroup.All) }
    var query by remember { mutableStateOf("") }
    var events by remember { mutableStateOf<List<TgEvent>?>(null) }
    var atEnd by remember { mutableStateOf(false) }
    var by by remember { mutableLongStateOf(0L) }
    val people by produceState(emptyList<TgMember>(), chatId) { value = s.info.members(chatId, "", 0, TgMemberFilter.Admins) }
    LaunchedEffect(group, query, by) {
        events = null
        if (query.isNotBlank()) delay(300)
        val r = s.admin.events(chatId, group, query, 0, by)
        events = r; atEnd = r.size < TgInfo.PAGE
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(stringResource(R.string.tg_a_log_title).lowercase(), size = 36.sp, modifier = Modifier.testTag("tg:log:title"))
            PageNote(stringResource(R.string.tg_a_log_note))
            NoticeLine(s.store)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(TgEventGroup.All to R.string.tg_a_log_all, TgEventGroup.Messages to R.string.tg_a_log_msgs, TgEventGroup.Members to R.string.tg_a_log_members, TgEventGroup.Settings to R.string.tg_a_log_settings)
                    .forEach { (g, label) -> Choice(stringResource(label), group == g, "tg:log:${g.name}", Modifier.weight(1f)) { group = g } }
            }
            MetroTextField(query, { query = it.take(64) }, stringResource(R.string.tg_a_log_search), Modifier.testTag("tg:log:search"), action = ImeAction.Search)
            if (people.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                people.forEach { m -> Choice(m.name, by == m.userId, "tg:log:by") { by = if (by == m.userId) 0L else m.userId } }
            }
        }
        val list = events
        if (list == null) Loading(stringResource(R.string.tg_g_loading), Modifier.padding(top = 8.dp))
        else if (list.isEmpty()) PageNote(stringResource(R.string.tg_a_log_none), Modifier.padding(top = 8.dp).testTag("tg:log:empty"))
        val list_log = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(Modifier.weight(1f).scrollIndicator(list_log).testTag("tg:log"), state = list_log) {
            items(list.orEmpty(), key = { it.id }) { e ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("tg:log:item")) {
                    MetroText(eventText(e), size = 16.sp, weight = FontWeight.Normal)
                    if (e.detail.isNotBlank() && e.kind != TgEventKind.Restricted) MetroText(e.detail, size = 14.sp, weight = FontWeight.Normal, color = LocalAccent.current, maxLines = 4)
                    MetroText(whenText(e.date * 1000L), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                }
            }
            item(key = "more") {
                if (!atEnd && !list.isNullOrEmpty()) MetroButton(stringResource(R.string.tg_g_more), Modifier.fillMaxWidth().testTag("tg:log:more")) {
                    scope.launch { val next = s.admin.events(chatId, group, query, list.orEmpty().last().id, by); events = list.orEmpty() + next; if (next.size < TgInfo.PAGE) atEnd = true }
                }
            }
        }
    }
}

@Composable
private fun statLabel(k: TgStatKey) = stringResource(
    when (k) {
        TgStatKey.Members -> R.string.tg_a_st_members
        TgStatKey.MeanViews -> R.string.tg_a_st_views
        TgStatKey.MeanShares -> R.string.tg_a_st_shares
        TgStatKey.MeanReactions -> R.string.tg_a_st_reactions
        TgStatKey.Notifications -> R.string.tg_a_st_notif
        TgStatKey.Messages -> R.string.tg_a_st_messages
        TgStatKey.Viewers -> R.string.tg_a_st_viewers
        TgStatKey.Senders -> R.string.tg_a_st_senders
    },
)

private fun numberText(n: TgStatNumber): String {
    val v = if (n.key == TgStatKey.Notifications) String.format(Locale.getDefault(), "%.1f%%", n.value) else if (n.value == Math.floor(n.value)) String.format(Locale.getDefault(), "%,d", n.value.toLong()) else String.format(Locale.getDefault(), "%,.1f", n.value)
    return v
}

/** The statistics of a channel or a group for its administrators, as numbers with their growth and the top lists (the graphs are not drawn). */
@Composable
internal fun TgStatsPage(chatId: Long, s: TgSession) {
    var stats by remember { mutableStateOf<TgStats?>(null) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(chatId) { stats = s.admin.statistics(chatId); done = true }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroText(stringResource(R.string.tg_a_st_title).lowercase(), size = 36.sp, modifier = Modifier.testTag("tg:stats:title"))
        NoticeLine(s.store)
        val st = stats
        if (!done) Loading(stringResource(R.string.tg_g_loading))
        else if (st == null) PageNote(stringResource(R.string.tg_a_st_none), Modifier.testTag("tg:stats:none"))
        else {
            if (st.to > 0) PageNote(stringResource(R.string.tg_a_st_period, dateText(st.from), dateText(st.to)), Modifier.testTag("tg:stats:period"))
            st.numbers.forEach { n ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("tg:stats:number")) {
                    MetroText(statLabel(n.key), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetroText(numberText(n), size = 30.sp)
                        n.growth?.takeIf { it != 0.0 }?.let { g -> MetroText(String.format(currentLocale(), "%+.1f%%", g), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current) }
                    }
                }
            }
            listOf(TgTopKind.Senders to R.string.tg_a_st_top_senders, TgTopKind.Admins to R.string.tg_a_st_top_admins, TgTopKind.Inviters to R.string.tg_a_st_top_inviters).forEach { (k, title) ->
                val rows = st.top.filter { it.kind == k }
                if (rows.isNotEmpty()) {
                    PageNote(stringResource(title), Modifier.padding(top = 8.dp))
                    rows.forEach { r ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag("tg:stats:top")) {
                            MetroText(r.name, size = 18.sp, maxLines = 1)
                            val p = r.parts
                            MetroText(
                                when (k) {
                                    TgTopKind.Senders -> stringResource(R.string.tg_a_st_sender_line, p[0], p[1])
                                    TgTopKind.Admins -> stringResource(R.string.tg_a_st_admin_line, p[0], p[1], p[2])
                                    TgTopKind.Inviters -> stringResource(R.string.tg_a_st_inviter_line, p[0])
                                },
                                size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle,
                            )
                        }
                    }
                }
            }
            st.graphs.forEach { GraphCard(it) }
            if (st.channel) ChannelNumbers(chatId, s, st)
            if (st.graphs.isEmpty()) PageNote(stringResource(R.string.tg_a_st_graphs), Modifier.padding(top = 8.dp, bottom = 16.dp))
        }
    }
}

/** For how long a member is banned: a list of times; the choice goes to a question before anything is done. */
@Composable
internal fun BanForDialog(name: String, onPick: (Int) -> Unit, onClose: () -> Unit) {
    DialogFrame(onClose, title = name) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_a_for_title))
            TgAdminChoices.banFor.forEach { v -> MetroButton(timeText(v, R.string.tg_a_t_forever), Modifier.fillMaxWidth().testTag("tg:banfor:$v")) { onPick(v) } }
        }
    }
}

@Composable
internal fun PermRow(label: Int, on: Boolean, tag: String, set: (Boolean) -> Unit) = Choice(stringResource(label), on, "tg:perm:$tag", Modifier.fillMaxWidth()) { set(!on) }

/** The permissions of one member: eight switches and how long they last. All on lifts the restriction. */
@Composable
internal fun PermsDialog(chatId: Long, m: TgMember, s: TgSession, onDone: () -> Unit, onClose: () -> Unit, others: List<Long> = emptyList()) {
    var perms by remember { mutableStateOf<TgPerms?>(null) }
    var forSeconds by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(m.userId) { perms = s.admin.memberPerms(chatId, m.userId) ?: TgPerms() }
    DialogFrame(onClose, title = stringResource(R.string.tg_a_p_title, m.name)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NoticeLine(s.store)
            val p = perms
            if (p == null) Loading(stringResource(R.string.tg_g_loading))
            else {
                PermRow(R.string.tg_a_p_messages, p.messages, "messages") { perms = p.copy(messages = it) }
                PermRow(R.string.tg_a_p_media, p.media, "media") { perms = p.copy(media = it) }
                PermRow(R.string.tg_a_p_polls, p.polls, "polls") { perms = p.copy(polls = it) }
                PermRow(R.string.tg_a_p_other, p.other, "other") { perms = p.copy(other = it) }
                PermRow(R.string.tg_a_p_links, p.links, "links") { perms = p.copy(links = it) }
                PermRow(R.string.tg_a_p_invite, p.invite, "invite") { perms = p.copy(invite = it) }
                PermRow(R.string.tg_a_p_pin, p.pin, "pin") { perms = p.copy(pin = it) }
                PermRow(R.string.tg_a_p_info, p.info, "info") { perms = p.copy(info = it) }
                // Where this differs from what every member of the group may do.
                val base = remember(chatId) { permsOf(s.store.chatOf(chatId)?.permissions) }
                val differ = listOf(
                    R.string.tg_a_p_messages to (p.messages != base.messages), R.string.tg_a_p_media to (p.media != base.media), R.string.tg_a_p_polls to (p.polls != base.polls),
                    R.string.tg_a_p_other to (p.other != base.other), R.string.tg_a_p_links to (p.links != base.links), R.string.tg_a_p_invite to (p.invite != base.invite),
                    R.string.tg_a_p_pin to (p.pin != base.pin), R.string.tg_a_p_info to (p.info != base.info),
                ).filter { it.second }.map { stringResource(it.first) }
                if (differ.isNotEmpty()) PageNote(stringResource(R.string.tg_gk_differs, differ.joinToString(", ")), Modifier.testTag("tg:perm:differs"))
                PageNote(stringResource(R.string.tg_a_p_for), Modifier.padding(top = 4.dp))
                ChoiceRows(TgAdminChoices.banFor, forSeconds, "tg:permfor", R.string.tg_a_t_forever) { forSeconds = it }
                MetroButton(stringResource(R.string.tg_a_p_apply), Modifier.fillMaxWidth().testTag("tg:perm:apply"), ButtonRole.Primary) {
                    scope.launch {
                        var ok = true
                        for (id in listOf(m.userId) + others) ok = s.admin.setMemberPerms(chatId, id, p, forSeconds) && ok
                        if (ok) onDone()
                    }
                }
            }
        }
    }
}
