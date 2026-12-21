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
}
