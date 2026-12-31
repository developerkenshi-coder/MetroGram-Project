package com.metrowin.metrogram.call

import com.metrowin.metrogram.ui.panel
import com.metrowin.metrogram.ui.controlShape
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.TgAvatar
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.Danger
import com.metrowin.metrogram.ui.DialogFrame
import com.metrowin.metrogram.ui.LocalAccent
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.Mark
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText
import com.metrowin.metrogram.ui.PageTitle
import com.metrowin.metrogram.ui.metroPress
import org.drinkless.tdlib.TdApi

/** What the buttons of the group call screen do. */
class GroupActions(
    val mic: () -> Unit, val camera: () -> Unit, val flip: () -> Unit, val screen: () -> Unit, val route: () -> Unit,
    val leave: () -> Unit, val endForAll: () -> Unit, val startNow: () -> Unit, val close: () -> Unit,
    val invite: (Boolean) -> Unit, val pin: (String) -> Unit, val muteOther: (TdApi.GroupCallParticipant, Boolean) -> Unit,
    val lowerHand: (TdApi.GroupCallParticipant) -> Unit, val volume: (TdApi.GroupCallParticipant, Int) -> Unit,
    /** A surface for a video, and where it is drawn (null: the surface goes). */
    val makeView: () -> View?, val releaseView: (View) -> Unit, val showView: (String, View?) -> Unit,
)

/** How many videos are drawn at once; the others are reached by pinning their person. */
private const val SHOWN = 6

@Composable
private fun statusText(ui: GroupUi): String = when {
    ui.phase == GroupPhase.Ended -> stringResource(
        when (ui.end) {
            GroupEnd.Ended -> R.string.tg_gc_end_ended
            GroupEnd.Failed -> R.string.tg_gc_end_failed
            GroupEnd.Unsupported -> R.string.tg_gc_end_unsupported
            else -> R.string.tg_gc_end_left
        },
    )
    ui.call.scheduledStartDate != 0 -> stringResource(R.string.tg_gc_scheduled_for, dateTime(ui.call.scheduledStartDate))
    ui.phase == GroupPhase.Joining -> stringResource(R.string.tg_gc_joining)
    ui.phase == GroupPhase.Reconnecting -> stringResource(R.string.tg_gc_reconnecting)
    else -> stringResource(R.string.tg_gc_people, maxOf(ui.call.participantCount, ui.people.size))
}

fun dateTime(seconds: Int): String = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(seconds * 1000L))

/** The page of a group call: title, videos, the people, the buttons. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupCallScreen(ui: GroupUi, names: Map<Long, CallPerson>, route: AudioRoute, actions: GroupActions) {
    var chosen by remember { mutableStateOf<Long?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var inviting by remember { mutableStateOf(false) }
    val colors = LocalMetroColors.current
    val live = ui.phase != GroupPhase.Ended
    val scheduled = live && ui.call.scheduledStartDate != 0
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
            PageTitle(ui.call.title.ifBlank { stringResource(R.string.tg_gc_chat) }, Modifier.testTag("gc:title"))
            MetroText(
                statusText(ui), size = 16.sp, weight = FontWeight.Normal, color = LocalAccent.current,
                modifier = Modifier.testTag("gc:status").semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (!live) {
                MetroButton(stringResource(R.string.tg_call_close), Modifier.padding(top = 16.dp).testTag("gc:close"), onClick = actions.close)
                return@Column
            }
            if (scheduled) {
                if (ui.call.canBeManaged) MetroButton(stringResource(R.string.tg_gc_start_now), Modifier.fillMaxWidth().padding(top = 16.dp).testTag("gc:startnow"), ButtonRole.Primary, onClick = actions.startNow)
                MetroButton(stringResource(R.string.tg_call_close), Modifier.fillMaxWidth().padding(top = 8.dp).testTag("gc:close"), onClick = actions.leave)
                return@Column
            }
            Videos(ui, names, actions)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp).testTag("gc:people")) {
                items(ui.people, key = { it.participantId.key }) { p ->
                    Person(ui, p, names[p.participantId.key]) { if (!p.isCurrentUser) chosen = p.participantId.key }
                }
            }
            if (ui.silenced) MetroText(stringResource(R.string.tg_gc_muted_admin), size = 14.sp, weight = FontWeight.Normal, color = colors.subtle, modifier = Modifier.testTag("gc:silenced"))
            // Every button stays on the screen, the one to leave included: they wrap on a second line.
            FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.silenced) {
                    val up = ui.me?.isHandRaised == true
                    RoundButton(Mark.Mic, stringResource(if (up) R.string.tg_gc_hand_down else R.string.tg_gc_hand), "gc:hand", on = up, onClick = actions.mic)
                } else RoundButton(Mark.Mic, stringResource(if (ui.muted) R.string.tg_gc_mic_on else R.string.tg_gc_mic_off), "gc:mic", on = !ui.muted, onClick = actions.mic)
                if (ui.call.canEnableVideo || ui.camera) RoundButton(Mark.Video, stringResource(R.string.tg_call_camera), "gc:camera", on = ui.camera, onClick = actions.camera)
                if (ui.camera) RoundButton(Mark.Flip, stringResource(R.string.tg_call_flip), "gc:flip", onClick = actions.flip)
                if (ui.call.canEnableVideo || ui.screen) RoundButton(Mark.Screen, stringResource(if (ui.screen) R.string.tg_gc_screen_off else R.string.tg_gc_screen_on), "gc:screen", on = ui.screen, onClick = actions.screen)
                RoundButton(
                    Mark.Speaker,
                    stringResource(
                        when (route) {
                            AudioRoute.Earpiece -> R.string.tg_call_earpiece
                            AudioRoute.Speaker -> R.string.tg_call_speaker
                            AudioRoute.Bluetooth -> R.string.tg_call_bluetooth
                            AudioRoute.Wired -> R.string.tg_call_headphones
                        },
                    ),
                    "gc:route", onClick = actions.route,
                )
                RoundButton(Mark.Add, stringResource(R.string.tg_gc_invite), "gc:invite") { inviting = true }
                RoundButton(Mark.HangUp, stringResource(R.string.tg_gc_leave), "gc:leave", fill = Danger) { if (ui.call.canBeManaged) leaving = true else actions.leave() }
            }
        }
        if (leaving) DialogFrame({ leaving = false }, title = stringResource(R.string.tg_gc_leave)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.tg_gc_leave), Modifier.fillMaxWidth().testTag("gc:leave:me")) { leaving = false; actions.leave() }
                MetroButton(stringResource(R.string.tg_gc_end_all), Modifier.fillMaxWidth().testTag("gc:leave:all"), ButtonRole.Danger) { leaving = false; actions.endForAll() }
            }
        }
        if (inviting) DialogFrame({ inviting = false }, title = stringResource(R.string.tg_gc_invite)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetroButton(stringResource(R.string.tg_gc_invite), Modifier.fillMaxWidth().testTag("gc:invite:listen")) { inviting = false; actions.invite(false) }
                if (ui.call.canBeManaged) MetroButton(stringResource(R.string.tg_gc_invite_speak), Modifier.fillMaxWidth().testTag("gc:invite:speak")) { inviting = false; actions.invite(true) }
            }
        }
        ui.people.firstOrNull { it.participantId.key == chosen }?.let { p ->
            PersonDialog(ui, p, names[chosen]?.name.orEmpty(), actions) { chosen = null }
        }
    }
}

@Composable
private fun Videos(ui: GroupUi, names: Map<Long, CallPerson>, actions: GroupActions) {
    val all = tiles(ui).take(SHOWN)
    if (all.isEmpty()) return
    // A pinned video, or the only one, takes the whole width; the others sit two by two under it.
    val big = all.first().takeIf { it.key == ui.pinned || all.size == 1 }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("gc:videos"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        big?.let { Tile(it, names, ui, actions, Modifier.fillMaxWidth().aspectRatio(if (all.size == 1) 1.2f else 1.6f)) }
        all.filter { it != big }.chunked(if (big == null) 2 else 4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { Tile(it, names, ui, actions, Modifier.weight(1f).aspectRatio(if (big == null) 1.2f else 0.8f)) }
                repeat((if (big == null) 2 else 4) - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tile(tile: GroupTile, names: Map<Long, CallPerson>, ui: GroupUi, actions: GroupActions, modifier: Modifier) = key(tile.key) {
    val name = if (tile.mine) stringResource(R.string.tg_gc_you) else names[tile.person]?.name.orEmpty()
    val view = remember { actions.makeView() }
    if (view != null) DisposableEffect(view) {
        actions.showView(tile.key, view)
        onDispose { actions.showView(tile.key, null); actions.releaseView(view) }
    }
    val speaking = tile.person in ui.speaking
    Box(modifier.panel(controlShape(radius = 24.dp)).border(if (speaking) 3.dp else 1.dp, if (speaking) LocalAccent.current else LocalMetroColors.current.surface, controlShape(radius = 24.dp)).metroPress(onClick = { actions.pin(tile.key) }).testTag("gc:tile:${tile.key}")) {
        if (view != null && !tile.paused) AndroidView({ view.also { (it.parent as? ViewGroup)?.removeView(it); (it as? SurfaceView)?.setZOrderMediaOverlay(false) } }, Modifier.fillMaxSize())
        else MetroText(stringResource(R.string.tg_gc_paused), Modifier.align(Alignment.Center), size = 13.sp, weight = FontWeight.Normal)
        MetroText(
            if (tile.screen) "$name · " + stringResource(R.string.tg_call_screen) else name, size = 12.sp, weight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
            modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun about(ui: GroupUi, p: TdApi.GroupCallParticipant): String {
    val speaking = ui.isSpeaking(p)
    val muted = if (p.isCurrentUser) ui.muted else p.isMutedForAllUsers || p.isMutedForCurrentUser
    val words = stringResource(
        when {
            p.isHandRaised -> R.string.tg_gc_wants
            speaking -> R.string.tg_gc_speaking
            muted -> R.string.tg_gc_muted
            else -> R.string.tg_gc_listening
        },
    )
    return if (p.isCurrentUser) stringResource(R.string.tg_gc_you) + " · " + words else words
}

@Composable
private fun Person(ui: GroupUi, p: TdApi.GroupCallParticipant, who: CallPerson?, onClick: () -> Unit) {
    val speaking = ui.isSpeaking(p)
    Row(Modifier.fillMaxWidth().metroPress(onClick = onClick).padding(vertical = 6.dp).testTag("gc:person:${p.participantId.key}").semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).border(3.dp, if (speaking) LocalAccent.current else Color.Transparent, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
            TgAvatar(who?.name.orEmpty(), 42.dp, face = who?.face)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            MetroText(who?.name.orEmpty(), size = 17.sp, weight = FontWeight.SemiBold, maxLines = 1)
            MetroText(about(ui, p), size = 13.sp, weight = FontWeight.Normal, color = if (speaking || p.isHandRaised) LocalAccent.current else LocalMetroColors.current.subtle, maxLines = 1)
        }
    }
}

@Composable
private fun PersonDialog(ui: GroupUi, p: TdApi.GroupCallParticipant, name: String, actions: GroupActions, close: () -> Unit) {
    DialogFrame(close, title = name) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val video = p.screenSharingVideoInfo ?: p.videoInfo
            video?.let { v -> MetroButton(stringResource(if (ui.pinned == v.endpointId) R.string.tg_gc_unpin else R.string.tg_gc_pin), Modifier.fillMaxWidth().testTag("gc:p:pin")) { actions.pin(v.endpointId); close() } }
            MetroText(stringResource(R.string.tg_gc_volume) + ": ${p.volumeLevel / 100}%", size = 14.sp, weight = FontWeight.Normal)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(2_500, 5_000, 10_000, 15_000, 20_000).forEach { level ->
                    MetroButton("${level / 100}", Modifier.weight(1f).testTag("gc:p:volume:${level / 100}"), if (p.volumeLevel == level) ButtonRole.Primary else ButtonRole.Normal) { actions.volume(p, level) }
                }
            }
            if (p.canBeUnmutedForAllUsers) MetroButton(stringResource(R.string.tg_gc_allow), Modifier.fillMaxWidth().testTag("gc:p:allow"), ButtonRole.Primary) { actions.muteOther(p, false); close() }
            if (p.canBeMutedForAllUsers) MetroButton(stringResource(R.string.tg_gc_mute_all), Modifier.fillMaxWidth().testTag("gc:p:muteall")) { actions.muteOther(p, true); close() }
            // An administrator has the buttons above; everyone else silences only their own ears.
            if (!p.canBeMutedForAllUsers && !p.canBeUnmutedForAllUsers) {
                if (p.canBeMutedForCurrentUser) MetroButton(stringResource(R.string.tg_gc_mute_me), Modifier.fillMaxWidth().testTag("gc:p:muteme")) { actions.muteOther(p, true); close() }
                if (p.canBeUnmutedForCurrentUser) MetroButton(stringResource(R.string.tg_gc_unmute_me), Modifier.fillMaxWidth().testTag("gc:p:unmuteme")) { actions.muteOther(p, false); close() }
            }
            if (ui.call.canBeManaged && p.isHandRaised) MetroButton(stringResource(R.string.tg_gc_hand_down), Modifier.fillMaxWidth().testTag("gc:p:handdown")) { actions.lowerHand(p); close() }
        }
    }
}
