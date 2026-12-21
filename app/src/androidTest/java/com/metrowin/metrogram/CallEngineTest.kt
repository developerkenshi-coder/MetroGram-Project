package com.metrowin.metrogram

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.metrowin.metrogram.call.CallConfig
import com.metrowin.metrogram.call.CallEndpoint
import com.metrowin.metrogram.call.CallEvents
import com.metrowin.metrogram.call.TgCallsEngine
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The media library of calls on a real Android: it loads, every version it advertises starts and stops, the camera opens and closes. */
@RunWith(AndroidJUnit4::class)
class CallEngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun startsSpeaksAndStops() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.RECORD_AUDIO)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.CAMERA)
        val engine = TgCallsEngine.load(context)
        assertNotNull(engine)
        engine!!
        assertTrue(engine.maxLayer >= 65)
        assertTrue(engine.versions.isNotEmpty())
        val server = CallEndpoint(1, "127.0.0.1", "", 9, true, ByteArray(16), false, "", "", false)
        for (version in engine.versions) {
            val camera = engine.camera(context, true)
            val session = engine.start(
                CallConfig(
                    version, true, ByteArray(256) { it.toByte() }, false, engine.maxLayer, "", listOf(server),
                    File(context.cacheDir, "call.log").path, File(context.cacheDir, "call.state").path, 6, false,
                ),
                object : CallEvents {
                    override fun state(state: Int) {}
                    override fun signalBars(bars: Int) {}
                    override fun remoteMedia(muted: Boolean, video: Boolean) {}
                    override fun signaling(data: ByteArray) {}
                },
            )
            session.camera(camera)
            camera.flip(false)
            Thread.sleep(1500)
            session.mute(true)
            session.camera(null)
            val stopped = CountDownLatch(1)
            session.stop { stopped.countDown() }
            assertTrue("$version did not stop", stopped.await(15, TimeUnit.SECONDS))
            camera.close()
        }
    }

    /** Two engines of one process talk to each other: the signaling of one is handed to the other, with no server in between. */
    @Test fun twoEnginesConnect() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.RECORD_AUDIO)
        val engine = requireNotNull(TgCallsEngine.load(context))
        val key = ByteArray(256) { (it * 7).toByte() }
        for (version in engine.versions) {
            val sessions = arrayOfNulls<com.metrowin.metrogram.call.CallSession>(2)
            val early = Array(2) { mutableListOf<ByteArray>() }
            val up = CountDownLatch(2)
            fun deliver(to: Int, data: ByteArray) = synchronized(early) { sessions[to]?.signaling(data) ?: run { early[to].add(data) } }
            fun events(me: Int) = object : CallEvents {
                private var counted = false
                override fun state(state: Int) { if (state == com.metrowin.metrogram.call.EngineState.ESTABLISHED && !counted) { counted = true; up.countDown() } }
                override fun signalBars(bars: Int) {}
                override fun remoteMedia(muted: Boolean, video: Boolean) {}
                override fun signaling(data: ByteArray) { deliver(1 - me, data) }
            }
            for (me in 0..1) {
                val session = engine.start(
                    CallConfig(
                        version, me == 0, key, true, engine.maxLayer, "", emptyList(),
                        File(context.cacheDir, "loop$me.log").path, File(context.cacheDir, "loop$me.state").path, 6, false,
                    ),
                    events(me),
                )
                synchronized(early) { sessions[me] = session; early[me].forEach(session::signaling) }
            }
            val connected = up.await(25, TimeUnit.SECONDS)
            val stopped = CountDownLatch(2)
            sessions.forEach { it!!.stop { stopped.countDown() } }
            stopped.await(15, TimeUnit.SECONDS)
            assertTrue("$version did not connect", connected)
            android.util.Log.i("CallLoop", "$version connected")
        }
    }
}
