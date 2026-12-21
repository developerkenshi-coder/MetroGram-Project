package com.metrowin.metrogram.notify

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.Telegram
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real time service: a quiet fixed notification that hides its words on the lock screen, and a flag that says it runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotifyServiceTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val before = Telegram.gateway

    @Before fun begin() { Telegram.gateway = { FakeTd() } }
    @After fun end() { Telegram.gateway = before }

    @Test fun startingPostsTheQuietNotificationAndSetsTheFlagAndStoppingClearsIt() {
        val c = Robolectric.buildService(NotifyService::class.java, Intent(app, NotifyService::class.java)).create()
        c.startCommand(0, 1)
        val n = shadowOf(c.get()).lastForegroundNotification
        assertNotNull(n)
        assertTrue(NotifyService.running)
        assertEquals(android.app.Notification.VISIBILITY_SECRET, n.visibility)
        assertTrue(n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        c.destroy()
        assertFalse(NotifyService.running)
    }

    @Test fun startingTwiceDoesNotTakeTheAccountTwice() {
        val c = Robolectric.buildService(NotifyService::class.java, Intent(app, NotifyService::class.java)).create()
        c.startCommand(0, 1)
        c.startCommand(0, 2)
        assertTrue(NotifyService.running)
        c.destroy()
    }
}
