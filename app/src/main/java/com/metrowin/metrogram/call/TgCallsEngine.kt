package com.metrowin.metrogram.call

import android.content.Context
import android.view.View
import org.telegram.messenger.voip.VideoCapturerDevice
import org.webrtc.ContextUtils
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/** [CallEngine] on tgcalls and WebRTC. */
class TgCallsEngine private constructor() : CallEngine {
    private val egl by lazy { EglBase.create().also { VideoCapturerDevice.eglContext = it.eglBaseContext } }

    // 11.0.0 is left out, as Telegram X does.
    override val versions by lazy { NativeCall.versions().filter { it != "11.0.0" } }
    override val maxLayer by lazy { NativeCall.maxLayer() }

    override fun start(config: CallConfig, events: CallEvents): CallSession {
        egl
        val session = Session(events)
        session.ptr = NativeCall.create(
            config.version, config.outgoing, config.key, config.p2p, config.maxLayer, config.customParameters, config.servers.toTypedArray(),
            config.logPath, config.statePath, config.network, config.micMuted, config.dataSaving, session,
        )
        check(session.ptr != 0L) { "no engine for ${config.version}" }
        return session
    }

    override fun camera(context: Context, front: Boolean): CallCamera {
        egl
        return Camera(NativeCall.captureCreate(if (front) "front" else "back", false), front).also { NativeCall.captureActive(it.ptr, true) }
    }

    override fun screen(context: Context, permission: android.content.Intent): CallCamera {
        egl
        VideoCapturerDevice.projection = permission
        return Camera(NativeCall.captureCreate("screen", true), false).also { NativeCall.captureActive(it.ptr, true) }
    }

    override fun videoView(context: Context): View = SurfaceViewRenderer(context).apply {
        init(egl.eglBaseContext, null)
        setEnableHardwareScaler(true)
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
    }

    override fun releaseView(view: View) {
        (view as? SurfaceViewRenderer)?.release()
    }

    override fun group(screen: CallCamera?, logPath: String, events: GroupEvents): GroupSession? {
        egl
        val group = Group(events)
        group.ptr = NativeCall.groupCreate(screen != null, (screen as? Camera)?.ptr ?: 0L, logPath, group)
        return group.takeIf { it.ptr != 0L }
    }

    private class Group(private val events: GroupEvents) : GroupSession, NativeCall.GroupListener {
        @Volatile var ptr = 0L

        private inline fun alive(use: (Long) -> Unit) = synchronized(this) { if (ptr != 0L) use(ptr) }

        override fun payload() = alive { NativeCall.groupPayload(it) }
        override fun response(json: String) = alive { NativeCall.groupResponse(it, json) }
        override fun mute(muted: Boolean) = alive { NativeCall.groupMute(it, muted) }
        override fun camera(camera: CallCamera?) = alive { NativeCall.groupCapture(it, (camera as? Camera)?.ptr ?: 0L) }
        override fun sources(owners: Map<Int, Long>) = alive { NativeCall.groupSources(it, owners.keys.toIntArray(), owners.values.toLongArray()) }
        override fun videos(asks: List<VideoAsk>) = alive { ptr ->
            NativeCall.groupVideos(
                ptr, asks.map { it.endpoint }.toTypedArray(), asks.map { it.audio }.toIntArray(), asks.map { it.person }.toLongArray(),
                asks.map { it.groups }.toTypedArray(), asks.map { it.quality }.toIntArray(),
            )
        }
        override fun video(endpoint: String, view: View?) = alive { NativeCall.groupSink(it, endpoint, view) }
        override fun volume(source: Int, volume: Double) = alive { NativeCall.groupVolume(it, source, volume) }
        override fun stop() = alive {
            ptr = 0L
            NativeCall.groupStop(it)
        }

        override fun onPayload(source: Int, json: String) = events.payload(source, json)
        override fun onConnected(on: Boolean) = events.connected(on)
        override fun onLevels(sources: IntArray, levels: FloatArray) = events.levels(sources, levels)
    }

    private class Session(private val events: CallEvents) : CallSession, NativeCall.Listener {
        @Volatile var ptr = 0L
        @Volatile private var done: ((String) -> Unit)? = null

        private inline fun alive(use: (Long) -> Unit) = synchronized(this) { if (ptr != 0L) use(ptr) }

        override fun signaling(data: ByteArray) = alive { NativeCall.signaling(it, data) }
        override fun mute(muted: Boolean) = alive { NativeCall.mute(it, muted) }
        override fun network(type: Int) = alive { NativeCall.network(it, type) }
        override fun camera(camera: CallCamera?) = alive { NativeCall.setCapture(it, (camera as? Camera)?.ptr ?: 0L) }
        override fun remoteView(view: View?) = alive { NativeCall.remoteSink(it, view) }
        override fun lowBattery(low: Boolean) = alive { NativeCall.lowBattery(it, low) }
        override fun relayId(): Long = synchronized(this) { if (ptr != 0L) NativeCall.relayId(ptr) else 0L }
        override fun stop(done: (String) -> Unit) = alive {
            this.done = done
            ptr = 0L
            NativeCall.stop(it)
        }

        override fun onState(state: Int) = events.state(state)
        override fun onSignalBars(bars: Int) = events.signalBars(bars)
        // tgcalls::VideoState: 0 inactive, 1 paused, 2 active.
        override fun onRemoteMedia(muted: Boolean, video: Int) = events.remoteMedia(muted, video == 2)
        override fun onSignaling(data: ByteArray) = events.signaling(data)
        override fun onRemoteBattery(low: Boolean) = events.remoteBattery(low)
        override fun onStopped(log: String) { done?.invoke(log) }
    }

    private class Camera(var ptr: Long, private var front: Boolean) : CallCamera {
        private var view: SurfaceViewRenderer? = null

        override fun flip(front: Boolean) {
            if (ptr == 0L) return
            this.front = front
            NativeCall.captureSwitch(ptr, front)
            NativeCall.captureActive(ptr, true)
            view?.setMirror(front)
        }

        override fun preview(view: View?) {
            if (ptr == 0L) return
            this.view = view as? SurfaceViewRenderer
            this.view?.setMirror(front)
            NativeCall.captureSink(ptr, this.view)
        }

        override fun close() {
            if (ptr == 0L) return
            NativeCall.captureSink(ptr, null)
            NativeCall.captureDestroy(ptr)
            ptr = 0L
        }
    }

    companion object {
        /** Null when the library is not in this APK: scripts/calls/build.sh was not run for this ABI. */
        fun load(context: Context): TgCallsEngine? = runCatching {
            System.loadLibrary("metrocalls")
            ContextUtils.initialize(context.applicationContext)
            TgCallsEngine()
        }.getOrNull()
    }
}
