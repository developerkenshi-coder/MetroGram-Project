package com.metrowin.metrogram.notify

import android.app.Application
import android.app.job.JobScheduler
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.Telegram
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The real time listener: it listens only when the mode asks for it, and without the access the job stands in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotifyServiceTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val before = Telegram.gateway

    @Before fun begin() { Telegram.gateway = { FakeTd() } }
    @After fun end() { Telegram.gateway = before }

    @Test fun connectedInRealTimeSetsTheFlagAndDestroyedClearsIt() {
        NotifyPrefs.save(app, NotifyOptions(mode = RecvMode.Realtime))
        val c = Robolectric.buildService(NotifyService::class.java).create()
        c.get().onListenerConnected()
        c.get().onListenerConnected()
        assertTrue(NotifyService.running)
        c.destroy()
        assertFalse(NotifyService.running)
    }

    @Test fun connectedInAnotherModeItDoesNotListen() {
        val c = Robolectric.buildService(NotifyService::class.java).create()
        c.get().onListenerConnected()
        assertFalse(NotifyService.running)
        c.destroy()
    }

    @Test fun withoutTheAccessTheJobStandsInAndWithItTheJobGoes() {
        val jobs = app.getSystemService(JobScheduler::class.java)
        val o = NotifyOptions(mode = RecvMode.Realtime)
        NotifyControl.apply(app, o)
        assertNotNull(jobs.getPendingJob(NotifyControl.JOB_ID))
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationListenerAccessGranted(NotifyService.component(app), true)
        NotifyControl.apply(app, o)
        assertNull(jobs.getPendingJob(NotifyControl.JOB_ID))
    }

    @Test fun realTimeWithoutTheAccessStaysConnectedInTheForeground() {
        NotifyControl.apply(app, NotifyOptions(mode = RecvMode.Realtime))
        val started = generateSequence { org.robolectric.Shadows.shadowOf(app).nextStartedService }.map { it.component?.className }.toList()
        assertTrue(started.contains(KeepService::class.java.name))
    }

    @Test fun keepAliveStartsTheForegroundServiceAndKeepsTheJobAsWatchdog() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationListenerAccessGranted(NotifyService.component(app), true)
        NotifyControl.apply(app, NotifyOptions(mode = RecvMode.Realtime, keep = true))
        assertNotNull(app.getSystemService(JobScheduler::class.java).getPendingJob(NotifyControl.JOB_ID))
        val started = generateSequence { org.robolectric.Shadows.shadowOf(app).nextStartedService }.map { it.component?.className }.toList()
        assertTrue(started.contains(KeepService::class.java.name))
    }

    @Test fun keepAliveRestsWithBatterySaverButTheJobStays() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIsPowerSaveMode(true)
        NotifyControl.apply(app, NotifyOptions(mode = RecvMode.Realtime, keep = true))
        assertNotNull(app.getSystemService(JobScheduler::class.java).getPendingJob(NotifyControl.JOB_ID))
        val started = generateSequence { org.robolectric.Shadows.shadowOf(app).nextStartedService }.map { it.component?.className }.toList()
        assertFalse(started.contains(KeepService::class.java.name))
    }
}
