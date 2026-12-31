package com.metrowin.metrogram.call

import org.drinkless.tdlib.TdApi

/**
 * The made-up video chat of the demo: "Hiking club" (chat 3) has one running; "Makers forum" (chat 6) can start or schedule one. [say] sends the updates.
 * Only what [GroupCallController] asks is answered; everything else is left to the demo of Telegram (null).
 */
class DemoGroupCall(private val say: (TdApi.Object) -> Unit) {
    private var call = groupCall(77, "Ridge walk plans")
    private var chatId = 3L
    private val people = LinkedHashMap<Long, TdApi.GroupCallParticipant>()

    private fun groupCall(number: Int, name: String) = TdApi.GroupCall().apply {
        id = number; title = name; isActive = true; isVideoChat = true; canBeManaged = true; canEnableVideo = true; participantCount = 4
        recentSpeakers = emptyArray()
    }

    private fun video(endpoint: String) = TdApi.GroupCallParticipantVideoInfo(arrayOf(TdApi.GroupCallVideoSourceGroup("SIM", intArrayOf(1, 2))), endpoint, false)

    private fun participant(user: Long, source: Int, camera: Boolean, me: Boolean = false, muted: Boolean = false, hand: Boolean = false) = TdApi.GroupCallParticipant().apply {
        participantId = TdApi.MessageSenderUser(user); audioSourceId = source; isCurrentUser = me; isHandRaised = hand; volumeLevel = 10_000
        videoInfo = if (camera) video("video$user") else null
        isMutedForAllUsers = muted; canUnmuteSelf = !muted; canBeMutedForAllUsers = !me && !muted; canBeUnmutedForAllUsers = !me && muted
        order = "%03d".format(200 - user)
    }

    private fun tell(p: TdApi.GroupCallParticipant) {
        people[p.participantId.key] = p
        say(TdApi.UpdateGroupCallParticipant(call.id, p))
    }

    // A new object each time, as TDLib sends.
    private fun state(change: TdApi.GroupCall.() -> Unit) {
        val next = call.let { c ->
            groupCall(c.id, c.title).apply { scheduledStartDate = c.scheduledStartDate; isJoined = c.isJoined; isActive = c.isActive; isMyVideoEnabled = c.isMyVideoEnabled }
        }
        next.change()
        call = next
        say(TdApi.UpdateGroupCall(next))
    }

    private fun change(who: TdApi.MessageSender, change: TdApi.GroupCallParticipant.() -> Unit) {
        val old = people[who.key] ?: return
        val next = participant(who.key, old.audioSourceId, old.videoInfo != null, old.isCurrentUser, old.isMutedForAllUsers, old.isHandRaised)
        next.volumeLevel = old.volumeLevel
        next.isMutedForCurrentUser = old.isMutedForCurrentUser
        next.change()
        tell(next)
    }

    private fun chat(id: Long, video: TdApi.VideoChat) = say(TdApi.UpdateChatVideoChat(id, video))

    fun answer(f: TdApi.Function<*>): TdApi.Object? = when (f) {
        is TdApi.GetChat -> if (f.chatId == 3L || f.chatId == 6L) TdApi.Chat().apply { id = f.chatId; title = ""; type = TdApi.ChatTypeSupergroup(f.chatId, false) } else null
        is TdApi.GetGroupCall -> call
        is TdApi.JoinVideoChat -> TdApi.Text("{}").also {
            people.clear()
            tell(participant(99, f.joinParameters.audioSourceId, camera = false, me = true, muted = false))
            tell(participant(1, 1001, camera = true))
            tell(participant(5, 1005, camera = true, muted = true, hand = true))
            tell(participant(6, 1006, camera = false))
            state { isJoined = true }
        }
        is TdApi.LoadGroupCallParticipants -> TdApi.Ok()
        is TdApi.LeaveGroupCall -> TdApi.Ok().also { state { isJoined = false } }
        is TdApi.EndGroupCall -> TdApi.Ok().also { state { isActive = false; isJoined = false }; chat(chatId, TdApi.VideoChat(0, false, null)) }
        is TdApi.CreateVideoChat -> TdApi.GroupCallId(78).also {
            chatId = f.chatId
            call = groupCall(78, f.title).apply { scheduledStartDate = f.startDate }
            people.clear()
            chat(f.chatId, TdApi.VideoChat(78, false, null))
            say(TdApi.UpdateGroupCall(call))
        }
        is TdApi.StartScheduledVideoChat -> TdApi.Ok().also { state { scheduledStartDate = 0 } }
        is TdApi.ToggleGroupCallParticipantIsMuted -> TdApi.Ok().also {
            change(f.participantId) {
                if (isCurrentUser) isMutedForAllUsers = f.isMuted
                else { isMutedForAllUsers = f.isMuted; canUnmuteSelf = !f.isMuted; canBeMutedForAllUsers = !f.isMuted; canBeUnmutedForAllUsers = f.isMuted; isHandRaised = false }
            }
        }
        is TdApi.ToggleGroupCallParticipantIsHandRaised -> TdApi.Ok().also { change(f.participantId) { isHandRaised = f.isHandRaised } }
        is TdApi.SetGroupCallParticipantVolumeLevel -> TdApi.Ok().also { change(f.participantId) { volumeLevel = f.volumeLevel } }
        is TdApi.SetGroupCallParticipantIsSpeaking -> TdApi.Ok()
        is TdApi.ToggleGroupCallIsMyVideoEnabled -> TdApi.Ok().also { state { isMyVideoEnabled = f.isMyVideoEnabled } }
        is TdApi.StartGroupCallScreenSharing -> TdApi.Text("{}")
        is TdApi.EndGroupCallScreenSharing -> TdApi.Ok()
        is TdApi.GetVideoChatInviteLink -> TdApi.HttpUrl("https://t.me/demo_$chatId?videochat=demo")
        else -> null
    }
}
