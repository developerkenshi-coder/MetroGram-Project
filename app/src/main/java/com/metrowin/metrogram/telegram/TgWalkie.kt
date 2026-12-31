package com.metrowin.metrogram.telegram

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

/** The voice messages a walkie-talkie group has to play by itself: from someone else, not heard, sent from [since] (seconds) on. */
internal fun walkieFresh(bubbles: List<TgBubble>, since: Int): List<TgBubble> =
    bubbles.filter { b -> !b.outgoing && b.id > 0 && b.date >= since && (b.media as? TgMedia.Voice)?.listened == false }

/** While the conversation of a walkie-talkie group is in front, new voice messages are fetched and played one after the other; while the person talks nothing plays. */
@Composable
internal fun WalkieListen(chatId: Long, bubbles: List<TgBubble>, store: TgStore, talking: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val since = remember(chatId) { (System.currentTimeMillis() / 1000).toInt() - 5 }
    val asked = remember(chatId) { mutableSetOf<Int>() }
    val queued = remember(chatId) { mutableSetOf<Long>() }
    LaunchedEffect(bubbles, talking) {
        if (talking || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
        walkieFresh(bubbles, since).forEach { b ->
            val v = b.media as TgMedia.Voice
            val path = v.file.path
            if (!v.file.done || path == null) { if (asked.add(v.file.id)) store.download(v.file.id, 32) }
            else if (queued.add(b.id)) TgVoiceQueue.of(context).add(VqItem(v.file.id, path, chatId, b.id, v.duration))
        }
    }
    // A voice message that was playing waits for the person to finish talking, or the microphone would take it.
    if (talking) androidx.compose.runtime.DisposableEffect(Unit) {
        val queue = TgVoiceQueue.of(context)
        val paused = queue.state.value.playing
        if (paused) queue.toggle()
        onDispose { if (paused && !queue.state.value.playing) queue.toggle() }
    }
}
