package com.metrowin.metrogram.telegram

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.Placeholder
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import com.metrowin.metrogram.ui.readableOn
import com.metrowin.metrogram.ui.MetroAccents
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.Mark
import androidx.compose.ui.semantics.selected
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.BubbleShape
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroFont
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import java.util.Date
import org.drinkless.tdlib.TdApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity

// One message of a conversation: the bubble, its words with their styles, and the menu of what can be done with it (split out of TgConversation.kt).

/** One message: who wrote it in a group, what it forwards and answers, its words with their styles, and under them the time, "edited" and how far it went. */
@Composable
internal fun Bubble(b: TgBubble, onLink: (TgTarget) -> Unit, onLong: ((TgBubble) -> Unit)?, onView: (Long) -> Unit, onReact: (TgBubble, TgReaction) -> Unit, onThread: (TgBubble) -> Unit, marked: Boolean = false, onDouble: ((TgBubble) -> Unit)? = null, scam: ((TgBubble) -> List<TgScamReason>)? = null, pointed: Boolean = true) {
    val onRange = LocalTgRange.current
    val view = androidx.compose.ui.platform.LocalView.current
    val a11y = LocalTgA11y.current
    val context = LocalContext.current
    val colors = LocalMetroColors.current
    // The privacy screen (idea 69): the content is covered until a touch uncovers it.
    val chat = LocalTgChatId.current
    val covered = TgSafe.privacy && chat != 0L && !TgCover.isShown(chat, b.id)
    val reasons = remember(b.id, b.text, scam) { scam?.invoke(b).orEmpty() }
    val accent = LocalAccent.current
    val failed = b.send == TgSend.Failed
    val fill = if (failed) Danger else if (b.outgoing) accent else colors.surface
    val ink = if (failed) Color.White else if (b.outgoing) onAccent() else colors.foreground
    val faint = if (failed) Color.White.copy(alpha = 0.85f) else if (b.outgoing) onAccent().copy(alpha = 0.75f) else colors.subtle
    val shape: Shape = BubbleShape(b.outgoing, TgLook.corners.radius, pointed && TgLook.tail)
    // A message of one to three emoji is drawn large; the text size is the choice of the person.
    val emoji = if (TgLook.bigEmoji && b.media == null && b.parts.isEmpty() && b.reply == null) TgBigEmoji.onlyEmoji(b.text) else 0
    val textSize = TgBigEmoji.size(18f, TgLook.textScale, emoji, TgLook.bigEmoji)
    val tail = BubbleShape.TAIL
    val width = (with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp().value } * 0.8f).coerceIn(240f, 520f).dp
    val time = DateFormat.getTimeFormat(context).format(Date(b.date * 1000L))
    val state = when (b.send) {
        TgSend.Sending -> stringResource(R.string.tg_sending)
        TgSend.Failed -> stringResource(R.string.tg_not_sent)
        // The ticks tell what happened to a message of mine: another person's message has only its time.
        TgSend.Sent -> if (b.outgoing) "$time ✓" else time
        TgSend.Read -> if (b.outgoing) "$time ✓✓" else time
    }
    // A double tap: a heart grows over the message and goes.
    var hearts by remember(b.id) { mutableStateOf(0) }
    val heart = remember(b.id) { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(hearts) { if (hearts > 0) { heart.snapTo(0f); heart.animateTo(1f, androidx.compose.animation.core.tween(600)) } }
    val pull = LocalTgSwipeReply.current?.takeIf { b.id > 0 }
    // What happened in the chat (someone joined, a title changed) is not a message of anyone: a small pill in the middle.
    if (b.kind == TgKind.Service && b.text.isNotEmpty() && b.media == null && b.call == null && b.reactions.isEmpty()) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            MetroText(
                b.text, Modifier.background(colors.surface.copy(alpha = 0.9f), RoundedCornerShape(50)).then(if (onLong != null) Modifier.metroPress(onClick = { onLong(b) }, onLongClick = { onLong(b) }) else Modifier).padding(horizontal = 14.dp, vertical = 5.dp).testTag("tg:bubble"),
                size = 13.sp, weight = FontWeight.SemiBold, color = colors.subtle, textAlign = TextAlign.Center,
            )
        }
        return
    }
    Row(Modifier.fillMaxWidth().swipeRow(pull != null, false, { pull?.invoke(b) }, {}, leftMark = com.metrowin.metrogram.ui.Mark.Reply), horizontalArrangement = if (b.outgoing) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = width).semantics { customActions = a11y?.invoke(b).orEmpty() }.background(fill, shape).then(if (marked) Modifier.border(3.dp, if (b.outgoing) onAccent() else accent, shape) else Modifier).testTag("tg:bubble")
                .then(
                    if (covered) Modifier.metroPress(onClick = { TgCover.show(chat, b.id) }, onLongClick = { onLong?.invoke(b) })
                    else if (onLong != null) Modifier.metroPress(onClick = { onLong(b) }, onLongClick = { if (TgLook.touchBuzz) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onRange?.invoke(b.id) ?: onLong(b) }, onDoubleClick = onDouble?.let { d -> { hearts++; d(b) } }) else Modifier,
                )
                .covered(covered)
                .drawWithContent {
                    drawContent()
                    val t = heart.value
                    if (t < 1f) {
                        val r = 14.dp.toPx() * (0.5f + 1.5f * t)
                        val c = center
                        val path = androidx.compose.ui.graphics.Path().apply {
                            moveTo(c.x, c.y + r)
                            cubicTo(c.x - r * 1.8f, c.y - r * 0.2f, c.x - r * 0.7f, c.y - r * 1.3f, c.x, c.y - r * 0.4f)
                            cubicTo(c.x + r * 0.7f, c.y - r * 1.3f, c.x + r * 1.8f, c.y - r * 0.2f, c.x, c.y + r)
                        }
                        drawPath(path, androidx.compose.ui.graphics.Color(0xFFE51400), alpha = 1f - t * t)
                    }
                }
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp + tail),
        ) {
            if (marked) MetroText("✓", size = 14.sp, weight = FontWeight.SemiBold, color = ink, modifier = Modifier.testTag("tg:sel:mark"))
            b.sender?.let { MetroText(it, size = 13.sp, weight = FontWeight.SemiBold, color = if (b.outgoing || failed) ink else readableOn(MetroAccents[Math.floorMod(b.senderId.hashCode(), MetroAccents.size)], colors.surface), maxLines = 1) }
            b.forwardedFrom?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.metrowin.metrogram.ui.MarkIcon(com.metrowin.metrogram.ui.Mark.Forward, 12.dp, Modifier.padding(end = 4.dp), faint)
                    TgAvatar(it, 16.dp, Modifier.padding(end = 4.dp))
                    MetroText(stringResource(R.string.tg_forwarded, it), (b.fromTarget?.let { t -> Modifier.metroPress(onClick = { onLink(t) }) } ?: Modifier).testTag("tg:forwarded"), size = 12.sp, weight = if (b.fromTarget != null) FontWeight.SemiBold else FontWeight.Normal, color = faint, maxLines = 1)
                }
            }
            b.reply?.let { r ->
                Row(Modifier.padding(vertical = 3.dp).height(IntrinsicSize.Min).testTag("tg:quote"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(faint))
                    ReplyThumb(r.media, Modifier.padding(start = 6.dp).size(36.dp))
                    Column(Modifier.padding(start = 6.dp)) {
                        r.who?.let { MetroText(it, size = 12.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1) }
                        MetroText(lineOf(r.kind, r.text), size = 13.sp, weight = FontWeight.Normal, color = faint, maxLines = 2)
                    }
                }
            }
            // A quote that can be opened shows its first lines until the person asks for the rest; a time of the words ("1:23") opens the video of the message there.
            val timeTap = LocalTgTimeTap.current
            val onWords: (TgTarget) -> Unit = { t -> if (t is TgTarget.Time) timeTap(b.id, t.seconds) else onLink(t) }
            var expanded by remember(b.id, b.text) { mutableStateOf(false) }
            val foldable = remember(b.text, b.spans) { b.spans.any { it.expandable && it.end - it.start > QUOTE_KEEP } }
            val words: @Composable ((androidx.compose.ui.text.TextLayoutResult) -> Unit) -> Unit = { onLayout ->
                if (b.text.isNotEmpty() && b.media !is TgMedia.Sticker && b.media !is TgMedia.Checklist) {
                    val (shown, marks) = remember(b.text, b.spans, expanded) { if (foldable && !expanded) collapseQuotes(b.text, b.spans, QUOTE_KEEP) else b.text to b.spans }
                    RichText(shown, marks, ink, faint, onWords, textSize, onLayout) { onLong?.invoke(b) }
                    if (foldable) MetroText(
                        stringResource(if (expanded) R.string.tg_l11_less else R.string.tg_l11_more), Modifier.metroPress(onClick = { expanded = !expanded }).padding(vertical = 4.dp).testTag("tg:quote:toggle"),
                        size = 13.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1,
                    )
                }
            }
            // Plain words with nothing under them share their last line with the time.
            val inline = b.text.isNotEmpty() && !foldable && b.media == null && b.parts.isEmpty() && b.call == null && b.link == null && b.markup == null && b.reactions.isEmpty() && b.replies == 0 &&
                (b.kind == TgKind.Text || b.kind == TgKind.Service) && reasons.isEmpty() && LocalTgTranslations.current[b.id] == null
            if (b.captionAbove && (b.media != null || b.parts.isNotEmpty())) words {}
            if (b.media != null || b.parts.isNotEmpty()) MediaBlock(b, ink, faint, onView) { onLong?.invoke(b) }
            else if (b.call != null) CallLine(b.call, b.outgoing, ink, faint)
            else if (b.kind != TgKind.Text && !(b.kind == TgKind.Service && b.text.isNotEmpty())) MetroText(kindLabel(b.kind), size = 14.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
            if (!inline && !(b.captionAbove && (b.media != null || b.parts.isNotEmpty()))) words {}
            LocalTgTranslations.current[b.id]?.let { TranslatedLine(it, LocalTgContent.current?.language().orEmpty(), ink, faint) }
            b.link?.let { LinkCard(it, ink, faint, onLink) }
            if (reasons.isNotEmpty()) ScamLine(reasons, if (failed || b.outgoing) ink else Danger)
            b.markup?.let { BotButtons(b, it, ink) }
            if (b.reactions.isNotEmpty()) Row(Modifier.padding(top = 4.dp).testTag("tg:reactions"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                b.reactions.take(6).forEach { r ->
                    val pop = remember(r.emoji) { androidx.compose.animation.core.Animatable(1f) }
                    var seen by remember(r.emoji) { mutableStateOf(r.count) }
                    LaunchedEffect(r.count) { if (r.count > seen) { pop.snapTo(1.6f); pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)) }; seen = r.count }
                    MetroText(
                        "${r.emoji} ${r.count}", Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }.semantics { selected = r.mine }.border(if (r.mine) 2.dp else 1.dp, if (r.mine) ink else faint).metroPress(enabled = !r.paid, onClick = { onReact(b, r) }).padding(horizontal = 8.dp, vertical = 3.dp).testTag("tg:reaction"),
                        size = 14.sp, weight = if (r.mine) FontWeight.SemiBold else FontWeight.Normal, color = ink, maxLines = 1,
                    )
                }
            }
            if (b.replies > 0) MetroText(
                pluralStringResource(if (b.views > 0) R.plurals.tg_g_comments else R.plurals.tg_g_replies, b.replies, b.replies), Modifier.padding(top = 4.dp).metroPress(onClick = { onThread(b) }).testTag("tg:replies"),
                size = 14.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1,
            )
            val meta = listOfNotNull(b.signature, if (b.views > 0) pluralStringResource(R.plurals.tg_g_views, b.views, b.views) else null, if (b.edited) stringResource(R.string.tg_edited) else null, state)
            val tick = if (b.outgoing && b.send == TgSend.Sent) stringResource(R.string.tg_a11y_sent) else if (b.outgoing && b.send == TgSend.Read) stringResource(R.string.tg_a11y_read) else null
            val heard = tick?.let { (meta.dropLast(1) + time + it).joinToString(", ") }
            // The ticks are drawn (the font has none); their letters stay in the text for whoever reads or copies it.
            val line = meta.joinToString(" · ")
            val ticks = line.takeLastWhile { it == '✓' }
            val state_: @Composable (Modifier) -> Unit = { at ->
            BasicText(
                buildAnnotatedString {
                    append(line.dropLast(ticks.length))
                    if (ticks.isNotEmpty()) appendInlineContent("ticks", ticks)
                },
                at.then(if (heard != null) Modifier.semantics { contentDescription = heard } else Modifier).testTag("tg:state"),
                style = TextStyle(color = faint, fontSize = 11.sp, fontWeight = FontWeight.Normal, fontFamily = MetroFont),
                inlineContent = mapOf("ticks" to InlineTextContent(Placeholder(1.4.em, 1.em, PlaceholderVerticalAlign.TextCenter)) { MarkIcon(if (ticks.length > 1) Mark.Checks else Mark.Check, 13.dp, color = faint) }),
            )
            }
            if (inline) TextWithTail({ report -> words(report) }) { state_(Modifier) }
            else state_(if (b.outgoing) Modifier.align(Alignment.End) else Modifier)
        }
    }
}

/** What is searched for in the chat, to show where a message has it. */
internal val LocalTgFound = androidx.compose.runtime.compositionLocalOf { "" }

/** Answers a message that was pulled to the left; null where nothing can be written. */
internal val LocalTgSwipeReply = androidx.compose.runtime.staticCompositionLocalOf<((TgBubble) -> Unit)?> { null }

/** Calls back the person of the open chat; null where no call can be placed. */
internal val LocalTgCallBack = androidx.compose.runtime.staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

/** A call in the chat: which way it went, how long it lasted, and a touch to call again. */
@Composable
internal fun CallLine(call: TgCallInfo, outgoing: Boolean, ink: Color, faint: Color) {
    val again = LocalTgCallBack.current
    val missed = !outgoing && (call.missed || call.declined)
    val title = stringResource(
        when {
            missed && call.declined -> R.string.tg_call_msg_declined
            missed -> R.string.tg_call_msg_missed
            call.video -> if (outgoing) R.string.tg_call_msg_video_out else R.string.tg_call_msg_video_in
            else -> if (outgoing) R.string.tg_call_msg_out else R.string.tg_call_msg_in
        },
    )
    val under = when {
        call.seconds > 0 -> com.metrowin.metrogram.call.talkTime(call.seconds.toLong())
        outgoing && call.declined -> stringResource(R.string.tg_call_end_declined)
        outgoing && call.missed -> stringResource(R.string.tg_call_end_missed)
        else -> null
    }
    Row((if (again != null) Modifier.metroPress(onClick = { again(call.video) }) else Modifier).padding(vertical = 2.dp).testTag("tg:call"), verticalAlignment = Alignment.CenterVertically) {
        com.metrowin.metrogram.ui.MarkIcon(if (call.video) com.metrowin.metrogram.ui.Mark.Video else com.metrowin.metrogram.ui.Mark.Phone, 24.dp, color = if (missed) com.metrowin.metrogram.ui.Danger else if (call.seconds > 0 && !outgoing) androidx.compose.ui.graphics.Color(0xFF339933) else ink)
        Column(Modifier.padding(start = 10.dp)) {
            MetroText(title, size = 15.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
            under?.let { MetroText(it, size = 12.sp, weight = FontWeight.Normal, color = faint, maxLines = 1) }
            if (again != null) MetroText(stringResource(R.string.tg_call_again), size = 12.sp, weight = FontWeight.SemiBold, color = faint, maxLines = 1)
        }
    }
}

/**
 * The words of a message with their entities: bold, italic, code and the rest, and links (addresses, names, hashtags) that can be tapped. What is behind a spoiler is covered until a touch on
 * the text uncovers all of it (a screen reader hears "spoiler", not the words, until then). [onLong] is the long press, which still opens the commands of the message.
 */
@Composable
internal fun RichText(text: String, spans: List<TgSpan>, color: Color, faint: Color, onLink: (TgTarget) -> Unit, size: Float = 18f, onLayout: (androidx.compose.ui.text.TextLayoutResult) -> Unit = {}, onLong: () -> Unit = {}) {
    val link = rememberUpdatedState(onLink)
    val hidesSomething = spans.any { it.style == TgStyle.Spoiler }
    var revealed by remember(text) { mutableStateOf(false) }
    val covered = hidesSomething && !revealed
    val found = LocalTgFound.current
    val mark = LocalAccent.current
    val annotated = remember(text, spans, color, covered, found) {
        buildAnnotatedString {
            append(text)
            var at = if (found.isBlank()) -1 else text.indexOf(found, ignoreCase = true)
            while (at >= 0) { addStyle(SpanStyle(background = mark.copy(alpha = 0.55f), fontWeight = FontWeight.SemiBold), at, at + found.length); at = text.indexOf(found, at + found.length, ignoreCase = true) }
            spans.forEach { s ->
                when (s.style) {
                    TgStyle.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
                    TgStyle.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                    TgStyle.Underline -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s.start, s.end)
                    TgStyle.Strike -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s.start, s.end)
                    TgStyle.Code, TgStyle.Pre -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = faint.copy(alpha = 0.25f)), s.start, s.end)
                    TgStyle.Quote -> addStyle(SpanStyle(fontStyle = FontStyle.Italic, background = faint.copy(alpha = 0.18f)), s.start, s.end)
                    TgStyle.Spoiler -> addStyle(if (covered) SpanStyle(color = Color.Transparent, background = faint.copy(alpha = 0.6f)) else SpanStyle(background = faint.copy(alpha = 0.35f)), s.start, s.end)
                    TgStyle.Link -> s.target?.let { t ->
                        // A link inside a spoiler is not offered while it is covered.
                        if (!(covered && spans.any { x -> x.style == TgStyle.Spoiler && x.start <= s.start && x.end >= s.end })) {
                            addLink(LinkAnnotation.Clickable("tg", TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))) { link.value(t) }, s.start, s.end)
                        }
                    }
                }
            }
        }
    }
    val word = stringResource(R.string.tg_spoiler)
    // What a screen reader hears while it is covered: the words around it, and the word "spoiler" in place of what is hidden.
    val label = remember(text, spans, word) {
        val b = StringBuilder()
        var at = 0
        spans.filter { it.style == TgStyle.Spoiler }.sortedBy { it.start }.forEach { sp -> if (sp.start >= at) { b.append(text, at, sp.start).append(word); at = sp.end } }
        b.append(text, at, text.length).toString()
    }
    BasicText(
        annotated,
        Modifier.testTag("tg:text").then(if (covered) Modifier.metroPress(onClick = { revealed = true }, onLongClick = onLong).clearAndSetSemantics { contentDescription = label } else Modifier),
        style = TextStyle(color = color, fontSize = size.sp, fontWeight = FontWeight.Normal, fontFamily = MetroFont),
        onTextLayout = onLayout,
    )
}

/** What the commands of a message do that are not about replying or sending: translate, read in the reading mode, queue for offline reading, keep a GIF, end a live location. */
internal class RichActions(val translated: Boolean, val onTranslate: () -> Unit, val onRead: () -> Unit, val onOffline: () -> Unit, val onSaveGif: (Int) -> Unit, val onStopLive: () -> Unit)

@Composable
internal fun MessageActions(
    b: TgBubble, c: TgConv?, store: TgStore, onReply: () -> Unit, onQuote: () -> Unit, onPrivate: () -> Unit, onSelect: () -> Unit, onDevice: () -> Unit, onSave: () -> Unit, onCopy: () -> Unit, onForward: () -> Unit,
    onRetry: () -> Unit, onEdit: () -> Unit, onReplace: () -> Unit, onDelete: () -> Unit, onThread: () -> Unit, onCopyLink: () -> Unit, onOpenLink: () -> Unit, onLater: () -> Unit, onReport: () -> Unit, rich: RichActions, tools: ToolActions, onClose: () -> Unit,
) {
    val canReply = c?.canWrite == true
    val locked = c?.protectedContent == true
    val files = TgMediaTools(store)
    val reactions by produceState(emptyList<String>(), b.id) { value = if (b.send == TgSend.Sent || b.send == TgSend.Read) store.availableReactions(b.id) else emptyList() }
    // Whether Telegram lets this message be answered from another chat (a group message answered in private).
    val inPrivate by produceState(false, b.id) { value = c?.kind == TgChatKind.Group && !b.outgoing && b.senderId != 0L && b.id > 0 && store.properties(b.id)?.canBeRepliedInAnotherChat == true }
    // The link of a message: only where Telegram makes one (a group with a public name or a channel), never in a private chat.
    val canLink by produceState(false, b.id) { value = b.id > 0 && (b.send == TgSend.Sent || b.send == TgSend.Read) && store.properties(b.id)?.canGetLink == true }
    val seen by produceState(false, b.id) { value = b.outgoing && c?.kind == TgChatKind.Group && b.id > 0 && tools.canSeeViewers(b.id) }
    val cleaner = c != null && c.kind == TgChatKind.Group && c.rights.canDelete && !b.outgoing && b.senderId != 0L && b.id > 0 && (store.chatOf(c.chatId)?.type as? TdApi.ChatTypeSupergroup)?.isChannel == false
    DialogFrame(onClose, bottom = true) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The message these commands are for, set apart in the colour of its side; a screen reader has just read it, so it is not read again.
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = if (b.outgoing) Arrangement.End else Arrangement.Start) {
                val own = b.outgoing
                MetroText(lineOf(b.kind, b.text), Modifier.widthIn(max = 280.dp).background(if (own) LocalAccent.current else LocalMetroColors.current.subtle.copy(alpha = 0.3f)).padding(horizontal = 12.dp, vertical = 8.dp), size = 16.sp, weight = FontWeight.Normal, color = if (own) onAccent() else LocalMetroColors.current.foreground, maxLines = 4)
            }
            if (reactions.isNotEmpty()) Row(Modifier.fillMaxWidth().testTag("tg:act:reactions"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                reactions.forEach { e ->
                    val mine = b.reactions.any { it.emoji == e && it.mine }
                    MetroText(
                        e, Modifier.weight(1f).semantics { selected = mine }.border(2.25.dp, if (mine) LocalAccent.current else LocalMetroColors.current.foreground).metroPress(onClick = { onClose(); store.react(b.id, e, mine) }, onLongClick = { onClose(); tools.onQuick(e) }).padding(vertical = 6.dp).testTag("tg:act:react"),
                        size = 20.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center,
                    )
                }
            }
            if (b.send == TgSend.Failed) MetroButton(stringResource(R.string.tg_retry), Modifier.fillMaxWidth().testTag("tg:act:retry"), ButtonRole.Primary, onClick = onRetry)
            if (b.send != TgSend.Sending) {
                if (canReply) MetroButton(stringResource(R.string.tg_reply), Modifier.fillMaxWidth().testTag("tg:act:reply"), mark = Mark.Reply, onClick = onReply)
                if (canReply && b.text.isNotBlank() && b.id > 0) MetroButton(stringResource(R.string.tg_c_quote_part), Modifier.fillMaxWidth().testTag("tg:act:quote"), mark = Mark.Reply, onClick = onQuote)
                if (inPrivate) MetroButton(stringResource(R.string.tg_c_reply_private_btn), Modifier.fillMaxWidth().testTag("tg:act:private"), onClick = onPrivate)
                if (b.replies > 0) MetroButton(pluralStringResource(if (b.views > 0) R.plurals.tg_g_comments else R.plurals.tg_g_replies, b.replies, b.replies), Modifier.fillMaxWidth().testTag("tg:act:thread"), onClick = onThread)
                // A chat with protected content lets nothing out: no copy, no forward (Telegram says so as well).
                if (b.text.isNotEmpty() && !locked) MetroButton(stringResource(R.string.tg_copy), Modifier.fillMaxWidth().testTag("tg:act:copy"), mark = Mark.Copy, onClick = onCopy)
                if (!locked) MetroButton(stringResource(R.string.tg_forward), Modifier.fillMaxWidth().testTag("tg:act:forward"), mark = Mark.Forward, onClick = onForward)
                if (!locked && b.id > 0 && hasFile(b.media)) MetroButton(stringResource(R.string.tg_save_device), Modifier.fillMaxWidth().testTag("tg:act:device"), mark = Mark.File, onClick = onDevice)
                if (!locked && c?.saved != true && b.id > 0) MetroButton(stringResource(R.string.tg_c_save), Modifier.fillMaxWidth().testTag("tg:act:save"), mark = Mark.Check, onClick = onSave)
                if (b.id > 0) MetroButton(stringResource(R.string.tg_c_select), Modifier.fillMaxWidth().testTag("tg:act:select"), mark = Mark.BoxOn, onClick = onSelect)
                if (canLink) {
                    MetroButton(stringResource(R.string.tg_o_link_copy), Modifier.fillMaxWidth().testTag("tg:act:link"), onClick = onCopyLink)
                    MetroButton(stringResource(R.string.tg_o_link_open), Modifier.fillMaxWidth().testTag("tg:act:openlink"), onClick = onOpenLink)
                }
                if (b.reactions.isNotEmpty() && b.id > 0) MetroButton(stringResource(R.string.tg_l11_who_reacted), Modifier.fillMaxWidth().testTag("tg:act:reactors"), onClick = tools.onReactors)
                if (c?.kind == TgChatKind.Channel && b.id > 0 && b.views > 0 && (c.rights.role == TgRole.Admin || c.rights.role == TgRole.Owner)) MetroButton(stringResource(R.string.tg_l25_forwards), Modifier.fillMaxWidth().testTag("tg:act:forwards"), onClick = tools.onForwards)
                if (seen) MetroButton(stringResource(R.string.tg_l11_who_saw), Modifier.fillMaxWidth().testTag("tg:act:viewers"), onClick = tools.onViewers)
                if (canLink && (b.media is TgMedia.Clip || b.media is TgMedia.Audio || b.media is TgMedia.Voice)) MetroButton(stringResource(R.string.tg_l11_link_at), Modifier.fillMaxWidth().testTag("tg:act:linkat"), onClick = tools.onLinkAt)
                if (b.id > 0 && !b.outgoing && (b.media as? TgMedia.Voice)?.listened == false) MetroButton(stringResource(R.string.tg_l15_heard), Modifier.fillMaxWidth().testTag("tg:act:heard"), onClick = tools.onHeard)
                if (b.id > 0 && b.parts.size > 1 && files.pending(b).isNotEmpty()) MetroButton(stringResource(R.string.tg_l15_album), Modifier.fillMaxWidth().testTag("tg:act:album"), onClick = tools.onAlbum)
                if (!locked && b.media is TgMedia.Photo && files.fileOf(b.media)?.done == true) MetroButton(stringResource(R.string.tg_l15_photo_copy), Modifier.fillMaxWidth().testTag("tg:act:copyphoto"), onClick = tools.onCopyPhoto)
                if (b.id > 0 && files.local(b).isNotEmpty()) MetroButton(stringResource(R.string.tg_l15_remove), Modifier.fillMaxWidth().testTag("tg:act:removefile"), onClick = tools.onRemoveFile)
                if (b.id > 0) MetroButton(stringResource(R.string.tg_o_later_add), Modifier.fillMaxWidth().testTag("tg:act:later"), mark = Mark.Clock, onClick = onLater)
                // The translation is made by Telegram: never for a secret chat, whose words must not leave the two phones.
                if (b.text.isNotBlank() && b.id > 0 && c?.kind != TgChatKind.Secret) MetroButton(stringResource(if (rich.translated) R.string.tg_r_tr_hide else R.string.tg_r_translate), Modifier.fillMaxWidth().testTag("tg:act:translate"), mark = Mark.Text, onClick = rich.onTranslate)
                if (TgReading.isLong(b.text)) MetroButton(stringResource(R.string.tg_r_read), Modifier.fillMaxWidth().testTag("tg:act:read"), onClick = rich.onRead)
                if (c?.kind == TgChatKind.Channel && b.id > 0 && c.protectedContent.not()) MetroButton(stringResource(R.string.tg_r_off_add), Modifier.fillMaxWidth().testTag("tg:act:offline"), onClick = rich.onOffline)
                (b.media as? TgMedia.Clip)?.takeIf { it.kind == ClipKind.Animation && !locked && b.id > 0 }?.let { g -> MetroButton(stringResource(R.string.tg_r_gif_keep), Modifier.fillMaxWidth().testTag("tg:act:savegif")) { rich.onSaveGif(g.file.id) } }
                (b.media as? TgMedia.Place)?.takeIf { it.live && it.expiresIn > 0 && b.outgoing && b.id > 0 }?.let { MetroButton(stringResource(R.string.tg_r_live_stop), Modifier.fillMaxWidth().testTag("tg:act:stoplive"), onClick = rich.onStopLive) }
                if (c?.rights?.canPin == true && b.id > 0) {
                    // In a private chat the pin is for both or for this account only; in a group or a channel it is for everybody.
                    if (b.pinned) MetroButton(stringResource(R.string.tg_g_unpin), Modifier.fillMaxWidth().testTag("tg:act:pin"), mark = Mark.Pin) { onClose(); store.pin(b.id, false) }
                    else if (c.kind == TgChatKind.Private) {
                        MetroButton(stringResource(R.string.tg_o_pin_both), Modifier.fillMaxWidth().testTag("tg:act:pin"), mark = Mark.Pin) { onClose(); store.pin(b.id, true) }
                        MetroButton(stringResource(R.string.tg_o_pin_me), Modifier.fillMaxWidth().testTag("tg:act:pinme"), mark = Mark.Pin) { onClose(); store.pin(b.id, true, onlySelf = true) }
                    } else MetroButton(stringResource(R.string.tg_o_pin_all), Modifier.fillMaxWidth().testTag("tg:act:pin"), mark = Mark.Pin) { onClose(); store.pin(b.id, true) }
                }
                // A voice message that is down: put it in the queue, or play the ones not heard yet from here (the queue goes on with the screen off).
                (b.media as? TgMedia.Voice)?.takeIf { it.file.done }?.let { v ->
                    val voicePath = v.file.path ?: return@let
                    val context = LocalContext.current
                    MetroButton(stringResource(R.string.tg_m_vq_add), Modifier.fillMaxWidth().testTag("tg:act:vq:add")) {
                        onClose(); TgVoiceQueue.of(context).add(VqItem(v.file.id, voicePath, c?.chatId ?: 0, b.id, v.duration))
                    }
                    MetroButton(stringResource(R.string.tg_m_vq_from), Modifier.fillMaxWidth().testTag("tg:act:vq:from")) {
                        onClose()
                        val items = unheardFrom(c?.bubbles.orEmpty(), c?.chatId ?: 0, b.id)
                        if (items.isEmpty()) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_m_vq_none) else TgVoiceQueue.of(context).playFrom(items)
                    }
                }
                if (b.outgoing && b.kind == TgKind.Text && canReply) MetroButton(stringResource(R.string.tg_edit), Modifier.fillMaxWidth().testTag("tg:act:edit"), mark = Mark.Text, onClick = onEdit)
                else if (b.outgoing && canReply && store.canReplace(b.id)) {
                    MetroButton(stringResource(R.string.tg_m_edit_caption), Modifier.fillMaxWidth().testTag("tg:act:edit"), mark = Mark.Text, onClick = onEdit)
                    MetroButton(stringResource(R.string.tg_m_replace), Modifier.fillMaxWidth().testTag("tg:act:replace"), onClick = onReplace)
                }
            }
            if (!b.outgoing && b.id > 0 && c != null && store.chatOf(c.chatId)?.canBeReported == true) MetroButton(stringResource(R.string.tg_a_report), Modifier.fillMaxWidth().testTag("tg:act:report"), mark = Mark.Lock, onClick = onReport)
            if (cleaner) {
                MetroButton(stringResource(R.string.tg_l11_spam), Modifier.fillMaxWidth().testTag("tg:act:spam"), onClick = tools.onSpam)
                MetroButton(stringResource(R.string.tg_l11_del_by, b.sender ?: ""), Modifier.fillMaxWidth().testTag("tg:act:delby"), ButtonRole.Danger, onClick = tools.onDeleteBy)
            }
            MetroButton(stringResource(R.string.tg_delete), Modifier.fillMaxWidth().testTag("tg:act:delete"), ButtonRole.Danger, mark = Mark.Trash, onClick = onDelete)
        }
    }
}

/** [words] with [tail] on their last line when it fits there, else under them; the tail ends at the right. */
@Composable
private fun TextWithTail(words: @Composable ((androidx.compose.ui.text.TextLayoutResult) -> Unit) -> Unit, tail: @Composable () -> Unit) {
    // Filled while the words are measured, read just after in the same pass.
    val last = remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
    androidx.compose.ui.layout.Layout({
        Box { words { last[0] = it } }
        Box { tail() }
    }) { (text, end), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val t = text.measure(loose)
        val e = end.measure(loose)
        val gap = 8.dp.roundToPx()
        val line = last[0]
        val right = line?.let { kotlin.math.ceil(it.getLineRight(it.lineCount - 1)).toInt() } ?: t.width
        val beside = right + gap + e.width <= constraints.maxWidth
        val width = maxOf(t.width, if (beside) right + gap + e.width else e.width, constraints.minWidth)
        val height = if (beside) maxOf(t.height, e.height) else t.height + e.height
        layout(width, height) { t.place(0, 0); e.place(width - e.width, height - e.height) }
    }
}
