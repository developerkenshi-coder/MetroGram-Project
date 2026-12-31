package com.metrowin.metrogram.call

import android.content.Context
import android.view.View

/** One server of a call, as TDLib says it (a Telegram reflector, or a WebRTC STUN/TURN server). The native engine reads these fields by name. */
class CallEndpoint(
    @JvmField val id: Long, @JvmField val ipv4: String, @JvmField val ipv6: String, @JvmField val port: Int,
    @JvmField val reflector: Boolean, @JvmField val peerTag: ByteArray, @JvmField val tcp: Boolean,
    @JvmField val username: String, @JvmField val password: String, @JvmField val turn: Boolean,
)

/** What the media engine needs to start, once the keys are exchanged. */
class CallConfig(
    val version: String, val outgoing: Boolean, val key: ByteArray, val p2p: Boolean, val maxLayer: Int, val customParameters: String,
    val servers: List<CallEndpoint>, val logPath: String, val statePath: String, val network: Int, val micMuted: Boolean, val dataSaving: Int = 0,
)

/** What the engine says while the call runs. It may call from any thread. */
interface CallEvents {
    fun state(state: Int)
    fun signalBars(bars: Int)
    fun remoteMedia(muted: Boolean, video: Boolean)
    fun remoteBattery(low: Boolean) {}
    /** To be sent to the other side through TDLib. */
    fun signaling(data: ByteArray)
}

/** The states of the engine, in the order of `tgcalls::State`. */
object EngineState {
    const val WAIT_INIT = 0
    const val WAIT_INIT_ACK = 1
    const val ESTABLISHED = 2
    const val FAILED = 3
    const val RECONNECTING = 4
}

/** The camera of this phone, shown to itself and sent into the call. */
interface CallCamera {
    fun flip(front: Boolean)
    fun preview(view: View?)
    fun close()
}

interface CallSession {
    fun signaling(data: ByteArray)
    fun mute(muted: Boolean)
    fun network(type: Int)
    fun camera(camera: CallCamera?)
    fun remoteView(view: View?)
    fun relayId(): Long
    fun lowBattery(low: Boolean) {}
    /** Ends the engine; [done] comes with its debug log. */
    fun stop(done: (String) -> Unit)
}

/** The media part of calls (tgcalls and WebRTC, built by scripts/calls/build.sh). Without it the app offers no calls. */
interface CallEngine {
    val versions: List<String>
    val maxLayer: Int
    fun start(config: CallConfig, events: CallEvents): CallSession
    fun camera(context: Context, front: Boolean): CallCamera
    /** A view that shows video; used by [CallCamera.preview] and [CallSession.remoteView]. */
    fun videoView(context: Context): View
    fun releaseView(view: View) {}
    /** The screen of this phone as a source of video, with the permission the person just gave; null when the engine cannot. */
    fun screen(context: Context, permission: android.content.Intent): CallCamera? = null
    /** The media part of a group call, or of the sharing of the screen in one ([screen] is then its source); null when the engine cannot. */
    fun group(screen: CallCamera?, logPath: String, events: GroupEvents): GroupSession? = null
}

/** What the engine of a group call says. It may call from any thread. */
interface GroupEvents {
    /** What the server needs to let this phone in: the audio source of this phone and the description of the connection. */
    fun payload(audioSource: Int, json: String)
    fun connected(on: Boolean) {}
    /** How loud each audio source is now; 0 is this phone. */
    fun levels(sources: IntArray, levels: FloatArray) {}
}

interface GroupSession {
    fun payload()
    fun response(json: String)
    fun mute(muted: Boolean)
    fun camera(camera: CallCamera?)
    fun sources(owners: Map<Int, Long>)
    fun videos(asks: List<VideoAsk>)
    /** Where the video of [endpoint] is drawn; null to stop drawing it. */
    fun video(endpoint: String, view: View?)
    /** 1.0 is the voice as it arrives. */
    fun volume(source: Int, volume: Double)
    fun stop()
}
