package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.PassCrypt
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page that exports a chat: format, seal, what is written and what is refused. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgExportScreenTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd { f -> if (f is TdApi.GetChatHistory) messages(*(1L..3L).reversed().map { textMsg(it, 5, "line $it", outgoing = it == 2L) }.filter { m -> f.fromMessageId == 0L || m.id < f.fromMessageId }.toTypedArray()) else null }
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })

    @After fun end() = scope.cancel()

    private var savedName = ""
    private var savedBytes: ByteArray? = null
    private fun page(chat: TdApi.Chat = chatOf(5, "Ada")) {
        td.push(TdApi.UpdateNewChat(chat))
        rule.setContent { TgExportPage(5, session) { _, _ -> TgIo({ n, b -> savedName = n; savedBytes = b }, {}) } }
        rule.waitForIdle()
    }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(tag: String, text: String) { rule.onAllNodes(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).onFirst().performTextReplacement(text); rule.waitForIdle() }

    @Test
    fun theChatIsExportedAsTextByDefault() {
        page()
        rule.onNodeWithTag("tg:xp:chat").assertTextEquals("Ada")
        click("tg:xp:go")
        rule.waitUntil(5_000) { savedBytes != null }
        assertEquals("Ada.txt", savedName)
        val t = String(savedBytes!!)
        assertTrue(t.contains("Ada: line 1")); assertTrue(t.contains("Me: line 2")); assertTrue(t.indexOf("line 1") < t.indexOf("line 3"))
    }

    @Test
    fun theFormatIsChosenAndTheFileFollowsIt() {
        page()
        click("tg:xp:f:json")
        click("tg:xp:go")
        rule.waitUntil(5_000) { savedBytes != null }
        assertEquals("Ada.json", savedName)
        assertTrue(String(savedBytes!!).trimStart().startsWith("{"))
    }

    @Test
    fun aSealedExportNeedsALongPassphraseAndIsWrittenSealed() {
        page()
        click("tg:xp:seal")
        rule.onNodeWithTag("tg:xp:short").assertIsDisplayed()
        type("tg:xp:pass", "short")
        click("tg:xp:go")
        assertNull("a short passphrase writes nothing", savedBytes)
        type("tg:xp:pass", "correct horse battery")
        assertFalse(exists("tg:xp:short"))
        click("tg:xp:go")
        rule.waitUntil(15_000) { savedBytes != null }
        assertEquals("Ada.txt.mgenc", savedName)
        assertTrue(PassCrypt.isSealed(savedBytes!!))
        assertTrue(String(PassCrypt.open(savedBytes!!, "correct horse battery")!!).contains("line 3"))
    }

    @Test
    fun aProtectedChatIsNotExportedAndTheScreenSaysWhy() {
        page(chatOf(5, "Ada").also { it.hasProtectedContent = true })
        click("tg:xp:go")
        rule.waitUntil(5_000) { exists("tg:xp:status") }
        rule.onNodeWithTag("tg:xp:status").assertTextEquals(context.getString(R.string.tg_l10_export_refused))
        assertNull(savedBytes)
    }
}
