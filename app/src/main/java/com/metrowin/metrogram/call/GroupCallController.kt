package com.metrowin.metrogram.call

import android.content.Context
import android.content.Intent
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** What the controller needs from the phone. */
class GroupEnv(
    val engine: () -> CallEngine?,
    val camera: (CallEngine, Boolean) -> CallCamera?,
    val logPath: (String) -> String,
    val now: () -> Long,
)

/**
 * The group calls (video chats) of one account: which chats have one, and the one this phone is in. TDLib is the truth about the participants; the engine
 * carries voice and video. Everything runs on [scope], which must be single threaded.
 */
class GroupCallController(
    private val scope: CoroutineScope,
    private val td: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val person: suspend (TdApi.MessageSender) -> CallPerson,
    private val env: GroupEnv,
) {
    private val _state = MutableStateFlow<GroupUi?>(null)
    /** The call this phone is in (or has just left); null when none. */
    val state: StateFlow<GroupUi?> = _state
    /** The video chat of each chat, as TDLib says it. */
    val chats = MutableStateFlow<Map<Long, TdApi.VideoChat>>(emptyMap())
    val calls = MutableStateFlow<Map<Int, TdApi.GroupCall>>(emptyMap())
    val names = MutableStateFlow<Map<Long, CallPerson>>(emptyMap())

    private var session: GroupSession? = null
    private var sharing: GroupSession? = null
    private var camera: CallCamera? = null
    private var screen: CallCamera? = null
    private var front = true
    /** The server said this phone is in: from then on "not joined" means that it was put out. */
    private var confirmed = false
    private var source = 0
    private val loud = HashMap<Long, Long>()
    private val views = HashMap<String, View>()

    val busy get() = _state.value.let { it != null && it.phase != GroupPhase.Ended }

    fun onUpdate(u: TdApi.Object) {
        when (u) {
            is TdApi.UpdateNewChat -> u.chat.videoChat?.let { chat(u.chat.id, it) }
            is TdApi.UpdateChatVideoChat -> scope.launch { chat(u.chatId, u.videoChat) }
            is TdApi.UpdateGroupCall -> scope.launch { call(u.groupCall) }
            is TdApi.UpdateGroupCallParticipant -> scope.launch { participant(u.groupCallId, u.participant) }
        }
    }

    private fun chat(chatId: Long, video: TdApi.VideoChat) = chats.update { if (video.groupCallId == 0) it - chatId else it + (chatId to video) }

    private fun call(call: TdApi.GroupCall) {
        calls.update { it + (call.id to call) }
        val ui = _state.value?.takeIf { it.call.id == call.id && it.phase != GroupPhase.Ended } ?: return
        _state.value = ui.copy(call = call)
        if (ui.call.scheduledStartDate != 0 && call.scheduledStartDate == 0 && call.isActive) return connect()
        if (call.isJoined) confirmed = true
        when {
            !call.isActive && call.scheduledStartDate == 0 -> finish(GroupEnd.Ended)
            call.needRejoin && confirmed -> connect()
            !call.isJoined && confirmed -> finish(GroupEnd.Left)
        }
    }

    /** The banner of a chat asks for the call it does not know yet. */
    fun load(groupCallId: Int) {
        if (groupCallId in calls.value) return
        scope.launch { (td(TdApi.GetGroupCall(groupCallId)) as? TdApi.GroupCall)?.let(::call) }
    }

    /** Starts a video chat now, or schedules it for [at] (seconds). The id of the call, 0 when Telegram refused. */
    suspend fun create(chatId: Long, title: String, at: Int): Int =
        (td(TdApi.CreateVideoChat(chatId, title, at, false)) as? TdApi.GroupCallId)?.id ?: 0

    fun startScheduled(groupCallId: Int) = scope.launch { td(TdApi.StartScheduledVideoChat(groupCallId)) }

    fun join(chatId: Long, groupCallId: Int) {
        val on = _state.value?.takeIf { it.phase != GroupPhase.Ended }
        if (on?.call?.id == groupCallId) return
        if (on != null) leave()
        // The page is there at once: it closes itself when there is no state.
        val waiting = GroupUi(chatId, TdApi.GroupCall().apply { id = groupCallId; title = ""; recentSpeakers = emptyArray() })
        _state.value = waiting
        scope.launch {
            val call = td(TdApi.GetGroupCall(groupCallId)) as? TdApi.GroupCall
            // Left, or another one joined, while Telegram answered.
            if (_state.value !== waiting) return@launch
            if (call == null) return@launch finish(GroupEnd.Failed)
            calls.update { it + (call.id to call) }
            _state.value = GroupUi(chatId, call)
            // A stream sent with a key (RTMP) is not WebRTC: this engine has no player for it.
            if (call.isRtmpStream) finish(GroupEnd.Unsupported) else if (call.scheduledStartDate == 0) connect()
        }
    }

    private fun connect() {
        val ui = _state.value ?: return
        val engine = env.engine() ?: return finish(GroupEnd.Unsupported)
        confirmed = false
        session?.stop()
        _state.value = ui.copy(phase = GroupPhase.Joining, people = emptyList(), speaking = emptySet())
        var made: GroupSession? = null
        made = runCatching {
            engine.group(null, env.logPath("group-${ui.call.id}"), object : GroupEvents {
                override fun payload(audioSource: Int, json: String) { scope.launch { if (made === session) enter(audioSource, json) } }
                override fun connected(on: Boolean) { scope.launch { if (made === session) link(on) } }
                override fun levels(sources: IntArray, levels: FloatArray) { scope.launch { if (made === session) heard(sources, levels) } }
            })
        }.getOrNull()
        session = made ?: return finish(GroupEnd.Unsupported)
        camera?.let { made.camera(it) }
        made.payload()
    }

    private suspend fun enter(audioSource: Int, json: String) {
        val ui = _state.value ?: return
        val mine = session
        source = audioSource
        val answer = td(TdApi.JoinVideoChat(ui.call.id, null, TdApi.GroupCallJoinParameters(audioSource, json, ui.muted, ui.camera), ""))
        if (mine !== session) return
        if (answer !is TdApi.Text) return finish(GroupEnd.Failed)
        if (isBroadcast(answer.text)) {
            td(TdApi.LeaveGroupCall(ui.call.id))
            return finish(GroupEnd.Unsupported)
        }
        session?.response(answer.text)
        session?.mute(_state.value?.muted != false)
        td(TdApi.LoadGroupCallParticipants(ui.call.id, 100))
    }

    private fun link(on: Boolean) = change {
        it.copy(phase = if (on) GroupPhase.Connected else if (it.phase == GroupPhase.Joining) GroupPhase.Joining else GroupPhase.Reconnecting)
    }

    private inline fun change(to: (GroupUi) -> GroupUi) {
        val ui = _state.value?.takeIf { it.phase != GroupPhase.Ended } ?: return
        _state.value = to(ui)
    }

    private fun participant(groupCallId: Int, p: TdApi.GroupCallParticipant) {
        val ui = _state.value?.takeIf { it.call.id == groupCallId && it.phase != GroupPhase.Ended } ?: return
        val before = ui.people.firstOrNull { it.participantId.key == p.participantId.key }
        var next = ui.copy(people = upsert(ui.people, p))
        // An administrator just muted this phone: the microphone closes here too.
        if (p.isCurrentUser && p.isMutedForAllUsers && before?.isMutedForAllUsers == false && !next.muted) {
            session?.mute(true)
            next = next.copy(muted = true)
        }
        _state.value = next
        if (!p.isCurrentUser && p.order.isNotEmpty()) {
            val volume = if (p.isMutedForCurrentUser) 0.0 else p.volumeLevel / 10000.0
            if (p.audioSourceId != 0) session?.volume(p.audioSourceId, volume)
        }
        media(next)
        val id = p.participantId.key
        if (id !in names.value) scope.launch {
            val who = person(p.participantId)
            names.update { it + (id to who) }
        }
    }

    private fun media(ui: GroupUi) {
        session?.sources(audioSources(ui.people))
        session?.videos(videoAsks(ui))
        val shown = tiles(ui).map { it.key }.toSet()
        views.forEach { (endpoint, view) -> if (endpoint != MY_VIDEO && endpoint in shown) session?.video(endpoint, view) }
    }

    private fun heard(sources: IntArray, levels: FloatArray) {
        val ui = _state.value ?: return
        val time = env.now()
        speakingNow(sources, levels, ui).forEach { loud[it] = time }
        loud.values.removeAll { time - it > 1_000 }
        val now = loud.keys.toSet()
        if (now == ui.speaking) return
        change { it.copy(speaking = now) }
        // TDLib shows who speaks to the others, and orders them, from what the clients tell.
        val mine = ui.me?.participantId?.key
        ((now - ui.speaking) + (ui.speaking - now)).forEach { id ->
            val from = if (id == mine) 0 else ui.people.firstOrNull { it.participantId.key == id }?.audioSourceId ?: return@forEach
            scope.launch { td(TdApi.SetGroupCallParticipantIsSpeaking(ui.call.id, from, id in now)) }
        }
    }

    /** The microphone button: open or close it; muted by an administrator, raise or lower the hand. */
    fun toggleMic() {
        val ui = _state.value?.takeIf { it.phase != GroupPhase.Ended } ?: return
        val me = ui.me ?: return
        if (ui.silenced) {
            scope.launch { td(TdApi.ToggleGroupCallParticipantIsHandRaised(ui.call.id, me.participantId, !me.isHandRaised)) }
            return
        }
        val muted = !ui.muted
        session?.mute(muted)
        _state.value = ui.copy(muted = muted)
        scope.launch { td(TdApi.ToggleGroupCallParticipantIsMuted(ui.call.id, me.participantId, muted)) }
    }

    fun muteOther(p: TdApi.GroupCallParticipant, muted: Boolean) = onCall { td(TdApi.ToggleGroupCallParticipantIsMuted(it, p.participantId, muted)) }

    fun lowerHand(p: TdApi.GroupCallParticipant) = onCall { td(TdApi.ToggleGroupCallParticipantIsHandRaised(it, p.participantId, false)) }

    /** [level] from 1 to 20000, 10000 as it arrives. */
    fun volume(p: TdApi.GroupCallParticipant, level: Int) {
        val to = level.coerceIn(1, 20_000)
        session?.volume(p.audioSourceId, to / 10_000.0)
        onCall { td(TdApi.SetGroupCallParticipantVolumeLevel(it, p.participantId, to)) }
    }

    private fun onCall(work: suspend (Int) -> Unit) {
        val id = _state.value?.takeIf { it.phase != GroupPhase.Ended }?.call?.id ?: return
        scope.launch { work(id) }
    }

    fun toggleCamera() {
        val ui = _state.value?.takeIf { it.phase != GroupPhase.Ended } ?: return
        if (camera == null) {
            if (!ui.call.canEnableVideo) return
            val engine = env.engine() ?: return
            camera = runCatching { env.camera(engine, front) }.getOrNull() ?: return
            session?.camera(camera)
            views[MY_VIDEO]?.let { camera?.preview(it) }
        } else {
            session?.camera(null)
            camera?.close()
            camera = null
        }
        _state.value = ui.copy(camera = camera != null)
        onCall { td(TdApi.ToggleGroupCallIsMyVideoEnabled(it, camera != null)) }
    }

    fun flipCamera() {
        front = !front
        camera?.flip(front)
    }

    fun shareScreen(context: Context, permission: Intent) {
        val ui = _state.value?.takeIf { it.phase != GroupPhase.Ended } ?: return
        val engine = env.engine() ?: return
        if (sharing != null) return
        val capture = runCatching { engine.screen(context, permission) }.getOrNull() ?: return
        var made: GroupSession? = null
        made = runCatching {
            engine.group(capture, env.logPath("screen-${ui.call.id}"), object : GroupEvents {
                override fun payload(audioSource: Int, json: String) {
                    scope.launch {
                        if (made !== sharing) return@launch
                        val answer = td(TdApi.StartGroupCallScreenSharing(ui.call.id, audioSource, json))
                        if (made !== sharing) return@launch
                        if (answer is TdApi.Text) made?.response(answer.text) else stopScreen()
                    }
                }
            })
        }.getOrNull()
        if (made == null) return capture.close()
        screen = capture
        sharing = made
        _state.value = ui.copy(screen = true)
        made.payload()
    }

    fun stopScreen() {
        val on = sharing ?: return
        sharing = null
        on.stop()
        screen?.close()
        screen = null
        onCall { td(TdApi.EndGroupCallScreenSharing(it)) }
        change { it.copy(screen = false) }
    }

    fun pin(key: String) {
        change { it.copy(pinned = if (it.pinned == key) "" else key) }
        _state.value?.let(::media)
    }

    /** The screen says where each video is drawn (null: no longer). */
    fun view(key: String, view: View?) {
        if (view == null) views.remove(key) else views[key] = view
        if (key == MY_VIDEO) camera?.preview(view)
        else session?.video(key, view)
    }

    suspend fun inviteLink(canSpeak: Boolean): String? {
        val id = _state.value?.call?.id ?: return null
        return (td(TdApi.GetVideoChatInviteLink(id, canSpeak)) as? TdApi.HttpUrl)?.url
    }

    fun leave() {
        val ui = _state.value?.takeIf { it.phase != GroupPhase.Ended } ?: return
        confirmed = false
        finish(GroupEnd.Left)
        if (ui.call.scheduledStartDate == 0) scope.launch { td(TdApi.LeaveGroupCall(ui.call.id)) }
    }

    /** For everyone; only an administrator may. */
    fun endForAll() = onCall {
        if (td(TdApi.EndGroupCall(it)) !is TdApi.Error) finish(GroupEnd.Ended)
    }

    private fun finish(end: GroupEnd) {
        confirmed = false
        sharing?.stop()
        sharing = null
        screen?.close()
        screen = null
        session?.stop()
        session = null
        camera?.close()
        camera = null
        loud.clear()
        change { it.copy(phase = GroupPhase.Ended, end = end, camera = false, screen = false, speaking = emptySet()) }
    }

    fun dismiss() {
        if (!busy) _state.value = null
    }
}
