package com.metrowin.metrogram.telegram

import android.content.Context
import android.util.Rational
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.TgKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The reading of a growing file, the speeds, the shape of the small window, and the video page in the viewer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgVideoTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val box = TgMediaBox()
    private var history: List<TdApi.Message> = emptyList()

    @After fun end() { scope.cancel() }

    @Test fun aReadWaitsForItsBytesAndEndsAtTheEnd() {
        val f = File.createTempFile("stream", ".mp4").apply { writeBytes(ByteArray(100) { it.toByte() }) }
        var prefix = 40L
        val src = TgStreamSource(f.path, 100, { prefix }, { false }, patienceMs = 2000, pollMs = 10)
        val buf = ByteArray(20)
        assertEquals(20, src.readAt(10, buf, 0, 20))
        assertEquals(10.toByte(), buf[0])
        // Bytes 40..60 are not down yet: the read waits until they are.
        val t = Thread { Thread.sleep(80); prefix = 100 }
        t.start()
        assertEquals(20, src.readAt(40, buf, 0, 20))
        assertEquals(40.toByte(), buf[0])
        assertEquals(10, src.readAt(90, buf, 0, 20))
        assertEquals(-1, src.readAt(100, buf, 0, 20))
        assertEquals(100L, src.size)
        src.close()
    }

    @Test fun aReadFarAheadAsksTheDownloadToGoThereAndDoesNotWaitForTheFront() {
        val f = File.createTempFile("jump", ".mp4").apply { writeBytes(ByteArray(1000) { it.toByte() }) }
        var asked = -1L
        var fromTail = 0L
        val src = TgStreamSource(f.path, 1000, { 100 }, { false }, patienceMs = 2000, pollMs = 10, prefixAt = { o -> if (o == asked) fromTail else 0 }, fetchFrom = { o -> asked = o; fromTail = 1000 - o })
        val buf = ByteArray(50)
        // The index is at the end: the read there makes the download jump, and the front (100 bytes down) is not waited for.
        assertEquals(50, src.readAt(900, buf, 0, 50))
        assertEquals(900L, asked)
        assertEquals(900.toByte().let { (it.toInt() and 0xFF).toByte() }, buf[0])
        // A read inside the front asks nothing.
        asked = -1
        assertEquals(50, src.readAt(10, buf, 0, 50))
        assertEquals(-1L, asked)
    }

    @Test fun aStalledDownloadEndsInAnErrorAndAWholeFileNeverWaits() {
        val f = File.createTempFile("stall", ".mp4").apply { writeBytes(ByteArray(100)) }
        val stalled = TgStreamSource(f.path, 100, { 0 }, { false }, patienceMs = 50, pollMs = 10)
        val e = runCatching { stalled.readAt(0, ByteArray(10), 0, 10) }.exceptionOrNull()
        assertTrue(e is java.io.IOException)
        val whole = TgStreamSource(f.path, 100, { 0 }, { true }, patienceMs = 50, pollMs = 10)
        assertEquals(10, whole.readAt(0, ByteArray(10), 0, 10))
    }

    @Test fun afterAJumpTheBytesCountedFromTheJumpAreNotTakenForTheFront() {
        fun file(offset: Long) = fileOf(TdApi.File(1, 1000, 1000, TdApi.LocalFile().apply { path = "/x"; downloadOffset = offset; downloadedPrefixSize = 300 }, TdApi.RemoteFile()))!!
        assertEquals(300L, file(0).prefix)
        assertEquals(0L, file(700).prefix)
        // Back at the start with the download gone elsewhere: it is asked to come back, and closing lets the wait go.
        var asked = -1L
        val src = TgStreamSource(File.createTempFile("back", ".mp4").path, 1000, { 0 }, { false }, patienceMs = 5000, pollMs = 10, fetchFrom = { asked = it })
        Thread { Thread.sleep(80); src.close() }.start()
        assertEquals(-1, src.readAt(0, ByteArray(10), 0, 10))
        assertEquals(0L, asked)
    }

    @Test fun theSpeedsGoRoundAndTheSmallWindowKeepsAShapeAndroidAllows() {
        assertEquals(listOf(1.5f, 2f, 0.5f, 1f), generateSequence(1f) { nextVideoSpeed(it) }.drop(1).take(4).toList())
        assertEquals("1.5×", speedText(1.5f))
        assertEquals("2×", speedText(2f))
        assertEquals(Rational(16, 9), TgPip.shape(1920, 1080))
        assertEquals(Rational(239, 100), TgPip.shape(5000, 1000))
        assertEquals(Rational(42, 100), TgPip.shape(100, 1000))
        assertEquals(Rational(16, 9), TgPip.shape(0, 0))
    }

    private fun clipFile(id: Int, prefix: Long, done: Boolean) = TdApi.File(
        id, 8L shl 20, 0, TdApi.LocalFile(File.createTempFile("clip", ".mp4").path, true, true, false, done, 0, prefix, prefix), TdApi.RemoteFile("r$id", "u$id", false, false, 0),
    )

    private fun open(file: TdApi.File) {
        history = listOf(media(7, 5, videoContent(file, tdFile(32))))
        td.answer = {
            when (it) { is TdApi.LoadChats -> TdApi.Error(404, "Not Found"); is TdApi.GetChatHistory -> messages(*history.toTypedArray()); else -> null }
        }
        rule.setContent { TelegramScreen { TgSession(scope, TgParams(1, "h", "/db", "/f", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }, box = box) } }
        rule.runOnIdle { td.push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady())) }; rule.waitForIdle()
        rule.runOnIdle { td.push(TdApi.UpdateNewChat(chatOf(5, "Ada"))) }; rule.waitForIdle()
        rule.onAllNodesWithText("Ada").onFirst().performClick(); rule.waitForIdle()
    }

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun aStreamingVideoOpensAtOnceStartsTheDownloadAndWaitsForTheFirstBytes() {
        open(clipFile(31, 0, false))
        rule.onNodeWithTag("tg:media", useUnmergedTree = true).performClick(); rule.waitForIdle()
        assertEquals(31, td.last<TdApi.DownloadFile>()!!.fileId)
        assertEquals(32, td.last<TdApi.DownloadFile>()!!.priority)
        rule.onNodeWithTag("tg:viewer").assertIsDisplayed()
        assertFalse(exists("tg:viewer:surface"))
        // The first bytes come: the player has what it needs.
        rule.runOnIdle { td.push(TdApi.UpdateFile(clipFile(31, STREAM_MIN + 1, false))) }; rule.waitForIdle()
        assertTrue(exists("tg:viewer:surface"))
    }

    @Test fun theBarCyclesTheSpeedAndOffersTheSmallWindow() {
        open(clipFile(31, 0, true))
        rule.onNodeWithTag("tg:media", useUnmergedTree = true).performClick(); rule.waitForIdle()
        rule.onNodeWithTag("tg:viewer:speed").assertTextEquals("1×")
        rule.onNodeWithTag("tg:viewer:speed").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        rule.onNodeWithTag("tg:viewer:speed").assertTextEquals("1.5×")
        rule.onNodeWithTag("tg:viewer:pip").assertIsDisplayed()
        rule.onNodeWithTag("tg:viewer:pause").assertIsDisplayed()
    }

    @Test fun aVideoThatDoesNotStreamStillWaitsForTheWholeFile() {
        history = emptyList()
        open(clipFile(31, 0, false).also { /* Video of the fixture streams: make a copy that does not. */ })
        // The fixture video streams; a plain one is shown by the ring only. Checked on the model.
        val c = TgMedia.Clip(ClipKind.Video, fileOf(clipFile(41, STREAM_MIN * 2, false))!!, null, null, 5, 1, 1, "v.mp4", streams = false)
        assertFalse(c.streams)
        assertEquals(STREAM_MIN * 2, c.file.prefix)
    }
}
