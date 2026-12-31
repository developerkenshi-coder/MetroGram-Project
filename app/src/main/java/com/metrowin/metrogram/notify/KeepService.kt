package com.metrowin.metrogram.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.Telegram
import com.metrowin.metrogram.telegram.TelegramActivity
import com.metrowin.metrogram.telegram.TgAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Keeps the process and TDLib alive in the foreground, at the choice of the person. Its channel can be turned off in the settings of Android: the service goes on. */
class KeepService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var used = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.tg_n_keep), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, TelegramActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.tg_n_keep_text))
            .setOngoing(true).setSilent(true).setPriority(NotificationCompat.PRIORITY_MIN).setVisibility(NotificationCompat.VISIBILITY_SECRET).setLocalOnly(true).setContentIntent(open)
            .setCategory(Notification.CATEGORY_SERVICE).build()
        ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (!used) {
            used = true
            Telegram.use(OWNER)
            val s = Telegram.session(this)
            scope.launch {
                s.state.first { it !is TgAuth.Starting && it !is TgAuth.Ready }
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (used) Telegram.drop(OWNER)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "tg_keep"
        private const val ID = 4712
        private const val OWNER = "keep"

        fun set(context: Context, on: Boolean) {
            val i = Intent(context, KeepService::class.java)
            // Android may refuse a start from the background (no battery exemption): the job tries again later.
            runCatching { if (on) ContextCompat.startForegroundService(context, i) else context.stopService(i) }
        }
    }
}
