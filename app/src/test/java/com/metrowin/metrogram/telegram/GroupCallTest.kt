package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.call.CallCamera
import com.metrowin.metrogram.call.CallConfig
import com.metrowin.metrogram.call.CallEngine
import com.metrowin.metrogram.call.CallEvents
import com.metrowin.metrogram.call.CallPerson
import com.metrowin.metrogram.call.CallSession
import com.metrowin.metrogram.call.GroupCallController
import com.metrowin.metrogram.call.GroupEnd
import com.metrowin.metrogram.call.GroupEnv
import com.metrowin.metrogram.call.GroupEvents
import com.metrowin.metrogram.call.GroupPhase
import com.metrowin.metrogram.call.GroupSession
import com.metrowin.metrogram.call.GroupUi
import com.metrowin.metrogram.call.VideoAsk
import com.metrowin.metrogram.call.isBroadcast
import com.metrowin.metrogram.call.ssrcGroups
import com.metrowin.metrogram.call.tiles
import com.metrowin.metrogram.call.upsert
import com.metrowin.metrogram.call.videoAsks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupCallTest {
    private fun person(user: Long, order: String = "1", me: Boolean = false, source: Int = user.toInt(), camera: String? = null, muted: Boolean = false, selfUnmute: Boolean = true) =
        TdApi.GroupCallParticipant().apply {
            participantId = TdApi.MessageSenderUser(user); this.order = order; isCurrentUser = me; audioSourceId = source; volumeLevel = 10_000
            isMutedForAllUsers = muted; canUnmuteSelf = selfUnmute
            videoInfo = camera?.let { TdApi.GroupCallParticipantVideoInfo(arrayOf(TdApi.GroupCallVideoSourceGroup("FID", intArrayOf(-1, 7))), it, false) }
        }

    private fun call(change: TdApi.GroupCall.() -> Unit = {}) = TdApi.GroupCall().apply { id = 5; title = "t"; isActive = true; canEnableVideo = true; change() }

    private class Engine : CallEngine {
        val log = mutableListOf<String>()
        var events: GroupEvents? = null
        override val versions = emptyList<String>()
        override val maxLayer = 0
        override fun start(config: CallConfig, events: CallEvents): CallSession = error("not used")
        override fun camera(context: android.content.Context, front: Boolean): CallCamera = error("not used")
        override fun videoView(context: android.content.Context): android.view.View = error("not used")
        override fun group(screen: CallCamera?, logPath: String, events: GroupEvents): GroupSession {
            this.events = events
            return object : GroupSession {
                override fun payload() { events.payload(42, "{}") }
                override fun response(json: String) { log += "response $json" }
                override fun mute(muted: Boolean) { log += "mute $muted" }
                override fun camera(camera: CallCamera?) {}
                override fun sources(owners: Map<Int, Long>) { log += "sources $owners" }
                override fun videos(asks: List<VideoAsk>) {}
                override fun video(endpoint: String, view: android.view.View?) {}
                override fun volume(source: Int, volume: Double) { log += "volume $source $volume" }
                override fun stop() { log += "stop" }
            }
        }
    }

    private inner class World(var call: TdApi.GroupCall, var join: TdApi.Object = TdApi.Text("answer")) {
        val engine = Engine()
        val asked = mutableListOf<TdApi.Function<*>>()
        var time = 0L
        val controller = GroupCallController(
            CoroutineScope(Dispatchers.Unconfined),
            td = { f ->
                asked += f
                when (f) {
                    is TdApi.GetGroupCall -> call
                    is TdApi.JoinVideoChat -> join
                    else -> TdApi.Ok()
                }
            },
            person = { CallPerson("x", null) },
            env = GroupEnv({ engine }, { _, _ -> null }, { it }, { time }),
        )
        val ui get() = controller.state.value!!
        fun hear(p: TdApi.GroupCallParticipant) = controller.onUpdate(TdApi.UpdateGroupCallParticipant(5, p))
        fun joined() {
            controller.join(3, 5)
            hear(person(99, "3", me = true, source = 42))
            engine.events!!.connected(true)
        }
        inline fun <reified T> sent() = asked.filterIsInstance<T>()
    }

    @Test fun `an empty order takes a participant away and the greatest order comes first`() {
        var list = upsert(upsert(emptyList(), person(1, "1")), person(2, "2"))
        assertEquals(listOf(2L, 1L), list.map { (it.participantId as TdApi.MessageSenderUser).userId })
        list = upsert(list, person(2, ""))
        assertEquals(1, list.size)
    }

    @Test fun `source ids go out unsigned and my own camera is never asked from the server`() {
        val ui = GroupUi(3, call(), people = listOf(person(1, camera = "a"), person(9, me = true, camera = "mine")))
        assertEquals("FID:4294967295,7", ssrcGroups(ui.people[0].videoInfo!!))
        assertEquals(listOf("a"), videoAsks(ui).map { it.endpoint })
        assertEquals(listOf("a"), tiles(ui).map { it.key })
    }

    @Test fun `the pinned video comes first and gets the full quality`() {
        val ui = GroupUi(3, call(), people = listOf(person(1, camera = "a"), person(2, camera = "b")), pinned = "b")
        assertEquals("b", tiles(ui).first().key)
        assertEquals(mapOf("a" to 1, "b" to 2), videoAsks(ui).associate { it.endpoint to it.quality })
    }

    @Test fun `a broadcast answer is recognised`() {
        assertTrue(isBroadcast("{\"stream\": true}"))
        assertFalse(isBroadcast("{\"transport\":{}}"))
    }

    @Test fun `joining sends the description of the engine and gives it the answer, muted`() {
        val w = World(call())
        w.joined()
        val join = w.sent<TdApi.JoinVideoChat>().single()
        assertEquals(42, join.joinParameters.audioSourceId)
        assertTrue(join.joinParameters.isMuted)
        assertTrue("response answer" in w.engine.log)
        assertEquals(GroupPhase.Connected, w.ui.phase)
        w.engine.events!!.connected(false)
        assertEquals(GroupPhase.Reconnecting, w.ui.phase)
    }

    @Test fun `a stream sent with a key or a broadcast answer says that it cannot be played`() {
        val rtmp = World(call { isRtmpStream = true })
        rtmp.controller.join(3, 5)
        assertEquals(GroupEnd.Unsupported, rtmp.ui.end)
        assertTrue(rtmp.sent<TdApi.JoinVideoChat>().isEmpty())
        val big = World(call(), TdApi.Text("{\"stream\":true}"))
        big.controller.join(3, 5)
        assertEquals(GroupEnd.Unsupported, big.ui.end)
        assertEquals(1, big.sent<TdApi.LeaveGroupCall>().size)
    }

    @Test fun `a refusal ends the attempt`() {
        val w = World(call(), TdApi.Error(400, "GROUPCALL_INVALID"))
        w.controller.join(3, 5)
        assertEquals(GroupEnd.Failed, w.ui.end)
        assertFalse(w.controller.busy)
    }

    @Test fun `a scheduled call is watched and joined when it starts`() {
        val w = World(call { scheduledStartDate = 100 })
        w.controller.join(3, 5)
        assertTrue(w.sent<TdApi.JoinVideoChat>().isEmpty())
        w.controller.leave()
        assertTrue(w.sent<TdApi.LeaveGroupCall>().isEmpty())
        w.controller.join(3, 5)
        w.controller.onUpdate(TdApi.UpdateGroupCall(call()))
        assertEquals(1, w.sent<TdApi.JoinVideoChat>().size)
    }

    @Test fun `the microphone opens and closes, and muted by an admin only raises the hand`() {
        val w = World(call())
        w.joined()
        w.controller.toggleMic()
        assertFalse(w.ui.muted)
        assertFalse(w.sent<TdApi.ToggleGroupCallParticipantIsMuted>().single().isMuted)
        w.hear(person(99, "3", me = true, source = 42, muted = true, selfUnmute = false))
        assertTrue(w.ui.muted)
        assertTrue(w.ui.silenced)
        assertEquals("mute true", w.engine.log.last { it.startsWith("mute") })
        w.controller.toggleMic()
        assertTrue(w.sent<TdApi.ToggleGroupCallParticipantIsHandRaised>().single().isHandRaised)
    }

    @Test fun `voices are played with their volume, and who speaks is told to the others`() {
        val w = World(call())
        w.joined()
        w.hear(person(1, "2", source = 11).apply { volumeLevel = 5_000 })
        assertTrue("volume 11 0.5" in w.engine.log)
        assertEquals("sources {11=1}", w.engine.log.last { it.startsWith("sources") })
        w.engine.events!!.levels(intArrayOf(11), floatArrayOf(0.8f))
        assertEquals(setOf(1L), w.ui.speaking)
        w.time = 2_000
        w.engine.events!!.levels(intArrayOf(11), floatArrayOf(0f))
        assertTrue(w.ui.speaking.isEmpty())
        assertEquals(listOf(true, false), w.sent<TdApi.SetGroupCallParticipantIsSpeaking>().map { it.isSpeaking })
    }

    @Test fun `the end of the call, being put out and leaving all close the engine`() {
        val ended = World(call())
        ended.joined()
        ended.controller.onUpdate(TdApi.UpdateGroupCall(call { isActive = false }))
        assertEquals(GroupEnd.Ended, ended.ui.end)
        assertEquals("stop", ended.engine.log.last())

        val out = World(call())
        out.joined()
        out.controller.onUpdate(TdApi.UpdateGroupCall(call { isJoined = true }))
        out.controller.onUpdate(TdApi.UpdateGroupCall(call { isJoined = false }))
        assertEquals(GroupEnd.Left, out.ui.end)

        val left = World(call())
        left.joined()
        left.controller.leave()
        assertEquals(1, left.sent<TdApi.LeaveGroupCall>().size)
        left.controller.dismiss()
        assertEquals(null, left.controller.state.value)
    }

    @Test fun `the page has a state at once, before Telegram answers`() {
        val never = kotlinx.coroutines.CompletableDeferred<TdApi.Object>()
        val c = GroupCallController(CoroutineScope(Dispatchers.Unconfined), { never.await() }, { CallPerson("x", null) }, GroupEnv({ null }, { _, _ -> null }, { it }, { 0L }))
        c.join(3, 5)
        assertEquals(GroupPhase.Joining, c.state.value?.phase)
        c.leave()
        assertEquals(GroupEnd.Left, c.state.value?.end)
    }

    @Test fun `a request to rejoin joins again`() {
        val w = World(call())
        w.joined()
        w.controller.onUpdate(TdApi.UpdateGroupCall(call { isJoined = true }))
        w.controller.onUpdate(TdApi.UpdateGroupCall(call { needRejoin = true }))
        assertEquals(2, w.sent<TdApi.JoinVideoChat>().size)
    }
}
