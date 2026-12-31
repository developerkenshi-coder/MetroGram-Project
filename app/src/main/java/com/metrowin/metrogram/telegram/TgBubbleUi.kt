package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.uncovering
import com.metrowin.metrogram.ui.land
import com.metrowin.metrogram.ui.riseIn
import com.metrowin.metrogram.ui.rollOnChange
import com.metrowin.metrogram.ui.fadeOnChange
import com.metrowin.metrogram.ui.rememberDeparture
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.animateContentSize
import com.metrowin.metrogram.ui.drawnOnChange
import com.metrowin.metrogram.ui.stepWidth
import com.metrowin.metrogram.ui.classic
import com.metrowin.metrogram.ui.LocalReduceMotion
import androidx.compose.ui.graphics.RectangleShape
import com.metrowin.metrogram.ui.LocalStyle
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

/** The reading view of a chat: no bubbles. */
internal val LocalTgFlat = androidx.compose.runtime.staticCompositionLocalOf { false }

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
    // A theme of Telegram colours the bubbles itself; a chat with an accent of its own keeps that accent.
    val flat = LocalTgFlat.current
    val att = colors.att?.takeIf { TgLook.chatAccents[chat] == null && !flat }
    val fill = if (failed) Danger else if (flat) Color.Transparent else if (b.outgoing) att?.outBubble ?: accent else att?.inBubble ?: if (TgWp.softIn.on) androidx.compose.ui.graphics.lerp(colors.background, accent, 0.28f) else colors.surface
    // The reading view has no bubbles: the words stand on the page, those of this account in the accent.
    val ink = if (failed) Color.White else if (flat) (if (b.outgoing) accent else colors.foreground) else if (b.outgoing) att?.outText ?: onAccent() else att?.inText ?: colors.foreground
    val faint = if (failed) Color.White.copy(alpha = 0.85f) else if (flat) colors.subtle else if (b.outgoing) att?.outTime ?: onAccent().copy(alpha = 0.75f) else att?.inTime ?: if (TgWp.softIn.on) colors.foreground.copy(alpha = 0.75f) else colors.subtle
    val shape: Shape = BubbleShape(b.outgoing, TgLook.corners.radius, pointed && TgLook.tail, LocalStyle.current)
    // A message of one to three emoji is drawn large; the text size is the choice of the person.
    val emoji = if (TgLook.bigEmoji && b.media == null && b.parts.isEmpty() && b.reply == null) TgBigEmoji.onlyEmoji(b.text) else 0
    val textSize = TgBigEmoji.size(18f, TgLook.textScale, emoji, TgLook.bigEmoji)
    val tail = BubbleShape.room()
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
    val lifted = rememberDeparture()
    val pull = LocalTgSwipeReply.current?.takeIf { b.id > 0 }
    // A send that fails while the message is on screen shakes it; one already failed stays still.
    val wasFailed = remember(b.id) { failed }
    val shake = remember(b.id) { androidx.compose.animation.core.Animatable(0f) }
    val still = LocalReduceMotion.current
    if (failed && !wasFailed && !still) LaunchedEffect(b.id) { for (x in SHAKE) shake.animateTo(x, androidx.compose.animation.core.tween(50)) }
    // What happened in the chat (someone joined, a title changed) is not a message of anyone: a small pill in the middle.
    if (b.kind == TgKind.Service && b.text.isNotEmpty() && b.media == null && b.call == null && b.markup == null && b.reactions.isEmpty()) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            MetroText(
                b.text, Modifier.background(colors.surface.copy(alpha = 0.9f), if (classic) RectangleShape else RoundedCornerShape(50)).then(if (onLong != null) Modifier.metroPress(onClick = { onLong(b) }, onLongClick = { onLong(b) }) else Modifier).padding(horizontal = 14.dp, vertical = 5.dp).testTag("tg:bubble"),
                size = 13.sp, weight = FontWeight.SemiBold, color = colors.subtle, textAlign = TextAlign.Center,
            )
        }
        return
    }
    val under = TgWp.timeUnder.on
    val meta = listOfNotNull(b.signature, if (b.views > 0) pluralStringResource(R.plurals.tg_g_views, b.views, b.views) else null, if (b.edited) stringResource(R.string.tg_edited) else null, state)
    val tick = if (b.outgoing && b.send == TgSend.Sent) stringResource(R.string.tg_a11y_sent) else if (b.outgoing && b.send == TgSend.Read) stringResource(R.string.tg_a11y_read) else null
    val heard = tick?.let { (meta.dropLast(1) + time + it).joinToString(", ") }
    // The ticks are drawn (the font has none); their letters stay in the text for whoever reads or copies it.
    val line = meta.joinToString(" · ")
    val ticks = line.takeLastWhile { it == '✓' }
    val state_: @Composable (Modifier, Color) -> Unit = { at, faint ->
    BasicText(
        buildAnnotatedString {
            append(line.dropLast(ticks.length))
            if (ticks.isNotEmpty()) appendInlineContent("ticks", ticks)
        },
        at.then(if (b.send == TgSend.Sending) Modifier.spinningClock(faint) else Modifier).then(if (heard != null) Modifier.semantics { contentDescription = heard } else Modifier).testTag("tg:state"),
        style = TextStyle(color = faint, fontSize = 11.sp, fontWeight = FontWeight.Normal, fontFamily = MetroFont),
        inlineContent = mapOf("ticks" to InlineTextContent(Placeholder(1.4.em, 1.em, PlaceholderVerticalAlign.TextCenter)) { MarkIcon(if (ticks.length > 1) Mark.Checks else Mark.Check, 13.dp, Modifier.drawnOnChange(ticks.length), faint) }),
    )
    }
    Row(Modifier.fillMaxWidth().swipeRow(pull != null, false, { pull?.invoke(b) }, {}, leftMark = com.metrowin.metrogram.ui.Mark.Reply), horizontalArrangement = if (b.outgoing) Arrangement.End else Arrangement.Start) {
        Column(horizontalAlignment = if (b.outgoing) Alignment.End else Alignment.Start) {
        Column(
            Modifier.widthIn(max = width).then(if (still) Modifier else Modifier.animateContentSize()).fadeOnChange(b.text).then(if (TgWp.steps.on) Modifier.stepWidth(5, b.outgoing) else Modifier).then(if (failed) Modifier.graphicsLayer { translationX = shake.value.dp.toPx() } else Modifier).semantics { customActions = a11y?.invoke(b).orEmpty() }.then(lifted.mark).background(fill, shape).then(if (marked) Modifier.border(3.dp, if (b.outgoing) ink else accent, shape) else Modifier).testTag("tg:bubble")
                .then(
                    if (covered) Modifier.metroPress(onClick = { TgCover.show(chat, b.id) }, onLongClick = { onLong?.invoke(b) })
                    else if (onLong != null) Modifier.metroPress(onClick = { onLong(b) }, onLongClick = { if (TgLook.touchBuzz) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onRange?.invoke(b.id) ?: run { lifted.go("menu"); onLong(b) } }, onDoubleClick = onDouble?.let { d -> { hearts++; d(b) } }) else Modifier,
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
            if (marked) MarkIcon(Mark.Check, 14.dp, Modifier.testTag("tg:sel:mark"), ink)
            b.sender?.let { MetroText(it, size = 13.sp, weight = FontWeight.SemiBold, color = if (b.outgoing || failed) ink else readableOn(LocalTgGroup.current?.pref?.peer(b.senderId)?.color?.takeIf { it >= 0 }?.let { MetroAccents[it] } ?: nameColor(b.senderId) ?: MetroAccents[Math.floorMod(b.senderId.hashCode(), MetroAccents.size)], fill, if (att != null) 4.5f else 3f), maxLines = 1) }
            b.forwardedFrom?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.metrowin.metrogram.ui.MarkIcon(com.metrowin.metrogram.ui.Mark.Forward, 12.dp, Modifier.padding(end = 4.dp), faint)
                    TgAvatar(it, 24.dp, Modifier.padding(end = 4.dp), face = b.forwardFace)
                    MetroText(stringResource(R.string.tg_forwarded, it), (b.fromTarget?.let { t -> Modifier.metroPress(onClick = { onLink(t) }) } ?: Modifier).testTag("tg:forwarded"), size = 12.sp, weight = if (b.fromTarget != null) FontWeight.SemiBold else FontWeight.Normal, color = faint, maxLines = 1)
                }
            }
            b.reply?.let { r ->
                val jump = LocalTgJump.current?.takeIf { r.id > 0 }
                val from = rememberDeparture()
                Row(Modifier.padding(vertical = 3.dp).height(IntrinsicSize.Min).testTag("tg:quote").then(if (jump != null) from.mark.metroPress(onClick = { from.go("jump"); jump(r.id, b.id) }) else Modifier), verticalAlignment = Alignment.CenterVertically) {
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
                    val long = b.text.length > LONG_TEXT
                    val (shown, marks) = remember(b.text, b.spans, expanded) {
                        val (t, m) = if (foldable && !expanded) collapseQuotes(b.text, b.spans, QUOTE_KEEP) else b.text to b.spans
                        if (!expanded && t.length > LONG_TEXT) t.take(LONG_KEEP) + "…" to m.filter { it.start < LONG_KEEP }.map { it.copy(end = minOf(it.end, LONG_KEEP)) } else t to m
                    }
                    RichText(shown, marks, ink, faint, onWords, textSize, onLayout) { onLong?.invoke(b) }
                    if (long && !foldable) MetroText(
                        stringResource(if (expanded) R.string.tg_l11_less else R.string.tg_u_read_more), Modifier.metroPress(onClick = { expanded = !expanded }).padding(vertical = 4.dp).testTag("tg:readmore"),
                        size = 13.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1,
                    )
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
            if (b.effect != 0L) EffectMark(b.effect, b.date)
            if (b.reactions.isNotEmpty()) Row(Modifier.padding(top = 4.dp).testTag("tg:reactions"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                b.reactions.take(6).forEach { r ->
                    val pop = remember(r.emoji) { androidx.compose.animation.core.Animatable(1f) }
                    var seen by remember(r.emoji) { mutableStateOf(r.count) }
                    LaunchedEffect(r.count) { if (r.count > seen) { pop.snapTo(1.6f); pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f)) }; seen = r.count }
                    MetroText(
                        "${r.emoji} ${r.count}", Modifier.land("react:${b.id}:${r.emoji}").rollOnChange(r.count).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.semantics { selected = r.mine }.border(if (r.mine) 2.dp else 1.dp, if (r.mine) ink else faint).metroPress(enabled = !r.paid, onClick = { onReact(b, r) }).padding(horizontal = 8.dp, vertical = 3.dp).testTag("tg:reaction"),
                        size = 14.sp, weight = if (r.mine) FontWeight.SemiBold else FontWeight.Normal, color = ink, maxLines = 1,
                    )
                }
            }
            if (b.replies > 0) MetroText(
                pluralStringResource(if (b.views > 0) R.plurals.tg_g_comments else R.plurals.tg_g_replies, b.replies, b.replies), Modifier.padding(top = 4.dp).metroPress(onClick = { onThread(b) }).testTag("tg:replies"),
                size = 14.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1,
            )
            if (under) Unit
            else if (inline) TextWithTail({ report -> words(report) }) { state_(Modifier, faint) }
            else state_(if (b.outgoing) Modifier.align(Alignment.End) else Modifier, faint)
            if (under && inline) words {}
        }
        if (under) state_(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), colors.subtle)
        }
    }
}

/** Goes to the message a quote answers; null where there is no chat to move. */
internal val LocalTgJump = androidx.compose.runtime.staticCompositionLocalOf<((Long, Long) -> Unit)?> { null }

/** A small clock beside the time while a message is on its way: its hand goes round. */
@Composable
private fun Modifier.spinningClock(color: Color): Modifier {
    val turn = if (LocalReduceMotion.current) null else androidx.compose.animation.core.rememberInfiniteTransition(label = "sending")
        .animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "sending")
    return drawBehind {
        val r = 5.dp.toPx()
        val c = androidx.compose.ui.geometry.Offset(r, size.height / 2)
        drawCircle(color, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        val a = Math.toRadians((turn?.value ?: 0f) - 90.0)
        drawLine(color, c, androidx.compose.ui.geometry.Offset(c.x + (r * 0.7f * kotlin.math.cos(a)).toFloat(), c.y + (r * 0.7f * kotlin.math.sin(a)).toFloat()), 1.dp.toPx())
    }.padding(start = 14.dp)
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

private const val LONG_TEXT = 1500
private const val LONG_KEEP = 800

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
    // Custom emoji take the place of their plain ones, which keep their length so that the other marks stay where they are.
    val emoji = if (covered) emptyList() else spans.filter { it.style == TgStyle.Emoji }.sortedBy { it.start }
    val content = LocalTgContent.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val annotated = remember(text, spans, color, covered, found) {
        buildAnnotatedString {
            var done = 0
            emoji.forEachIndexed { i, s -> if (s.start >= done) { append(text, done, s.start); appendInlineContent("e$i", text.substring(s.start, s.end)); done = s.end } }
            append(text, done, text.length)
            var at = if (found.isBlank()) -1 else text.indexOf(found, ignoreCase = true)
            while (at >= 0) { addStyle(SpanStyle(background = mark.copy(alpha = 0.55f), fontWeight = FontWeight.SemiBold), at, at + found.length); at = text.indexOf(found, at + found.length, ignoreCase = true) }
            spans.forEach { s ->
                when (s.style) {
                    TgStyle.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
                    TgStyle.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                    TgStyle.Underline -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s.start, s.end)
                    TgStyle.Strike -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s.start, s.end)
                    TgStyle.Code, TgStyle.Pre -> {
                        addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = faint.copy(alpha = 0.25f)), s.start, s.end)
                        // A touch on code takes it to the clipboard.
                        if (!covered) addLink(LinkAnnotation.Clickable("code", null) {
                            val board = context.getSystemService(android.content.ClipboardManager::class.java)
                            board.setPrimaryClip(android.content.ClipData.newPlainText("code", text.substring(s.start, s.end)))
                            com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_u_code_copied)
                        }, s.start, s.end)
                    }
                    TgStyle.Quote -> addStyle(SpanStyle(fontStyle = FontStyle.Italic, background = faint.copy(alpha = 0.18f)), s.start, s.end)
                    TgStyle.Spoiler -> addStyle(if (covered) SpanStyle(color = Color.Transparent, background = faint.copy(alpha = 0.6f)) else SpanStyle(background = faint.copy(alpha = 0.35f)), s.start, s.end)
                    TgStyle.Emoji -> {}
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
    // One column: the hint of a spoiler goes under the words, not over them.
    androidx.compose.foundation.layout.Column {
    BasicText(
        annotated,
        Modifier.testTag("tg:text").uncovering(!covered, color).then(if (covered) Modifier.metroPress(onClick = { revealed = true }, onLongClick = onLong).clearAndSetSemantics { contentDescription = label } else Modifier),
        style = TextStyle(color = color, fontSize = size.sp, fontWeight = FontWeight.Normal, fontFamily = MetroFont),
        onTextLayout = onLayout,
        inlineContent = emoji.withIndex().associate { (i, s) ->
            "e$i" to InlineTextContent(Placeholder(1.25.em, 1.25.em, PlaceholderVerticalAlign.TextCenter)) { shown ->
                CustomEmoji((s.target as TgTarget.Emoji).id, shown, content, (size * 1.25f).dp)
            }
        },
    )
    if (covered) MetroText(stringResource(R.string.tg_u_reveal), Modifier.metroPress(onClick = { revealed = true }).testTag("tg:reveal"), size = 11.sp, weight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

/** One of the four main commands of a message: the icon with its name under it. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.ActTile(label: String, mark: Mark, tag: String, onClick: () -> Unit, danger: Boolean = false) {
    var pressed by remember { mutableStateOf(false) }
    val colors = LocalMetroColors.current
    val fill = if (pressed) LocalAccent.current else if (danger) com.metrowin.metrogram.ui.Danger else colors.surface
    val ink = if (pressed) onAccent() else if (danger) Color.White else colors.foreground
    Column(Modifier.weight(1f).testTag(tag).metroPress(onClick = onClick, onPressedChange = { pressed = it }).background(fill).padding(horizontal = 4.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MarkIcon(mark, 26.dp, Modifier, ink)
        MetroText(label.lowercase(), size = 13.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** A command of a message as a row of a Windows Phone menu: no outline, the icon in a column of its own. */
@Composable
private fun ActRow(text: String, modifier: Modifier = Modifier, danger: Boolean = false, mark: Mark? = null, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val ink = if (pressed) onAccent() else if (danger) com.metrowin.metrogram.ui.Danger else LocalMetroColors.current.foreground
    Row(modifier.fillMaxWidth().metroPress(onClick = onClick, onPressedChange = { pressed = it }).background(if (pressed) LocalAccent.current else Color.Transparent).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(20.dp)) { if (mark != null) MarkIcon(mark, 20.dp, Modifier, ink) }
        MetroText(text.lowercase(), size = 19.sp, weight = FontWeight.Normal, color = ink)
    }
}

/** What the commands of a message do that are not about replying or sending: translate, read in the reading mode, queue for offline reading, keep a GIF, end a live location. */
internal class RichActions(val translated: Boolean, val onTranslate: () -> Unit, val onRead: () -> Unit, val onOffline: () -> Unit, val onSaveGif: (Int) -> Unit, val onStopLive: () -> Unit, val onProfileMusic: (TgMedia.Audio) -> Unit = {})

@Composable
internal fun MessageActions(
    b: TgBubble, c: TgConv?, store: TgStore, onReply: () -> Unit, onQuote: () -> Unit, onPrivate: () -> Unit, onSelect: () -> Unit, onDevice: () -> Unit, onSave: () -> Unit, onCopy: () -> Unit, onForward: () -> Unit,
    onRetry: () -> Unit, onEdit: () -> Unit, onReplace: () -> Unit, onDelete: () -> Unit, onThread: () -> Unit, onCopyLink: () -> Unit, onOpenLink: () -> Unit, onLater: () -> Unit, onReport: () -> Unit, onDesk: () -> Unit = {}, rich: RichActions, tools: ToolActions, onClose: () -> Unit,
    extra: @Composable (@Composable (Int, String, () -> Unit) -> Unit) -> Unit = {},
) {
    val canReply = c?.canWrite == true
    val locked = c?.protectedContent == true
    val files = TgMediaTools(store)
    val reactions by produceState(emptyList<String>(), b.id) { value = if (b.send == TgSend.Sent || b.send == TgSend.Read) store.availableReactions(b.id) else emptyList() }
    val custom by produceState(emptyList<Long>(), b.id) { value = if (b.send == TgSend.Sent || b.send == TgSend.Read) store.customReactions(b.id) else emptyList() }
    // Whether Telegram lets this message be answered from another chat (a group message answered in private).
    val inPrivate by produceState(false, b.id) { value = c?.kind == TgChatKind.Group && !b.outgoing && b.senderId != 0L && b.id > 0 && store.properties(b.id)?.canBeRepliedInAnotherChat == true }
    // The link of a message: only where Telegram makes one (a group with a public name or a channel), never in a private chat.
    val canLink by produceState(false, b.id) { value = b.id > 0 && (b.send == TgSend.Sent || b.send == TgSend.Read) && store.properties(b.id)?.canGetLink == true }
    val seen by produceState(false, b.id) { value = b.outgoing && c?.kind == TgChatKind.Group && b.id > 0 && tools.canSeeViewers(b.id) }
    val cleaner = c != null && c.kind == TgChatKind.Group && c.rights.canDelete && !b.outgoing && b.senderId != 0L && b.id > 0 && (store.chatOf(c.chatId)?.type as? TdApi.ChatTypeSupergroup)?.isChannel == false
    DialogFrame(onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // The message these commands are for, set apart in the colour of its side; a screen reader has just read it, so it is not read again.
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = if (b.outgoing) Arrangement.End else Arrangement.Start) {
                val own = b.outgoing
                MetroText(lineOf(b.kind, b.text), Modifier.land("menu").widthIn(max = 280.dp).background(if (own) LocalAccent.current else LocalMetroColors.current.subtle.copy(alpha = 0.3f)).padding(horizontal = 12.dp, vertical = 8.dp), size = 16.sp, weight = FontWeight.Normal, color = if (own) onAccent() else LocalMetroColors.current.foreground, maxLines = 4)
            }
            if (b.outgoing && (b.send == TgSend.Sent || b.send == TgSend.Read)) MetroText(stringResource(R.string.tg_u_ticks), Modifier.testTag("tg:act:ticks"), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle)
            // When the other side read it (a private chat; Telegram keeps it only if both show it).
            val readAt by produceState(0, b.id) { value = if (b.outgoing && b.send == TgSend.Read && c?.kind == TgChatKind.Private) (store.callTd(TdApi.GetMessageReadDate(c.chatId, b.id)) as? TdApi.MessageReadDateRead)?.readDate ?: 0 else 0 }
            if (readAt > 0) MetroText(stringResource(R.string.tg_u_read_at, com.metrowin.metrogram.ui.whenText(readAt * 1000L)), Modifier.testTag("tg:act:readat"), size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
            if (reactions.isNotEmpty()) Row(Modifier.fillMaxWidth().testTag("tg:act:reactions"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                reactions.forEachIndexed { i, e ->
                    val mine = b.reactions.any { it.emoji == e && it.mine }
                    val from = rememberDeparture()
                    MetroText(
                        e, Modifier.weight(1f).riseIn(i * 35).then(from.mark).semantics { selected = mine }.border(2.25.dp, if (mine) LocalAccent.current else LocalMetroColors.current.foreground.copy(alpha = if (com.metrowin.metrogram.ui.classic) 1f else 0.2f), com.metrowin.metrogram.ui.controlShape(mine)).metroPress(onClick = { from.go("react:${b.id}:$e"); onClose(); store.react(b.id, e, mine) }, onLongClick = { onClose(); tools.onQuick(e) }).padding(vertical = 6.dp).testTag("tg:act:react"),
                        size = 20.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center,
                    )
                }
            }
            if (custom.isNotEmpty()) Row(Modifier.fillMaxWidth().testTag("tg:act:customreactions"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                custom.forEach { id ->
                    val mine = b.reactions.any { it.custom == id && it.mine }
                    Box(Modifier.weight(1f).border(2.25.dp, if (mine) LocalAccent.current else LocalMetroColors.current.foreground.copy(alpha = 0.2f), com.metrowin.metrogram.ui.controlShape(mine)).metroPress(onClick = { onClose(); store.react(b.id, "", mine, id) }).semantics { selected = mine }.padding(vertical = 6.dp).testTag("tg:act:customreact"), contentAlignment = Alignment.Center) {
                        CustomEmoji(id, "★", LocalTgContent.current, 26.dp)
                    }
                }
            }
            val sendable = b.send != TgSend.Sending
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (sendable && canReply) ActTile(stringResource(R.string.tg_reply), Mark.Reply, "tg:act:reply", onReply)
                // A chat with protected content lets nothing out: no copy, no forward (Telegram says so as well).
                if (sendable && b.text.isNotEmpty() && !locked) ActTile(stringResource(R.string.tg_copy), Mark.Copy, "tg:act:copy", onCopy)
                if (sendable && !locked) ActTile(stringResource(R.string.tg_forward), Mark.Forward, "tg:act:forward", onForward)
                if (sendable && b.id > 0) ActTile(stringResource(R.string.tg_c_select), Mark.BoxOn, "tg:act:select", onSelect)
                ActTile(stringResource(R.string.tg_delete), Mark.Trash, "tg:act:delete", onDelete, danger = true)
            }
            Column {
                if (b.send == TgSend.Failed) ActRow(stringResource(R.string.tg_retry), Modifier.testTag("tg:act:retry"), onClick = onRetry)
                if (sendable) {
                    if (canReply && b.text.isNotBlank() && b.id > 0) ActRow(stringResource(R.string.tg_c_quote_part), Modifier.testTag("tg:act:quote"), mark = Mark.Reply, onClick = onQuote)
                    if (b.replies > 0) ActRow(pluralStringResource(if (b.views > 0) R.plurals.tg_g_comments else R.plurals.tg_g_replies, b.replies, b.replies), Modifier.testTag("tg:act:thread"), onClick = onThread)
                    if (b.outgoing && b.kind == TgKind.Text && canReply) ActRow(stringResource(R.string.tg_edit), Modifier.testTag("tg:act:edit"), mark = Mark.Text, onClick = onEdit)
                    else if (b.outgoing && canReply && store.canReplace(b.id)) {
                        ActRow(stringResource(R.string.tg_m_edit_caption), Modifier.testTag("tg:act:edit"), mark = Mark.Text, onClick = onEdit)
                        ActRow(stringResource(R.string.tg_m_replace), Modifier.testTag("tg:act:replace"), onClick = onReplace)
                    }
                    if (c?.rights?.canPin == true && b.id > 0) {
                        // In a private chat the pin is for both or for this account only; in a group or a channel it is for everybody.
                        if (b.pinned) ActRow(stringResource(R.string.tg_g_unpin), Modifier.testTag("tg:act:pin"), mark = Mark.Pin) { onClose(); store.pin(b.id, false) }
                        else if (c.kind == TgChatKind.Private) {
                            ActRow(stringResource(R.string.tg_o_pin_both), Modifier.testTag("tg:act:pin"), mark = Mark.Pin) { onClose(); store.pin(b.id, true) }
                            ActRow(stringResource(R.string.tg_o_pin_me), Modifier.testTag("tg:act:pinme"), mark = Mark.Pin) { onClose(); store.pin(b.id, true, onlySelf = true) }
                        } else ActRow(stringResource(R.string.tg_o_pin_all), Modifier.testTag("tg:act:pin"), mark = Mark.Pin) { onClose(); store.pin(b.id, true) }
                    }
                    // The translation is made by Telegram: never for a secret chat, whose words must not leave the two phones.
                    if (b.text.isNotBlank() && b.id > 0 && c?.kind != TgChatKind.Secret) ActRow(stringResource(if (rich.translated) R.string.tg_r_tr_hide else R.string.tg_r_translate), Modifier.testTag("tg:act:translate"), mark = Mark.Text, onClick = rich.onTranslate)
                    (b.media as? TgMedia.Place)?.takeIf { it.live && it.expiresIn > 0 && b.outgoing && b.id > 0 }?.let { ActRow(stringResource(R.string.tg_r_live_stop), Modifier.testTag("tg:act:stoplive"), onClick = rich.onStopLive) }
                }
                var more by remember(b.id) { mutableStateOf(false) }
                MoreMessage(store, c?.chatId ?: 0, b, c?.kind == TgChatKind.Private)
                extra { label, tag, onClick -> ActRow(stringResource(label), Modifier.testTag("tg:act:$tag"), onClick = onClick) }
                if (!more) ActRow(stringResource(R.string.tg_act_more), Modifier.testTag("tg:act:more"), mark = Mark.Down) { more = true }
                else {
            if (b.send != TgSend.Sending) {
                if (inPrivate) ActRow(stringResource(R.string.tg_c_reply_private_btn), Modifier.testTag("tg:act:private"), onClick = onPrivate)
                // A chat with protected content lets nothing out: no copy, no forward (Telegram says so as well).
                if (!locked && b.id > 0 && hasFile(b.media)) ActRow(stringResource(R.string.tg_save_device), Modifier.testTag("tg:act:device"), mark = Mark.File, onClick = onDevice)
                if (!locked && c?.saved != true && b.id > 0) ActRow(stringResource(R.string.tg_c_save), Modifier.testTag("tg:act:save"), mark = Mark.Check, onClick = onSave)
                if (canLink) {
                    ActRow(stringResource(R.string.tg_o_link_copy), Modifier.testTag("tg:act:link"), onClick = onCopyLink)
                    ActRow(stringResource(R.string.tg_o_link_open), Modifier.testTag("tg:act:openlink"), onClick = onOpenLink)
                }
                if (b.reactions.isNotEmpty() && b.id > 0) ActRow(stringResource(R.string.tg_l11_who_reacted), Modifier.testTag("tg:act:reactors"), onClick = tools.onReactors)
                if (c?.kind == TgChatKind.Channel && b.id > 0 && b.views > 0 && (c.rights.role == TgRole.Admin || c.rights.role == TgRole.Owner)) ActRow(stringResource(R.string.tg_l25_forwards), Modifier.testTag("tg:act:forwards"), onClick = tools.onForwards)
                if (seen) ActRow(stringResource(R.string.tg_l11_who_saw), Modifier.testTag("tg:act:viewers"), onClick = tools.onViewers)
                if (canLink && (b.media is TgMedia.Clip || b.media is TgMedia.Audio || b.media is TgMedia.Voice)) ActRow(stringResource(R.string.tg_l11_link_at), Modifier.testTag("tg:act:linkat"), onClick = tools.onLinkAt)
                if (b.id > 0 && !b.outgoing && (b.media as? TgMedia.Voice)?.listened == false) ActRow(stringResource(R.string.tg_l15_heard), Modifier.testTag("tg:act:heard"), onClick = tools.onHeard)
                if (b.id > 0 && b.parts.size > 1 && files.pending(b).isNotEmpty()) ActRow(stringResource(R.string.tg_l15_album), Modifier.testTag("tg:act:album"), onClick = tools.onAlbum)
                if (!locked && b.media is TgMedia.Photo && files.fileOf(b.media)?.done == true) ActRow(stringResource(R.string.tg_l15_photo_copy), Modifier.testTag("tg:act:copyphoto"), onClick = tools.onCopyPhoto)
                if (b.id > 0 && files.local(b).isNotEmpty()) ActRow(stringResource(R.string.tg_l15_remove), Modifier.testTag("tg:act:removefile"), onClick = tools.onRemoveFile)
                if (b.id > 0) ActRow(stringResource(R.string.tg_o_later_add), Modifier.testTag("tg:act:later"), mark = Mark.Clock, onClick = onLater)
                if (b.id > 0 && c?.kind != TgChatKind.Secret && !locked) ActRow(stringResource(R.string.tg_x_pin), Modifier.testTag("tg:act:desk"), mark = Mark.Pin, onClick = onDesk)
                if (TgReading.isLong(b.text)) ActRow(stringResource(R.string.tg_r_read), Modifier.testTag("tg:act:read"), onClick = rich.onRead)
                if (c?.kind == TgChatKind.Channel && b.id > 0 && c.protectedContent.not()) ActRow(stringResource(R.string.tg_r_off_add), Modifier.testTag("tg:act:offline"), onClick = rich.onOffline)
                (b.media as? TgMedia.Audio)?.takeIf { !locked && b.id > 0 }?.let { a -> ActRow(stringResource(R.string.tg_d_music_add), Modifier.testTag("tg:act:music")) { rich.onProfileMusic(a) } }
                (b.media as? TgMedia.Clip)?.takeIf { it.kind == ClipKind.Animation && !locked && b.id > 0 }?.let { g -> ActRow(stringResource(R.string.tg_r_gif_keep), Modifier.testTag("tg:act:savegif")) { rich.onSaveGif(g.file.id) } }
                // A voice message that is down: put it in the queue, or play the ones not heard yet from here (the queue goes on with the screen off).
                (b.media as? TgMedia.Voice)?.takeIf { it.file.done }?.let { v ->
                    val voicePath = v.file.path ?: return@let
                    val context = LocalContext.current
                    ActRow(stringResource(R.string.tg_m_vq_add), Modifier.testTag("tg:act:vq:add")) {
                        onClose(); TgVoiceQueue.of(context).add(VqItem(v.file.id, voicePath, c?.chatId ?: 0, b.id, v.duration))
                    }
                    ActRow(stringResource(R.string.tg_m_vq_from), Modifier.testTag("tg:act:vq:from")) {
                        onClose()
                        val items = unheardFrom(c?.bubbles.orEmpty(), c?.chatId ?: 0, b.id)
                        if (items.isEmpty()) com.metrowin.metrogram.ui.MetroToast.show(context, R.string.tg_m_vq_none) else TgVoiceQueue.of(context).playFrom(items)
                    }
                }
            }
            if (!b.outgoing && b.id > 0 && c != null && store.chatOf(c.chatId)?.canBeReported == true) ActRow(stringResource(R.string.tg_a_report), Modifier.testTag("tg:act:report"), mark = Mark.Lock, onClick = onReport)
            if (cleaner) {
                ActRow(stringResource(R.string.tg_l11_spam), Modifier.testTag("tg:act:spam"), onClick = tools.onSpam)
                ActRow(stringResource(R.string.tg_l11_del_by, b.sender ?: ""), Modifier.testTag("tg:act:delby"), danger = true, onClick = tools.onDeleteBy)
            }
                }
            }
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

/** The way of the shake of a failed message, in dp. */
private val SHAKE = floatArrayOf(12f, -10f, 8f, -6f, 3f, 0f)
