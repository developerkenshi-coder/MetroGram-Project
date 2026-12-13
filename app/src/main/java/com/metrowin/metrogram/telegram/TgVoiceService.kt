package com.metrowin.metrogram.telegram

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import com.metrowin.metrogram.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The service of the queue of voice messages, and of one voice message or song played alone: a notification with previous, pause and next (also on the lock screen, through a
 * media session) while it plays with the screen off or the app in the background. It shows no name, no chat and no words of a message: only "Voice messages" and the place in the
 * queue, or "Audio". It stops when the queue ends or the sound is over; the person may stop it from the button.
 */
class TgVoiceService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var session: MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val queue = TgVoiceQueue.of(this)
        session = MediaSession(this, "voice").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = toggle(queue)
                override fun onPause() = toggle(queue)
                override fun onSkipToNext() = queue.next()
                override fun onSkipToPrevious() = queue.previous()
                override fun onStop() = stopAll(queue)
            })
            isActive = true
        }
        on = true
        goForeground(look(queue.state.value, TgPlayer.state.value))
        // The key leaves out the position of the sound (it changes five times a second): the notification is made again only when something else changes.
        scope.launch {
            combine(queue.state, TgPlayer.state, ::look).distinctUntilChanged().collect { l -> if (l.over) stopSelf() else goForeground(l) }
        }
    }

    /** What the notification shows; [over] when there is nothing left to play (the queue is empty and the sound ended, was stopped, or is only the preview of a draft). */
    private data class Look(val count: Int, val index: Int, val playing: Boolean, val over: Boolean)

    private fun look(q: VqState, p: TgPlay): Look {
        val queued = q.items.isNotEmpty()
        val over = !queued && (p.fileId == 0 || p.fileId == DRAFT_PLAY || (!p.playing && p.pos == 0))
        return Look(q.items.size, q.index, if (queued) q.playing else p.playing, over)
    }

    private fun toggle(queue: TgVoiceQueue) { if (queue.state.value.items.isNotEmpty()) queue.toggle() else TgPlayer.state.value.fileId.takeIf { it != 0 }?.let { TgPlayer.toggle(it, "") } }

    private fun stopAll(queue: TgVoiceQueue) { queue.stop(); TgPlayer.stop() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val q = TgVoiceQueue.of(this)
        when (intent?.action) {
            PREV -> q.previous()
            TOGGLE -> toggle(q)
            NEXT -> q.next()
            STOP -> stopAll(q)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        on = false
        scope.cancel()
        runCatching { session.release() }
        super.onDestroy()
    }

    private fun action(name: String, label: Int, icon: Int): Notification.Action =
        Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icon), getString(label),
            PendingIntent.getService(this, name.hashCode(), Intent(this, TgVoiceService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        ).build()

    private fun goForeground(st: Look) {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.tg_m_vq_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        session.setPlaybackState(
            PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP)
                .setState(if (st.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build(),
        )
        val queued = st.count > 0
        val b = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(getString(if (queued) R.string.tg_m_vq_title else R.string.tg_f1_audio))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setOngoing(st.playing)
        if (queued) b.setContentText(getString(R.string.tg_m_vq_count, (st.index + 1).coerceAtLeast(1), st.count)).addAction(action(PREV, R.string.tg_m_vq_prev, android.R.drawable.ic_media_previous))
        b.addAction(action(TOGGLE, if (st.playing) R.string.tg_pause else R.string.tg_play, if (st.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play))
        if (queued) b.addAction(action(NEXT, R.string.tg_m_vq_next, android.R.drawable.ic_media_next))
        val n = b.setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(*(if (queued) intArrayOf(0, 1, 2) else intArrayOf(0)))).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, n)
    }

    companion object {
        /** True while the service runs: the screen leaving then does not stop the sound. */
        @Volatile var on = false
        const val CHANNEL = "tg_voice_queue"
        const val ID = 4207
        const val PREV = "com.metrowin.metrogram.voice.PREV"
        const val TOGGLE = "com.metrowin.metrogram.voice.TOGGLE"
        const val NEXT = "com.metrowin.metrogram.voice.NEXT"
        const val STOP = "com.metrowin.metrogram.voice.STOP"
    }
}
