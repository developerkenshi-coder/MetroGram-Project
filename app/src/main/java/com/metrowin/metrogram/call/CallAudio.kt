package com.metrowin.metrogram.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where the voice of the call comes out. */
enum class AudioRoute { Earpiece, Speaker, Bluetooth, Wired }

/** Headphones first, then Bluetooth, then the speaker for a video call and the earpiece for a voice call. */
fun preferredRoute(available: Set<AudioRoute>, video: Boolean): AudioRoute = when {
    AudioRoute.Wired in available -> AudioRoute.Wired
    AudioRoute.Bluetooth in available -> AudioRoute.Bluetooth
    video || AudioRoute.Earpiece !in available -> AudioRoute.Speaker
    else -> AudioRoute.Earpiece
}

/** The audio of the phone while a call runs: the mode, the focus, the route, the tones of an outgoing call and the screen turned off at the ear. */
class CallAudio(private val context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val _route = MutableStateFlow(AudioRoute.Earpiece)
    val route: StateFlow<AudioRoute> = _route
    private var available = setOf<AudioRoute>()
    private var video = false
    /** The person picked a route: a new device still takes over, as on a phone call. */
    private var chosen: AudioRoute? = null
    private var tones: ToneGenerator? = null
    private var tone = 0
    private var focus: AudioFocusRequest? = null
    private var proximity: PowerManager.WakeLock? = null
    private var active = false
    /** The headphones or the Bluetooth of the call went away: the voice would come out of the phone for all to hear. */
    var lostHeadphones: () -> Unit = {}

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh(changed = true)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh(changed = true)
    }

    fun start(video: Boolean) {
        if (active) return
        active = true
        this.video = video
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .build().also { am.requestAudioFocus(it) }
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        am.registerAudioDeviceCallback(devices, null)
        refresh(changed = true)
    }

    fun stop() {
        if (!active) return
        active = false
        tone(0)
        am.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else @Suppress("DEPRECATION") {
            am.stopBluetoothSco()
            am.isBluetoothScoOn = false
            am.isSpeakerphoneOn = false
        }
        am.mode = AudioManager.MODE_NORMAL
        focus?.let { am.abandonAudioFocusRequest(it) }
        focus = null
        hold(false)
        chosen = null
    }

    /** The routes to choose from, in the order the button goes through them. */
    fun routes(): List<AudioRoute> = AudioRoute.entries.filter { it in available }

    fun pick(to: AudioRoute) {
        if (to !in available) return
        chosen = to
        apply(to)
    }

    fun next() {
        val all = routes()
        if (all.isEmpty()) return
        chosen = all[(all.indexOf(_route.value) + 1) % all.size]
        apply(chosen!!)
    }

    private fun outputs(): Array<AudioDeviceInfo> = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

    private fun routeOf(type: Int): AudioRoute? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.Earpiece
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.Speaker
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> AudioRoute.Bluetooth
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRoute.Wired
        else -> null
    }

    private fun refresh(changed: Boolean) {
        val before = available
        available = outputs().mapNotNull { routeOf(it.type) }.toSet().let { if (AudioRoute.Wired in it) it - AudioRoute.Earpiece else it }
        if (changed && (available != before || chosen == null)) chosen = null
        val headsets = setOf(AudioRoute.Wired, AudioRoute.Bluetooth)
        if (before.any { it in headsets } && available.none { it in headsets }) lostHeadphones()
        apply(chosen?.takeIf { it in available } ?: preferredRoute(available, video))
    }

    private fun apply(to: AudioRoute) {
        _route.value = to
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                am.availableCommunicationDevices.firstOrNull { routeOf(it.type) == to }?.let(am::setCommunicationDevice)
            } else @Suppress("DEPRECATION") {
                if (to == AudioRoute.Bluetooth) { am.startBluetoothSco(); am.isBluetoothScoOn = true } else { am.stopBluetoothSco(); am.isBluetoothScoOn = false }
                am.isSpeakerphoneOn = to == AudioRoute.Speaker
            }
        }
        hold(to == AudioRoute.Earpiece && !video)
    }

    private fun hold(on: Boolean) {
        val power = context.getSystemService(PowerManager::class.java)
        if (on && proximity == null && power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proximity = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "metrogram:call").also { it.acquire(60 * 60 * 1000L) }
        } else if (!on) {
            proximity?.takeIf { it.isHeld }?.release()
            proximity = null
        }
    }

    /** One of the tones of [ToneGenerator] (ring back, busy), 0 for silence. */
    fun tone(which: Int) {
        if (which == tone) return
        tone = which
        tones?.release()
        tones = null
        if (which != 0) tones = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70).also { it.startTone(which) } }.getOrNull()
    }

    companion object {
        /** The kind of the network, as `tgcalls::NetworkType` numbers it. */
        fun networkType(context: Context): Int {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val c = cm.getNetworkCapabilities(cm.activeNetwork) ?: return 0
            return when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 6
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 7
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 5
                else -> 0
            }
        }
    }
}
