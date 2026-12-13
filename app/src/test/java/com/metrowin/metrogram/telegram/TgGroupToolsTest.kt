package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The edit page of a group or a channel (lot L16) with a made-up TDLib: what is offered by right, and what each switch asks of Telegram. */
class TgGroupToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val tools = TgGroupTools(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()

    private fun owner() = TdApi.ChatMemberStatusCreator(false, true)
    private fun admin(restrict: Boolean = true, info: Boolean = true) =
        TdApi.ChatMemberStatusAdministrator(true, TdApi.ChatAdministratorRights().apply { canRestrictMembers = restrict; canChangeInfo = info })

    private fun supergroup(id: Long, status: TdApi.ChatMemberStatus, channel: Boolean, apply: TdApi.Supergroup.() -> Unit = {}): TdApi.Chat {
        val sg = TdApi.Supergroup().apply { this.id = id; this.status = status; isChannel = channel; apply() }
        store.onUpdate(TdApi.UpdateSupergroup(sg))
        answer = { f ->
            when (f) {
                is TdApi.GetSupergroup -> sg
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { description = "About"; canHideMembers = true; canToggleAggressiveAntiSpam = true; linkedChatId = 9 }
                else -> TdApi.Ok()
            }
        }
        return chatOf(id, "G$id", type = TdApi.ChatTypeSupergroup(id, channel)).also { store.onUpdate(TdApi.UpdateNewChat(it)) }
    }

    @Test
    fun theOwnerOfAGroupSeesTheSwitchesOfAGroupAndNotThoseOfAChannel() = runBlocking {
        supergroup(5, owner(), channel = false) { joinByRequest = true; hasLinkedChat = true }
        val e = tools.load(5)!!
        assertEquals("About", e.description)
        assertNotNull(e.perms); assertNull(e.sign); assertNull(e.discussion)
        assertEquals(false, e.hidden); assertEquals(false, e.antispam); assertEquals(true, e.byRequest); assertEquals(false, e.joinToSend); assertEquals(false, e.locked); assertEquals(false, e.history)
    }

    @Test
    fun aChannelHasTheSignatureAndTheGroupOfCommentsAndNoPermissions() = runBlocking {
        supergroup(6, admin(), channel = true) { signMessages = true }
        val e = tools.load(6)!!
        assertEquals(true, e.sign); assertEquals(9L, e.discussion)
        assertNull(e.perms); assertNull(e.hidden); assertNull(e.joinToSend)
        assertNull(e.locked) // only the owner
    }

    @Test
    fun aPlainMemberAndAPublicGroupLoseWhatTheyMayNotChange() = runBlocking {
        supergroup(7, TdApi.ChatMemberStatusMember(0), channel = false)
        val m = tools.load(7)!!
        assertFalse(m.canInfo); assertNull(m.perms); assertNull(m.byRequest); assertNull(m.history); assertNull(m.reactions)
        supergroup(8, owner(), channel = false) { usernames = TdApi.Usernames().apply { editableUsername = "pub" } }
        assertNull(tools.load(8)!!.history) // the history of a public group is always open
    }

    @Test
    fun eachSwitchAsksTelegramForItsOwnCall() = runBlocking {
        supergroup(5, owner(), channel = false)
        assertTrue(tools.setTitle(5, "  New  ")); assertEquals("New", all<TdApi.SetChatTitle>().single().title)
        assertTrue(tools.setDescription(5, "words")); assertEquals("words", all<TdApi.SetChatDescription>().single().description)
        assertTrue(tools.setHidden(5, true)); assertTrue(all<TdApi.ToggleSupergroupHasHiddenMembers>().single().hasHiddenMembers)
        assertTrue(tools.setAntispam(5, true)); assertTrue(all<TdApi.ToggleSupergroupHasAggressiveAntiSpamEnabled>().single().hasAggressiveAntiSpamEnabled)
        assertTrue(tools.setByRequest(5, true)); assertTrue(all<TdApi.ToggleSupergroupJoinByRequest>().single().joinByRequest)
        assertTrue(tools.setJoinToSend(5, true)); assertTrue(all<TdApi.ToggleSupergroupJoinToSendMessages>().single().joinToSendMessages)
        assertTrue(tools.setHistory(5, true)); assertTrue(all<TdApi.ToggleSupergroupIsAllHistoryAvailable>().single().isAllHistoryAvailable)
        assertTrue(tools.setLocked(5, true)); assertTrue(all<TdApi.ToggleChatHasProtectedContent>().single().hasProtectedContent)
        assertTrue(tools.setDiscussion(5, 9)); assertEquals(9L, all<TdApi.SetChatDiscussionGroup>().single().discussionChatId)
        assertTrue(tools.setPhoto(5, "/p.jpg")); assertEquals("/p.jpg", ((all<TdApi.SetChatPhoto>().single().photo as TdApi.InputChatPhotoStatic).photo as TdApi.InputFileLocal).path)
        assertTrue(tools.setPerms(5, TgPerms(links = false))); assertFalse(all<TdApi.SetChatPermissions>().single().permissions.canAddLinkPreviews)
    }

    @Test
    fun anEmptyTitleOrALongDescriptionNeverLeavesThePhone() = runBlocking {
        supergroup(5, owner(), channel = false)
        assertFalse(tools.setTitle(5, "   ")); assertFalse(tools.setTitle(5, "x".repeat(MAX_GROUP_TITLE + 1)))
        assertFalse(tools.setDescription(5, "x".repeat(MAX_GROUP_DESCRIPTION + 1)))
        assertTrue(all<TdApi.SetChatTitle>().isEmpty() && all<TdApi.SetChatDescription>().isEmpty())
    }

    @Test
    fun aRefusalOfTelegramIsReportedAndReactionsKeepTheirCount() = runBlocking {
        supergroup(5, owner(), channel = false)
        answer = { TdApi.Error(400, "CHAT_NOT_MODIFIED") }
        assertFalse(tools.setHidden(5, true))
        answer = { TdApi.Ok() }
        assertTrue(tools.setReactions(5, listOf("👍")))
        val some = all<TdApi.SetChatAvailableReactions>().single().availableReactions as TdApi.ChatAvailableReactionsSome
        assertEquals("👍", (some.reactions.single() as TdApi.ReactionTypeEmoji).emoji); assertEquals(1, some.maxReactionCount)
        assertTrue(tools.setReactions(5, null)); assertTrue(all<TdApi.SetChatAvailableReactions>().last().availableReactions is TdApi.ChatAvailableReactionsAll)
    }

    @Test
    fun theReactionsOfAChatReadBackAsTheyWereSet() {
        assertNull(reactionsOf(chatOf(1, "A").apply { availableReactions = TdApi.ChatAvailableReactionsAll(1) }))
        assertEquals(listOf("🔥"), reactionsOf(chatOf(1, "A").apply { availableReactions = reactionsToTd(listOf("🔥"), 2) }))
        assertEquals(emptyList<String>(), reactionsOf(chatOf(1, "A").apply { availableReactions = reactionsToTd(emptyList(), 1) }))
    }
}
