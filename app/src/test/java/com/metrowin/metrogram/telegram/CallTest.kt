package com.metrowin.metrogram.telegram

import android.content.Context
import android.view.View
import org.telegram.messenger.voip.PlaybackTap
import com.metrowin.metrogram.call.zoneOfPhone
import com.metrowin.metrogram.call.monthOf
import com.metrowin.metrogram.call.CallMonth
import androidx.compose.ui.test.onAllNodesWithTag
import com.metrowin.metrogram.call.CallOptions
import com.metrowin.metrogram.call.CallInfo
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.metrowin.metrogram.call.AudioRoute
import com.metrowin.metrogram.call.CallActions
import com.metrowin.metrogram.call.CallCamera
import com.metrowin.metrogram.call.CallConfig
import com.metrowin.metrogram.call.CallController
import com.metrowin.metrogram.call.CallEnd
import com.metrowin.metrogram.call.CallEngine
import com.metrowin.metrogram.call.CallEnv
import com.metrowin.metrogram.call.CallEvents
import com.metrowin.metrogram.call.CallPerson
import com.metrowin.metrogram.call.CallPhase
import com.metrowin.metrogram.call.CallScreen
import com.metrowin.metrogram.call.CallSession
import com.metrowin.metrogram.call.CallUi
import com.metrowin.metrogram.call.EngineState
import com.metrowin.metrogram.call.preferredRoute
import com.metrowin.metrogram.call.talkTime
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeEngine : CallEngine {
    override val versions = listOf("11.0.0", "9.0.0")
    override val maxLayer = 92
    var config: CallConfig? = null
    var events: CallEvents? = null
    val heard = mutableListOf<ByteArray>()
    var muted = false
    var stopped = false
    var cameraOpen = false

    override fun start(config: CallConfig, events: CallEvents): CallSession {
        this.config = config
        this.events = events
        return object : CallSession {
            override fun signaling(data: ByteArray) { heard += data }
            override fun mute(muted: Boolean) { this@FakeEngine.muted = muted }
            override fun network(type: Int) {}
            override fun camera(camera: CallCamera?) {}
            override fun remoteView(view: View?) {}
            override fun relayId() = 7L
            override fun stop(done: (String) -> Unit) { stopped = true; done("log") }
        }
    }

    override fun camera(context: Context, front: Boolean) = error("not used")
    override fun videoView(context: Context) = View(context)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w480dp-h800dp")
class CallTest {
    @get:Rule val compose = createComposeRule()

    private val engine = FakeEngine()
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var now = 1_000L
    private var full = TdApi.UserFullInfo().apply { canBeCalled = true }
    private val calls = CallController(
        CoroutineScope(Dispatchers.Unconfined),
        td = { f -> sent += f; when (f) { is TdApi.GetUserFullInfo -> full; is TdApi.CreateCall -> TdApi.CallId(5); else -> TdApi.Ok() } },
        person = { CallPerson("Ada", null) },
        engine = { engine },
        env = CallEnv({ now }, { File("build/call-test.log") }, File("build/call-state"), { 6 }),
        camera = { _, _ -> object : CallCamera { override fun flip(front: Boolean) {}; override fun preview(view: View?) {}; override fun close() { engine.cameraOpen = false } }.also { engine.cameraOpen = true } },
    )

    private fun update(id: Int, state: TdApi.CallState, outgoing: Boolean = false, video: Boolean = false, user: Long = 42) =
        calls.onUpdate(TdApi.UpdateCall(TdApi.Call(id, 0, user, outgoing, video, state)))

    private fun ready() = TdApi.CallStateReady(
        TdApi.CallProtocol(true, true, 65, 92, arrayOf("9.0.0")),
        arrayOf(TdApi.CallServer(1, "1.2.3.4", "", 443, TdApi.CallServerTypeTelegramReflector(byteArrayOf(1, 2), false))),
        "", ByteArray(256), arrayOf("a", "b", "c", "d"), true, false, "{}",
    )

    private val call get() = calls.state.value!!

    @Test
    fun incomingCallIsAcceptedTalkedAndHungUp() {
        update(3, TdApi.CallStatePending(true, false), video = false)
        assertEquals(CallPhase.Incoming, call.phase)
        assertEquals("Ada", call.person?.name)
        // Signaling that comes before the engine exists is kept for it.
        calls.onUpdate(TdApi.UpdateNewCallSignalingData(3, byteArrayOf(9)))
        calls.accept()
        val accept = sent.filterIsInstance<TdApi.AcceptCall>().single()
        assertArrayEquals(arrayOf("9.0.0"), accept.protocol.libraryVersions)
        update(3, ready())
        assertEquals("9.0.0", engine.config!!.version)
        assertTrue(engine.config!!.servers.single().reflector)
        assertArrayEquals(byteArrayOf(9), engine.heard.single())
        engine.events!!.state(EngineState.ESTABLISHED)
        assertEquals(CallPhase.Active, call.phase)
        calls.toggleMic()
        assertTrue(engine.muted)
        engine.events!!.signaling(byteArrayOf(1))
        assertEquals(1, sent.filterIsInstance<TdApi.SendCallSignalingData>().size)
        engine.events!!.state(EngineState.RECONNECTING)
        assertEquals(CallPhase.Reconnecting, call.phase)
        engine.events!!.state(EngineState.ESTABLISHED)
        now += 65_000
        calls.hangUp()
        val discard = sent.filterIsInstance<TdApi.DiscardCall>().single()
        assertEquals(65, discard.duration)
        assertEquals(7L, discard.connectionId)
        update(3, TdApi.CallStateDiscarded(TdApi.CallDiscardReasonHungUp(), true, true, false))
        assertEquals(CallPhase.Ended, call.phase)
        assertTrue(call.rate)
        assertTrue(engine.stopped)
        assertEquals("log", sent.filterIsInstance<TdApi.SendCallDebugInformation>().single().debugInformation)
        calls.rate(2, listOf(TdApi.CallProblemEcho()), "x")
        assertEquals(2, sent.filterIsInstance<TdApi.SendCallRating>().single().rating)
        assertNull(calls.state.value)
    }

    @Test
    fun outgoingCallRingsAndASecondIncomingOneIsBusy() {
        calls.start(42, video = false)
        assertEquals(5, call.id)
        update(5, TdApi.CallStatePending(true, true), outgoing = true)
        assertEquals(CallPhase.Ringing, call.phase)
        update(6, TdApi.CallStatePending(true, false), user = 7)
        assertEquals(6, sent.filterIsInstance<TdApi.DiscardCall>().single().callId)
        assertEquals(5, call.id)
        update(5, TdApi.CallStateDiscarded(TdApi.CallDiscardReasonDeclined(), false, false, false), outgoing = true)
        assertEquals(CallEnd.Declined, call.end)
    }

    @Test
    fun privacyStopsTheCallBeforeItIsMade() {
        full = TdApi.UserFullInfo().apply { hasPrivateCalls = true }
        calls.start(42, video = false)
        assertEquals(CallEnd.Privacy, call.end)
        assertTrue(sent.none { it is TdApi.CreateCall })
    }

    @Test
    fun anOutgoingCallOfAnotherDeviceIsLeftAlone() {
        update(8, TdApi.CallStatePending(true, false), outgoing = true)
        assertNull(calls.state.value)
    }

    @Test
    fun routesAndClock() {
        assertEquals(AudioRoute.Earpiece, preferredRoute(setOf(AudioRoute.Earpiece, AudioRoute.Speaker), video = false))
        assertEquals(AudioRoute.Speaker, preferredRoute(setOf(AudioRoute.Earpiece, AudioRoute.Speaker), video = true))
        assertEquals(AudioRoute.Bluetooth, preferredRoute(setOf(AudioRoute.Speaker, AudioRoute.Bluetooth), video = true))
        assertEquals(AudioRoute.Wired, preferredRoute(setOf(AudioRoute.Bluetooth, AudioRoute.Wired), video = false))
        assertEquals("1:05", talkTime(65))
        assertEquals("1:00:01", talkTime(3601))
    }

    @Test
    fun theScreenHidesTheNameWhenLockedAndItsButtonsAct() {
        var answered = 0
        val actions = CallActions({ answered++ }, {}, {}, {}, {}, {}, { _, _, _ -> }, {})
        compose.setContent { CallScreen(CallUi(1, 42, CallPerson("Ada", null), false, false, CallPhase.Incoming), true, AudioRoute.Earpiece, { 0L }, null, actions) }
        compose.onNodeWithTag("call:name").assertTextEquals("Telegram call")
        compose.onNodeWithTag("call:answer").performClick()
        compose.waitForIdle()
        assertEquals(1, answered)
    }

    @Test
    fun strangersGoThroughTheServersAndTheVideoWaitsToBeShown() {
        val missed = mutableListOf<CallUi>()
        val shy = CallController(
            CoroutineScope(Dispatchers.Unconfined),
            td = { f -> sent += f; TdApi.Ok() },
            person = { CallPerson("Eve", null) },
            engine = { engine },
            env = CallEnv(
                { now }, { File("build/call-test.log") }, File("build/call-state"), { 6 },
                options = { CallOptions(dataSaving = 2, previewFirst = true) },
                info = { _, _ -> CallInfo(contact = false) },
                ended = { missed += it },
            ),
            camera = { _, _ -> object : CallCamera { override fun flip(front: Boolean) {}; override fun preview(view: View?) {}; override fun close() {} } },
        )
        shy.onUpdate(TdApi.UpdateCall(TdApi.Call(9, 0, 42, false, true, TdApi.CallStatePending(true, false))))
        shy.accept()
        assertEquals(false, shy.state.value!!.sharing)
        shy.onUpdate(TdApi.UpdateCall(TdApi.Call(9, 0, 42, false, true, ready())))
        assertEquals(false, engine.config!!.p2p)
        assertEquals(2, engine.config!!.dataSaving)
        shy.show()
        assertTrue(shy.state.value!!.sharing)
        shy.onUpdate(TdApi.UpdateCall(TdApi.Call(9, 0, 42, false, true, TdApi.CallStateDiscarded(TdApi.CallDiscardReasonHungUp(), false, false, false))))
        assertEquals(1, missed.size)
    }

    @Test
    fun aMessageInsteadOfAnswering() {
        val written = mutableListOf<String>()
        val actions = CallActions({}, {}, {}, {}, {}, {}, { _, _, _ -> }, {}, message = { written += it })
        compose.setContent { CallScreen(CallUi(1, 42, CallPerson("Ada", null), false, false, CallPhase.Incoming, info = CallInfo(secret = "Our dog?", reason = "dinner")), false, AudioRoute.Earpiece, { 0L }, null, actions) }
        compose.onNodeWithTag("call:secret").assertExists()
        compose.onNodeWithTag("call:reason").assertExists()
        compose.onNodeWithTag("call:reply").performClick()
        compose.onAllNodesWithTag("call:quick")[0].performClick()
        compose.waitForIdle()
        assertEquals(1, written.size)
    }

    @Test
    fun whatIsKeptAboutAPersonSurvivesAndTheMonthAddsUp() {
        val local = TgLocal()
        local.addTodo(7, " the keys ")
        local.addTodo(7, "the keys")
        local.editCall(7) { it.copy(emergency = true, gain = 200) }
        val back = TgLocalData.fromJson(local.data.value.toJson())
        assertEquals(TgContactCall(listOf("the keys"), 0, true, 200), back.calls[7L])
        local.removeTodo(7, "the keys")
        local.editCall(7) { TgContactCall() }
        assertTrue(local.data.value.calls.isEmpty())

        fun talk(chat: Long, at: Int, seconds: Int) = TdApi.Message().apply { chatId = chat; date = at; content = TdApi.MessageCall(0, false, TdApi.CallDiscardReasonHungUp(), seconds) }
        val month = monthOf(listOf(talk(1, 100, 60), talk(2, 100, 90), talk(1, 101, 60), talk(2, 5, 999)), since = 50)
        assertEquals(CallMonth(3, 210, listOf(1L, 2L)), month)
    }

    @Test
    fun theHourOfACountryIsSaidOnlyWhenItHasOne() {
        assertEquals("Europe/Rome", zoneOfPhone("39 333 1234567")?.id)
        assertEquals("Europe/Paris", zoneOfPhone("+33 6 12 34 56 78")?.id)
        assertNull(zoneOfPhone("1 202 555 0100"))
        assertNull(zoneOfPhone(""))
    }

    @Test
    fun aVoiceIsHeardAndMadeLouder() {
        val buffer = java.nio.ByteBuffer.allocateDirect(320).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        repeat(160) { buffer.putShort(it * 2, 20_000) }
        PlaybackTap.reset()
        PlaybackTap.muted = true
        PlaybackTap.recorded(buffer, 320)
        assertEquals(0, PlaybackTap.mine)
        assertTrue(PlaybackTap.heard > 0)
        PlaybackTap.gain = 2f
        PlaybackTap.samples(buffer, 320, 16_000, 1)
        assertEquals(1, PlaybackTap.theirs)
        assertEquals(Short.MAX_VALUE, buffer.getShort(0))
        PlaybackTap.reset()
    }
}
