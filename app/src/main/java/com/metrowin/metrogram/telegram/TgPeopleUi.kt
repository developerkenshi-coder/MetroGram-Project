package com.metrowin.metrogram.telegram

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.TgOpen
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.featherRow
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import com.metrowin.metrogram.ui.scrollIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the lines of the address book come from; the tests put a made-up one in place. */
internal val LocalPhoneBook = androidx.compose.runtime.staticCompositionLocalOf<TgPhoneBook?> { null }

internal sealed interface PeopleDialog {
    data object Import : PeopleDialog
    data object Add : PeopleDialog
    data object Qr : PeopleDialog
    class Actions(val userId: Long, val name: String) : PeopleDialog
}

/**
 * What the hub keeps while it is open: the dialog that is shown, the lines of the phone book that are not on Telegram (in memory only, let go when the page is left) and whether the grid was full.
 * The dialogs are drawn by [PeopleDialogs] outside the pager: inside a page the focus of a dialog would turn the pager.
 */
internal class PeopleState {
    var book by mutableStateOf<List<PhoneEntry>?>(null)
    var dialog by mutableStateOf<PeopleDialog?>(null)
    var full by mutableStateOf(false)
}

/** Sends [text] to another app of the phone to send it (the person chooses which): nothing leaves the phone by this app. */
internal fun shareText(context: Context, text: String) {
    runCatching {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * The hub "People" (ideas 35, 52 and 88): the favorites in a grid with quick actions, the buttons to bring people in (the phone book after a yes, a public name, the own code, an invitation),
 * and one list of the contacts of Telegram with the last message of each, followed by the lines of the phone book that are not on Telegram once it was read. The phone book is read only
 * at the touch, is sent only after the yes of the dialog, and is let go with the page.
 */
@Composable
internal fun PeoplePage(s: TgSession, st: PeopleState, query: String, composing: Boolean, onOpen: (Long) -> Unit) {
    val store = s.store
    val people = s.people
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts by store.contacts.collectAsState()
    val chats by store.main.collectAsState()
    val local by store.local.data.collectAsState()
    LaunchedEffect(Unit) { store.loadContacts() }
    var name by remember { mutableStateOf("") }
    var missing by remember { mutableStateOf(false) }
    val q = query.trim()
    val rows = mergePeople(contacts.orEmpty(), chats, st.book.orEmpty()).filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
    val favorites = people.favorites(contacts.orEmpty(), local.favoritePeople)
    val listState = rememberLazyListState()
    fun write(id: Long) { scope.launch { store.privateChat(id)?.let(onOpen) } }
    fun voice(id: Long) { scope.launch { store.privateChat(id)?.let { TgOpen.voice.value = it; onOpen(it) } } }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        if (composing) {
            // A chat with someone who is not a contact: by the public name, as Telegram does.
            MetroTextField(name, { name = it.take(64); missing = false }, stringResource(R.string.tg_new_hint), Modifier.padding(bottom = 6.dp).testTag("tg:new"), onSearch = {})
            if (missing) ErrorText(stringResource(R.string.tg_not_found), "tg:notfound")
            MetroButton(stringResource(R.string.tg_new_open), Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("tg:new:go")) {
                scope.launch { store.publicChat(name)?.let(onOpen) ?: run { missing = true } }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_pe_phone), Modifier.weight(1f).testTag("tg:people:import")) { st.dialog = PeopleDialog.Import }
            MetroButton(stringResource(R.string.tg_pe_add), Modifier.weight(1f).testTag("tg:people:add")) { st.dialog = PeopleDialog.Add }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_pe_qr), Modifier.weight(1f).testTag("tg:people:qr")) { st.dialog = PeopleDialog.Qr }
            MetroButton(stringResource(R.string.tg_pe_invite), Modifier.weight(1f).testTag("tg:people:invite")) {
                scope.launch { shareText(context, TgPeople.inviteText(context.getString(R.string.tg_pe_invite_text), people.profileLink())) }
            }
        }
        if (st.full) PageNote(stringResource(R.string.tg_pe_fav_full), Modifier.testTag("tg:fav:full"))
        if (contacts != null && rows.isEmpty() && favorites.isEmpty()) PageNote(stringResource(R.string.tg_contacts_empty), Modifier.testTag("tg:contacts:empty"))
        LazyColumn(Modifier.fillMaxSize().scrollIndicator(listState).testTag("tg:contacts"), state = listState) {
            if (favorites.isNotEmpty() && q.isEmpty()) item(key = "favorites") {
                MetroText(stringResource(R.string.tg_pe_favorites), Modifier.padding(top = 4.dp, bottom = 4.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.subtle)
                FavoritesGrid(favorites, onWrite = ::write, onVoice = ::voice, onCall = { c -> dial(context, c.phone) })
            }
            items(rows.size, key = { i -> rows[i].userId.takeIf { it != 0L } ?: "book:${rows[i].phone}" }) { i ->
                val c = rows[i]
                if (c.userId != 0L) Row(
                    Modifier.fillMaxWidth().featherRow(i).metroPress(onClick = { write(c.userId) }, onLongClick = { st.dialog = PeopleDialog.Actions(c.userId, c.name) }).padding(vertical = 7.dp).testTag("tg:contact"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TgAvatar(c.name, 44.dp, face = c.face)
                    Box(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        MetroText(c.name, size = 22.sp, weight = FontWeight.Light, maxLines = 1)
                        c.last?.let { MetroText(lineOf(it.kind, it.text), Modifier.testTag("tg:contact:last"), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1) }
                    }
                } else Row(Modifier.fillMaxWidth().featherRow(i).padding(vertical = 7.dp).testTag("tg:invitee"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        MetroText(c.name, size = 22.sp, weight = FontWeight.Light, maxLines = 1)
                        MetroText(stringResource(R.string.tg_pe_not_on), size = 14.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
                    }
                    MetroButton(stringResource(R.string.tg_pe_invite_one), Modifier.testTag("tg:invitee:go")) {
                        scope.launch { inviteBySms(context, c.phone, TgPeople.inviteText(context.getString(R.string.tg_pe_invite_text), people.profileLink())) }
                    }
                }
            }
        }
    }
}

/** The dialogs of the hub, drawn over the whole page of the pivot. */
@Composable
internal fun PeopleDialogs(s: TgSession, st: PeopleState, onOpen: (Long) -> Unit) {
    val people = s.people
    val local by s.store.local.data.collectAsState()
    val scope = rememberCoroutineScope()
    fun write(id: Long) { scope.launch { s.store.privateChat(id)?.let(onOpen) } }
    when (val d = st.dialog) {
        PeopleDialog.Import -> ImportDialog(people, onBook = { st.book = it }, onClose = { st.dialog = null })
        PeopleDialog.Add -> AddDialog(people, onOpen = { st.dialog = null; write(it) }, onClose = { st.dialog = null })
        PeopleDialog.Qr -> QrDialog(people) { st.dialog = null }
        is PeopleDialog.Actions -> {
            val on = d.userId in local.favoritePeople
            DialogFrame({ st.dialog = null }, title = d.name) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetroButton(stringResource(if (on) R.string.tg_pe_fav_remove else R.string.tg_pe_fav_add), Modifier.fillMaxWidth().testTag("tg:people:fav")) {
                        st.full = !people.setFavorite(d.userId, !on)
                        st.dialog = null
                    }
                    MetroButton(stringResource(android.R.string.cancel), Modifier.fillMaxWidth().testTag("tg:people:actions:no")) { st.dialog = null }
                }
            }
        }
        null -> {}
    }
}

private fun dial(context: Context, phone: String) {
    if (phone.isBlank()) return
    // The call is the phone app's: MetroGram makes no calls, it only opens the dialer with the number. Telegram keeps numbers in full, without the plus.
    val n = phone.filter { it.isDigit() }
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:+$n")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun inviteBySms(context: Context, phone: String, text: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + phone.filter { it.isDigit() || it == '+' })).putExtra("sms_body", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The six favorites in two columns: a tile of the accent with the face and the name, and under it the quick actions. */
@Composable
private fun FavoritesGrid(favorites: List<TgContact>, onWrite: (Long) -> Unit, onVoice: (Long) -> Unit, onCall: (TgContact) -> Unit) {
    val accent = LocalAccent.current
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        favorites.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { c ->
                    Column(Modifier.weight(1f).background(accent).padding(8.dp).testTag("tg:fav:${c.id}")) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TgAvatar(c.name, 36.dp, face = c.face)
                            Box(Modifier.size(8.dp))
                            MetroText(c.name, size = 16.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 2)
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            FavAction(stringResource(R.string.tg_pe_write), "tg:fav:write:${c.id}") { onWrite(c.id) }
                            FavAction(stringResource(R.string.tg_pe_voice), "tg:fav:voice:${c.id}") { onVoice(c.id) }
                            if (c.phone.isNotBlank()) FavAction(stringResource(R.string.tg_pe_call), "tg:fav:call:${c.id}") { onCall(c) }
                        }
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FavAction(text: String, tag: String, onClick: () -> Unit) {
    MetroText(text, Modifier.metroPress(onClick = onClick).padding(vertical = 6.dp, horizontal = 2.dp).testTag(tag), size = 13.sp, weight = FontWeight.SemiBold, color = onAccent(), maxLines = 1)
}

/**
 * Import from the phone book: it says what happens, and only the yes reads the book (the permission is asked at that touch, never before) and sends the numbers to Telegram.
 * The result says who is on Telegram; the others stay in the list to invite, in memory only.
 */
@Composable
private fun ImportDialog(people: TgPeople, onBook: (List<PhoneEntry>) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val reader = LocalPhoneBook.current ?: remember { TgPhoneBook.system(context) }
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<TgImport?>(null) }
    var error by remember { mutableStateOf<TgError?>(null) }
    fun run() {
        step = 1
        scope.launch {
            val entries = withContext(Dispatchers.IO) { reader.read() }
            val r = people.importBook(entries)
            error = r.error
            result = r.value
            onBook(r.value?.missing.orEmpty())
            step = 2
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) run() else step = 3 }
    DialogFrame(onClose, title = stringResource(R.string.tg_pe_phone_title), modifier = Modifier.testTag("tg:import")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                0 -> {
                    PageNote(stringResource(R.string.tg_pe_phone_text), Modifier.testTag("tg:import:text"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MetroButton(stringResource(R.string.tg_pe_phone_yes), Modifier.weight(1f).testTag("tg:import:yes"), ButtonRole.Primary) {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) run() else permission.launch(Manifest.permission.READ_CONTACTS)
                        }
                        MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:import:no"), onClick = onClose)
                    }
                }
                1 -> PageNote(stringResource(R.string.tg_pe_working), Modifier.testTag("tg:import:working"))
                3 -> PageNote(stringResource(R.string.tg_pe_denied), Modifier.testTag("tg:import:denied"))
                else -> {
                    error?.let { e -> errorText(e)?.let { ErrorText(it, "tg:import:error") } }
                    result?.let { PageNote(stringResource(R.string.tg_pe_result, it.found, it.missing.size), Modifier.testTag("tg:import:result")) }
                    MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:import:done"), onClick = onClose)
                }
            }
        }
    }
}

/** Adds a person by a public name; on success the chat with them opens. */
@Composable
private fun AddDialog(people: TgPeople, onOpen: (Long) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf<TgError?>(null) }
    DialogFrame(onClose, title = stringResource(R.string.tg_pe_add), modifier = Modifier.testTag("tg:add")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MetroTextField(name, { name = it.take(64); failed = null }, stringResource(R.string.tg_pe_add_hint), Modifier.testTag("tg:add:name"), onSearch = {})
            failed?.let { ErrorText(if (it is TgError.BadLink) stringResource(R.string.tg_pe_add_fail) else errorText(it).orEmpty(), "tg:add:error") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetroButton(stringResource(R.string.tg_pe_add_go), Modifier.weight(1f).testTag("tg:add:go"), ButtonRole.Primary) {
                    scope.launch { val r = people.addByUsername(name); if (r.value != null) onOpen(r.value) else failed = r.error ?: TgError.BadLink }
                }
                MetroButton(stringResource(android.R.string.cancel), Modifier.weight(1f).testTag("tg:add:no"), onClick = onClose)
            }
        }
    }
}

/** The code of the own profile: a QR code with the link `t.me/name`, to show to somebody or to share. Without a public name there is no link to give. */
@Composable
private fun QrDialog(people: TgPeople, onClose: () -> Unit) {
    val context = LocalContext.current
    val link by produceState<String?>(null) { value = people.profileLink() ?: "" }
    DialogFrame(onClose, title = stringResource(R.string.tg_pe_qr_title), modifier = Modifier.testTag("tg:qrprofile")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val l = link
            if (l == null) PageNote(stringResource(R.string.tg_pe_working))
            else if (l.isEmpty()) PageNote(stringResource(R.string.tg_pe_qr_none), Modifier.testTag("tg:qrprofile:none"))
            else {
                PageNote(stringResource(R.string.tg_pe_qr_note))
                QrCode(l, Modifier.fillMaxWidth().testTag("tg:qrprofile:code"))
                MetroText(l, Modifier.testTag("tg:qrprofile:link"), size = 16.sp, maxLines = 2)
                MetroButton(stringResource(R.string.tg_pe_share), Modifier.fillMaxWidth().testTag("tg:qrprofile:share")) { shareText(context, l) }
            }
            MetroButton(stringResource(android.R.string.ok), Modifier.fillMaxWidth().testTag("tg:qrprofile:close"), onClick = onClose)
        }
    }
}
