package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgSmartWakeTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val closed = Job()
    private var woke = 0

    @After fun end() = scope.cancel()

    @Test fun theChargerPluggedInLooksAtTheLineAndAClosedSessionStopsIt() {
        TgSmartWake(app, scope, closed) { woke++ }
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(1, woke)
        // The session ends: the receiver is gone, a second plug looks at nothing.
        closed.complete()
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(1, woke)
    }
}
