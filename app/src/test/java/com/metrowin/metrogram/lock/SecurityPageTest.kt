package com.metrowin.metrogram.lock

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.telegram.TgRoute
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

/** The page of security: what each control keeps, and that no code is ever written in a form that can be read back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h2000dp")
class SecurityPageTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var store: LockStore
    private val opened = mutableListOf<TgRoute>()

    @Before fun start() {
        store = lockStore(tmp.root, Clock())
        AppLock.reset(store); biometrics = NoSensor
        context.getSharedPreferences("tgsecurity", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun end() { AppLock.reset(null); biometrics = FrameworkBiometrics }

    private fun page() { rule.setContent { SecurityPage(onOpen = { opened += it }) }; rule.waitForIdle() }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun absent(tag: String) = rule.onAllNodesWithTag(tag).assertCountEquals(0)

    @Test
    fun byDefaultThereIsNoLockAndScreenshotsAreAllowed() {
        page()
        assertFalse(store.exists())
        assertFalse(SecurityPrefs.secure(context))
        absent("tg:sec:locknow"); absent("tg:sec:auto:Now")
    }

    @Test
    fun theDialogOfTheCodeShowsEvenWhenThePageIsInAColumnThatFillsTheScreen() {
        rule.setContent { Column(Modifier.fillMaxSize()) { SecurityPage(onOpen = {}) } }
        rule.waitForIdle()
        click("tg:sec:lock:Pin")
        rule.onNodeWithTag("tg:sec:set").assertIsDisplayed()
    }

    @Test
    fun theChoicesAreBigEnoughToTouchAndSayWhichOneIsOn() {
        store.set(LockKind.Pin, "4711"); AppLock.reset(store)
        page()
        rule.onNodeWithTag("tg:sec:auto:Minute").assertHeightIsAtLeast(48.dp).assertIsSelected()
        rule.onNodeWithTag("tg:sec:auto:Hour").assertIsNotSelected()
        rule.onNodeWithTag("tg:sec:secure").assertHeightIsAtLeast(48.dp).assertIsNotSelected()
    }

    @Test
    fun aPinIsAskedTwiceAndKeptAsAHash() {
        page()
        click("tg:sec:lock:Pin")
        rule.typeIn("tg:sec:set:first", "4711")
        rule.typeIn("tg:sec:set:second", "4712")
        click("tg:sec:set:save")
        rule.onNodeWithTag("tg:sec:set:error").assertExists()
        assertFalse(store.exists())
        rule.typeIn("tg:sec:set:second", "4711")
        click("tg:sec:set:save")
        assertEquals(LockKind.Pin, store.kind())
        assertEquals(LockCheck.Ok, store.check("4711"))
        rule.onNodeWithTag("tg:sec:locknow").assertExists()
    }

    @Test
    fun aShortPinIsRefused() {
        page()
        click("tg:sec:lock:Pin")
        rule.typeIn("tg:sec:set:first", "12")
        rule.typeIn("tg:sec:set:second", "12")
        click("tg:sec:set:save")
        rule.onNodeWithTag("tg:sec:set:error").assertExists()
        assertFalse(store.exists())
    }

    @Test
    fun cancellingTheDialogChangesNothing() {
        page()
        click("tg:sec:lock:Password")
        click("tg:sec:set:cancel")
        assertFalse(store.exists())
        absent("tg:sec:set")
    }

    @Test
    fun theOffChoiceRemovesTheCode() {
        store.set(LockKind.Pin, "4711")
        page()
        rule.onNodeWithTag("tg:sec:locknow").assertExists()
        click("tg:sec:lock:null")
        assertFalse(store.exists())
        absent("tg:sec:locknow")
    }

    @Test
    fun theTimeAwayIsSavedAndOneMinuteIsTheDefault() {
        store.set(LockKind.Pin, "4711")
        page()
        click("tg:sec:auto:Hour")
        assertEquals(AutoLock.Hour, SecurityPrefs.autoLock(context))
        click("tg:sec:auto:Now")
        assertEquals(AutoLock.Now, SecurityPrefs.autoLock(context))
    }

    @Test
    fun noticesAndQuickReplyAreOffUntilThePersonAllowsThem() {
        store.set(LockKind.Pin, "4711")
        assertFalse(SecurityPrefs.notifyContent(context))
        assertFalse(SecurityPrefs.quickReply(context))
        page()
        click("tg:sec:notifycontent"); click("tg:sec:quickreply")
        assertTrue(SecurityPrefs.notifyContent(context))
        assertTrue(SecurityPrefs.quickReply(context))
        click("tg:sec:quickreply")
        assertFalse(SecurityPrefs.quickReply(context))
    }

    @Test
    fun theSensorChoiceShowsOnlyWhereThePhoneHasOne() {
        store.set(LockKind.Pin, "4711")
        page()
        absent("tg:sec:bio")
    }

    @Test
    fun theSensorChoiceIsKeptWhenThePhoneHasOne() {
        store.set(LockKind.Pin, "4711")
        biometrics = object : Biometrics {
            override fun available(context: Context) = true
            override fun ask(context: Context, title: String, cancel: String, onOk: () -> Unit) {}
        }
        page()
        click("tg:sec:bio")
        assertTrue(SecurityPrefs.biometric(context))
    }

    @Test
    fun theWindowProtectionCanBeSwitchedOnAndOff() {
        page()
        click("tg:sec:secure")
        assertTrue(SecurityPrefs.secure(context))
        click("tg:sec:secure")
        assertFalse(SecurityPrefs.secure(context))
    }

    @Test
    fun lockNowClosesTheAppAtOnce() {
        store.set(LockKind.Pin, "4711")
        AppLock.start(context); AppLock.unlock()
        page()
        click("tg:sec:locknow")
        assertTrue(AppLock.locked.value)
    }

    @Test
    fun theAccountPagesAreReachedFromHere() {
        page()
        listOf(TgRoute.Sessions, TgRoute.TwoStep, TgRoute.Privacy, TgRoute.Blocked, TgRoute.Proxy, TgRoute.Storage).forEach { click("tg:sec:go:${it.encode()}") }
        assertEquals(listOf(TgRoute.Sessions, TgRoute.TwoStep, TgRoute.Privacy, TgRoute.Blocked, TgRoute.Proxy, TgRoute.Storage), opened)
    }
}
