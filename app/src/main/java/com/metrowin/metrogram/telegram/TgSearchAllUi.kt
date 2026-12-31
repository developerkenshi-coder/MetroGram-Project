package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.LocalMetroColors
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.launch

internal fun sinceLabel(s: TgSince) = when (s) {
    TgSince.Any -> R.string.tg_l10_sa_any
    TgSince.Today -> R.string.tg_l10_sa_today
    TgSince.Week -> R.string.tg_l10_sa_week
    TgSince.Month -> R.string.tg_l10_sa_month
    TgSince.Year -> R.string.tg_l10_sa_year
}

/** The search in all chats: words, kind, person and date; a touch on a result opens its chat. [offline] makes the search go through this phone's database only. */
@Composable
internal fun TgSearchAllPage(s: TgSession, offline: Boolean, onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var f by remember { mutableStateOf(TgSearchFilter()) }
    var hits by remember { mutableStateOf<List<TgHit>?>(null) }
    var next by remember { mutableStateOf("") }
    var local by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun run(more: Boolean) {
        if (!f.ready || busy) return
        scope.launch {
            busy = true
            val r = s.searchAll.search(f, if (more) next else "", offline)
            hits = if (more) hits.orEmpty() + r.hits else r.hits
            next = r.next
            local = r.local
            busy = false
        }
    }
    AccountPage(R.string.tg_l10_sa_title, "tg:sa") {
        var side by remember { mutableStateOf(1) }
        val chats by s.store.main.collectAsState()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            listOf(R.string.tg_sa_chats to null, R.string.tg_sa_messages to TgFind.All, R.string.tg_sa_media to TgFind.Photo, R.string.tg_sa_links to TgFind.Link).forEachIndexed { i, (name, kind) ->
                MetroText(stringResource(name), Modifier.metroPress(onClick = { side = i; if (kind != null) { f = f.copy(kind = kind); hits = null; run(false) } }).padding(vertical = 6.dp).testTag("tg:sa:pivot:$i"), size = 24.sp, weight = FontWeight.Light, color = if (side == i) LocalMetroColors.current.foreground else LocalMetroColors.current.subtle, maxLines = 1)
            }
        }
        PageNote(stringResource(R.string.tg_l10_sa_intro))
        MetroTextField(f.query, { f = f.copy(query = it.take(100)) }, stringResource(R.string.tg_o_find_hint), Modifier.testTag("tg:sa:field"), action = ImeAction.Search, onSearch = { run(false) })
        PublicPosts(f.query, s, onOpen)
        NoteHits(f.query.trim(), s, onOpen)
        // The chats of the list whose name has the words: no question to Telegram for this.
        if (side == 0) {
            RowsOf(if (f.query.isBlank()) emptyList() else chats.filter { it.title.has(f.query.trim()) }.take(30), "tg:sa:chat", onOpen)
            return@AccountPage
        }
        PageNote(stringResource(R.string.tg_o_type))
        TgFind.entries.chunked(3).forEach { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                r.forEach { k -> Choice(stringResource(findLabel(k)), f.kind == k, "tg:sa:type:${k.name}", Modifier.weight(1f)) { f = f.copy(kind = k) } }
                repeat(3 - r.size) { Box(Modifier.weight(1f)) }
            }
        }
        PageNote(stringResource(R.string.tg_o_from))
        MetroTextField(f.person, { f = f.copy(person = it.take(40)) }, stringResource(R.string.tg_l10_sa_person), Modifier.testTag("tg:sa:person"), action = ImeAction.Search, onSearch = { run(false) })
        PageNote(stringResource(R.string.tg_l24_where))
        val folders by s.store.folders.collectAsState()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice(stringResource(R.string.tg_l24_where_all), f.where == 0, "tg:sa:where:0", Modifier.weight(1f)) { f = f.copy(where = 0) }
            Choice(stringResource(R.string.tg_l24_where_archive), f.where == -1, "tg:sa:where:-1", Modifier.weight(1f)) { f = f.copy(where = -1) }
        }
        folders.items.chunked(3).forEach { r ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                r.forEach { fo -> Choice(fo.name, f.where == fo.id, "tg:sa:where:${fo.id}", Modifier.weight(1f)) { f = f.copy(where = fo.id) } }
                repeat(3 - r.size) { Box(Modifier.weight(1f)) }
            }
        }
        PageNote(stringResource(R.string.tg_l10_sa_date))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TgSince.entries.forEach { d -> Choice(stringResource(sinceLabel(d)), f.since == d, "tg:sa:since:${d.name}", Modifier.weight(1f)) { f = f.copy(since = d) } }
        }
        if (offline) PageNote(stringResource(R.string.tg_l10_sa_offline), Modifier.testTag("tg:sa:offline"))
        MetroButton(stringResource(R.string.tg_o_find_go), Modifier.fillMaxWidth().testTag("tg:sa:go"), ButtonRole.Primary) { run(false) }
        if (busy) PageNote(stringResource(R.string.tg_l10_working), Modifier.testTag("tg:sa:busy"))
        val r = hits
        if (r != null && local) PageNote(stringResource(R.string.tg_l10_sa_local), Modifier.testTag("tg:sa:local"))
        if (r != null && r.isEmpty() && !busy) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:sa:none"))
        r.orEmpty().forEach { h ->
            Column(Modifier.fillMaxWidth().metroPress(onClick = { onOpen(h.chatId) }).testTag("tg:sa:hit")) {
                MetroText(h.chat, size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                MessageLine(h.bubble)
            }
        }
        if (next.isNotEmpty() && r != null) MetroButton(stringResource(R.string.tg_o_more), Modifier.fillMaxWidth().testTag("tg:sa:more")) { run(true) }
        // Channels Telegram suggests for this account.
        if (!offline) {
            var found by remember { mutableStateOf<List<TgChatRow>?>(null) }
            MetroButton(stringResource(R.string.tg_l24_discover), Modifier.fillMaxWidth().testTag("tg:sa:discover")) { scope.launch { found = if (found == null) s.info.recommended() else null } }
            found?.let { if (it.isEmpty()) PageNote(stringResource(R.string.tg_no_results), Modifier.testTag("tg:sa:discover:none")) else RowsOf(it, "tg:sa:rec", onOpen) }
        }
    }
}

/** The private notes of this phone that say the words typed: a touch opens the chat. */
@Composable
private fun NoteHits(q: String, s: TgSession, onOpen: (Long) -> Unit) {
    if (q.length < 2) return
    val local by s.store.local.data.collectAsState()
    val found = remember(q, local.notes) { local.notes.entries.filter { it.value.has(q) }.take(20) }
    if (found.isNotEmpty()) PageNote(stringResource(R.string.tg_d_notehits))
    found.forEach { (id, note) ->
        Column(Modifier.fillMaxWidth().metroPress(onClick = { onOpen(id) }).testTag("tg:sa:note")) {
            MetroText((s.store.chatOf(id)?.title ?: s.store.nameOf(id)).ifBlank { "#$id" }, size = 18.sp, weight = FontWeight.Light, maxLines = 1)
            MetroText(note, size = 13.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 2)
        }
    }
}
