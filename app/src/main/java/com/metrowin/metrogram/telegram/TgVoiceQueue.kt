package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A voice message that is on this phone, waiting in the queue: the file, and where it comes from (to tell Telegram it was heard). */
class VqItem(val fileId: Int, val path: String, val chatId: Long, val messageId: Long, val seconds: Int)

/** What the queue says: its voice messages, which one plays ([index], -1 for none) and whether the sound runs. */
data class VqState(val items: List<VqItem> = emptyList(), val index: Int = -1, val playing: Boolean = false) {
    val current: VqItem? get() = items.getOrNull(index)
}

/** The sound behind the queue, so that the order of play is tried with a made-up one ([TgQueuePlayer] is the real one). */
interface VqPlayer {
    fun play(item: VqItem)
    fun pause()
    fun resume()
    fun stop()
}

/**
 * The voice messages one after the other: the person adds some (or asks for the unheard ones from a message on), each one is marked as heard when it starts, and at its end
 * the next starts; at the last one the queue closes. Only what is already on the phone goes in (a queue does not start downloads behind the back of the person).
 * [heard] tells Telegram; [started] and [ended] bring up and take down the service with the buttons of the lock screen.
 */
class TgVoiceQueue(private val player: VqPlayer, private val heard: (VqItem) -> Unit, private val started: () -> Unit = {}, private val ended: () -> Unit = {}) {
    private val _state = MutableStateFlow(VqState())
    val state: StateFlow<VqState> = _state.asStateFlow()

    private fun set(items: List<VqItem> = _state.value.items, index: Int = _state.value.index, playing: Boolean = _state.value.playing) { _state.value = VqState(items, index, playing) }

    private fun begin(i: Int) {
        val item = _state.value.items.getOrNull(i) ?: return close()
        set(index = i, playing = true)
        player.play(item)
        heard(item)
    }

    private fun close() {
        val wasOn = _state.value.items.isNotEmpty()
        player.stop()
        _state.value = VqState()
        if (wasOn) ended()
    }

    /** Puts [item] at the end; an empty queue starts with it. The same file twice is one. */
    fun add(item: VqItem) {
        val s = _state.value
        if (s.items.any { it.fileId == item.fileId }) return
        set(items = s.items + item)
        if (s.items.isEmpty()) { started(); begin(0) }
    }

    /** Replaces the queue with [items] and plays from the first. */
    fun playFrom(items: List<VqItem>) {
        if (items.isEmpty()) return
        val wasOn = _state.value.items.isNotEmpty()
        set(items = items.distinctBy { it.fileId }, index = -1, playing = false)
        if (!wasOn) started()
        begin(0)
    }

    /** The voice message ended: the next one, or the end. */
    fun onTrackEnd() { val s = _state.value; if (s.items.isNotEmpty()) begin(s.index + 1) }

    fun next() { val s = _state.value; if (s.items.isNotEmpty()) begin(s.index + 1) }
    fun previous() { val s = _state.value; if (s.items.isNotEmpty()) begin((s.index - 1).coerceAtLeast(0)) }

    fun toggle() {
        val s = _state.value
        if (s.items.isEmpty()) return
        if (s.playing) { player.pause(); set(playing = false) } else { player.resume(); set(playing = true) }
    }

    fun stop() { if (_state.value.items.isNotEmpty()) close() }

    companion object {
        @Volatile private var shared: TgVoiceQueue? = null

        /** True while a queue is on (the screen going off does not stop the sound). */
        val active: Boolean get() = shared?.state?.value?.items?.isNotEmpty() == true

        /** The queue of the app, tied to the real player, to the account (what was heard) and to the service of the lock screen. */
        fun of(context: Context): TgVoiceQueue = shared ?: synchronized(this) {
            shared ?: run {
                val app = context.applicationContext
                TgVoiceQueue(
                    TgQueuePlayer, { Telegram.session(app).store.heard(it.chatId, it.messageId) },
                    { ContextCompat.startForegroundService(app, Intent(app, TgVoiceService::class.java)) },
                    { app.stopService(Intent(app, TgVoiceService::class.java)) },
                ).also { q -> shared = q; TgPlayer.onEnd = { q.onTrackEnd() } }
            }
        }

        /** For the tests: the queue of the app is [q]. */
        fun install(q: TgVoiceQueue) { shared = q }

        /** For the tests: forget the queue of the app. */
        fun reset() { shared = null; TgPlayer.onEnd = null }
    }
}

/** The real sound of the queue: the same player of the voice messages of the chat. */
object TgQueuePlayer : VqPlayer {
    private var item: VqItem? = null
    override fun play(item: VqItem) { this.item = item; TgPlayer.stop(); TgPlayer.toggle(item.fileId, item.path) }
    override fun pause() { item?.let { if (TgPlayer.state.value.playing) TgPlayer.toggle(it.fileId, it.path) } }
    override fun resume() { item?.let { if (!TgPlayer.state.value.playing) TgPlayer.toggle(it.fileId, it.path) } }
    override fun stop() { item = null; TgPlayer.stop() }
}

/** The voice messages that follow [start] in [bubbles] (oldest first) from the same person, up to the first one of somebody else. */
fun voicesAfter(bubbles: List<TgBubble>, start: TgBubble): List<TgBubble> =
    bubbles.dropWhile { it.id != start.id }.drop(1).filter { it.media is TgMedia.Voice && !it.oneView }.takeWhile { it.outgoing == start.outgoing && it.senderId == start.senderId }

private var voiceRun: kotlinx.coroutines.Job? = null
private val voiceScope = kotlinx.coroutines.MainScope()

/**
 * Plays [start] and then, one after the other, the voice messages of the same person after it; those not on the phone are fetched as the queue goes on.
 * Alone it is played by the player itself, with no queue and no service.
 */
fun playVoices(context: Context, store: TgStore?, bubbles: List<TgBubble>, chatId: Long, start: TgBubble) {
    val first = start.media as? TgMedia.Voice ?: return
    val path = first.file.path ?: return
    voiceRun?.cancel()
    val next = if (store == null || start.oneView) emptyList() else voicesAfter(bubbles, start)
    val queue = TgVoiceQueue.of(context)
    if (next.isEmpty()) {
        queue.stop()
        TgPlayer.toggle(first.file.id, path)
        if (!start.outgoing && !first.listened && start.id > 0) store?.heard(chatId, start.id)
        return
    }
    queue.playFrom(listOf(VqItem(first.file.id, path, chatId, start.id, first.duration)))
    voiceRun = voiceScope.launch {
        for (b in next) {
            val v = b.media as TgMedia.Voice
            val p = v.file.path?.takeIf { v.file.done } ?: store?.fetchWhole(v.file.id) ?: break
            if (queue.state.value.items.none { it.fileId == first.file.id }) break
            queue.add(VqItem(v.file.id, p, chatId, b.id, v.duration))
        }
    }
}

/** The voice messages of [bubbles] that someone else sent, are on this phone and were not heard, from [startId] on (the order of the chat, oldest first). */
fun unheardFrom(bubbles: List<TgBubble>, chatId: Long, startId: Long): List<VqItem> {
    val from = bubbles.indexOfFirst { it.id == startId }.coerceAtLeast(0)
    return bubbles.drop(from).mapNotNull { b ->
        val v = b.media as? TgMedia.Voice ?: return@mapNotNull null
        val path = v.file.path
        if (b.outgoing || v.listened || !v.file.done || path == null) null else VqItem(v.file.id, path, chatId, b.id, v.duration)
    }
}
