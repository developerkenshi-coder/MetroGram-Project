package com.metrowin.metrogram.call

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.AppLock
import com.metrowin.metrogram.telegram.Telegram
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The notification of the call: it rings for an incoming one, and afterwards it says that a call is running, with the button to end it. */
object CallNotice {
    private const val RINGING = "call_ringing"
    private const val RUNNING = "call_running"
    const val ID = 4208

    fun name(context: Context, call: CallUi): String =
        if (AppLock.namesHidden(context)) context.getString(R.string.tg_call_hidden) else call.person?.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.tg_call_someone)

    private fun channels(nm: NotificationManager, context: Context) {
        if (nm.getNotificationChannel(RINGING) == null) nm.createNotificationChannel(
            NotificationChannel(RINGING, context.getString(R.string.tg_call_channel_ring), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 800)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        if (nm.getNotificationChannel(RUNNING) == null) nm.createNotificationChannel(
            NotificationChannel(RUNNING, context.getString(R.string.tg_call_channel_run), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
    }

    private fun screen(context: Context, code: Int, action: String?) =
        PendingIntent.getActivity(context, code, CallActivity.intent(context).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun end(context: Context) =
        PendingIntent.getBroadcast(context, 1, Intent(context, CallReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun build(context: Context, call: CallUi): Notification {
        val nm = context.getSystemService(NotificationManager::class.java)
        channels(nm, context)
        val ringing = call.phase == CallPhase.Incoming
        val who = name(context, call)
        val b = Notification.Builder(context, if (ringing) RINGING else RUNNING).setSmallIcon(R.drawable.ic_notify).setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true).setContentIntent(screen(context, 2, null)).setVisibility(Notification.VISIBILITY_PUBLIC)
        if (ringing) b.setFullScreenIntent(screen(context, 3, null), true)
        val text = context.getString(
            if (!ringing) R.string.tg_call_running else if (call.video) R.string.tg_call_incoming_video else R.string.tg_call_incoming,
        )
        if (Build.VERSION.SDK_INT >= 31) {
            val person = Person.Builder().setName(who).setImportant(true).build()
            b.setContentText(text).style = if (ringing) Notification.CallStyle.forIncomingCall(person, end(context), screen(context, 4, CallActivity.ANSWER))
            else Notification.CallStyle.forOngoingCall(person, end(context))
        } else {
            b.setContentTitle(who).setContentText(text)
            b.addAction(Notification.Action.Builder(null, context.getString(if (ringing) R.string.tg_call_decline else R.string.tg_call_hang_up), end(context)).build())
            if (ringing) b.addAction(Notification.Action.Builder(null, context.getString(R.string.tg_call_answer), screen(context, 4, CallActivity.ANSWER)).build())
        }
        // The ringtone goes on until the call is answered, refused or given up.
        return b.build().apply { if (ringing) flags = flags or Notification.FLAG_INSISTENT }
    }

    @SuppressLint("MissingPermission")
    fun show(context: Context, call: CallUi) {
        runCatching { context.getSystemService(NotificationManager::class.java).notify(ID, build(context, call)) }
    }
}

/** The "hang up" and "decline" button of the notification. Not exported. */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Calls.controller?.hangUp()
    }
}

/**
 * The foreground service of a call, from the first ring to the end: it keeps the process and the client of TDLib alive, and while talking it owns the audio
 * route, the tones, the proximity sensor and the watch on the network.
 */
class CallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var type = 0
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Telegram.use("call")
        val controller = Calls.controller
        val first = controller?.state?.value
        if (controller == null || first == null) {
            // Android wants startForeground after startForegroundService even when the call is already gone.
            front(CallNotice.build(this, CallUi(0, 0, null, false, false, CallPhase.Ended)), phoneOnly = true)
            stopSelf()
            return
        }
        front(CallNotice.build(this, first), phoneOnly = first.phase == CallPhase.Incoming)
        val audio = CallAudio(this).also { current = it }
        val cm = getSystemService(ConnectivityManager::class.java)
        networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { scope.launch { controller.networkChanged() } }
        }.also { runCatching { cm.registerDefaultNetworkCallback(it) } }
        scope.launch {
            var shown: List<Any?> = emptyList()
            controller.state.collect { call ->
                if (call == null || call.phase == CallPhase.Ended) return@collect finishUp(audio, call)
                val talking = call.phase != CallPhase.Incoming && call.phase != CallPhase.Requesting || call.outgoing
                if (talking) audio.start(call.video)
                audio.tone(
                    when {
                        call.outgoing && call.phase == CallPhase.Ringing -> ToneGenerator.TONE_SUP_RINGTONE
                        call.phase == CallPhase.Reconnecting -> ToneGenerator.TONE_SUP_INTERCEPT
                        else -> 0
                    },
                )
                // The notification is made again only when what it shows changes, or the ringtone would start over.
                val look = listOf(call.phase == CallPhase.Incoming, call.person?.name, call.camera)
                if (look != shown) {
                    shown = look
                    front(CallNotice.build(this@CallService, call), phoneOnly = call.phase == CallPhase.Incoming)
                }
            }
        }
    }

    private fun finishUp(audio: CallAudio, call: CallUi?) {
        if (call?.end == CallEnd.Declined || call?.end == CallEnd.Busy) {
            audio.tone(ToneGenerator.TONE_SUP_BUSY)
            scope.launch { delay(2_000); stopSelf() }
        } else stopSelf()
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** While it rings the service only declares a phone call; the microphone and the camera are declared once the person answered, from the screen. */
    private fun front(n: Notification, phoneOnly: Boolean) {
        if (Build.VERSION.SDK_INT < 29) return startForeground(CallNotice.ID, n)
        var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        if (!phoneOnly && Build.VERSION.SDK_INT >= 30) {
            if (granted(Manifest.permission.RECORD_AUDIO)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (granted(Manifest.permission.CAMERA) && Calls.controller?.state?.value?.camera == true) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        runCatching { startForeground(CallNotice.ID, n, t); type = t }
            // Adding the microphone from the background is refused: the type it already has stays.
            .onFailure { runCatching { startForeground(CallNotice.ID, n, if (type != 0) type else ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL) } }
    }

    override fun onDestroy() {
        scope.cancel()
        current?.stop()
        current = null
        networkCallback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(CallNotice.ID)
        Telegram.drop("call")
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    companion object {
        /** The audio of the running call, for the button of the screen. */
        @Volatile
        @SuppressLint("StaticFieldLeak")
        var current: CallAudio? = null
            private set
    }
}
