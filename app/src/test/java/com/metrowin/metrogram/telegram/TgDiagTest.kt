package com.metrowin.metrogram.telegram

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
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

/** The diagnostic log, the report built from it and the page: what is recorded, what never is, and what the buttons hand over. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgDiagTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd { f ->
        when (f) {
            is TdApi.GetOption -> TdApi.OptionValueString("1.8.71")
            is TdApi.GetProxies -> TdApi.AddedProxies(arrayOf(TdApi.AddedProxy(1, 0, true, "", TdApi.Proxy("secret.example.org", 443, TdApi.ProxyTypeMtproto("deadbeef")))))
            is TdApi.GetChat -> TdApi.Error(404, "Chat not found")
            else -> null
        }
    }
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    @After fun end() = scope.cancel()

    @Test
    fun theLogKeepsTheNewestLinesAsOneShortPrintableLine() {
        val d = TgDiag({ 5_000L }, cap = 3)
        (1..5).forEach { d.log("line $it") }
        assertEquals(listOf("line 3", "line 4", "line 5"), d.entries().map { it.text })
        d.log("a\nb\u0000c" + "x".repeat(500))
        assertTrue(d.entries().last().text.length <= TgDiag.MAX_LINE && !d.entries().last().text.contains('\n') && !d.entries().last().text.contains('\u0000'))
        d.clear(); assertTrue(d.entries().isEmpty())
    }

    @Test
    fun theConnectionStatesAndFailedCallsAreLoggedByNameAndNeverTheirContent() {
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateConnecting()))
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateReady()))
        td.push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
        // A failed call: the name of the function and Telegram's short reason; a message sent with a text that must not show.
        td.answer = { f -> if (f is TdApi.SendMessage) TdApi.Error(420, "FLOOD_WAIT_3") else null }
        session.store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada")))
        runBlocking { session.store.callTd(TdApi.SendMessage().apply { chatId = 5; inputMessageContent = TdApi.InputMessageText(ft("my secret words"), null, false) }) }
        val all = session.diag.entries().joinToString("\n") { it.text }
        assertTrue(all.contains("connection: Connecting")); assertTrue(all.contains("connection: Ready")); assertTrue(all.contains("authorization: Ready"))
        assertTrue(all.contains("error 420 in SendMessage: FLOOD_WAIT_3"))
        assertFalse(all.contains("secret")); assertFalse(all.contains("Ada"))
        assertEquals("Ready", session.diag.connection)
    }

    private fun info(log: List<TgDiag.Entry> = emptyList()) = TgDiagInfo("0.2.0", "Android 14", "Acme X", "1.8.71", "Ready", "Ready", "Wifi", "none", 2, 1, 1, 2, 0, 0, 3, 40, 5, log)

    @Test
    fun theReportHasTheNumbersAndTheLogAndNothingElse() {
        val t = TgDiagReport.text(info(listOf(TgDiag.Entry(3_600_000, "connection: Ready"))))
        assertTrue(t.contains("outbox: 2 (failed 1)")); assertTrue(t.contains("downloads: running 1, waiting 2")); assertTrue(t.contains("chats: 40 (unread 5)"))
        assertTrue(t.contains("01:00:00 connection: Ready"))
    }

    private fun page(share: (String) -> Unit = {}) {
        session.store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Ada", unread = 2)))
        td.push(TdApi.UpdateConnectionState(TdApi.ConnectionStateReady()))
        rule.setContent { TgDiagPage(session, network = { "Wifi" }, share = share) }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("tg:diag:connection").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun thePageShowsConnectionServerProxyKindAndQueuesButNotTheProxyAddress() {
        page()
        rule.onNodeWithTag("tg:diag:connection").assertTextEquals("Ready")
        rule.onNodeWithTag("tg:diag:server").assertTextEquals("Telegram · proxy MTProto")
        rule.onNodeWithTag("tg:diag:network").assertTextEquals("Wifi")
        rule.onNodeWithTag("tg:diag:tdlib").assertTextEquals("1.8.71")
        rule.onNodeWithTag("tg:diag:outbox").assertTextEquals(context.getString(R.string.tg_l10_diag_outbox, 0, 0))
        rule.onNodeWithTag("tg:diag:log:0").assertIsDisplayed()
    }

    @Test
    fun copyAndShareHandOverTheReportWithoutTheMessagesOrTheProxyAddress() {
        var shared = ""
        page { shared = it }
        rule.onNodeWithTag("tg:diag:copy").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        assertTrue(clip.startsWith("MetroGram diagnostic report")); assertTrue(clip.contains("proxy: MTProto"))
        assertFalse(clip.contains("secret.example.org")); assertFalse(clip.contains("deadbeef")); assertFalse(clip.contains("Ada"))
        rule.onNodeWithTag("tg:diag:copied").assertIsDisplayed()
        rule.onNodeWithTag("tg:diag:share").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertTrue(shared.contains("connection: Ready") && !shared.contains("secret.example.org"))
    }
}
