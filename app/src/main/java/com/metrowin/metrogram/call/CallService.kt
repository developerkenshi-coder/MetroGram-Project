package com.metrowin.metrogram.call

import org.telegram.messenger.voip.PlaybackTap
import android.os.Vibrator
import android.os.VibrationEffect
import android.hardware.SensorManager
import android.hardware.SensorEventListener
import android.hardware.SensorEvent
import android.hardware.Sensor
import android.Manifest
import com.metrowin.metrogram.notify.CalmRules
import androidx.core.net.toUri
import android.view.KeyEvent
import android.media.session.PlaybackState
import android.media.session.MediaSession
import android.content.IntentFilter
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
    private const val QUIET = "call_quiet"
    private const val EMERGENCY = "call_emergency"

    /** The person silenced this ring with a volume key. */
    @Volatile
    var silenced = false

    /** A ringtone of its own for a person who has a sound or a vibration of their own for messages; null for everyone else. */
    private fun personal(nm: NotificationManager, context: Context, userId: Long): String? {
        val p = Calls.session?.store?.local?.data?.value?.personal?.get(userId)?.takeIf { !it.plain } ?: return null
        val prefix = "call_p_${userId}_"
        val id = prefix + CalmRules.personalChannel(userId, p.sound, p.vib)
        if (nm.getNotificationChannel(id) != null) return id
        nm.notificationChannels.filter { it.id.startsWith(prefix) }.forEach { nm.deleteNotificationChannel(it.id) }
        nm.createNotificationChannel(
            NotificationChannel(id, p.name.ifBlank { context.getString(R.string.tg_call_channel_ring) }, NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(p.sound.takeIf { it.isNotEmpty() }?.toUri() ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                enableVibration(true)
                vibrationPattern = CalmRules.PATTERNS.getOrNull(p.vib)?.takeIf { it.isNotEmpty() } ?: longArrayOf(0, 800, 800)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        return id
    }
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
        if (nm.getNotificationChannel(QUIET) == null) nm.createNotificationChannel(
            NotificationChannel(QUIET, context.getString(R.string.tg_call_channel_quiet), NotificationManager.IMPORTANCE_LOW).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC },
        )
        // Rings on the alarm volume, so a silent phone still rings for the people chosen for emergencies.
        if (nm.getNotificationChannel(EMERGENCY) == null) nm.createNotificationChannel(
            NotificationChannel(EMERGENCY, context.getString(R.string.tg_call_channel_emergency), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 400, 800)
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
        val loud = ringing && !silenced && !CallExtras.quiet(context, Calls.session, call.userId)
        val who = name(context, call)
        val b = Notification.Builder(context, if (!ringing) RUNNING else if (!loud) QUIET else if (CallExtras.emergency(call.userId)) EMERGENCY else personal(nm, context, call.userId) ?: RINGING).setSmallIcon(R.drawable.ic_notify).setCategory(Notification.CATEGORY_CALL)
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
        return b.build().apply { if (loud) flags = flags or Notification.FLAG_INSISTENT }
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
    private var battery: BroadcastReceiver? = null
    /** The buttons of a headset and of a car: answer while it rings, end the call afterwards. */
    private var media: MediaSession? = null
    private var projecting = false
    private var turn: SensorEventListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Telegram.use("call")
        self = this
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
        audio.lostHeadphones = { scope.launch { if (controller.state.value?.micMuted == false) controller.toggleMic() } }
        watchFaceDown(controller)
        PlaybackTap.gain = (Calls.session?.store?.local?.data?.value?.calls?.get(first.userId)?.gain ?: 100) / 100f
        var timed = false
        val cm = getSystemService(ConnectivityManager::class.java)
        networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { scope.launch { controller.networkChanged() } }
        }.also { runCatching { cm.registerDefaultNetworkCallback(it) } }
        battery = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { controller.lowBattery(intent.action == Intent.ACTION_BATTERY_LOW) }
        }.also { registerReceiver(it, IntentFilter().apply { addAction(Intent.ACTION_BATTERY_LOW); addAction(Intent.ACTION_BATTERY_OKAY) }) }
        media = MediaSession(this, "call").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    @Suppress("DEPRECATION")
                    val key = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                    if (key.keyCode != KeyEvent.KEYCODE_HEADSETHOOK && key.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false
                    if (key.action == KeyEvent.ACTION_UP) {
                        if (controller.state.value?.phase == CallPhase.Incoming) startActivity(CallActivity.intent(this@CallService).setAction(CallActivity.ANSWER)) else controller.hangUp()
                    }
                    return true
                }
            })
            setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE).setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            isActive = true
        }
        var answeredQuietly = false
        var captioning = false
        scope.launch {
            var shown: List<Any?> = emptyList()
            controller.state.collect { call ->
                if (call == null || call.phase == CallPhase.Ended) return@collect finishUp(audio, call)
                if (call.phase == CallPhase.Incoming && !answeredQuietly && call.person != null && CallPrefs.load(this@CallService).quietReply && CallExtras.quiet(this@CallService, Calls.session, call.userId)) {
                    answeredQuietly = true
                    Calls.session?.let { s -> Calls.run { CallExtras.message(s, call.userId, getString(R.string.tg_call_quiet_text)) } }
                }
                if (call.phase == CallPhase.Active && !captioning && CallPrefs.load(this@CallService).captions) {
                    captioning = true
                    CallCaptions.start(this@CallService)
                }
                val minutes = CallPrefs.load(this@CallService).timer
                if (call.phase == CallPhase.Active && !timed && minutes > 0) {
                    timed = true
                    scope.launch {
                        delay(minutes * 60_000L)
                        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 150, 200), -1))
                    }
                }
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
                val look = listOf(call.phase == CallPhase.Incoming, call.person?.name, call.camera, CallNotice.silenced)
                if (look != shown) {
                    shown = look
                    front(CallNotice.build(this@CallService, call), phoneOnly = call.phase == CallPhase.Incoming)
                }
            }
        }
    }

    /** While it rings, turning the phone on its face stops the ringing. A phone that lies face down already is left ringing. */
    private fun watchFaceDown(controller: CallController) {
        val sensors = getSystemService(SensorManager::class.java)
        val gravity = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        var wasUp = false
        turn = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (controller.state.value?.phase != CallPhase.Incoming) { sensors.unregisterListener(this); return }
                if (e.values[2] > -3) wasUp = true
                else if (wasUp && e.values[2] < -8.5 && !CallNotice.silenced) silence()
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }.also { sensors.registerListener(it, gravity, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    private fun finishUp(audio: CallAudio, call: CallUi?) {
        CallExtras.sendAfter()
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
            if (projecting) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        runCatching { startForeground(CallNotice.ID, n, t); type = t }
            // Adding the microphone from the background is refused: the type it already has stays.
            .onFailure { runCatching { startForeground(CallNotice.ID, n, if (type != 0) type else ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL) } }
    }

    override fun onDestroy() {
        scope.cancel()
        CallCaptions.stop()
        CallNotice.silenced = false
        self = null
        battery?.let { runCatching { unregisterReceiver(it) } }
        media?.release()
        turn?.let { getSystemService(SensorManager::class.java).unregisterListener(it) }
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
        @SuppressLint("StaticFieldLeak")
        private var self: CallService? = null

        /** Android wants the service declared as a screen capture before the capture starts. */
        fun project(then: () -> Unit) {
            val service = self ?: return
            val call = Calls.controller?.state?.value ?: return
            service.projecting = true
            service.front(CallNotice.build(service, call), phoneOnly = false)
            then()
        }

        /** The page of the call is in front: the service that was refused from the background starts now, with the audio and the microphone. */
        fun ensure(context: Context) {
            val call = Calls.controller?.state?.value ?: return
            if (self == null && call.phase != CallPhase.Ended) runCatching { context.startForegroundService(Intent(context, CallService::class.java)) }
        }

        /** Stops the ring of the incoming call, which goes on waiting. */
        fun silence() {
            val service = self ?: return
            val call = Calls.controller?.state?.value ?: return
            CallNotice.silenced = true
            service.front(CallNotice.build(service, call), phoneOnly = true)
        }

        /** The audio of the running call, for the button of the screen. */
        @Volatile
        @SuppressLint("StaticFieldLeak")
        var current: CallAudio? = null
            private set
    }
}
