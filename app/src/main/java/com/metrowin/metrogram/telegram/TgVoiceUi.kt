package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.controlShape
import com.metrowin.metrogram.ui.panel
import com.metrowin.metrogram.ui.metroPress
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import com.metrowin.metrogram.ui.LocalAccent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrowin.metrogram.R
import com.metrowin.metrogram.ui.ButtonRole
import com.metrowin.metrogram.ui.LocalMetroColors
import com.metrowin.metrogram.ui.MetroButton
import com.metrowin.metrogram.ui.MetroText

/** The id the player uses for a voice draft: no file of Telegram has a negative one. */
internal const val DRAFT_PLAY = -1

/**
 * A recording that goes on without the finger (slid up from the microphone): the time, then pause or go on, stop (the message becomes a draft to hear again and send) and cancel.
 * The microphone is never left on by itself: the bar stays until one of the buttons is used.
 */
@Composable
internal fun LockedRecordingBar(recorder: VoiceRecorder, onStop: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    var paused by remember { mutableStateOf(false) }
    // The count has a line of its own: beside three buttons it was squeezed to nothing on a narrow screen.
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("tg:rec:locked")) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ClosingLock()
        RecordingBar(false, Modifier.weight(1f), paused, hint = false, level = recorder::level, spoken = recorder::spokenMs)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        MetroButton(stringResource(if (paused) R.string.tg_m_rec_resume else R.string.tg_m_rec_pause), Modifier.testTag("tg:rec:pause")) {
            if (paused) recorder.resume() else recorder.pause()
            paused = !paused
        }
        MetroButton(stringResource(R.string.tg_m_stop), Modifier.testTag("tg:rec:stop"), ButtonRole.Primary, onClick = onStop)
        MetroButton(stringResource(android.R.string.cancel), Modifier.testTag("tg:rec:cancel"), onClick = onCancel)
    }
    }
}

/** A padlock whose shackle comes down as the recording is locked. */
@Composable
private fun ClosingLock() {
    val accent = LocalAccent.current
    val still = com.metrowin.metrogram.ui.LocalReduceMotion.current
    val shut = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { shut.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 200f)) }
    androidx.compose.foundation.Canvas(Modifier.size(20.dp, 26.dp)) {
        val line = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
        val w = size.width
        val lift = (1f - shut.value) * 6.dp.toPx()
        val top = 6.dp.toPx() - lift
        drawArc(accent, 180f, 180f, false, androidx.compose.ui.geometry.Offset(w * 0.2f, top), androidx.compose.ui.geometry.Size(w * 0.6f, w * 0.6f), style = line)
        drawLine(accent, androidx.compose.ui.geometry.Offset(w * 0.2f, top + w * 0.3f), androidx.compose.ui.geometry.Offset(w * 0.2f, size.height / 2), line.width)
        drawLine(accent, androidx.compose.ui.geometry.Offset(w * 0.8f, top + w * 0.3f), androidx.compose.ui.geometry.Offset(w * 0.8f, size.height / 2 - lift), line.width)
        drawRect(accent, androidx.compose.ui.geometry.Offset(0f, size.height / 2), androidx.compose.ui.geometry.Size(w, size.height / 2))
    }
}

/** The voice message waiting to be sent: its length, a button to hear it, send it, or throw it away. */
@Composable
internal fun VoiceDraftBar(draft: TgVoice, onSend: (Boolean) -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, canOnce: Boolean = false) {
    var once by androidx.compose.runtime.remember(draft.file) { androidx.compose.runtime.mutableStateOf(false) }
    val play by TgPlayer.state.collectAsState()
    val mine = play.fileId == DRAFT_PLAY
    PlayErrorNotice(DRAFT_PLAY, play, null)
    // The player is not left on a file that is about to go.
    DisposableEffect(draft.file) { onDispose { if (TgPlayer.state.value.fileId == DRAFT_PLAY) TgPlayer.stop() } }
    if (once) MetroText(stringResource(R.string.tg_u_once), Modifier.padding(horizontal = 16.dp).testTag("tg:draft:oncehint"), size = 13.sp, weight = FontWeight.SemiBold, color = LocalAccent.current)
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("tg:draft"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroButton(if (mine && play.playing) "❚❚" else "▶", Modifier.label(if (mine && play.playing) R.string.tg_pause else R.string.tg_play).testTag("tg:draft:play")) { TgPlayer.toggle(DRAFT_PLAY, draft.file.path) }
        MetroText(durationText(draft.seconds), Modifier.weight(1f).testTag("tg:draft:length"), size = 18.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.foreground)
        // Heard once: private chats only.
        if (canOnce) MetroButton("①", Modifier.label(R.string.tg_m_once).testTag("tg:draft:once"), if (once) ButtonRole.Primary else ButtonRole.Normal) { once = !once }
        MetroButton(stringResource(R.string.tg_send), Modifier.testTag("tg:draft:send"), ButtonRole.Primary) { onSend(once) }
        MetroButton(stringResource(R.string.tg_delete), Modifier.testTag("tg:draft:delete"), onClick = onDelete)
    }
}

/**
 * What plays, at the head of every page: the queue of voice messages (where it is, previous, next) or, outside a conversation ([single]), the one voice message or
 * song that was left playing. Pause, speed and stop for both; a long one jumps by 15 seconds.
 */
@Composable
internal fun VoiceQueueBar(modifier: Modifier = Modifier, single: Boolean = false) {
    val queue = TgVoiceQueue.of(LocalContext.current)
    val st by queue.state.collectAsState()
    val play by TgPlayer.state.collectAsState()
    if (!playerBarShown(st, play, single)) return
    val queued = st.items.isNotEmpty()
    val playing = if (queued) st.playing else play.playing
    Column(modifier.fillMaxWidth().panel(controlShape(radius = 20.dp)).testTag("tg:vq")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            MetroText(
                if (queued) stringResource(R.string.tg_m_vq_count, (st.index + 1).coerceAtLeast(1), st.items.size) else durationText(play.pos / 1000) + " / " + durationText(play.len / 1000),
                Modifier.weight(1f).testTag("tg:vq:count"), size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, tabular = true,
            )
            @Composable
            fun key(sign: String, tag: String, label: Int, onClick: () -> Unit) =
                Box(Modifier.size(44.dp).metroPress(onClick = onClick).label(label).testTag(tag), contentAlignment = Alignment.Center) { MetroText(sign, size = 15.sp, weight = FontWeight.SemiBold) }
            if (queued) key("◀◀", "tg:vq:prev", R.string.tg_a11y_prev) { queue.previous() }
            key(if (playing) "❚❚" else "▶", "tg:vq:toggle", if (playing) R.string.tg_pause else R.string.tg_play) { if (queued) queue.toggle() else TgPlayer.toggle(play.fileId, "") }
            if (queued) key("▶▶", "tg:vq:next", R.string.tg_a11y_next) { queue.next() }
            MetroText("%.1f×".format(play.speed).replace(".0×", "×"), Modifier.metroPress(onClick = TgPlayer::faster).padding(10.dp).testTag("tg:vq:speed"), size = 15.sp, weight = FontWeight.SemiBold)
            key("■", "tg:vq:stop", R.string.tg_a11y_stop) { queue.stop(); TgPlayer.stop() }
        }
        Box(Modifier.fillMaxWidth(if (play.len > 0) (play.pos.toFloat() / play.len).coerceIn(0f, 1f) else 0f).height(3.dp).background(LocalAccent.current))
    }
}

/** True while [VoiceQueueBar] has something to show. */
internal fun playerBarShown(st: VqState, play: TgPlay, single: Boolean): Boolean =
    st.items.isNotEmpty() || single && play.fileId != 0 && play.fileId != DRAFT_PLAY && (play.playing || play.pos > 0)
