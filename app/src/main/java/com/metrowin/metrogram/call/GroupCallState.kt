package com.metrowin.metrogram.call

import org.drinkless.tdlib.TdApi

/** The state of a group call and the rules on it: no Android and no engine here. */

val TdApi.MessageSender.key: Long get() = when (this) {
    is TdApi.MessageSenderUser -> userId
    is TdApi.MessageSenderChat -> chatId
    else -> 0
}

enum class GroupPhase { Joining, Connected, Reconnecting, Ended }
enum class GroupEnd { Left, Ended, Failed, Unsupported }

/** One video that can be shown. [key] is the endpoint of the server. */
data class GroupTile(val key: String, val person: Long, val screen: Boolean, val mine: Boolean, val paused: Boolean)

data class GroupUi(
    val chatId: Long,
    val call: TdApi.GroupCall,
    val phase: GroupPhase = GroupPhase.Joining,
    val end: GroupEnd? = null,
    val people: List<TdApi.GroupCallParticipant> = emptyList(),
    val muted: Boolean = true,
    val camera: Boolean = false,
    val screen: Boolean = false,
    val speaking: Set<Long> = emptySet(),
    val pinned: String = "",
) {
    val me get() = people.firstOrNull { it.isCurrentUser }
    /** Muted by an administrator: the only thing to do is to raise the hand. */
    val silenced get() = me?.let { it.isMutedForAllUsers && !it.canUnmuteSelf } == true

    fun isSpeaking(p: TdApi.GroupCallParticipant) = p.participantId.key in speaking || p.isSpeaking
}

/** A participant with an empty order has left the call. The others stay in the order of TDLib, the greatest first. */
fun upsert(people: List<TdApi.GroupCallParticipant>, p: TdApi.GroupCallParticipant): List<TdApi.GroupCallParticipant> {
    val others = people.filter { it.participantId.key != p.participantId.key }
    return if (p.order.isEmpty()) others else (others + p).sortedByDescending { it.order }
}

/** The videos of the call: the pinned one first, then the screens, then the cameras. My own camera is shown from the phone, not from the server. */
fun tiles(ui: GroupUi): List<GroupTile> = buildList {
    if (ui.camera) add(GroupTile(MY_VIDEO, ui.me?.participantId?.key ?: 0, screen = false, mine = true, paused = false))
    ui.people.forEach { p ->
        p.screenSharingVideoInfo?.let { if (!p.isCurrentUser) add(GroupTile(it.endpointId, p.participantId.key, screen = true, mine = false, paused = it.isPaused)) }
        p.videoInfo?.let { if (!p.isCurrentUser) add(GroupTile(it.endpointId, p.participantId.key, screen = false, mine = false, paused = it.isPaused)) }
    }
}.sortedWith(compareByDescending<GroupTile> { it.key == ui.pinned }.thenByDescending { it.screen })

const val MY_VIDEO = "me"

/** "SIM:1,2,3;FID:1,4", read back by metrocalls.cpp. */
fun ssrcGroups(info: TdApi.GroupCallParticipantVideoInfo): String =
    info.sourceGroups.joinToString(";") { it.semantics + ":" + it.sourceIds.joinToString(",") { id -> id.toUInt().toString() } }

/** A video to receive: the quality is 0 small, 1 medium, 2 full. */
data class VideoAsk(val endpoint: String, val audio: Int, val person: Long, val groups: String, val quality: Int)

fun videoAsks(ui: GroupUi): List<VideoAsk> {
    val shown = tiles(ui).filter { !it.mine }
    return ui.people.filter { !it.isCurrentUser }.flatMap { p ->
        listOfNotNull(p.videoInfo, p.screenSharingVideoInfo).map { v ->
            val quality = if (v.endpointId == ui.pinned || shown.size == 1) 2 else if (shown.size <= 4) 1 else 0
            VideoAsk(v.endpointId, p.audioSourceId, p.participantId.key, ssrcGroups(v), quality)
        }
    }
}

/** Who owns each audio source, so that the engine can play it. */
fun audioSources(people: List<TdApi.GroupCallParticipant>): Map<Int, Long> = buildMap {
    people.filter { !it.isCurrentUser }.forEach { p ->
        if (p.audioSourceId != 0) put(p.audioSourceId, p.participantId.key)
        if (p.screenSharingAudioSourceId != 0) put(p.screenSharingAudioSourceId, p.participantId.key)
    }
}

/** A voice louder than this counts as speaking. Source 0 is this phone. */
const val SPEAKING_LEVEL = 0.1f

fun speakingNow(ssrcs: IntArray, levels: FloatArray, ui: GroupUi): Set<Long> {
    val owners = audioSources(ui.people)
    val mine = ui.me?.participantId?.key
    return ssrcs.indices.filter { levels[it] > SPEAKING_LEVEL }.mapNotNull { if (ssrcs[it] == 0) mine.takeIf { !ui.muted } else owners[ssrcs[it]] }.toSet()
}

/** The server answered that this call must be followed as a broadcast (very large or from a stream key): the engine cannot play it. */
fun isBroadcast(joinResponse: String): Boolean = Regex("\"stream\"\\s*:\\s*true").containsMatchIn(joinResponse)
