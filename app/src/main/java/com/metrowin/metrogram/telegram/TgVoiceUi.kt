package com.metrowin.metrogram.telegram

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
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("tg:rec:locked"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RecordingBar(false, Modifier.weight(1f), paused, hint = false, level = recorder::level)
        MetroButton(stringResource(if (paused) R.string.tg_m_rec_resume else R.string.tg_m_rec_pause), Modifier.testTag("tg:rec:pause")) {
            if (paused) recorder.resume() else recorder.pause()
            paused = !paused
        }
        MetroButton(stringResource(R.string.tg_m_stop), Modifier.testTag("tg:rec:stop"), ButtonRole.Primary, onClick = onStop)
        MetroButton(stringResource(android.R.string.cancel), Modifier.testTag("tg:rec:cancel"), onClick = onCancel)
    }
}

/** The voice message waiting to be sent: its length, a button to hear it, send it, or throw it away. */
@Composable
internal fun VoiceDraftBar(draft: TgVoice, onSend: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val play by TgPlayer.state.collectAsState()
    val mine = play.fileId == DRAFT_PLAY
    PlayErrorNotice(DRAFT_PLAY, play, null)
    // The player is not left on a file that is about to go.
    DisposableEffect(draft.file) { onDispose { if (TgPlayer.state.value.fileId == DRAFT_PLAY) TgPlayer.stop() } }
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("tg:draft"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroButton(if (mine && play.playing) "❚❚" else "▶", Modifier.label(if (mine && play.playing) R.string.tg_pause else R.string.tg_play).testTag("tg:draft:play")) { TgPlayer.toggle(DRAFT_PLAY, draft.file.path) }
        MetroText(durationText(draft.seconds), Modifier.weight(1f).testTag("tg:draft:length"), size = 18.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.foreground)
        MetroButton(stringResource(R.string.tg_send), Modifier.testTag("tg:draft:send"), ButtonRole.Primary, onClick = onSend)
        MetroButton(stringResource(R.string.tg_delete), Modifier.testTag("tg:draft:delete"), onClick = onDelete)
    }
}

/** The queue of voice messages, in the page of any chat while it plays: where it is, previous, pause or go on, next, and stop. */
@Composable
internal fun VoiceQueueBar(modifier: Modifier = Modifier) {
    val queue = TgVoiceQueue.of(LocalContext.current)
    val st by queue.state.collectAsState()
    if (st.items.isEmpty()) return
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("tg:vq"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroText(
            stringResource(R.string.tg_m_vq_count, (st.index + 1).coerceAtLeast(1), st.items.size), Modifier.weight(1f).testTag("tg:vq:count"),
            size = 14.sp, weight = FontWeight.SemiBold, color = LocalMetroColors.current.foreground, maxLines = 1,
        )
        MetroButton("◀◀", Modifier.label(R.string.tg_a11y_prev).testTag("tg:vq:prev")) { queue.previous() }
        MetroButton(if (st.playing) "❚❚" else "▶", Modifier.label(if (st.playing) R.string.tg_pause else R.string.tg_play).testTag("tg:vq:toggle")) { queue.toggle() }
        MetroButton("▶▶", Modifier.label(R.string.tg_a11y_next).testTag("tg:vq:next")) { queue.next() }
        MetroButton("■", Modifier.label(R.string.tg_a11y_stop).testTag("tg:vq:stop")) { queue.stop() }
    }
}
