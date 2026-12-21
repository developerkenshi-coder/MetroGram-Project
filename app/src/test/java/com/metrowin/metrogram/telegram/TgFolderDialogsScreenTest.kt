package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The dialogs of a link to a shared folder and of the folders Telegram suggests, with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1600dp")
class TgFolderDialogsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private var closed = 0

    @After fun end() { scope.cancel(); TgIncoming.clear() }

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun soon(tag: String) { rule.waitUntil(3000) { exists(tag) }; rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()

    private fun invite(vararg ids: Long): TgFolderInvite = runBlocking {
        ids.forEach { session.store.onUpdate(TdApi.UpdateNewChat(chatOf(it, "Chat$it"))) }
        TgFolderInvite("Shared", session.store.chatRows(ids), 0)
    }

    @Test fun theInviteListsTheMissingChatsAndAddingSendsOnlyTheTickedOnes() {
        td.answer = { TdApi.Ok() }
        rule.setContent { FolderInviteDialog("https://t.me/addlist/abc", invite(1, 2), session) { closed++ } }
        soon("tg:finv:row")
        assertEquals(2, count("tg:finv:row"))
        rule.onAllNodesWithTag("tg:finv:row")[1].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        click("tg:finv:add")
        rule.waitUntil(3000) { all<TdApi.AddChatFolderByInviteLink>().isNotEmpty() }
        assertEquals(listOf(1L), all<TdApi.AddChatFolderByInviteLink>().single().chatIds.toList())
        assertEquals(1, closed)
    }

    @Test fun cancellingTheInviteAddsNothing() {
        rule.setContent { FolderInviteDialog("https://t.me/addlist/abc", invite(1), session) { closed++ } }
        soon("tg:finv:no")
        click("tg:finv:no")
        assertTrue(all<TdApi.AddChatFolderByInviteLink>().isEmpty())
        assertEquals(1, closed)
    }

    @Test fun anInviteWithNothingMissingStillOffersTheButtons() {
        rule.setContent { FolderInviteDialog("https://t.me/addlist/abc", TgFolderInvite("Shared", emptyList(), 3), session) { closed++ } }
        soon("tg:finv:add")
        assertEquals(0, count("tg:finv:row"))
    }

    private fun folderIdea(name: String) = TdApi.RecommendedChatFolder(
        TdApi.ChatFolder().apply { this.name = TdApi.ChatFolderName(TdApi.FormattedText(name, emptyArray()), false); includeBots = true }, "All your bots",
    )

    @Test fun theSuggestedFoldersCanBeAddedOneByOne() {
        td.answer = { f ->
            when (f) {
                is TdApi.GetRecommendedChatFolders -> TdApi.RecommendedChatFolders().apply { chatFolders = arrayOf(folderIdea("Bots"), folderIdea("News")) }
                is TdApi.CreateChatFolder -> TdApi.ChatFolderInfo()
                else -> null
            }
        }
        rule.setContent { FolderIdeasDialog(session) { closed++ } }
        soon("tg:fideas:row")
        assertEquals(2, count("tg:fideas:row"))
        rule.onAllNodesWithTag("tg:fideas:add")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        rule.waitUntil(3000) { all<TdApi.CreateChatFolder>().isNotEmpty() }
        assertEquals("Bots", all<TdApi.CreateChatFolder>().single().folder.name.text.text)
    }

    @Test fun noSuggestionsLeftSaysSo() {
        td.answer = { f -> if (f is TdApi.GetRecommendedChatFolders) TdApi.RecommendedChatFolders().apply { chatFolders = emptyArray() } else null }
        rule.setContent { FolderIdeasDialog(session) { closed++ } }
        soon("tg:fideas:none")
    }
}
