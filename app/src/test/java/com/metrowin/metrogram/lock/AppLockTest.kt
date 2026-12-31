package com.metrowin.metrogram.lock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** When the whole app is locked: from a cold start, after the time away, and when the window must be secure. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLockTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val clock = Clock(0)
    private lateinit var store: LockStore

    @Before fun start() {
        store = lockStore(tmp.root, Clock())
        AppLock.reset(store, clock::read)
        listOf("tgsecurity").forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    @After fun end() = AppLock.reset(null)

    @Test
    fun withoutACodeNothingIsEverLocked() {
        AppLock.start(context)
        assertFalse(AppLock.locked.value)
        AppLock.leave(context); clock.now += 10_000_000; AppLock.enter(context)
        assertFalse(AppLock.locked.value)
    }

    @Test
    fun aColdStartWithACodeIsLockedAndTheRightCodeIsTheWayOut() {
        store.set(LockKind.Pin, "4711")
        AppLock.start(context)
        assertTrue(AppLock.locked.value)
        AppLock.unlock()
        assertFalse(AppLock.locked.value)
    }

    @Test
    fun theChosenTimeAwayLocksOnReturn() {
        store.set(LockKind.Pin, "4711")
        AppLock.start(context); AppLock.unlock()
        SecurityPrefs.setAutoLock(context, AutoLock.Five)
        AppLock.leave(context); clock.now += 4 * 60_000L; AppLock.enter(context)
        assertFalse(AppLock.locked.value)
        AppLock.leave(context); clock.now += 5 * 60_000L; AppLock.enter(context)
        assertTrue(AppLock.locked.value)
    }

    @Test
    fun atOnceLocksAsSoonAsTheAppLeavesTheScreen() {
        store.set(LockKind.Pin, "4711")
        AppLock.start(context); AppLock.unlock()
        SecurityPrefs.setAutoLock(context, AutoLock.Now)
        AppLock.leave(context)
        assertTrue(AppLock.locked.value)
    }

    @Test
    fun anotherPageOfTheAppOverOneOrATurnOfThePhoneIsNotLeaving() {
        store.set(LockKind.Pin, "4711")
        AppLock.start(context); AppLock.unlock()
        SecurityPrefs.setAutoLock(context, AutoLock.Now)
        AppLock.enter(context); AppLock.enter(context); AppLock.leave(context) // the page over, then the one under stops
        assertFalse(AppLock.locked.value)
        AppLock.leave(context, turning = true); AppLock.enter(context)
        assertFalse(AppLock.locked.value)
        AppLock.leave(context)
        assertTrue(AppLock.locked.value)
    }

    @Test
    fun theDefaultTimeIsOneMinute() = assertEquals(AutoLock.Minute, SecurityPrefs.autoLock(context))

    @Test
    fun theWindowIsOpenToScreenshotsByDefaultAndSecureOnlyByChoiceOrForTheReasonsThatForceIt() {
        assertFalse("screenshots are allowed by default", ScreenGuard.shouldSecure(context, locked = false, forced = false, foreground = true))
        SecurityPrefs.setSecure(context, true)
        assertTrue("by choice", ScreenGuard.shouldSecure(context, locked = false, forced = false, foreground = true))
        SecurityPrefs.setSecure(context, false)
        assertTrue("a secret chat", ScreenGuard.shouldSecure(context, locked = false, forced = true, foreground = true))
        assertTrue("the lock is closed", ScreenGuard.shouldSecure(context, locked = true, forced = false, foreground = true))
        assertFalse("out of sight, no lock set", ScreenGuard.shouldSecure(context, locked = false, forced = false, foreground = false))
        store.set(LockKind.Pin, "4711")
        assertTrue("out of sight, a lock set: the recent apps must not show the page", ScreenGuard.shouldSecure(context, locked = false, forced = false, foreground = false))
    }

    @Test
    fun disablingTheLockRemovesTheCodeAndTheSensor() {
        store.set(LockKind.Pin, "4711")
        SecurityPrefs.setBiometric(context, true)
        AppLock.start(context)
        AppLock.disable(context)
        assertFalse(store.exists())
        assertFalse(AppLock.locked.value)
        assertFalse(SecurityPrefs.biometric(context))
    }

    @Test
    fun namesAreHiddenOutsideTheAppWhileLockedAndOnAColdStartButNeverWithoutACode() {
        assertFalse(AppLock.namesHidden(context))
        store.set(LockKind.Pin, "4711")
        assertTrue(AppLock.namesHidden(context))
        AppLock.start(context); assertTrue(AppLock.namesHidden(context))
        AppLock.unlock(); assertFalse(AppLock.namesHidden(context))
    }
}
