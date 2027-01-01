package com.metrowin.metrogram.telegram

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.BuildConfig
import com.metrowin.metrogram.security.TgKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The bug ticket, the projects of the author, the tip and the invitation to Ko-fi. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgAboutTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { FakeTd { null } })
    @After fun end() = scope.cancel()

    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun started(): Intent? = shadowOf(context as Application).nextStartedActivity

    @Test
    fun theMailGoesToTheAuthorWithTheWordsAndTheFacts() {
        val log = Uri.parse("content://x/log")
        val mail = TgBugReport.mail("  it stops  ", log)
        assertEquals(Intent.ACTION_SEND, mail.action)
        assertEquals(listOf("developerkenshi@gmail.com"), mail.getStringArrayExtra(Intent.EXTRA_EMAIL)!!.toList())
        assertEquals("TICKET BUG REPORT METROGRAM", mail.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals("it stops\n\n---\nMetroGram ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nAndroid ${Build.VERSION.RELEASE} (API 34)\n${Build.MANUFACTURER} ${Build.MODEL}\n", mail.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(log, mail.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(log, mail.clipData!!.getItemAt(0).uri)
        assertTrue(mail.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertFalse(TgBugReport.mail("x", null).hasExtra(Intent.EXTRA_STREAM))
    }

    @Test
    fun theLogHasTheDiagnosticsAndTheLastCrash() {
        File(context.noBackupFilesDir, TgCrash.FILE).writeText("MetroGram 1, thread main\njava.lang.IllegalStateException\nat a.B.c:1")
        // The address is not checked: FileProvider remembers the folder of the first test of the run, and each test has its own.
        TgBugReport.writeLog(context, "connection: Ready")
        val text = File(context.cacheDir, "open").walk().single { it.name == TgBugReport.LOG_NAME }.readText()
        assertTrue(text.startsWith("MetroGram ${BuildConfig.VERSION_NAME}"))
        assertTrue("--- diagnostics ---\nconnection: Ready" in text)
        assertTrue("--- last crash ---\nMetroGram 1, thread main\njava.lang.IllegalStateException" in text)
    }

    @Test
    fun aFreezeShowsTheMainThreadAndTheOneThatHoldsTheLock() {
        val trace = "header\n\n\"main\" prio=5 tid=1 Blocked\n  at a.b\n  - waiting to lock <0x1> held by thread 12\n\n\"other\" prio=5 tid=2 Native\n  at c.d\n\n\"db\" daemon prio=5 tid=12 Runnable\n  at e.f"
        assertEquals("\"main\" prio=5 tid=1 Blocked\n  at a.b\n  - waiting to lock <0x1> held by thread 12\n\n\"db\" daemon prio=5 tid=12 Runnable\n  at e.f", TgBugReport.stuckStacks(trace))
        assertEquals("", TgBugReport.stuckStacks("nothing"))
    }

    @Test
    fun theTicketNeedsWordsAndThenOpensTheChooser() {
        rule.setContent { TgBugPage(session) }
        rule.onNodeWithTag("tg:bug:title").assertIsDisplayed()
        rule.onNodeWithTag("tg:bug:send").assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction() and (hasTestTag("tg:bug:field") or hasAnyAncestor(hasTestTag("tg:bug:field")))).onFirst().performTextReplacement("it stops")
        rule.waitForIdle(); click("tg:bug:send")
        var chooser: Intent? = null
        rule.waitUntil(10_000) { chooser = chooser ?: started(); chooser != null }
        assertEquals(Intent.ACTION_CHOOSER, chooser!!.action)
        val mail = chooser!!.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertTrue(mail.getStringExtra(Intent.EXTRA_TEXT)!!.startsWith("it stops\n"))
        assertEquals("${context.packageName}.files", mail.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.authority)
    }

    @Test
    fun theProjectsOpenTheirPageAndTheirPictures() {
        rule.setContent { TgProjectsPage() }
        val top = listOf("MetroGram", "MetroWin Launcher", "MetroWin Keyboard", "SpesaTracker").map { rule.onNodeWithTag("tg:projects:$it").fetchSemanticsNode().positionInRoot.y }
        assertEquals(top.sorted(), top)
        rule.onNodeWithTag("tg:projects:SpesaTracker:link").performScrollTo(); click("tg:projects:SpesaTracker:link")
        assertEquals("https://play.google.com/store/apps/details?id=com.spesatracker.app", started()!!.dataString)
        assertFalse(exists("tg:projects:viewer"))
        rule.onNodeWithTag("tg:projects:MetroGram:picture:0").performScrollTo(); click("tg:projects:MetroGram:picture:0")
        assertTrue(exists("tg:projects:viewer"))
    }

    @Test
    fun theTipOpensKofi() {
        rule.setContent { TgTipPage() }
        click("tg:tip:link")
        assertEquals("https://ko-fi.com/kenshi1299", started()!!.dataString)
    }

    @Test
    fun theInvitationComesAfterAnUpdateOrTwoDaysAndOnce() {
        val hour = 3_600_000L
        assertTrue(KofiBanner.due(false, 1_000, 1_000 + hour, 1_000 + hour))
        assertFalse(KofiBanner.due(false, 1_000, 1_000, 1_000 + 47 * hour))
        assertTrue(KofiBanner.due(false, 1_000, 1_000, 1_000 + 48 * hour))
        assertFalse(KofiBanner.due(true, 1_000, 1_000 + hour, 1_000 + 500 * hour))
        // The package of the test was installed at the time 0: more than two days ago.
        rule.setContent { KofiDialog() }
        rule.waitForIdle(); assertTrue(exists("tg:kofi:close"))
        click("tg:kofi:close"); rule.waitUntil(5_000) { !exists("tg:kofi:close") }
        assertFalse(KofiBanner.due(context))
    }

    @Test
    fun thePlacesSurviveATurnOfTheScreen() {
        for (r in listOf(TgRoute.BugReport, TgRoute.Projects, TgRoute.Tip)) assertEquals(r, TgRoute.decode(r.encode()))
    }
}
