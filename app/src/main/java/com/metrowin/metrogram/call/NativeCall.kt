package com.metrowin.metrogram.call

/** The JNI of libmetrocalls.so (scripts/calls/metrocalls.cpp). Pointers are owned by the caller: none is used after stop or captureDestroy. */
internal object NativeCall {
    /** Heard from the threads of tgcalls; the native side finds these methods by name. */
    interface Listener {
        fun onState(state: Int)
        fun onSignalBars(bars: Int)
        fun onRemoteMedia(muted: Boolean, video: Int)
        fun onSignaling(data: ByteArray)
        fun onRemoteBattery(low: Boolean)
        fun onStopped(log: String)
    }

    @JvmStatic external fun versions(): Array<String>
    @JvmStatic external fun maxLayer(): Int
    @JvmStatic external fun create(
        version: String, outgoing: Boolean, key: ByteArray, p2p: Boolean, maxLayer: Int, customParameters: String, servers: Array<CallEndpoint>,
        logPath: String, statePath: String, network: Int, micMuted: Boolean, dataSaving: Int, listener: Listener,
    ): Long
    @JvmStatic external fun signaling(call: Long, data: ByteArray)
    @JvmStatic external fun mute(call: Long, muted: Boolean)
    @JvmStatic external fun network(call: Long, type: Int)
    @JvmStatic external fun relayId(call: Long): Long
    @JvmStatic external fun lowBattery(call: Long, low: Boolean)
    @JvmStatic external fun remoteSink(call: Long, sink: Any?)
    @JvmStatic external fun setCapture(call: Long, capture: Long)
    @JvmStatic external fun stop(call: Long)
    @JvmStatic external fun captureCreate(device: String, screen: Boolean): Long
    @JvmStatic external fun captureSwitch(capture: Long, front: Boolean)
    @JvmStatic external fun captureActive(capture: Long, active: Boolean)
    @JvmStatic external fun captureSink(capture: Long, sink: Any?)
    @JvmStatic external fun captureDestroy(capture: Long)

    interface GroupListener {
        fun onPayload(source: Int, json: String)
        fun onConnected(on: Boolean)
        fun onLevels(sources: IntArray, levels: FloatArray)
    }

    @JvmStatic external fun groupCreate(screencast: Boolean, capture: Long, logPath: String, listener: GroupListener): Long
    @JvmStatic external fun groupPayload(group: Long)
    @JvmStatic external fun groupResponse(group: Long, json: String)
    @JvmStatic external fun groupMute(group: Long, muted: Boolean)
    @JvmStatic external fun groupCapture(group: Long, capture: Long)
    @JvmStatic external fun groupSources(group: Long, sources: IntArray, users: LongArray)
    @JvmStatic external fun groupVideos(group: Long, endpoints: Array<String>, audio: IntArray, users: LongArray, groups: Array<String>, quality: IntArray)
    @JvmStatic external fun groupSink(group: Long, endpoint: String, sink: Any?)
    @JvmStatic external fun groupVolume(group: Long, source: Int, volume: Double)
    @JvmStatic external fun groupStop(group: Long)
}
