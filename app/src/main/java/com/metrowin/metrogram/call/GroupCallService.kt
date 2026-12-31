package com.metrowin.metrogram.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.metrowin.metrogram.R
import com.metrowin.metrogram.telegram.Telegram
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The foreground service of a group call: it keeps the process and TDLib alive, owns the audio route and says that the microphone may be in use. */
class GroupCallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var projecting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Telegram.use("groupcall")
        self = this
        front()
        val controller = GroupCalls.controller
        if (controller?.busy != true) return stopSelf()
        val audio = CallAudio(this).also { current = it }
        // A group call is heard on the speaker unless headphones or Bluetooth are there.
        audio.start(video = true)
        scope.launch {
            controller.state.map { it?.takeIf { ui -> ui.phase != GroupPhase.Ended }?.let { ui -> listOf(ui.camera, ui.screen, ui.call.title) } }
                .distinctUntilChanged().collect { if (it == null) stopSelf() else front() }
        }
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.tg_call_channel_run), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val ui = GroupCalls.controller?.state?.value
        val title = if (com.metrowin.metrogram.lock.AppLock.namesHidden(this)) "" else ui?.call?.title.orEmpty()
        val open = PendingIntent.getActivity(this, 11, GroupCallActivity.intent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val leave = PendingIntent.getService(this, 12, Intent(this, GroupCallService::class.java).setAction(LEAVE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setCategory(Notification.CATEGORY_CALL).setOngoing(true)
            .setContentTitle(title.ifBlank { getString(R.string.tg_gc_chat) }).setContentText(getString(R.string.tg_gc_live)).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.tg_gc_leave), leave).build()).build()
    }

    private fun front() {
        val n = notification()
        if (Build.VERSION.SDK_INT < 30) return startForeground(ID, n)
        var type = 0
        if (granted(Manifest.permission.RECORD_AUDIO)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (granted(Manifest.permission.CAMERA) && GroupCalls.controller?.state?.value?.camera == true) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (projecting) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (type == 0) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        // Adding a type from the background is refused: the one it has stays.
        runCatching { startForeground(ID, n, type) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == LEAVE) {
            GroupCalls.controller?.leave()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        self = null
        current?.stop()
        current = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        Telegram.drop("groupcall")
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "call_running"
        private const val ID = 4209
        private const val LEAVE = "com.metrowin.metrogram.call.LEAVE_GROUP"

        @SuppressLint("StaticFieldLeak")
        private var self: GroupCallService? = null

        /** The audio of the running call, for the button of the screen. */
        @Volatile
        @SuppressLint("StaticFieldLeak")
        var current: CallAudio? = null
            private set

        /** Android wants the service declared as a screen capture before the capture starts. */
        fun project(then: () -> Unit) {
            val service = self ?: return
            service.projecting = true
            service.front()
            then()
        }

        fun ensure(context: Context) {
            if (self == null && GroupCalls.controller?.busy == true && GroupCalls.controller?.state?.value?.call?.scheduledStartDate == 0) runCatching { context.startForegroundService(Intent(context, GroupCallService::class.java)) }
        }
    }
}
