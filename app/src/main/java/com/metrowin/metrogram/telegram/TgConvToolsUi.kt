package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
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
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.PageNote
import com.metrowin.metrogram.ui.metroPress
import java.io.File
import kotlinx.coroutines.launch

/** What the commands of a message do with the small tools: who reacted, who saw it, the quick reaction, deleting or reporting what a person wrote, the link of a moment. */
internal class ToolActions(
    val canSeeViewers: suspend (Long) -> Boolean, val onReactors: () -> Unit, val onViewers: () -> Unit, val onQuick: (String) -> Unit,
    val onDeleteBy: () -> Unit, val onSpam: () -> Unit, val onLinkAt: () -> Unit,
    val onHeard: () -> Unit, val onAlbum: () -> Unit, val onRemoveFile: () -> Unit, val onCopyPhoto: () -> Unit, val onForwards: () -> Unit,
)

/** The picture at [path] on the clipboard, as an address of this app that the app pasting it may read once; false when the file could not be made ready. */
internal fun copyPicture(context: android.content.Context, path: String?): Boolean {
    val f = path?.let(::File)?.takeIf { it.isFile } ?: return false
    val uri = TgOut.shareUri(context, f, f.name) ?: return false
    val clip = android.content.ClipData.newUri(context.contentResolver, "photo", uri)
    return runCatching { context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip) }.isSuccess
}

/** Tells that a time of the words ("1:23") was touched: the message and the second. The conversation opens that video there. */
internal val LocalTgTimeTap = androidx.compose.runtime.compositionLocalOf<(Long, Int) -> Unit> { { _, _ -> } }

/** Who put reactions on [b]: every emoji of the message is a chip, the list shows the people (newest first); an administrator or anyone may report a reaction as abuse. */
@Composable
internal fun ReactorsDialog(chatId: Long, b: TgBubble, s: TgSession, canReport: Boolean, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var only by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    val me = s.store.meId()
    val list by produceState<List<TgReactor>?>(null, only, tick) { value = s.conv.reactors(chatId, b.id, only) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l11_who_reacted)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(stringResource(R.string.tg_l11_all), only == null, "tg:rx:all") { only = null }
                b.reactions.forEach { r -> Chip("${r.emoji} ${r.count}", only == r.emoji, "tg:rx:chip") { only = r.emoji } }
            }
            val l = list
            val going = l.orEmpty().filter { it.emoji in setOf("👍", "❤", "🔥", "👌", "🎉") }.map { it.name }.distinct()
            if (going.isNotEmpty()) PageNote(stringResource(R.string.tg_gk_participants, going.size), Modifier.testTag("tg:rx:participants"))
            if (l != null && l.isEmpty()) PageNote(stringResource(R.string.tg_l11_nobody), Modifier.testTag("tg:rx:none"))
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).testTag("tg:rx:list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                l.orEmpty().forEach { r ->
                    Row(Modifier.fillMaxWidth().testTag("tg:rx:row")) {
                        MetroText(r.emoji, size = 20.sp, weight = FontWeight.Normal)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            MetroText(r.name.ifBlank { "?" }, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
                            MetroText(DateUtils.getRelativeTimeSpanString(r.date * 1000L, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
                        }
                        val who = r.sender
                        val mine = (who as? org.drinkless.tdlib.TdApi.MessageSenderUser)?.userId == me
                        if (canReport && who != null && !mine) MetroText(
                            stringResource(R.string.tg_l11_report_reaction), Modifier.metroPress(onClick = { scope.launch { if (s.conv.reportReaction(chatId, b.id, who)) { com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_l11_reported); tick++ } } }).padding(6.dp).testTag("tg:rx:report"),
                            size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, tag: String, onClick: () -> Unit) {
    MetroText(
        text, Modifier.semantics { selected = on }.border(if (on) 2.dp else 1.dp, if (on) LocalAccent.current else LocalMetroColors.current.subtle).metroPress(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp).testTag(tag),
        size = 14.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
    )
}

/** Who saw a message of this account in a small group. */
@Composable
internal fun ViewersDialog(chatId: Long, messageId: Long, s: TgSession, onClose: () -> Unit) {
    val list by produceState<List<TgSeen>?>(null, messageId) { value = s.conv.viewers(chatId, messageId) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l11_who_saw)) {
        val l = list
        if (l != null && l.isEmpty()) PageNote(stringResource(R.string.tg_l11_nobody), Modifier.testTag("tg:seen:none"))
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).testTag("tg:seen:list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            l.orEmpty().forEach { v ->
                Column(Modifier.fillMaxWidth().testTag("tg:seen:row")) {
                    MetroText(v.name.ifBlank { "?" }, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
                    MetroText(DateUtils.getRelativeTimeSpanString(v.date * 1000L, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, maxLines = 1)
                }
            }
        }
    }
}

/** A phone number in a message: call it (the phone's dialer, nothing is dialled by itself), copy it, or write to the account that has it on Telegram. */
@Composable
internal fun PhoneDialog(number: String, s: TgSession, onOpenChat: (Long) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DialogFrame(onClose, title = number) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_l11_call), Modifier.fillMaxWidth().testTag("tg:phone:call"), ButtonRole.Primary) { onClose(); dial(context, number) }
            MetroButton(stringResource(R.string.tg_copy), Modifier.fillMaxWidth().testTag("tg:phone:copy")) { onClose(); TgClip.copy(context, number) }
            MetroButton(stringResource(R.string.tg_cp_save_contact), Modifier.fillMaxWidth().testTag("tg:phone:save")) {
                onClose()
                runCatching { context.startActivity(Intent(Intent.ACTION_INSERT, android.provider.ContactsContract.Contacts.CONTENT_URI).putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            MetroButton(stringResource(R.string.tg_l11_phone_tg), Modifier.fillMaxWidth().testTag("tg:phone:tg")) {
                scope.launch {
                    val chat = s.conv.chatOfPhone(number)
                    if (chat != null) { onClose(); onOpenChat(chat) } else com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_l11_phone_none)
                }
            }
        }
    }
}

private fun dial(context: Context, number: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, ("tel:" + Uri.encode(number)).toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** A card number in a message: what Telegram knows of it (its bank or network); the number is only shown, never kept. */
@Composable
internal fun CardDialog(number: String, s: TgSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val info by produceState<TgCardInfo?>(null, number) { value = s.conv.cardInfo(number) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l11_card_title)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroText(number.chunked(4).joinToString(" "), size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.testTag("tg:card:number"))
            info?.let { MetroText(it.title, size = 16.sp, weight = FontWeight.Normal, modifier = Modifier.testTag("tg:card:info")) } ?: PageNote(stringResource(R.string.tg_l11_card_none), Modifier.testTag("tg:card:none"))
            MetroButton(stringResource(R.string.tg_copy), Modifier.fillMaxWidth().testTag("tg:card:copy")) { onClose(); TgClip.copy(context, number) }
        }
    }
}

/** A #tag or $cashtag: look for it in this chat, or among the public posts of Telegram. */
@Composable
internal fun TagDialog(tag: String, s: TgSession, onHere: () -> Unit, onOpen: (Long) -> Unit, onClose: () -> Unit) {
    var hits by remember { mutableStateOf<List<TgPublicHit>?>(null) }
    val scope = rememberCoroutineScope()
    DialogFrame(onClose, title = tag) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val l = hits
            if (l == null) {
                MetroButton(stringResource(R.string.tg_l11_tag_here), Modifier.fillMaxWidth().testTag("tg:tag:here"), ButtonRole.Primary) { onClose(); onHere() }
                MetroButton(stringResource(R.string.tg_l11_tag_public), Modifier.fillMaxWidth().testTag("tg:tag:public")) { scope.launch { hits = s.conv.publicPosts(tag) } }
            } else {
                if (l.isEmpty()) PageNote(stringResource(R.string.tg_l11_nobody), Modifier.testTag("tg:tag:none"))
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).testTag("tg:tag:list"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    l.forEach { h ->
                        Column(Modifier.fillMaxWidth().metroPress(onClick = { onClose(); onOpen(h.chatId) }).testTag("tg:tag:hit")) {
                            MetroText(h.chat, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                            MetroText(h.text, size = 15.sp, weight = FontWeight.Normal, maxLines = 4)
                        }
                    }
                }
            }
        }
    }
}

/** Where a post of the channel was shared in public chats: the chat and the first words of each; a touch opens the chat. */
@Composable
internal fun ForwardsDialog(chatId: Long, messageId: Long, s: TgSession, onOpen: (Long) -> Unit, onClose: () -> Unit) {
    val hits by produceState<List<TgPublicHit>?>(null, messageId) { value = s.conv.forwards(chatId, messageId) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l25_forwards)) {
        val l = hits
        if (l == null) PageNote(stringResource(R.string.tg_l10_working), Modifier.testTag("tg:fwds:wait"))
        else if (l.isEmpty()) PageNote(stringResource(R.string.tg_l25_forwards_none), Modifier.testTag("tg:fwds:none"))
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).testTag("tg:fwds"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            l.orEmpty().forEach { h ->
                Column(Modifier.fillMaxWidth().metroPress(onClick = { onClose(); onOpen(h.chatId) }).testTag("tg:fwds:hit")) {
                    MetroText(h.chat, size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                    MetroText(h.text, size = 15.sp, weight = FontWeight.Normal, maxLines = 3)
                }
            }
        }
    }
}

/** The link of a moment of a video or audio message: the person types the time ("1:23") and the link is copied. */
@Composable
internal fun LinkAtDialog(chatId: Long, messageId: Long, inThread: Boolean, s: TgSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var time by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    DialogFrame(onClose, title = stringResource(R.string.tg_l11_link_at)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroTextField(time, { time = it.take(8); bad = false }, stringResource(R.string.tg_l11_link_at_hint), Modifier.testTag("tg:linkat:time"), plain = true)
            if (bad) PageNote(stringResource(R.string.tg_l11_link_at_bad), Modifier.testTag("tg:linkat:bad"))
            MetroButton(stringResource(R.string.tg_o_link_copy), Modifier.fillMaxWidth().testTag("tg:linkat:go"), ButtonRole.Primary) {
                val at = parseClock(time)
                if (at == null) bad = true else scope.launch {
                    s.conv.linkAt(chatId, messageId, at, inThread)?.let { copy(context, it); com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_o_link_done); onClose() }
                }
            }
        }
    }
}

/** What an administrator of a group deletes by date: the last day, week or month, or what is older than a month; each asks first. */
@Composable
internal fun PurgeDialog(chatId: Long, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pick by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val now = (System.currentTimeMillis() / 1000).toInt()
    val day = 86400
    if (pick == null) DialogFrame(onClose, title = stringResource(R.string.tg_l11_purge)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetroButton(stringResource(R.string.tg_l11_purge_24), Modifier.fillMaxWidth().testTag("tg:purge:24")) { pick = (now - day) to now }
            MetroButton(stringResource(R.string.tg_l11_purge_7), Modifier.fillMaxWidth().testTag("tg:purge:7")) { pick = (now - 7 * day) to now }
            MetroButton(stringResource(R.string.tg_l11_purge_30), Modifier.fillMaxWidth().testTag("tg:purge:30")) { pick = (now - 30 * day) to now }
            MetroButton(stringResource(R.string.tg_l11_purge_old), Modifier.fillMaxWidth().testTag("tg:purge:old")) { pick = 1 to (now - 30 * day) }
        }
    } else ConfirmDialog(
        stringResource(R.string.tg_l11_purge), stringResource(R.string.tg_l11_purge_ask), stringResource(R.string.tg_delete), "tg:purge:ask",
        { pick?.let { (a, b) -> onClose(); scope.launch { s.conv.deleteByDate(chatId, a, b, true) } } }, onClose,
    )
}
