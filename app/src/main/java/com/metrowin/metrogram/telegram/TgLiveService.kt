package com.metrowin.metrogram.telegram

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.metrowin.metrogram.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The service of the live location: it runs only while a share is running (the person started it, with the permission for the place given at that touch) and shows an ongoing
 * notification with a button to stop. The notification names no chat and no person; it stops itself when the last share ends. The place goes only to the message the person shared.
 */
class TgLiveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listener: LocationListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            scope.launch {
                Telegram.withSession(applicationContext, "live-stop", 10_000) { it.content.stopAllLive() }
                stopSelf()
            }
            return START_NOT_STICKY
        }
        val n = notification(TgRichBook.of(this).data.value.live.size)
        // Android 14 refuses a service of the type location without the permission for the place (taken back in the settings, or given "only this time"): no crash, it stops.
        if (runCatching { if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(ID, n) }.isFailure) { stopSelf(); return START_NOT_STICKY }
        if (listener == null) begin()
        return START_NOT_STICKY
    }

    private fun begin() {
        if (!allowed(this)) { stopSelf(); return }
        Telegram.use(OWNER)
        val lm = getSystemService(LocationManager::class.java)
        // Not a lambda: before Android 11 the system also calls the other three methods, and a lambda would crash there.
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) = push(location)
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
        }
        listener = l
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) { stopSelf(); return }
        try {
            providers.forEach { lm.requestLocationUpdates(it, INTERVAL_MS, MIN_METERS, l, mainLooper) }
        } catch (_: SecurityException) { stopSelf(); return }
        // The end of a share by time: checked each minute, so that the notification does not outlive the last one.
        scope.launch {
            while (true) {
                delay(60_000)
                if (Telegram.session(applicationContext).content.liveCount() == 0) { stopSelf(); break }
            }
        }
    }

    private fun push(loc: Location) {
        scope.launch {
            val left = Telegram.session(applicationContext).content.updateLive(loc.latitude, loc.longitude, loc.accuracy.toDouble(), if (loc.hasBearing()) loc.bearing.toInt() else 0)
            if (left == 0) stopSelf() else getSystemService(NotificationManager::class.java).notify(ID, notification(left))
        }
    }

    override fun onDestroy() {
        listener?.let { l -> runCatching { getSystemService(LocationManager::class.java).removeUpdates(l) } }
        listener = null
        Telegram.drop(OWNER)
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(shares: Int): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.tg_r_live_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
        val stop = PendingIntent.getService(this, 1, Intent(this, TgLiveService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 2, Intent(this, TelegramActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(getString(R.string.tg_r_live_title))
            .setContentText(resources.getQuantityString(R.plurals.tg_r_live_count, shares.coerceAtLeast(1), shares.coerceAtLeast(1)))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .setPublicVersion(Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setContentTitle(getString(R.string.tg_r_live_title)).build())
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), getString(R.string.tg_r_live_stop), stop).build())
            .build()
    }

    companion object {
        const val CHANNEL = "tg_live_location"
        const val ID = 4209
        const val STOP = "com.metrowin.metrogram.live.STOP"
        private const val OWNER = "live-service"
        private const val INTERVAL_MS = 15_000L
        private const val MIN_METERS = 10f

        /** Starts the service when a share runs (a foreground app may start it; from the background the system may refuse, and then it waits for the next time the app opens). */
        fun ensure(context: Context) {
            val app = context.applicationContext
            if (!allowed(app)) return
            if (TgRichBook.of(app).data.value.live.none { it.until > System.currentTimeMillis() / 1000 }) return
            runCatching { ContextCompat.startForegroundService(app, Intent(app, TgLiveService::class.java)) }
        }

        /** The permission for the place, exact or approximate: without it the service must not even be started. */
        fun allowed(context: Context): Boolean = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

        fun stop(context: Context) { context.applicationContext.stopService(Intent(context.applicationContext, TgLiveService::class.java)) }
    }
}
