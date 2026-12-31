package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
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
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page that searches all chats: what is asked, what shows, and the tap that opens a chat. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgSearchAllScreenTest {
    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var offset = ""
    private val td = FakeTd { f ->
        when (f) {
            is TdApi.SearchMessages -> { offset = f.offset; if (f.offset.isEmpty()) TdApi.FoundMessages(2, arrayOf(textMsg(10, 1, "the invoice is here", date = 1_700_000_100), textMsg(11, 2, "invoice sent", from = 2, date = 1_700_000_000)), "more") else TdApi.FoundMessages(1, arrayOf(textMsg(9, 1, "old invoice")), "") }
            is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(1, arrayOf(textMsg(5, f.chatId, "stored here")), 0)
            else -> null
        }
    }
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    @After fun end() = scope.cancel()

    private fun page(offline: Boolean = false, open: (Long) -> Unit = {}) {
        td.push(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        td.push(TdApi.UpdateNewChat(chatOf(2, "Work")))
        rule.setContent { TgSearchAllPage(session, offline, open) }
        rule.waitForIdle()
    }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(tag: String, text: String) { rule.onAllNodes(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).onFirst().performTextReplacement(text); rule.waitForIdle() }

    @Test
    fun theSearchCanBeLimitedToTheArchiveAndToAFolder() {
        td.push(TdApi.UpdateChatFolders(arrayOf(TdApi.ChatFolderInfo().apply { id = 5; name = TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), true) }), 0, false))
        page()
        type("tg:sa:field", "invoice")
        click("tg:sa:where:-1"); click("tg:sa:go")
        rule.waitUntil(5_000) { td.sent.any { it is TdApi.SearchMessages } }
        assertTrue(td.sent.filterIsInstance<TdApi.SearchMessages>().last().chatList is TdApi.ChatListArchive)
        click("tg:sa:where:5"); click("tg:sa:go")
        rule.waitUntil(5_000) { td.sent.filterIsInstance<TdApi.SearchMessages>().size > 1 }
        // TDLib has no search of a folder: it is asked everywhere and the folder's chats are kept.
        assertEquals(null, td.sent.filterIsInstance<TdApi.SearchMessages>().last().chatList)
        assertTrue(td.sent.filterIsInstance<TdApi.LoadChats>().any { (it.chatList as? TdApi.ChatListFolder)?.chatFolderId == 5 })
    }

    @Test
    fun channelsForYouAreAskedFromTelegramAndOpenWithATouch() {
        var opened = 0L
        td.answer = { f -> if (f is TdApi.GetRecommendedChats) TdApi.Chats(1, longArrayOf(2)) else null }
        page(open = { opened = it })
        click("tg:sa:discover")
        rule.waitUntil(5_000) { exists("tg:sa:rec") }
        rule.onNodeWithTag("tg:sa:rec").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(2L, opened)
    }

    @Test
    fun withNothingTypedNothingIsAsked() {
        page()
        click("tg:sa:go")
        assertTrue(td.sent.none { it is TdApi.SearchMessages })
    }

    @Test
    fun theHitsShowWithTheirChatsAndATouchOpensTheChat() {
        var opened = 0L
        page(open = { opened = it })
        type("tg:sa:field", "invoice")
        click("tg:sa:go")
        rule.waitUntil(5_000) { exists("tg:sa:hit") }
        rule.onAllNodesWithTag("tg:sa:hit").assertCountEquals(2)
        rule.onAllNodesWithTag("tg:sa:hit").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1L, opened)
    }

    @Test
    fun theKindTheDateAndThePersonChangeTheQueryAndMoreGivesTheNextPage() {
        page()
        type("tg:sa:field", "invoice")
        click("tg:sa:type:Document")
        click("tg:sa:since:Week")
        type("tg:sa:person", "work")
        click("tg:sa:go")
        rule.waitUntil(5_000) { exists("tg:sa:hit") }
        val q = td.sent.filterIsInstance<TdApi.SearchMessages>().last()
        assertTrue(q.filter is TdApi.SearchMessagesFilterDocument); assertTrue(q.minDate > 0)
        // The person "work" keeps only the chat with that name.
        rule.onAllNodesWithTag("tg:sa:hit").assertCountEquals(1)
        click("tg:sa:more")
        rule.waitUntil(5_000) { offset == "more" }
    }

    @Test
    fun withoutAConnectionTheNoteSaysItAndTheSearchStaysOnThePhone() {
        page(offline = true)
        rule.onNodeWithTag("tg:sa:offline").assertIsDisplayed()
        type("tg:sa:field", "stored")
        click("tg:sa:go")
        rule.waitUntil(5_000) { exists("tg:sa:hit") }
        rule.onNodeWithTag("tg:sa:local").assertIsDisplayed()
        assertTrue(td.sent.none { it is TdApi.SearchMessages })
    }
}
