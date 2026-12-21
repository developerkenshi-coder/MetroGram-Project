package com.metrowin.metrogram.call

import android.view.View
import com.metrowin.metrogram.telegram.TgFace
import com.metrowin.metrogram.telegram.TgRisk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

enum class CallPhase { Requesting, Waiting, Ringing, Incoming, Connecting, Active, Reconnecting, Ending, Ended }

/** Why a call ended, as the screen says it. */
enum class CallEnd { Ended, Declined, Missed, Disconnected, Failed, Privacy, Unavailable, Busy, Outdated }

class CallPerson(val name: String, val face: TgFace?)

/** The one call of the app, as the screen and the service see it. */
data class CallUi(
    val id: Int, val userId: Long, val person: CallPerson?, val outgoing: Boolean, val video: Boolean,
    val phase: CallPhase,
    val emojis: List<String> = emptyList(),
    /** When the talk started, on [CallController]'s clock; 0 before. */
    val since: Long = 0,
    val micMuted: Boolean = false, val camera: Boolean = false, val front: Boolean = true,
    val remoteMuted: Boolean = false, val remoteVideo: Boolean = false,
    val bars: Int = -1,
    val end: CallEnd? = null,
    /** The server asks how the call went. */
    val rate: Boolean = false,
    /** The video of this phone goes to the other side (false while the person only looks at themselves). */
    val sharing: Boolean = true,
    /** The video that goes is the screen. */
    val screen: Boolean = false,
    val remoteLowBattery: Boolean = false,
    val info: CallInfo = CallInfo(),
    /** The engine version and whether the two phones may talk directly. */
    val link: String = "",
    /** The person asked, for this call, to go through the servers of Telegram and not show their address. */
    val relayOnly: Boolean = false,
)

/** What this phone knows about the other person, shown while the call rings and runs. */
data class CallInfo(
    val contact: Boolean = true,
    /** The card of a stranger. */
    val risk: TgRisk? = null,
    /** The question only the real person can answer, written by the user for this contact. */
    val secret: String = "",
    /** The line the caller wrote just before calling. */
    val reason: String = "",
)

/** What the controller needs from the phone; the tests give made-up ones. */
class CallEnv(
    val clock: () -> Long,
    /** A file for the engine's own log, sent to Telegram only when it asks, and deleted right after. */
    val logFile: (Int) -> File,
    val stateFile: File,
    val network: () -> Int,
    val options: () -> CallOptions = { CallOptions() },
    val info: suspend (Long, Boolean) -> CallInfo = { _, _ -> CallInfo() },
    /** A call left the line: for the missed call notification and the diagnostics. */
    val ended: (CallUi) -> Unit = {},
)

/**
 * The signaling of one-to-one calls through TDLib, and the life of the media engine. One call at a time: a second incoming one is refused as busy.
 * Every method runs on [scope], which must be single threaded (the main thread in the app).
 */
class CallController(
    private val scope: CoroutineScope,
    private val td: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val person: suspend (Long) -> CallPerson,
    private val engine: () -> CallEngine?,
    private val env: CallEnv,
    private val camera: (CallEngine, Boolean) -> CallCamera,
) {
    private val _state = MutableStateFlow<CallUi?>(null)
    val state: StateFlow<CallUi?> = _state.asStateFlow()

    private var session: CallSession? = null
    private var cam: CallCamera? = null
    private var remoteView: View? = null
    private var localView: View? = null
    private val early = HashMap<Int, MutableList<ByteArray>>()
    /** The person hung up before TDLib said the id of the new call. */
    private var cancelRequested = false

    val available get() = engine() != null
    val busy get() = _state.value.let { it != null && it.phase != CallPhase.Ended }

    private fun versions(e: CallEngine) = e.versions.filter { it != "11.0.0" }.toTypedArray()
    private fun protocol(e: CallEngine) = TdApi.CallProtocol(true, true, MIN_LAYER, e.maxLayer, versions(e))

    private fun edit(f: (CallUi) -> CallUi) { _state.value = _state.value?.let(f) }

    fun onUpdate(update: TdApi.Object) {
        // Without the media library this phone leaves the calls to the other devices of the account.
        if (engine() == null) return
        when (update) {
            is TdApi.UpdateCall -> scope.launch { onCall(update.call) }
            is TdApi.UpdateNewCallSignalingData -> scope.launch {
                val s = session
                if (s != null && _state.value?.id == update.callId) s.signaling(update.data) else early.getOrPut(update.callId) { mutableListOf() }.add(update.data)
            }
        }
    }

    /** A call to [userId]. */
    fun start(userId: Long, video: Boolean) {
        val e = engine() ?: return
        if (busy) return
        cancelRequested = false
        _state.value = CallUi(NO_ID, userId, null, outgoing = true, video = video, phase = CallPhase.Requesting, camera = video, sharing = !env.options().previewFirst)
        scope.launch {
            val who = person(userId)
            edit { if (it.userId == userId && it.outgoing) it.copy(person = who) else it }
            val info = env.info(userId, true)
            edit { if (it.userId == userId && it.outgoing) it.copy(info = info) else it }
        }
        scope.launch {
            val full = td(TdApi.GetUserFullInfo(userId)) as? TdApi.UserFullInfo
            val refused = when {
                full == null -> null
                full.hasPrivateCalls -> CallEnd.Privacy
                !full.canBeCalled -> CallEnd.Unavailable
                else -> null
            }
            if (refused != null) return@launch finish(refused)
            if (cancelRequested) return@launch finish(CallEnd.Ended)
            if (video) openCamera(e)
            when (val r = td(TdApi.CreateCall(userId, protocol(e), video))) {
                is TdApi.CallId -> if (cancelRequested) td(TdApi.DiscardCall(r.id, false, "", 0, video, 0)) else edit { if (it.id == NO_ID) it.copy(id = r.id) else it }
                is TdApi.Error -> finish(if ("PRIVACY" in r.message) CallEnd.Privacy else if ("VERSION" in r.message) CallEnd.Outdated else CallEnd.Failed)
                else -> finish(CallEnd.Failed)
            }
        }
    }

    private suspend fun onCall(call: TdApi.Call) {
        val cur = _state.value
        val mine = cur != null && (cur.id == call.id || (cur.id == NO_ID && call.isOutgoing && cur.userId == call.userId))
        if (!mine) {
            if (call.state !is TdApi.CallStatePending) return
            if (busy) {
                td(TdApi.DiscardCall(call.id, false, "", 0, call.isVideo, 0))
                return
            }
            // A call of this phone always starts here: an unknown outgoing one belongs to another device.
            if (call.isOutgoing) return
            _state.value = CallUi(call.id, call.userId, null, outgoing = false, video = call.isVideo, phase = CallPhase.Incoming)
            val who = person(call.userId)
            edit { if (it.id == call.id) it.copy(person = who) else it }
            val info = env.info(call.userId, false)
            edit { if (it.id == call.id) it.copy(info = info) else it }
            return
        }
        if (cur!!.phase == CallPhase.Ended) return
        if (cur.id == NO_ID) edit { it.copy(id = call.id) }
        when (val s = call.state) {
            is TdApi.CallStatePending -> if (call.isOutgoing) edit { it.copy(phase = if (s.isReceived) CallPhase.Ringing else if (s.isCreated) CallPhase.Waiting else CallPhase.Requesting) }
            is TdApi.CallStateExchangingKeys -> edit { it.copy(phase = CallPhase.Connecting) }
            is TdApi.CallStateReady -> ready(call, s)
            is TdApi.CallStateHangingUp -> edit { it.copy(phase = CallPhase.Ending) }
            is TdApi.CallStateDiscarded -> {
                val end = when (s.reason) {
                    is TdApi.CallDiscardReasonDeclined -> if (call.isOutgoing) CallEnd.Declined else CallEnd.Ended
                    is TdApi.CallDiscardReasonMissed -> CallEnd.Missed
                    is TdApi.CallDiscardReasonDisconnected -> CallEnd.Disconnected
                    else -> CallEnd.Ended
                }
                finish(end, s.needRating, s.needDebugInformation, s.needLog)
            }
            is TdApi.CallStateError -> {
                val m = s.error.message
                finish(if ("PRIVACY" in m) CallEnd.Privacy else if ("BUSY" in m) CallEnd.Busy else if ("VERSION" in m) CallEnd.Outdated else CallEnd.Failed)
            }
        }
    }

    private fun ready(call: TdApi.Call, s: TdApi.CallStateReady) {
        if (session != null) return
        val e = engine() ?: return hangUp()
        val own = versions(e)
        val version = s.protocol.libraryVersions.firstOrNull { it in own } ?: return run { hangUp(); finish(CallEnd.Outdated) }
        val cur = _state.value ?: return
        val options = env.options()
        val p2p = !cur.relayOnly && s.allowP2p && s.protocol.udpP2p && (cur.info.contact || !options.shieldStrangers)
        edit { it.copy(phase = CallPhase.Connecting, emojis = s.emojis.toList(), link = "tgcalls $version, ${if (p2p) "p2p" else "relay"}") }
        val config = CallConfig(
            version, call.isOutgoing, s.encryptionKey, p2p, s.protocol.maxLayer, s.customParameters,
            s.servers.map(::endpoint), env.logFile(call.id).path, env.stateFile.path, env.network(), cur.micMuted, options.dataSaving,
        )
        val id = call.id
        val events = object : CallEvents {
            override fun state(state: Int) { scope.launch { if (_state.value?.id == id) engineState(state) } }
            override fun signalBars(bars: Int) { scope.launch { if (_state.value?.id == id) edit { it.copy(bars = bars) } } }
            override fun remoteMedia(muted: Boolean, video: Boolean) { scope.launch { if (_state.value?.id == id) edit { it.copy(remoteMuted = muted, remoteVideo = video) } } }
            override fun remoteBattery(low: Boolean) { scope.launch { if (_state.value?.id == id) edit { it.copy(remoteLowBattery = low) } } }
            override fun signaling(data: ByteArray) { scope.launch { td(TdApi.SendCallSignalingData(id, data)) } }
        }
        val started = runCatching { e.start(config, events) }.getOrNull() ?: return run { hangUp(); finish(CallEnd.Failed) }
        session = started
        remoteView?.let(started::remoteView)
        if (cur.camera) { openCamera(e); if (_state.value?.sharing == true) started.camera(cam) }
        early.remove(id)?.forEach(started::signaling)
    }

    private fun engineState(state: Int) {
        val cur = _state.value ?: return
        if (cur.phase == CallPhase.Ended || cur.phase == CallPhase.Ending) return
        when (state) {
            EngineState.ESTABLISHED -> edit { it.copy(phase = CallPhase.Active, since = if (it.since > 0) it.since else env.clock()) }
            EngineState.RECONNECTING -> edit { it.copy(phase = CallPhase.Reconnecting) }
            EngineState.FAILED -> hangUp(disconnected = true)
            else -> edit { it.copy(phase = if (it.since > 0) CallPhase.Reconnecting else CallPhase.Connecting) }
        }
    }

    fun accept() {
        val cur = _state.value ?: return
        val e = engine() ?: return
        if (cur.phase != CallPhase.Incoming) return
        edit { it.copy(phase = CallPhase.Connecting, camera = cur.video, sharing = !env.options().previewFirst) }
        if (cur.video) openCamera(e)
        scope.launch {
            val r = td(TdApi.AcceptCall(cur.id, protocol(e)))
            if (r is TdApi.Error) finish(CallEnd.Failed)
        }
    }

    /** Hang up, decline or cancel. */
    fun hangUp(disconnected: Boolean = false) {
        val cur = _state.value ?: return
        if (cur.phase == CallPhase.Ending || cur.phase == CallPhase.Ended) return
        if (cur.id == NO_ID) {
            cancelRequested = true
            return finish(CallEnd.Ended)
        }
        val duration = if (cur.since > 0) ((env.clock() - cur.since) / 1000).toInt() else 0
        val relay = session?.relayId() ?: 0
        edit { it.copy(phase = CallPhase.Ending) }
        scope.launch {
            val r = td(TdApi.DiscardCall(cur.id, disconnected, "", duration, cur.video, relay))
            if (r is TdApi.Error) finish(CallEnd.Ended)
        }
    }

    private fun finish(end: CallEnd, rate: Boolean = false, debug: Boolean = false, log: Boolean = false) {
        val cur = _state.value ?: return
        if (cur.phase == CallPhase.Ended) return
        _state.value = cur.copy(phase = CallPhase.Ended, end = end, rate = rate, camera = false, remoteVideo = false)
        early.remove(cur.id)
        cam?.close()
        cam = null
        env.ended(_state.value!!)
        val s = session
        session = null
        val file = env.logFile(cur.id)
        val input = TdApi.InputCallDiscarded(cur.id)
        if (s == null) file.delete() else s.stop { debugLog ->
            scope.launch {
                if (debug && debugLog.isNotEmpty()) td(TdApi.SendCallDebugInformation(input, debugLog))
                // TDLib reads the file while it uploads it: it is only deleted once the request is answered.
                if (log && file.length() > 0) td(TdApi.SendCallLog(input, TdApi.InputFileLocal(file.path)))
                file.delete()
            }
        }
    }

    fun rate(stars: Int, problems: List<TdApi.CallProblem>, comment: String) {
        val cur = _state.value ?: return
        scope.launch { td(TdApi.SendCallRating(TdApi.InputCallDiscarded(cur.id), stars, comment.take(500), problems.toTypedArray())) }
        dismiss()
    }

    /** The ended call leaves the screen. */
    fun dismiss() {
        if (_state.value?.phase == CallPhase.Ended) _state.value = null
    }

    fun toggleMic() {
        val muted = !(_state.value ?: return).micMuted
        edit { it.copy(micMuted = muted) }
        session?.mute(muted)
    }

    fun toggleCamera() {
        val cur = _state.value ?: return
        val e = engine() ?: return
        if (cur.phase == CallPhase.Ended) return
        val on = !cur.camera || cur.screen
        session?.camera(null)
        cam?.close()
        cam = null
        edit { it.copy(camera = on, screen = false, sharing = !env.options().previewFirst) }
        if (!on) return
        openCamera(e)
        if (_state.value?.sharing == true) session?.camera(cam)
    }

    /** The person looked at themselves and lets the other side see. */
    fun show() {
        if (_state.value?.camera != true) return
        edit { it.copy(sharing = true) }
        session?.camera(cam)
    }

    /** The screen of this phone takes the place of the camera; [permission] is what Android answered. */
    fun shareScreen(context: android.content.Context, permission: android.content.Intent) {
        val cur = _state.value ?: return
        val e = engine() ?: return
        if (cur.phase == CallPhase.Ended) return
        val screen = e.screen(context, permission) ?: return
        session?.camera(null)
        cam?.close()
        cam = screen
        screen.preview(localView)
        edit { it.copy(camera = true, screen = true, sharing = true) }
        session?.camera(screen)
    }

    fun hideIp() = edit { it.copy(relayOnly = !it.relayOnly) }

    fun lowBattery(low: Boolean) { session?.lowBattery(low) }

    fun flipCamera() {
        if (_state.value?.screen == true) return
        val front = !(_state.value ?: return).front
        edit { it.copy(front = front) }
        cam?.flip(front)
    }

    fun networkChanged() { session?.network(env.network()) }

    /** The screen hands over its video views and takes them back with null. */
    fun views(remote: View?, local: View?) {
        remoteView = remote
        localView = local
        session?.remoteView(remote)
        cam?.preview(local)
    }

    private fun openCamera(e: CallEngine) {
        if (cam != null) return
        cam = runCatching { camera(e, _state.value?.front ?: true) }.getOrNull()?.also { it.preview(localView) }
        if (cam == null) edit { it.copy(camera = false) }
    }

    private fun endpoint(s: TdApi.CallServer): CallEndpoint {
        val reflector = s.type as? TdApi.CallServerTypeTelegramReflector
        val web = s.type as? TdApi.CallServerTypeWebrtc
        return CallEndpoint(
            s.id, s.ipAddress, s.ipv6Address, s.port, reflector != null, reflector?.peerTag ?: ByteArray(0), reflector?.isTcp == true,
            web?.username.orEmpty(), web?.password.orEmpty(), web?.supportsTurn == true,
        )
    }

    companion object {
        private const val NO_ID = 0
        private const val MIN_LAYER = 65
    }
}
