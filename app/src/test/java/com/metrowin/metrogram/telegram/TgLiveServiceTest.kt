package com.metrowin.metrogram.telegram

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The service of the live location: it needs the permission for the place and a provider that is on, shows a notification that says how many shares run, and lets go of the place when it ends. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgLiveServiceTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val lm: LocationManager get() = app.getSystemService(LocationManager::class.java)

    private fun start(): org.robolectric.android.controller.ServiceController<TgLiveService> {
        val c = Robolectric.buildService(TgLiveService::class.java, Intent(app, TgLiveService::class.java)).create()
        c.startCommand(0, 1)
        return c
    }

    @Test fun withoutThePermissionForThePlaceItStopsAtOnce() {
        val c = start()
        assertTrue(shadowOf(c.get()).isStoppedBySelf)
        assertNotNull(shadowOf(c.get()).lastForegroundNotification)
        c.destroy()
    }

    @Test fun withThePermissionButNoProviderOnItStopsToo() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        shadowOf(lm).setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        val c = start()
        assertTrue(shadowOf(c.get()).isStoppedBySelf)
        c.destroy()
    }

    @Test fun withThePermissionAndAProviderItListensAndTheEndLetsGo() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val c = start()
        assertFalse(shadowOf(c.get()).isStoppedBySelf)
        assertEquals(1, shadowOf(lm).locationUpdateListeners.size)
        val n = shadowOf(c.get()).lastForegroundNotification
        assertEquals(TgLiveService.ID, shadowOf(c.get()).lastForegroundNotificationId)
        assertEquals(TgLiveService.CHANNEL, n.channelId)
        assertEquals(1, n.actions.size)
        c.destroy()
        assertEquals(0, shadowOf(lm).locationUpdateListeners.size)
    }

    @Test fun theNotificationNamesNoChatAndHidesItsWordsOnTheLockScreen() {
        val c = start()
        val n = shadowOf(c.get()).lastForegroundNotification
        assertEquals(android.app.Notification.VISIBILITY_PRIVATE, n.visibility)
        assertNotNull(n.publicVersion)
        assertNull(n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.takeIf { it.contains("Ada") })
        c.destroy()
    }

    @Test fun ensureStartsNothingWhenNoShareRuns() {
        TgLiveService.ensure(app as Context)
        assertNull(shadowOf(app).nextStartedService)
    }

    /** The crash of the real phone: the system gives up after half a minute and answers with no place at all. */
    @Test fun aSourceThatAnswersNoPlaceSaysSoAndDoesNotCrash() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        var answers = 0
        var got: android.location.Location? = android.location.Location("x")
        TgOut.place(app) { answers++; got = it }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(60))
        assertEquals(1, answers)
        assertNull(got)
    }

    @Test fun stopAsksTheSystemToStopTheService() {
        TgLiveService.stop(app)
        assertNotNull(shadowOf(app).nextStoppedService)
    }
}
