@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.metrowin.metrogram.telegram

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputConnectionWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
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
import com.metrowin.metrogram.ui.whenText
import com.metrowin.metrogram.ui.metroPress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** The larger features, for the pieces deep inside the screens; null where there is no account (a preview, a test of one piece). */
internal val LocalTgBig = compositionLocalOf<TgBig?> { null }

private fun rgb(c: Int) = Color(c).copy(alpha = 1f)

@Composable
private fun Head(text: Int) = MetroText(stringResource(text), Modifier.padding(top = 6.dp), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)

@Composable
private fun Failed(e: TgError?) { errorText(e)?.let { ErrorText(it, "tg:big:error") } }

@Composable
private fun rev(big: TgBig): Int = big.rev.collectAsState().value

@Composable
private fun Wide(text: Int, tag: String, role: ButtonRole = ButtonRole.Normal, mark: com.metrowin.metrogram.ui.Mark? = null, onClick: () -> Unit) =
    MetroButton(stringResource(text), Modifier.fillMaxWidth().testTag(tag), role, mark = mark, onClick = onClick)

/** The colour the person chose for their name, or null when the account is not known. */
@Composable
internal fun nameColor(userId: Long): Color? {
    val big = LocalTgBig.current ?: return null
    val store = LocalTgStore.current ?: return null
    val id = store.userOf(userId)?.accentColorId ?: return null
    return rgb(big.colorOf(id, LocalMetroColors.current.dark))
}

// ---- effects

/** The effects a message to a person may carry: their emoji in a row, the chosen one marked. */
@Composable
internal fun EffectPicker(big: TgBig, now: Long, onPick: (Long) -> Unit) {
    val tick = rev(big)
    val list by produceState(emptyList<TdApi.MessageEffect>(), tick) { value = big.effects() }
    if (list.isEmpty()) return
    Head(R.string.tg_big_effect)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("tg:big:effects"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { e -> Choice(e.emoji.orEmpty(), now == e.id, "tg:big:effect") { onPick(if (now == e.id) 0 else e.id) } }
    }
}

/** The effect of a message: its emoji under it, played on a touch, and by itself when the message has just arrived. */
@Composable
internal fun EffectMark(id: Long, date: Int) {
    val big = LocalTgBig.current ?: return
    val still = com.metrowin.metrogram.ui.LocalReduceMotion.current
    val e by produceState<TdApi.MessageEffect?>(null, id) { value = big.effect(id) }
    val effect = e ?: return
    var shots by remember(id) { mutableIntStateOf(0) }
    var playing by remember(id) { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!still && System.currentTimeMillis() / 1000 - date < 10) shots = 1 }
    LaunchedEffect(shots) { if (shots > 0) { playing = true; delay(3000); playing = false } }
    Column(Modifier.testTag("tg:big:effectmark")) {
        if (playing) big.animationOf(effect)?.let { MovingSticker(it, 160.dp) {} }
        MetroText(effect.emoji.orEmpty(), Modifier.metroPress(onClick = { shots++ }).label(R.string.tg_big_effect).padding(4.dp), size = 18.sp, weight = FontWeight.Normal)
    }
}

// ---- themes and backgrounds

/** The accent of the Telegram theme of a chat, when it has one and the person gave the chat no colour of their own. */
@Composable
internal fun ThemedAccent(chatId: Long, s: TgSession, content: @Composable () -> Unit) {
    rev(s.big)
    val theme = if (TgLook.chatAccents[chatId] == null) s.big.themeOf(chatId, LocalMetroColors.current.dark) else null
    CompositionLocalProvider(LocalTgBig provides s.big) {
        if (theme == null) content() else CompositionLocalProvider(LocalAccent provides rgb(theme.accentColor), content = content)
    }
}

/** The background Telegram has for this chat (its own, the one of its theme, or the default); false when there is none and the one of the app is drawn. */
@Composable
internal fun serverBackground(chatId: Long): Pair<TdApi.Background, Int>? {
    val big = LocalTgBig.current ?: return null
    rev(big)
    val dark = LocalMetroColors.current.dark
    big.chatBackground(chatId)?.let { b -> b.background?.let { return it to b.darkThemeDimming } }
    return (big.themeOf(chatId, dark)?.background ?: big.defaultBackground(dark)?.takeIf { TgLook.background.kind == TgBgKind.Theme })?.let { it to 0 }
}

private fun brushOf(fill: TdApi.BackgroundFill?): Brush {
    val colors = when (fill) {
        is TdApi.BackgroundFillSolid -> listOf(rgb(fill.color), rgb(fill.color))
        is TdApi.BackgroundFillGradient -> listOf(rgb(fill.topColor), rgb(fill.bottomColor))
        is TdApi.BackgroundFillFreeformGradient -> fill.colors.map(::rgb)
        else -> emptyList()
    }.ifEmpty { listOf(Color.Transparent) }
    return Brush.linearGradient(if (colors.size < 2) colors + colors else colors, Offset.Zero, Offset.Infinite)
}

/** A background of Telegram: a fill, a picture, or a pattern over a fill. A vector pattern (SVG) cannot be drawn without a library: its fill alone shows. */
@Composable
internal fun ServerBackdrop(b: TdApi.Background, dim: Int, modifier: Modifier) {
    val big = LocalTgBig.current ?: return
    val doc = remember(b.id) { b.document?.takeIf { it.mimeType != "application/x-tgwallpattern" } }
    val file = remember(b.id) { big.file(doc?.document) }
    val path = file?.let { downloaded(it) }
    val image = rememberFileImage(path, 1280)
    Box(modifier.testTag("tg:big:backdrop")) {
        val type = b.type
        Box(Modifier.matchParentSize().background(brushOf((type as? TdApi.BackgroundTypePattern)?.fill ?: (type as? TdApi.BackgroundTypeFill)?.fill)))
        if (image != null) androidx.compose.foundation.Image(
            image, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            alpha = if (type is TdApi.BackgroundTypePattern) kotlin.math.abs(type.intensity) / 100f else 1f,
            colorFilter = if (type is TdApi.BackgroundTypePattern) ColorFilter.tint(Color.Black) else null,
        )
        if (dim > 0 && LocalMetroColors.current.dark) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = dim.coerceAtMost(100) / 100f)))
    }
}

@Composable
private fun ChatLookDialog(chatId: Long, s: TgSession, private: Boolean, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val big = s.big
    val tick = rev(big)
    val dark = LocalMetroColors.current.dark
    var error by remember { mutableStateOf<TgError?>(null) }
    var everywhere by remember { mutableStateOf(false) }
    var both by remember { mutableStateOf(false) }
    val list by produceState(emptyList<TdApi.Background>(), dark) { value = big.backgrounds(dark) }
    DialogFrame(onClose, title = stringResource(R.string.tg_big_look)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (private && big.themes.isNotEmpty()) {
                Head(R.string.tg_big_theme)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val now = remember(tick) { big.themeName(chatId) }
                    Choice(stringResource(R.string.tg_big_none), now == null, "tg:big:theme:none") { scope.launch { error = big.setTheme(chatId, null) } }
                    big.themes.forEach { t -> Choice(t.name, now == t.name, "tg:big:theme") { scope.launch { error = big.setTheme(chatId, t.name) } } }
                }
            }
            Head(R.string.tg_big_wallpaper)
            Toggle(stringResource(R.string.tg_big_everywhere), everywhere, "tg:big:bg:all", Modifier.fillMaxWidth()) { everywhere = !everywhere }
            if (private && !everywhere) {
                if (isPremium()) Toggle(stringResource(R.string.tg_prem_both), both, "tg:big:bg:both", Modifier.fillMaxWidth()) { both = !both }
                else PageNote(stringResource(R.string.tg_prem_both_needed))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { b ->
                    Box(Modifier.size(72.dp, 120.dp).metroPress(onClick = { scope.launch { error = if (everywhere) big.setDefault(b, dark) else big.setBackground(chatId, b, both && private) } }).label(R.string.tg_big_wallpaper).testTag("tg:big:bg")) {
                        ServerBackdrop(b, 0, Modifier.fillMaxSize())
                    }
                }
            }
            Wide(R.string.tg_big_bg_remove, "tg:big:bg:remove") { scope.launch { error = if (everywhere) big.setDefault(null, dark) else big.removeBackground(chatId) } }
            Failed(error)
        }
    }
}

// ---- Business: what a profile shows

@Composable
private fun BusinessShow(info: TdApi.BusinessInfo) {
    val hours = info.localOpeningHours ?: info.openingHours
    if (info.location == null && hours == null && info.startPage == null) return
    Column(Modifier.fillMaxWidth().testTag("tg:big:business"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Head(R.string.tg_big_business)
        info.startPage?.let { p ->
            if (!p.title.isNullOrBlank()) MetroText(p.title, size = 16.sp, weight = FontWeight.SemiBold)
            if (!p.message.isNullOrBlank()) MetroText(p.message, size = 14.sp, weight = FontWeight.Normal)
        }
        info.location?.let { MetroText(it.address.orEmpty(), Modifier.testTag("tg:big:address"), size = 14.sp, weight = FontWeight.Normal) }
        if (hours != null) {
            if (info.nextCloseIn > 0) MetroText(stringResource(R.string.tg_big_open_now), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            else if (info.nextOpenIn > 0) MetroText(stringResource(R.string.tg_big_closed_now), size = 14.sp, weight = FontWeight.SemiBold)
            val days = dayHours(hours.openingHours.orEmpty().map { it.startMinute to it.endMinute })
            days.forEachIndexed { i, t ->
                MetroText(dayName(i) + "  " + t.ifEmpty { stringResource(R.string.tg_big_closed) }, size = 13.sp, weight = FontWeight.Normal, tabular = true)
            }
        }
    }
}

private fun dayName(monday0: Int) = java.time.DayOfWeek.of(monday0 + 1).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())

// ---- Business: the settings of the account

@Composable
private fun BusinessDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val big = s.big
    val tick = rev(big)
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<TgError?>(null) }
    var days by remember { mutableStateOf((0..4).toSet()) }
    var open by remember { mutableStateOf("09:00") }
    var close by remember { mutableStateOf("18:00") }
    var address by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var linkTitle by remember { mutableStateOf("") }
    var linkText by remember { mutableStateOf("") }
    var bot by remember { mutableStateOf("") }
    var botReplies by remember { mutableStateOf(true) }
    var outside by remember { mutableStateOf(true) }
    var replies by remember { mutableStateOf(false) }
    val info by produceState<TdApi.BusinessInfo?>(null, reload) {
        value = big.myBusiness()?.also { i ->
            address = i.location?.address.orEmpty(); title = i.startPage?.title.orEmpty(); message = i.startPage?.message.orEmpty()
        }
    }
    val links by produceState(emptyList<TdApi.BusinessChatLink>(), reload) { val r = big.chatLinks(); value = r.value.orEmpty(); if (r.error != null) error = r.error }
    val connected by produceState<Pair<Long, String>?>(null, reload) { value = big.connectedBot()?.let { it.botUserId to big.nameOfBot(it.botUserId) } }
    LaunchedEffect(Unit) { big.loadQuickReplies() }
    fun run(f: suspend () -> TgError?) { scope.launch { error = f(); if (error == null) reload++ } }
    if (!isPremium()) {
        PremiumGateDialog(s.store, stringResource(R.string.tg_big_business), R.string.tg_why_business, onClose)
        return
    }
    if (replies) QuickRepliesDialog(s, 0) { replies = false }
    DialogFrame(onClose, title = stringResource(R.string.tg_big_business)) {
        Column(Modifier.testTag("tg:big:business:set"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_big_business_note))
            Failed(error)
            info?.let { BusinessShow(it) }
            Head(R.string.tg_big_hours)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                (0..6).forEach { d -> Choice(dayName(d), d in days, "tg:big:day:$d", Modifier.weight(1f)) { days = if (d in days) days - d else days + d } }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroTextField(open, { open = it.take(5) }, stringResource(R.string.tg_big_from), Modifier.weight(1f), plain = true)
                MetroTextField(close, { close = it.take(5) }, stringResource(R.string.tg_big_to), Modifier.weight(1f), plain = true)
            }
            Wide(R.string.tg_big_save, "tg:big:hours:save") { val h = hoursOf(days, open, close); if (h == null) error = TgError.Other else run { big.setHours(h) } }
            Wide(R.string.tg_big_hours_remove, "tg:big:hours:none") { run { big.setHours(emptyList()) } }
            Head(R.string.tg_big_address)
            MetroTextField(address, { address = it.take(96) }, stringResource(R.string.tg_big_address), Modifier.testTag("tg:big:address:field"))
            Wide(R.string.tg_big_save, "tg:big:address:save") { run { big.setLocation(address) } }
            Head(R.string.tg_big_start)
            MetroTextField(title, { title = it.take(32) }, stringResource(R.string.tg_big_start_title))
            MetroTextField(message, { message = it.take(70) }, stringResource(R.string.tg_big_start_text))
            Wide(R.string.tg_big_save, "tg:big:start:save") { run { big.setStartPage(title, message) } }
            // Greeting and away messages are quick replies: one is picked here.
            Head(R.string.tg_big_greeting)
            val list = remember(tick) { big.quickReplies() }
            Wide(R.string.tg_big_quick, "tg:big:quick") { replies = true }
            val greeting = info?.greetingMessageSettings?.shortcutId ?: 0
            val away = info?.awayMessageSettings?.shortcutId ?: 0
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice(stringResource(R.string.tg_big_off), greeting == 0, "tg:big:greet:off") { run { big.setGreeting(0) } }
                list.forEach { q -> Choice("/" + q.name, greeting == q.id, "tg:big:greet") { run { big.setGreeting(q.id) } } }
            }
            Head(R.string.tg_big_away)
            Toggle(stringResource(R.string.tg_big_away_outside), outside, "tg:big:away:outside", Modifier.fillMaxWidth()) { outside = !outside }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Choice(stringResource(R.string.tg_big_off), away == 0, "tg:big:away:off") { run { big.setAway(0, outside) } }
                list.forEach { q -> Choice("/" + q.name, away == q.id, "tg:big:away") { run { big.setAway(q.id, outside) } } }
            }
            Head(R.string.tg_big_links)
            links.forEach { l ->
                Column(Modifier.fillMaxWidth().testTag("tg:big:link")) {
                    MetroText(l.title.orEmpty().ifBlank { l.link }, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 1)
                    MetroText(l.link + " · " + l.viewCount, size = 12.sp, weight = FontWeight.Normal, maxLines = 1)
                    val context = androidx.compose.ui.platform.LocalContext.current
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetroButton(stringResource(R.string.tg_g_copy), Modifier.weight(1f)) { copy(context, l.link) }
                        MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f), ButtonRole.Danger) { run { big.deleteLink(l.link) } }
                    }
                }
            }
            MetroTextField(linkTitle, { linkTitle = it.take(32) }, stringResource(R.string.tg_big_start_title))
            MetroTextField(linkText, { linkText = it.take(1024) }, stringResource(R.string.tg_big_link_text))
            Wide(R.string.tg_big_link_new, "tg:big:link:new") { run { big.createLink(linkTitle, linkText).also { if (it == null) { linkTitle = ""; linkText = "" } } } }
            Head(R.string.tg_big_bot)
            val c = connected
            if (c != null) {
                MetroText(c.second, Modifier.testTag("tg:big:bot:name"), size = 16.sp, weight = FontWeight.SemiBold)
                Wide(R.string.tg_big_bot_off, "tg:big:bot:off", ButtonRole.Danger) { run { big.disconnectBot(c.first) } }
            } else {
                PageNote(stringResource(R.string.tg_big_bot_note))
                MetroTextField(bot, { bot = it.take(33) }, "@bot", Modifier.testTag("tg:big:bot:field"), plain = true)
                Toggle(stringResource(R.string.tg_big_bot_reply), botReplies, "tg:big:bot:reply", Modifier.fillMaxWidth()) { botReplies = !botReplies }
                Wide(R.string.tg_big_bot_on, "tg:big:bot:on") { if (bot.isNotBlank()) run { big.connectBot(bot, botReplies) } }
            }
        }
    }
}

// ---- quick replies

/** The quick replies of the account: add a text to one, rename, delete, and (with a chat) send it. */
@Composable
internal fun QuickRepliesDialog(s: TgSession, chatId: Long, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val big = s.big
    val tick = rev(big)
    var error by remember { mutableStateOf<TgError?>(null) }
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var open by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { error = big.loadQuickReplies() }
    LaunchedEffect(open) { if (open != 0) big.loadReply(open) }
    val list = remember(tick) { big.quickReplies() }
    DialogFrame(onClose, title = stringResource(R.string.tg_big_quick)) {
        Column(Modifier.testTag("tg:big:replies"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Failed(error)
            if (list.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing))
            list.forEach { q ->
                Column(Modifier.fillMaxWidth()) {
                    MetroText("/" + q.name + " · " + q.messageCount, Modifier.fillMaxWidth().metroPress(onClick = { open = if (open == q.id) 0 else q.id; name = q.name }).padding(vertical = 6.dp).testTag("tg:big:reply"), size = 17.sp, weight = FontWeight.SemiBold, maxLines = 1)
                    if (chatId != 0L) MetroButton(stringResource(R.string.tg_send), Modifier.fillMaxWidth().testTag("tg:big:reply:send"), ButtonRole.Primary) { scope.launch { error = big.sendReply(chatId, q.id); if (error == null) onClose() } }
                    if (open == q.id) {
                        remember(tick, q.id) { big.replyMessages(q.id) }.forEach { m ->
                            MetroText(wordsOf(m.content)?.text?.ifBlank { null } ?: "📎", Modifier.padding(start = 12.dp), size = 14.sp, weight = FontWeight.Normal)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetroButton(stringResource(R.string.tg_big_rename), Modifier.weight(1f)) { scope.launch { error = big.renameReply(q.id, name) } }
                            MetroButton(stringResource(R.string.tg_delete), Modifier.weight(1f), ButtonRole.Danger) { scope.launch { error = big.deleteReply(q.id); open = 0 } }
                        }
                    }
                }
            }
            MetroTextField(name, { name = it.take(32) }, stringResource(R.string.tg_big_quick_name), Modifier.testTag("tg:big:reply:name"), plain = true)
            MetroTextField(text, { text = it.take(4096) }, stringResource(R.string.tg_msg_hint), Modifier.testTag("tg:big:reply:text"), singleLine = false)
            Wide(R.string.tg_big_quick_add, "tg:big:reply:add") { scope.launch { error = big.addReply(name, text); if (error == null) text = "" } }
        }
    }
}

// ---- direct messages of a channel

/** For who runs the channel: the people who wrote, each with the last messages and a box to answer. */
@Composable
private fun DirectInbox(chatId: Long, s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val big = s.big
    val tick = rev(big)
    var open by remember { mutableStateOf<TdApi.DirectMessagesChatTopic?>(null) }
    var text by remember { mutableStateOf("") }
    var sent by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<TgError?>(null) }
    LaunchedEffect(Unit) { big.loadTopics(chatId) }
    DialogFrame(onClose, title = stringResource(R.string.tg_big_direct)) {
        Column(Modifier.testTag("tg:big:inbox"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val t = open
            if (t == null) {
                val list = remember(tick) { big.topics(chatId) }
                if (list.isEmpty()) PageNote(stringResource(R.string.tg_g_nothing))
                list.forEach { topic ->
                    val who by produceState("", topic.id) { value = big.topicName(topic.senderId) }
                    Column(Modifier.fillMaxWidth().metroPress(onClick = { open = topic }).padding(vertical = 4.dp).testTag("tg:big:topic")) {
                        MetroText(who + if (topic.unreadCount > 0) " (${topic.unreadCount})" else "", size = 17.sp, weight = FontWeight.SemiBold, maxLines = 1)
                        topic.lastMessage?.let { m -> val p = s.extra.preview(m); MetroText(lineOf(p.kind, p.text), size = 14.sp, weight = FontWeight.Normal, maxLines = 1) }
                    }
                }
            } else {
                MetroButton("←", Modifier.fillMaxWidth().label(R.string.tg_big_direct)) { open = null }
                val history by produceState(emptyList<TdApi.Message>(), t.id, sent) { value = big.topicHistory(chatId, t.id) }
                history.forEach { m ->
                    val p = s.extra.preview(m)
                    Column(Modifier.fillMaxWidth()) {
                        MetroText(whenText(m.date * 1000L), size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
                        MetroText(wordsOf(m.content)?.text?.ifBlank { null } ?: lineOf(p.kind, p.text), size = 15.sp, weight = FontWeight.Normal)
                    }
                }
                MetroTextField(text, { text = it.take(4096) }, stringResource(R.string.tg_msg_hint), Modifier.testTag("tg:big:inbox:field"), singleLine = false)
                Wide(R.string.tg_send, "tg:big:inbox:send", ButtonRole.Primary) { if (text.isNotBlank()) scope.launch { error = big.answer(chatId, t.id, text); if (error == null) { text = ""; sent++ } } }
                Failed(error)
            }
        }
    }
}

// ---- colours of the name and emoji status

@Composable
private fun Swatch(color: Int, tag: String, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).background(rgb(color)).metroPress(onClick = onClick).label(R.string.tg_big_colour).testTag(tag))

@Composable
private fun ColoursDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val big = s.big
    rev(big)
    val dark = LocalMetroColors.current.dark
    var error by remember { mutableStateOf<TgError?>(null) }
    var saved by remember { mutableStateOf(false) }
    fun run(f: suspend () -> TgError?) { scope.launch { error = f(); saved = error == null } }
    if (!isPremium()) {
        PremiumGateDialog(s.store, stringResource(R.string.tg_big_colour), R.string.tg_why_colour, onClose)
        return
    }
    val emojis by produceState(emptyList<Long>()) { value = big.colorEmojis() }
    var forProfile by remember { mutableStateOf(false) }
    DialogFrame(onClose, title = stringResource(R.string.tg_big_colour)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Head(R.string.tg_big_colour_name)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                big.nameColors().forEach { id -> Swatch(big.colorOf(id, dark), "tg:big:colour") { run { big.setNameColor(id) } } }
            }
            if (big.profileAccents.isNotEmpty()) {
                Head(R.string.tg_big_colour_profile)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    big.profileAccents.forEach { a -> (if (dark) a.darkThemeColors else a.lightThemeColors)?.paletteColors?.firstOrNull()?.let { Swatch(it, "tg:big:profilecolour") { run { big.setProfileColor(a.id) } } } }
                }
                Wide(R.string.tg_big_none, "tg:big:profilecolour:none") { run { big.setProfileColor(-1) } }
            }
            if (emojis.isNotEmpty()) {
                Head(R.string.tg_prem_color_emoji)
                Toggle(stringResource(R.string.tg_big_colour_profile), forProfile, "tg:big:colouremoji:profile", Modifier.fillMaxWidth()) { forProfile = !forProfile }
                emojis.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { id -> Box(Modifier.size(44.dp).metroPress(onClick = { run { big.setColorEmoji(id, forProfile) } }).label(R.string.tg_prem_color_emoji), contentAlignment = Alignment.Center) { CustomEmoji(id, "★", s.content, 36.dp) } }
                    }
                }
                Wide(R.string.tg_big_none, "tg:big:colouremoji:none") { run { big.setColorEmoji(0, forProfile) } }
            }
            if (saved) PageNote(stringResource(R.string.tg_big_saved))
            Failed(error)
        }
    }
}

@Composable
private fun StatusDialog(s: TgSession, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<TgError?>(null) }
    val list by produceState<List<Long>?>(null) { value = s.big.statusChoices() }
    if (!isPremium()) {
        PremiumGateDialog(s.store, stringResource(R.string.tg_big_status), R.string.tg_why_status, onClose)
        return
    }
    DialogFrame(onClose, title = stringResource(R.string.tg_big_status)) {
        Column(Modifier.testTag("tg:big:statuses"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_big_status_note))
            Failed(error)
            if (list?.isEmpty() == true) PageNote(stringResource(R.string.tg_g_nothing))
            list.orEmpty().chunked(6).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { id -> Box(Modifier.size(44.dp).metroPress(onClick = { scope.launch { error = s.big.setStatus(id); if (error == null) onClose() } }).label(R.string.tg_big_status), contentAlignment = Alignment.Center) { CustomEmoji(id, "★", s.content, 36.dp) } }
                }
            }
            Wide(R.string.tg_big_none, "tg:big:status:none") { scope.launch { error = s.big.setStatus(0); if (error == null) onClose() } }
        }
    }
}

/** The emoji status beside a name; nothing when there is none. */
@Composable
internal fun StatusBadge(chatId: Long) {
    val big = LocalTgBig.current ?: return
    rev(big)
    val id = big.chatStatus(chatId)
    if (id != 0L) Box(Modifier.padding(start = 6.dp).testTag("tg:big:badge")) { CustomEmoji(id, "★", LocalTgContent.current, 20.dp) }
}

// ---- public posts

@Composable
internal fun PublicPosts(query: String, s: TgSession, onOpen: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (query.isBlank()) return
    Wide(R.string.tg_big_public, "tg:big:public", mark = com.metrowin.metrogram.ui.Mark.Globe) { open = true }
    if (!open) return
    val found by produceState<TgAnswer<List<Pair<Long, TdApi.Message>>>?>(null, query) { value = s.big.publicPosts(query) }
    DialogFrame({ open = false }, title = stringResource(R.string.tg_big_public)) {
        Column(Modifier.testTag("tg:big:posts"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val r = found
            if (r == null) com.metrowin.metrogram.ui.Loading(stringResource(R.string.tg_l20_loading))
            if (r?.error != null) { PageNote(stringResource(R.string.tg_big_public_note)); Failed(r.error) }
            if (r?.value?.isEmpty() == true) PageNote(stringResource(R.string.tg_no_results))
            r?.value.orEmpty().forEach { (chat, m) ->
                val title by produceState("", chat) { value = s.big.titleOf(chat) }
                val p = s.extra.preview(m)
                Column(Modifier.fillMaxWidth().metroPress(onClick = { open = false; onOpen(chat) }).testTag("tg:big:post")) {
                    MetroText(title + " · " + whenText(m.date * 1000L), size = 12.sp, weight = FontWeight.SemiBold, color = LocalAccent.current, maxLines = 1)
                    MetroText(wordsOf(m.content)?.text?.ifBlank { null } ?: lineOf(p.kind, p.text), size = 15.sp, weight = FontWeight.Normal, maxLines = 4)
                }
            }
        }
    }
}

// ---- the sections of the info page and of the profile

@Composable
internal fun BigInfo(chatId: Long, kind: TgChatKind, userId: Long, bot: Boolean, s: TgSession, onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var look by remember { mutableStateOf(false) }
    var inbox by remember { mutableStateOf(0L) }
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<TgError?>(null) }
    CompositionLocalProvider(LocalTgBig provides s.big) {
        if (userId != 0L) {
            val badge by produceState(false, userId) { value = s.big.premiumUser(userId) }
            if (badge) MetroText(stringResource(R.string.tg_prem_badge), Modifier.testTag("tg:prem:badge"), size = 14.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            val moving by produceState<TgFile?>(null, userId) { value = s.big.animatedPhoto(userId) }
            moving?.let { f -> downloaded(f)?.let { InlineVideo(it, Modifier.size(160.dp)) } }
            val info by produceState<TdApi.BusinessInfo?>(null, userId) { value = s.big.business(userId) }
            info?.let { BusinessShow(it) }
        }
        if (kind == TgChatKind.Channel) {
            val direct by produceState(0L to false, chatId, reload) { value = s.big.directChat(chatId) }
            val owner = remember(chatId) { s.store.rightsIn(chatId).canChangeInfo }
            if (direct.first != 0L) Wide(R.string.tg_big_direct, "tg:big:direct", mark = com.metrowin.metrogram.ui.Mark.Chat) { if (direct.second) inbox = direct.first else onOpen(direct.first) }
            if (owner) Wide(if (direct.first != 0L) R.string.tg_big_direct_off else R.string.tg_big_direct_on, "tg:big:direct:toggle") { scope.launch { error = s.big.setDirect(chatId, direct.first == 0L); delay(500); reload++ } }
        }
        if (bot) {
            val menu by produceState<TdApi.AttachmentMenuBot?>(null, userId, reload) { value = s.big.menuBot(userId) }
            menu?.let { m ->
                var ask by remember { mutableStateOf(false) }
                Wide(if (m.isAdded) R.string.tg_big_attach_remove else R.string.tg_big_attach_add, "tg:big:attach") {
                    if (m.isAdded) scope.launch { error = s.big.addMenuBot(userId, false); reload++ } else ask = true
                }
                if (ask) ConfirmDialog(m.name, stringResource(R.string.tg_big_attach_ask), stringResource(R.string.tg_big_attach_add), "tg:big:ask", { ask = false; scope.launch { error = s.big.addMenuBot(userId, true); reload++ } }, { ask = false })
            }
        }
        if (kind != TgChatKind.Secret && kind != TgChatKind.Channel) Wide(R.string.tg_big_look, "tg:big:look", mark = com.metrowin.metrogram.ui.Mark.Photo) { look = true }
        Failed(error)
        if (look) ChatLookDialog(chatId, s, kind == TgChatKind.Private) { look = false }
        if (inbox != 0L) DirectInbox(inbox, s) { inbox = 0 }
    }
}

@Composable
internal fun BigProfile(s: TgSession) {
    var open by remember { mutableIntStateOf(0) }
    CompositionLocalProvider(LocalTgBig provides s.big) {
        Wide(R.string.tg_big_business, "tg:big:pf:business", mark = com.metrowin.metrogram.ui.Mark.Box) { open = 1 }
        Wide(R.string.tg_big_colour, "tg:big:pf:colour", mark = com.metrowin.metrogram.ui.Mark.Flash) { open = 2 }
        Wide(R.string.tg_big_status, "tg:big:pf:status", mark = com.metrowin.metrogram.ui.Mark.Smile) { open = 3 }
        Wide(R.string.tg_prem_photo, "tg:prem:photo", mark = com.metrowin.metrogram.ui.Mark.Video) { open = 4 }
        Wide(R.string.tg_prem_title, "tg:prem:open", mark = com.metrowin.metrogram.ui.Mark.Heart) { open = 5 }
        when (open) {
            1 -> BusinessDialog(s) { open = 0 }
            2 -> ColoursDialog(s) { open = 0 }
            3 -> StatusDialog(s) { open = 0 }
            4 -> AnimatedPhotoDialog(s) { open = 0 }
            5 -> PremiumDialog(s.store) { open = 0 }
        }
    }
}

// ---- pictures and GIFs from the keyboard

private val IMAGES = arrayOf("image/gif", "image/png", "image/jpeg", "image/webp")

/** The text field inside takes what a keyboard offers as content (a GIF, a sticker of the keyboard); [onImage] gets its address, readable until the app closes. */
@Composable
internal fun ReceiveKeyboardImages(onImage: (android.net.Uri) -> Unit, content: @Composable () -> Unit) {
    val receive by rememberUpdatedState(onImage)
    // Android 7.1 has the call; the app runs from 8.0.
    InterceptPlatformTextInput({ request, next ->
        next.startInputMethod(object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo): InputConnection {
                val inner = request.createInputConnection(outAttributes)
                outAttributes.contentMimeTypes = IMAGES
                return object : InputConnectionWrapper(inner, false) {
                    override fun commitContent(info: InputContentInfo, flags: Int, opts: android.os.Bundle?): Boolean {
                        if (flags and InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0 && runCatching { info.requestPermission() }.isFailure) return false
                        receive(info.contentUri)
                        return true
                    }
                }
            }
        })
    }, content)
}

// ---- the moving picture of the profile

/** What Telegram takes as a moving profile picture: a square video of ten seconds at most. */
internal fun animatedPhotoOk(w: Int, h: Int, millis: Long): Boolean = w > 0 && w == h && millis in 1..10_000

private fun videoFits(path: String): Boolean = runCatching {
    android.media.MediaMetadataRetriever().let { r ->
        try {
            r.setDataSource(path)
            fun n(k: Int) = r.extractMetadata(k)?.toLongOrNull() ?: 0
            animatedPhotoOk(n(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(), n(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(), n(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION))
        } finally {
            r.release()
        }
    }
}.getOrDefault(false)

@Composable
private fun AnimatedPhotoDialog(s: TgSession, onClose: () -> Unit) {
    if (!isPremium()) {
        PremiumGateDialog(s.store, stringResource(R.string.tg_prem_photo), R.string.tg_why_photo, onClose)
        return
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<TgError?>(null) }
    var note by remember { mutableStateOf<Int?>(null) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val file = copyPicked(context, uri, "profile.mp4")
            if (file == null || !videoFits(file.path)) note = R.string.tg_prem_photo_rule
            else {
                error = s.big.setAnimatedPhoto(file.path)
                note = if (error == null) R.string.tg_big_saved else null
            }
        }
    }
    DialogFrame(onClose, title = stringResource(R.string.tg_prem_photo)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageNote(stringResource(R.string.tg_prem_photo_rule))
            Wide(R.string.tg_prem_photo_pick, "tg:prem:photo:pick", ButtonRole.Primary) { pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly)) }
            note?.let { PageNote(stringResource(it)) }
            Failed(error)
        }
    }
}
