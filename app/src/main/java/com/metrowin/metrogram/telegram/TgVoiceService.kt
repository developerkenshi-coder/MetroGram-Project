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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * The service of the queue of voice messages: a notification with previous, pause and next (also on the lock screen, through a media session) while the queue plays with the
 * screen off. It shows no name, no chat and no words of a message: only "Voice messages" and the place in the queue. It stops when the queue ends; the person may stop it from the button.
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
                override fun onPlay() = queue.toggle()
                override fun onPause() = queue.toggle()
                override fun onSkipToNext() = queue.next()
                override fun onSkipToPrevious() = queue.previous()
                override fun onStop() = queue.stop()
            })
            isActive = true
        }
        goForeground(queue.state.value)
        scope.launch { queue.state.collect { st -> if (st.items.isEmpty()) stopSelf() else goForeground(st) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val q = TgVoiceQueue.of(this)
        when (intent?.action) {
            PREV -> q.previous()
            TOGGLE -> q.toggle()
            NEXT -> q.next()
            STOP -> q.stop()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { session.release() }
        super.onDestroy()
    }

    private fun action(name: String, label: Int, icon: Int): Notification.Action =
        Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icon), getString(label),
            PendingIntent.getService(this, name.hashCode(), Intent(this, TgVoiceService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        ).build()

    private fun goForeground(st: VqState) {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.tg_m_vq_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        session.setPlaybackState(
            PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP)
                .setState(if (st.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build(),
        )
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(getString(R.string.tg_m_vq_title))
            .setContentText(getString(R.string.tg_m_vq_count, (st.index + 1).coerceAtLeast(1), st.items.size))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setOngoing(st.playing)
            .addAction(action(PREV, R.string.tg_m_vq_prev, android.R.drawable.ic_media_previous))
            .addAction(action(TOGGLE, if (st.playing) R.string.tg_pause else R.string.tg_play, if (st.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play))
            .addAction(action(NEXT, R.string.tg_m_vq_next, android.R.drawable.ic_media_next))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, n)
    }

    companion object {
        const val CHANNEL = "tg_voice_queue"
        const val ID = 4207
        const val PREV = "com.metrowin.metrogram.voice.PREV"
        const val TOGGLE = "com.metrowin.metrogram.voice.TOGGLE"
        const val NEXT = "com.metrowin.metrogram.voice.NEXT"
        const val STOP = "com.metrowin.metrogram.voice.STOP"
    }
}
