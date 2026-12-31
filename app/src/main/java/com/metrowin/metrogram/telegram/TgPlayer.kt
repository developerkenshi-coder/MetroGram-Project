package com.metrowin.metrogram.telegram

import android.media.MediaPlayer
import android.media.PlaybackParams
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Why a file did not play: it is not on the phone any more ([Missing]), or the player could not read it ([Failed]). */
enum class TgPlayError { Missing, Failed }

/** What the one player says: which file ([fileId], 0 for none), whether it plays, where it is and how long it is (milliseconds), its speed, and [error] when [fileId] could not be played. */
data class TgPlay(val fileId: Int = 0, val playing: Boolean = false, val pos: Int = 0, val len: Int = 0, val speed: Float = 1f, val error: TgPlayError? = null)

val PLAY_SPEEDS = floatArrayOf(1f, 1.5f, 2f)

/** The next speed of the voice player: 1x, 1.5x, 2x, and round again. */
fun nextSpeed(current: Float): Float = PLAY_SPEEDS[(PLAY_SPEEDS.indexOfFirst { it >= current - 0.01f }.let { if (it < 0) PLAY_SPEEDS.lastIndex else it } + 1) % PLAY_SPEEDS.size]

/** The Android player, one voice message or song at a time, for files that are on this phone. It stops with the screen (see [stop]). */
object TgPlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mp: MediaPlayer? = null
    private var source = ""
    private var ear = false
    private var tick: Job? = null
    private val _state = MutableStateFlow(TgPlay())
    val state: StateFlow<TgPlay> = _state.asStateFlow()

    /** Called when a file has been played to its end (the queue of voice messages goes to the next one from here). */
    var onEnd: (() -> Unit)? = null

    /** Play [path] (the file [fileId]); the same file again pauses, or goes on. */
    fun toggle(fileId: Int, path: String) {
        val p = mp
        if (p != null && _state.value.fileId == fileId) {
            try {
                if (p.isPlaying) { p.pause(); _state.value = _state.value.copy(playing = false) } else { p.start(); applySpeed(p); _state.value = _state.value.copy(playing = true); ticking() }
            } catch (_: IllegalStateException) { stop(); fail(fileId, TgPlayError.Failed) }
            return
        }
        val speed = _state.value.speed
        stop()
        // The file may be gone (the storage was cleaned): the person is told, instead of a play button that does nothing.
        if (!File(path).let { it.isFile && it.length() > 0 }) { fail(fileId, TgPlayError.Missing); return }
        val m = MediaPlayer()
        try {
            m.setDataSource(path)
            m.setOnCompletionListener { _state.value = _state.value.copy(playing = false, pos = 0); tick?.cancel(); onEnd?.invoke() }
            m.setOnErrorListener { _, _, _ -> val id = _state.value.fileId; stop(); fail(id, TgPlayError.Failed); true }
            m.prepare()
            m.start()
            mp = m
            source = path
            _state.value = TgPlay(fileId, true, 0, m.duration, speed)
            applySpeed(m)
            ticking()
        } catch (_: Exception) { runCatching { m.release() }; mp = null; fail(fileId, TgPlayError.Failed) }
    }

    /** The phone at the ear: the same sound goes on from the earpiece, and back to the speaker when it leaves. */
    fun toEar(context: android.content.Context, near: Boolean) {
        val m = mp ?: return
        if (near == ear || (near && !_state.value.playing)) return
        val audio = context.getSystemService(android.media.AudioManager::class.java) ?: return
        runCatching {
            val at = m.currentPosition
            val playing = m.isPlaying
            m.reset()
            audio.mode = if (near) android.media.AudioManager.MODE_IN_COMMUNICATION else android.media.AudioManager.MODE_NORMAL
            ear = near
            m.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(if (near) android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION else android.media.AudioAttributes.USAGE_MEDIA).build())
            m.setDataSource(source)
            m.prepare()
            m.seekTo(at)
            if (playing) { m.start(); applySpeed(m) }
        }.onFailure { val id = _state.value.fileId; audio.mode = android.media.AudioManager.MODE_NORMAL; ear = false; stop(); fail(id, TgPlayError.Failed) }
    }

    private fun fail(fileId: Int, e: TgPlayError) { tick?.cancel(); _state.value = TgPlay(fileId, speed = _state.value.speed, error = e) }

    /** The person has been told: the state goes back to none. */
    fun clearError() { if (_state.value.error != null) _state.value = TgPlay(speed = _state.value.speed) }

    private fun applySpeed(p: MediaPlayer) { runCatching { p.playbackParams = PlaybackParams().setSpeed(_state.value.speed) } }

    private fun ticking() {
        tick?.cancel()
        tick = scope.launch { while (true) { mp?.let { _state.value = _state.value.copy(pos = runCatching { it.currentPosition }.getOrDefault(0)) }; delay(200) } }
    }

    /** Jumps to [fraction] (0..1) of the file. */
    fun seek(fraction: Float) { mp?.let { it.seekTo((it.duration * fraction.coerceIn(0f, 1f)).toInt()); _state.value = _state.value.copy(pos = it.currentPosition) } }

    /** Jumps [ms] forward (negative: back) in the file that plays, never past its ends. */
    fun skip(ms: Int) { mp?.let { it.seekTo((it.currentPosition + ms).coerceIn(0, it.duration)); _state.value = _state.value.copy(pos = it.currentPosition) } }

    fun setSpeed(speed: Float) {
        if (speed !in PLAY_SPEEDS.toList() || speed == _state.value.speed) return
        _state.value = _state.value.copy(speed = speed)
        mp?.takeIf { it.isPlaying }?.let(::applySpeed)
    }

    fun faster() {
        val s = nextSpeed(_state.value.speed)
        _state.value = _state.value.copy(speed = s)
        mp?.takeIf { it.isPlaying }?.let(::applySpeed)
    }

    /** What else makes noise (a video with its sound) says here how to stop it. */
    val others = mutableSetOf<() -> Unit>()

    /** Silence before the microphone opens, or it records what is playing; other apps are asked too. Call the answer when the recording ends. */
    fun hush(context: android.content.Context): () -> Unit {
        mp?.let { p -> if (runCatching { p.isPlaying }.getOrDefault(false)) { p.pause(); tick?.cancel(); _state.value = _state.value.copy(playing = false) } }
        others.toList().forEach { it() }
        val audio = context.getSystemService(android.media.AudioManager::class.java) ?: return {}
        val focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).build()
        audio.requestAudioFocus(focus)
        return { audio.abandonAudioFocusRequest(focus) }
    }

    fun stop() {
        tick?.cancel()
        mp?.let { runCatching { it.stop() }; runCatching { it.release() } }
        mp = null
        _state.value = TgPlay(speed = _state.value.speed)
    }
}
