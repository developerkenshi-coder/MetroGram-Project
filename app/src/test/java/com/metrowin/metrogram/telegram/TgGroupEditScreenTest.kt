package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page "Edit" of a group or channel (lot L16): what an administrator may change, and nothing for who may not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h2400dp")
class TgGroupEditScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })

    @After fun end() { scope.cancel(); TgIncoming.clear() }

    private fun rights() = TdApi.ChatAdministratorRights().apply { canChangeInfo = true; canRestrictMembers = true; canInviteUsers = true; canPinMessages = true }

    private fun open(status: TdApi.ChatMemberStatus, channel: Boolean = false, full: TdApi.SupergroupFullInfo.() -> Unit = {}, group: TdApi.Supergroup.() -> Unit = {}) {
        val sg = TdApi.Supergroup().apply { id = 5; this.status = status; isChannel = channel; group() }
        td.answer = { f ->
            when (f) {
                is TdApi.GetSupergroup -> sg
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { description = "About us"; full() }
                else -> null
            }
        }
        td.push(TdApi.UpdateSupergroup(sg))
        td.push(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, channel), last = textMsg(1, 5, "hi")).apply { permissions = TdApi.ChatPermissions() }))
        rule.setContent { TgGroupEditPage(5, session) }
        rule.waitUntil(3000) { exists("tg:ge:title") && td.sent.any { it is TdApi.GetSupergroupFullInfo } }
        rule.waitForIdle()
    }

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun type(tag: String, text: String) {
        rule.onAllNodes(hasSetTextAction())[if (tag == "tg:ge:name") 0 else 1].performTextReplacement(text); rule.waitForIdle()
    }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()

    @Test
    fun anAdministratorChangesTheNameAndTheWordsAboutTheGroup() {
        open(TdApi.ChatMemberStatusAdministrator(true, rights()))
        assertTrue(exists("tg:ge:name") && exists("tg:ge:about"))
        type("tg:ge:name", "Hikers 2")
        click("tg:ge:name:save")
        assertEquals("Hikers 2", all<TdApi.SetChatTitle>().single().title)
        type("tg:ge:about", "Sunday walks")
        click("tg:ge:about:save")
        assertEquals("Sunday walks", all<TdApi.SetChatDescription>().single().description)
    }

    @Test
    fun anEmptyNameIsNeverSent() {
        open(TdApi.ChatMemberStatusAdministrator(true, rights()))
        type("tg:ge:name", "   ")
        click("tg:ge:name:save")
        assertTrue(all<TdApi.SetChatTitle>().isEmpty())
    }

    @Test
    fun aSwitchAsksTelegramForTheOppositeAndTheReactionsGoOneByOne() {
        open(TdApi.ChatMemberStatusAdministrator(true, rights()), full = { canToggleAggressiveAntiSpam = true; hasAggressiveAntiSpamEnabled = false })
        click("tg:perm:ge:antispam")
        assertEquals(true, all<TdApi.ToggleSupergroupHasAggressiveAntiSpamEnabled>().single().hasAggressiveAntiSpamEnabled)
        click("tg:ge:r:none")
        assertTrue((all<TdApi.SetChatAvailableReactions>().last().availableReactions as TdApi.ChatAvailableReactionsSome).reactions.isEmpty())
        click("tg:ge:r:all")
        assertTrue(all<TdApi.SetChatAvailableReactions>().last().availableReactions is TdApi.ChatAvailableReactionsAll)
        click("tg:ge:r:👍")
        val some = all<TdApi.SetChatAvailableReactions>().last().availableReactions as TdApi.ChatAvailableReactionsSome
        assertEquals(listOf("👍"), some.reactions.map { (it as TdApi.ReactionTypeEmoji).emoji })
    }

    @Test
    fun theMembersMayDoSwitchesAreOfferedToWhoCanRestrictThem() {
        open(TdApi.ChatMemberStatusAdministrator(true, rights()))
        click("tg:perm:messages")
        assertEquals(1, all<TdApi.SetChatPermissions>().size)
    }

    @Test
    fun aChannelOffersTheSignatureAndNoMemberPermissions() {
        open(TdApi.ChatMemberStatusAdministrator(true, rights()), channel = true)
        assertTrue(exists("tg:perm:ge:sign"))
        assertFalse(exists("tg:perm:messages"))
        click("tg:perm:ge:sign")
        assertEquals(true, all<TdApi.ToggleSupergroupSignMessages>().single().signMessages)
    }

    @Test
    fun aPlainMemberSeesNoFieldAndNoSwitch() {
        open(TdApi.ChatMemberStatusMember(0))
        assertFalse(exists("tg:ge:name") || exists("tg:ge:about") || exists("tg:perm:messages") || exists("tg:ge:r:all"))
    }
}
