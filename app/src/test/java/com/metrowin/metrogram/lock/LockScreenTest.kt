package com.metrowin.metrogram.lock

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.ui.MetroText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page of the lock: the pages under it are gone from the screen and from the tree of the readers, a wrong code waits, the right one opens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class LockScreenTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val clock = Clock()
    private lateinit var store: LockStore
    private var forgot = 0

    @Before fun start() {
        store = lockStore(tmp.root, clock)
        AppLock.reset(store); biometrics = NoSensor
        context.getSharedPreferences("tgsecurity", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun end() { AppLock.reset(null); biometrics = FrameworkBiometrics }

    private fun gate() {
        AppLock.start(context)
        rule.setContent { LockGate(onForgot = { forgot++ }) { Box(Modifier.testTag("content")) { MetroText("secret words") } } }
        rule.waitForIdle()
    }

    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun type(code: String) { code.forEach { click("tg:lock:key:$it") } }
    private fun present(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun until(tag: String) = rule.waitUntil(10_000) { present(tag) }

    @Test
    fun withoutACodeTheContentIsThereAndNoLockPage() {
        gate()
        rule.onNodeWithTag("content").assertExists()
        rule.onAllNodesWithTag("tg:lock").assertCountEquals(0)
    }

    @Test
    fun whileLockedTheContentIsNotInTheTreeAtAllAndTheLockPageIs() {
        store.set(LockKind.Pin, "4711")
        gate()
        rule.onNodeWithTag("tg:lock").assertExists()
        rule.onAllNodesWithTag("content").assertCountEquals(0)
    }

    @Test
    fun aWrongPinSaysSoAndTheRightOneOpens() {
        store.set(LockKind.Pin, "4711")
        gate()
        type("0000"); click("tg:lock:ok")
        until("tg:lock:wrong")
        rule.onAllNodesWithTag("content").assertCountEquals(0)
        type("4711"); click("tg:lock:ok")
        rule.waitUntil(10_000) { !AppLock.locked.value }
        rule.waitForIdle()
        rule.onNodeWithTag("content").assertExists()
        rule.onAllNodesWithTag("tg:lock").assertCountEquals(0)
    }

    @Test
    fun theDeleteKeyTakesTheLastDigitOff() {
        store.set(LockKind.Pin, "4711")
        gate()
        type("47"); click("tg:lock:del"); type("11"); click("tg:lock:ok")
        // 4 1 1 is not the code: one digit went.
        until("tg:lock:wrong")
    }

    @Test
    fun afterFiveWrongTriesTheKeypadSaysToWaitAndEvenTheRightCodeIsRefused() {
        store.set(LockKind.Pin, "4711")
        gate()
        repeat(5) { type("0000"); click("tg:lock:ok"); until(if (it < 4) "tg:lock:wrong" else "tg:lock:wait") }
        type("4711"); click("tg:lock:ok")
        rule.waitForIdle()
        assertTrue(AppLock.locked.value)
        rule.onNodeWithTag("tg:lock:wait").assertExists()
    }

    @Test
    fun aPasswordIsTypedInAFieldAndChecked() {
        store.set(LockKind.Password, "open sesame")
        gate()
        rule.typeIn("tg:lock:password", "open sesame")
        click("tg:lock:ok")
        rule.waitUntil(10_000) { !AppLock.locked.value }
    }

    @Test
    fun theSensorIsOfferedWhenTurnedOnAndOpensTheLock() {
        store.set(LockKind.Pin, "4711")
        SecurityPrefs.setBiometric(context, true)
        var asked = 0
        biometrics = object : Biometrics {
            override fun available(context: Context) = true
            override fun ask(context: Context, title: String, cancel: String, onOk: () -> Unit) { asked++; if (asked == 1) onOk() }
        }
        gate()
        rule.waitUntil(5_000) { !AppLock.locked.value }
        assertEquals(1, asked)
    }

    @Test
    fun theSensorStaysOutWhenItIsNotAvailableEvenIfTheChoiceWasMade() {
        store.set(LockKind.Pin, "4711")
        SecurityPrefs.setBiometric(context, true)
        biometrics = object : Biometrics {
            override fun available(context: Context) = false
            override fun ask(context: Context, title: String, cancel: String, onOk: () -> Unit) = error("not asked")
        }
        gate()
        rule.onAllNodesWithTag("tg:lock:bio").assertCountEquals(0)
        assertTrue(AppLock.locked.value)
    }

    @Test
    fun forgettingTheCodeAsksBeforeAnythingIsDeleted() {
        store.set(LockKind.Pin, "4711")
        gate()
        click("tg:lock:forgot")
        rule.onNodeWithTag("tg:lock:forgot:dialog").assertExists()
        click("tg:lock:forgot:no")
        assertEquals(0, forgot)
        click("tg:lock:forgot"); click("tg:lock:forgot:yes")
        assertEquals(1, forgot)
    }

    @Test
    fun aLockFileThatCannotBeReadOffersOnlyTheWayOut() {
        val crypt = FakeCrypt()
        val s = lockStore(tmp.root, clock, crypt)
        AppLock.reset(s)
        s.set(LockKind.Pin, "4711")
        crypt.broken = true
        gate()
        rule.onNodeWithTag("tg:lock:broken").assertExists()
        rule.onAllNodesWithTag("tg:lock:key:1").assertCountEquals(0)
        rule.onNodeWithTag("tg:lock:forgot").assertExists()
    }
}
