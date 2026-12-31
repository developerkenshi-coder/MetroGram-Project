package com.metrowin.metrogram.call

import com.metrowin.metrogram.ui.classic
import com.metrowin.metrogram.ui.controlShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.view.View
import com.metrowin.metrogram.telegram.RiskCard
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.clickable
import android.view.ViewGroup
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TgAvatar
import com.metrowin.metrogram.ui.LocalReduceMotion
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MarkIcon
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.MetroTextField
import com.metrowin.metrogram.ui.metroPress
import com.metrowin.metrogram.ui.onAccent
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi

/** What the buttons of the call screen do. */
class CallActions(
    val answer: () -> Unit, val hangUp: () -> Unit, val mic: () -> Unit, val camera: () -> Unit, val flip: () -> Unit, val route: () -> Unit,
    val rate: (Int, List<TdApi.CallProblem>, String) -> Unit, val close: () -> Unit,
    val routes: () -> List<AudioRoute> = { emptyList() }, val pick: (AudioRoute) -> Unit = {},
    val show: () -> Unit = {}, val hideIp: () -> Unit = {}, val screen: () -> Unit = {}, val note: (String) -> Unit = {}, val noteAfter: (String) -> Unit = {}, val message: (String) -> Unit = {},
    /** Offered when the other side was busy. */
    val retry: () -> Unit = {},
)

private fun routeName(route: AudioRoute) = when (route) {
    AudioRoute.Earpiece -> R.string.tg_call_earpiece
    AudioRoute.Speaker -> R.string.tg_call_speaker
    AudioRoute.Bluetooth -> R.string.tg_call_bluetooth
    AudioRoute.Wired -> R.string.tg_call_headphones
}

/** The clock of a talk: m:ss, or h:mm:ss past one hour. */
fun talkTime(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun statusText(call: CallUi, now: Long): String = when (call.phase) {
    CallPhase.Requesting -> stringResource(R.string.tg_call_requesting)
    CallPhase.Waiting -> stringResource(R.string.tg_call_waiting)
    CallPhase.Ringing -> stringResource(R.string.tg_call_ringing)
    CallPhase.Incoming -> stringResource(if (call.video) R.string.tg_call_incoming_video else R.string.tg_call_incoming)
    CallPhase.Connecting -> stringResource(R.string.tg_call_connecting)
    CallPhase.Active -> talkTime((now - call.since) / 1000)
    CallPhase.Reconnecting -> stringResource(R.string.tg_call_reconnecting)
    CallPhase.Ending -> stringResource(R.string.tg_call_ending)
    CallPhase.Ended -> stringResource(
        when (call.end) {
            CallEnd.Declined -> R.string.tg_call_end_declined
            CallEnd.Missed -> R.string.tg_call_end_missed
            CallEnd.Disconnected -> R.string.tg_call_end_lost
            CallEnd.Failed -> R.string.tg_call_end_failed
            CallEnd.Privacy -> R.string.tg_call_end_privacy
            CallEnd.Unavailable -> R.string.tg_call_end_unavailable
            CallEnd.Busy -> R.string.tg_call_end_busy
            CallEnd.Outdated -> R.string.tg_call_end_outdated
            else -> R.string.tg_call_end
        },
    )
}

/** A round button of the call: the ring of the application bar, filled when [on]. */
@Composable
internal fun RoundButton(mark: Mark, label: String, tag: String, on: Boolean? = null, fill: Color? = null, onClick: () -> Unit) {
    val colors = LocalMetroColors.current
    val back = fill ?: if (on == true) LocalAccent.current else Color.Transparent
    val ink = if (fill != null) Color.White else if (on == true) onAccent() else colors.foreground
    Column(
        Modifier.widthIn(min = 76.dp).metroPress(onClick = onClick).testTag(tag).semantics(mergeDescendants = true) {
            contentDescription = label
            role = Role.Button
            if (on != null) selected = on
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val shape = controlShape(radius = 32.dp)
        Box(Modifier.size(72.dp, 64.dp).background(back, shape).border(2.25.dp, fill ?: colors.foreground.copy(alpha = if (classic) 1f else 0.2f), shape), contentAlignment = Alignment.Center) {
            MarkIcon(mark, 28.dp, color = ink)
        }
        MetroText(label, size = 12.sp, weight = FontWeight.Light, color = colors.subtle, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.width(76.dp).padding(top = 4.dp))
    }
}

/**
 * The page of a call. [views] makes the two video surfaces (the other side and this phone); [hidden] is the lock of the app being closed: no name and no
 * picture of the person are shown then. [now] is the clock of [CallController]; [captions] is what the other side is saying, when captions are on.
 */
@Composable
fun CallScreen(call: CallUi, hidden: Boolean, route: AudioRoute, now: () -> Long, views: Pair<View, View>?, actions: CallActions, captions: String = "", small: Boolean = false,
    /** Big buttons and nothing else. */
    simple: Boolean = false,
    /** The things to do in a running call, opened by its own button; null where there is no account behind (tests). */
    tools: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
    var time by remember { mutableLongStateOf(now()) }
    LaunchedEffect(call.phase) { while (call.phase == CallPhase.Active) { time = now(); delay(500) } }
    val name = if (hidden) stringResource(R.string.tg_call_hidden) else call.person?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.tg_call_someone)
    val live = call.phase != CallPhase.Ended
    /** A touch on the video of the other side takes everything else away, and brings it back. */
    var bare by remember { mutableStateOf(false) }
    var swapped by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    var outputs by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf<Boolean?>(null) }
    var more by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(LocalMetroColors.current.background)) {
        val showRemote = views != null && call.remoteVideo && live
        val showLocal = views != null && call.camera && live
        val flipped = swapped && showRemote && showLocal
        if (showRemote) Video(if (flipped) views!!.second else views!!.first, over = false, Modifier.fillMaxSize().testTag("call:remote").clickable { bare = !bare })
        // In the small window of picture-in-picture there is only the video, or the face.
        if (small) {
            if (!showRemote && !hidden) Box(Modifier.align(Alignment.Center)) { TgAvatar(name, 72.dp, face = call.person?.face) }
            return@Box
        }
        val full = !bare || !showRemote
        // The tiny preview of the photo, stretched, is already soft: the colours of the person behind the call.
        val soft = remember(call.person?.face) { call.person?.face?.mini?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull()?.asImageBitmap() } }
        if (!showRemote && soft != null) androidx.compose.foundation.Image(soft, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop, alpha = 0.3f)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (full) {
                MetroText(name, size = 40.sp, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.testTag("call:name"))
                MetroText(
                    statusText(call, time), size = 18.sp, weight = FontWeight.Normal, color = LocalAccent.current, textAlign = TextAlign.Center,
                    // Spoken when it changes, but not every second of the clock.
                    modifier = Modifier.testTag("call:status").semantics { if (call.phase != CallPhase.Active) liveRegion = LiveRegionMode.Polite },
                )
                if (call.bars >= 0 && call.phase == CallPhase.Active) Signal(call.bars)
                if (live && tools != null) TalkNotice(call)
                if (call.phase == CallPhase.Active) {
                    if (call.remoteMuted) Notice(stringResource(R.string.tg_call_they_muted, name), "call:muted")
                    if (call.video && !call.remoteVideo) Notice(stringResource(R.string.tg_call_they_nocam, name), "call:nocam")
                    if (call.remoteLowBattery) Notice(stringResource(R.string.tg_call_they_battery, name), "call:battery")
                }
                if (call.emojis.isNotEmpty() && live) {
                    MetroText(call.emojis.joinToString(" "), size = 32.sp, modifier = Modifier.padding(top = 16.dp).testTag("call:emojis"))
                    MetroText(stringResource(R.string.tg_call_emoji_note, name), size = 12.sp, weight = FontWeight.Normal, color = LocalMetroColors.current.subtle, textAlign = TextAlign.Center)
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (!live && call.outgoing && call.end == CallEnd.Busy) MetroButton(stringResource(R.string.tg_call_retry), Modifier.testTag("call:retry"), ButtonRole.Primary, onClick = actions.retry)
                if (!live && call.rate) Rating(actions)
                else if (full && live && !hidden) {
                    if (!showRemote) Ringing(call.phase == CallPhase.Incoming) { TgAvatar(name, 140.dp, face = call.person?.face) }
                    if (call.info.reason.isNotBlank()) Notice(stringResource(R.string.tg_call_reason_is, call.info.reason), "call:reason")
                    if (call.info.secret.isNotBlank()) Notice(stringResource(R.string.tg_call_secret_ask, call.info.secret), "call:secret")
                    call.info.risk?.takeIf { call.phase != CallPhase.Active }?.let { RiskCard(it) }
                }
            }
            if (full && call.phase in listOf(CallPhase.Requesting, CallPhase.Waiting, CallPhase.Ringing, CallPhase.Incoming))
                MetroButton(stringResource(R.string.tg_call_hide_ip), Modifier.testTag("call:hideip"), if (call.relayOnly) ButtonRole.Primary else ButtonRole.Normal, onClick = actions.hideIp)
            if (captions.isNotBlank() && live) MetroText(
                captions, size = 18.sp, weight = FontWeight.Normal, maxLines = 4, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().background(LocalMetroColors.current.background.copy(alpha = 0.7f)).padding(8.dp).testTag("call:captions"),
            )
            if (showLocal) Box(
                Modifier.align(Alignment.End).offset { IntOffset(drag.x.toInt(), drag.y.toInt()) }.size(110.dp, 160.dp)
                    .pointerInput(Unit) { detectDragGestures { change, by -> change.consume(); drag += by } }
                    .clickable { swapped = !swapped },
            ) {
                // The small picture is drawn over the big one, not under it.
                Video(if (flipped) views!!.first else views!!.second, over = true, Modifier.fillMaxSize().testTag("call:local"))
            }
            if (showLocal && !call.sharing) MetroButton(stringResource(R.string.tg_call_show_me), Modifier.testTag("call:show"), ButtonRole.Primary, onClick = actions.show)
            Box(Modifier.height(16.dp))
            if (!full) Unit
            else if (more && live && tools != null) Column(Modifier.weight(3f, fill = false).verticalScroll(rememberScrollState())) { tools { more = false } }
            else if (simple && live) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                @Composable fun Big(text: Int, tag: String, role: ButtonRole = ButtonRole.Normal, act: () -> Unit) =
                    MetroButton(stringResource(text), Modifier.fillMaxWidth().height(88.dp).testTag(tag), role, onClick = act)
                if (call.phase == CallPhase.Incoming) Big(R.string.tg_call_answer, "call:answer", ButtonRole.Primary, actions.answer)
                else Big(if (route == AudioRoute.Speaker) R.string.tg_call_earpiece else R.string.tg_call_speaker, "call:route", act = actions.route)
                Big(if (call.phase == CallPhase.Incoming) R.string.tg_call_decline else R.string.tg_call_hang_up, "call:hangup", ButtonRole.Danger, actions.hangUp)
            }
            else if (outputs && live) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.routes().forEach { r ->
                    MetroButton(stringResource(routeName(r)), Modifier.fillMaxWidth().testTag("call:output:${r.name}"), if (r == route) ButtonRole.Primary else ButtonRole.Normal) { actions.pick(r); outputs = false }
                }
            } else if (writing != null && live) {
                if (writing == false) listOf(R.string.tg_call_quick_later, R.string.tg_call_quick_busy, R.string.tg_call_quick_text).forEach { q ->
                    val text = stringResource(q)
                    MetroButton(text, Modifier.fillMaxWidth().testTag("call:quick")) { actions.message(text); writing = null }
                }
                var also by remember { mutableStateOf(false) }
                if (writing == true) com.metrowin.metrogram.ui.MetroButton(stringResource(R.string.tg_cp_note_after), Modifier.testTag("call:note:after"), if (also) ButtonRole.Primary else ButtonRole.Normal) { also = !also }
                Writing(if (writing == true) R.string.tg_call_note_hint else R.string.tg_call_reply_hint, if (writing == true) R.string.tg_call_note_save else R.string.tg_call_send, { writing = null }) { text ->
                    if (writing == true) { actions.note(text); if (also) actions.noteAfter(text) } else actions.message(text)
                    writing = null
                }
            } else when (call.phase) {
                CallPhase.Incoming -> Buttons {
                    RoundButton(Mark.HangUp, stringResource(R.string.tg_call_decline), "call:decline", fill = Danger, onClick = actions.hangUp)
                    RoundButton(Mark.Text, stringResource(R.string.tg_call_reply), "call:reply") { writing = false }
                    RoundButton(if (call.video) Mark.Video else Mark.Phone, stringResource(R.string.tg_call_answer), "call:answer", fill = Color(0xFF339933), onClick = actions.answer)
                }
                CallPhase.Ended -> if (!call.rate) MetroButton(stringResource(R.string.tg_call_close), Modifier.testTag("call:close"), onClick = actions.close)
                else -> {
                    Buttons {
                        RoundButton(Mark.Text, stringResource(R.string.tg_call_note), "call:note") { writing = true }
                        if (tools != null) RoundButton(Mark.Add, stringResource(R.string.tg_call_tools), "call:tools") { more = true }
                        if (call.camera && !call.screen) RoundButton(Mark.Flip, stringResource(R.string.tg_call_flip), "call:flip", onClick = actions.flip)
                        if (call.phase == CallPhase.Active) RoundButton(Mark.Screen, stringResource(R.string.tg_call_screen), "call:screen", on = call.screen, onClick = if (call.screen) actions.camera else actions.screen)
                    }
                    Box(Modifier.height(12.dp))
                    Buttons {
                        RoundButton(Mark.Mic, stringResource(R.string.tg_call_mute), "call:mic", on = call.micMuted, onClick = actions.mic)
                        RoundButton(
                            if (route == AudioRoute.Speaker) Mark.Speaker else Mark.Phone, stringResource(routeName(route)),
                            "call:route", on = route != AudioRoute.Earpiece,
                        ) { if (actions.routes().size > 2) outputs = true else actions.route() }
                        RoundButton(Mark.Video, stringResource(R.string.tg_call_camera), "call:camera", on = call.camera && !call.screen, onClick = actions.camera)
                        RoundButton(Mark.HangUp, stringResource(R.string.tg_call_hang_up), "call:hangup", fill = Danger, onClick = actions.hangUp)
                    }
                }
            }
        }
    }
}

/** Waves going out of the face while a call rings in; still when the person asked for less motion. */
@Composable
private fun Ringing(on: Boolean, content: @Composable () -> Unit) {
    if (!on || LocalReduceMotion.current) return content()
    val t by rememberInfiniteTransition(label = "ring").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "ring")
    val accent = LocalAccent.current
    Box(Modifier.padding(36.dp).drawBehind {
        repeat(3) { i ->
            val p = (t + i / 3f) % 1f
            drawCircle(accent.copy(alpha = 1f - p), size.minDimension / 2 * (1f + 0.5f * p), style = Stroke(3.dp.toPx()))
        }
    }.testTag("call:ringing")) { content() }
}

@Composable
private fun Buttons(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.Top, content)

@Composable
private fun Notice(text: String, tag: String) =
    MetroText(text, size = 16.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).testTag(tag))

/** The strength of the connection of this phone, and a word when it is poor. */
@Composable
private fun Signal(bars: Int) {
    val label = stringResource(R.string.tg_call_signal, bars.coerceIn(0, 4))
    MetroText("▮".repeat(bars.coerceIn(0, 4)) + "▯".repeat(4 - bars.coerceIn(0, 4)), size = 14.sp, color = if (bars <= 1) Danger else LocalMetroColors.current.subtle, modifier = Modifier.testTag("call:signal").semantics { contentDescription = label })
    if (bars <= 1) Notice(stringResource(R.string.tg_call_weak), "call:weak")
}

/** A surface of video, moved from wherever it was before (the two swap places). */
@Composable
private fun Video(view: View, over: Boolean, modifier: Modifier) = key(view, over) {
    AndroidView({ view.also { (it.parent as? ViewGroup)?.removeView(it); (it as? SurfaceView)?.setZOrderMediaOverlay(over) } }, modifier)
}

@Composable
private fun Writing(hint: Int, done: Int, close: () -> Unit, send: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    MetroTextField(text, { text = it.take(500) }, stringResource(hint), Modifier.testTag("call:text"), capital = KeyboardCapitalization.Sentences)
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroButton(stringResource(R.string.tg_call_close), Modifier.testTag("call:text:close"), onClick = close)
        MetroButton(stringResource(done), Modifier.testTag("call:text:send"), ButtonRole.Primary) { if (text.isNotBlank()) send(text.trim()) else close() }
    }
}

/** The question the server asks after some calls: stars, and what went wrong for a poor one. */
@Composable
private fun Rating(actions: CallActions) {
    var stars by remember { mutableIntStateOf(0) }
    val problems = remember { mutableStateListOf<Int>() }
    var comment by remember { mutableStateOf("") }
    val kinds: List<Pair<Int, () -> TdApi.CallProblem>> = listOf(
        R.string.tg_call_pr_echo to { TdApi.CallProblemEcho() }, R.string.tg_call_pr_noise to { TdApi.CallProblemNoise() },
        R.string.tg_call_pr_cuts to { TdApi.CallProblemInterruptions() }, R.string.tg_call_pr_distorted to { TdApi.CallProblemDistortedSpeech() },
        R.string.tg_call_pr_nothear to { TdApi.CallProblemSilentLocal() }, R.string.tg_call_pr_nothearme to { TdApi.CallProblemSilentRemote() },
        R.string.tg_call_pr_dropped to { TdApi.CallProblemDropped() }, R.string.tg_call_pr_video to { TdApi.CallProblemDistortedVideo() },
    )
    MetroText(stringResource(R.string.tg_call_rate), size = 18.sp, weight = FontWeight.Normal, textAlign = TextAlign.Center)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (1..5).forEach { n ->
            val label = stringResource(R.string.tg_call_stars, n)
            MetroText(
                if (n <= stars) "★" else "☆", size = 40.sp, color = LocalAccent.current,
                modifier = Modifier.metroPress(onClick = { stars = n }).padding(4.dp).testTag("call:star:$n").semantics { contentDescription = label; selected = n == stars },
            )
        }
    }
    if (stars in 1..4) {
        kinds.forEachIndexed { i, (label, _) ->
            val on = i in problems
            MetroButton((if (on) "✓ " else "") + stringResource(label), Modifier.fillMaxWidth().padding(vertical = 2.dp).semantics { selected = on }, if (on) ButtonRole.Primary else ButtonRole.Normal) {
                if (on) problems.remove(i) else problems.add(i)
            }
        }
        MetroTextField(comment, { comment = it.take(500) }, stringResource(R.string.tg_call_comment), capital = KeyboardCapitalization.Sentences)
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MetroButton(stringResource(R.string.tg_call_skip), Modifier.testTag("call:rate:skip"), onClick = actions.close)
        if (stars > 0) MetroButton(stringResource(R.string.tg_call_send), Modifier.testTag("call:rate:send"), ButtonRole.Primary) {
            actions.rate(stars, problems.sorted().map { kinds[it].second() }, comment)
        }
    }
}
