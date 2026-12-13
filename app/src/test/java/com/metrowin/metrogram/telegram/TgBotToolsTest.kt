package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tools about bots (lot L18) with a made-up TDLib: drafts, start, add to a group, what a keyboard button asks to share. */
class TgBotToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val bots = TgBotTools(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()

    private fun bot(id: Long) {
        store.knowUser(userOf(id, "Bot$id").apply { type = TdApi.UserTypeBot() })
        store.onUpdate(TdApi.UpdateNewChat(chatOf(id, "Bot$id", type = TdApi.ChatTypePrivate(id))))
    }

    @Test
    fun draftsAreAllThrownAwayAndAFailureIsSaid() = runBlocking {
        assertTrue(bots.clearDrafts())
        assertFalse(all<TdApi.ClearAllDraftMessages>().single().excludeSecretChats)
        answer = { TdApi.Error(400, "no") }
        assertFalse(bots.clearDrafts())
    }

    @Test
    fun aBotIsKnownByItsChatAndStartedWithTheParameter() = runBlocking {
        bot(5)
        store.knowUser(userOf(6, "Ada"))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(6, "Ada")))
        assertEquals(5L, bots.botOf(5))
        assertEquals(0L, bots.botOf(6))
        assertTrue(bots.start(5, 5, "abc"))
        val s = all<TdApi.SendBotStartMessage>().single()
        assertEquals(Triple(5L, 5L, "abc"), Triple(s.botUserId, s.chatId, s.parameter))
    }

    @Test
    fun theBotIntroIsWhatItsProfileSays() = runBlocking {
        answer = { if (it is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply { botInfo = TdApi.BotInfo().apply { description = "I do tricks" } } else TdApi.Ok() }
        assertEquals("I do tricks", bots.intro(5))
        answer = { TdApi.Error(400, "no") }
        assertEquals("", bots.intro(5))
    }

    @Test
    fun addingToAGroupJustAddsWithoutAParameterAndStartsThereWithOne() = runBlocking {
        assertTrue(bots.addToGroup(5, 100, ""))
        assertEquals(listOf(100L to 5L), all<TdApi.AddChatMember>().map { it.chatId to it.userId })
        assertTrue(bots.addToGroup(5, 100, "p"))
        assertEquals("p", all<TdApi.SendBotStartMessage>().single().parameter)
        assertEquals(1, all<TdApi.AddChatMember>().size)
    }

    @Test
    fun theGroupsOfferedAreThoseWherePeopleMayBeAdded() {
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 100; status = TdApi.ChatMemberStatusCreator(false, true) }))
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 101; status = TdApi.ChatMemberStatusRestricted(true, 0, TdApi.ChatPermissions().apply { canInviteUsers = false }) }))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(100, "Mine", type = TdApi.ChatTypeSupergroup(100, false))))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(101, "Locked", type = TdApi.ChatTypeSupergroup(101, false))))
        assertEquals(listOf(100L), bots.groupsToAdd().map { it.id })
    }

    @Test
    fun aKeyboardButtonThatAsksForPeopleOrAChatIsKnown() {
        val users = TdApi.KeyboardButton().apply { text = "Pick"; type = TdApi.KeyboardButtonTypeRequestUsers(3, true, true, false, false, 2, false, false, false) }
        val chat = TdApi.KeyboardButton().apply { text = "Chat"; type = TdApi.KeyboardButtonTypeRequestChat().apply { id = 4; chatIsChannel = true } }
        val m = markupOf(TdApi.ReplyMarkupShowKeyboard().apply { rows = arrayOf(arrayOf(users, chat)) })!!
        assertEquals(TgAsk(3, false, 2, true), m.rows[0][0].ask)
        assertEquals(TgAsk(4, true, 1, null, true, false), m.rows[0][1].ask)
        assertEquals(TgBtnKind.Ask, m.rows[0][0].kind)
    }

    @Test
    fun peopleAreChosenFromTheChatsAndOnlyBotsWhenAsked() {
        bot(5)
        store.onUpdate(TdApi.UpdateNewChat(chatOf(6, "Ada")))
        store.knowUser(userOf(6, "Ada"))
        assertEquals(setOf(5L, 6L), bots.choices(TgAsk(1, false, 2)).map { it.id }.toSet())
        assertEquals(listOf(5L), bots.choices(TgAsk(1, false, 2, true)).map { it.id })
        assertEquals(listOf(6L), bots.choices(TgAsk(1, false, 2, false)).map { it.id })
    }

    @Test
    fun sharingGivesTheBotAtMostWhatItAskedFor() = runBlocking {
        assertFalse(bots.share(9, 70, TgAsk(3, false, 2), emptyList()))
        assertTrue(bots.share(9, 70, TgAsk(3, false, 2), listOf(1, 2, 3)))
        val u = all<TdApi.ShareUsersWithBot>().single()
        assertEquals(listOf(1L, 2L), u.sharedUserIds.toList())
        assertEquals(3, u.buttonId)
        assertEquals(70L, (u.source as TdApi.KeyboardButtonSourceMessage).messageId)
        assertFalse(u.onlyCheck)
        assertTrue(bots.share(9, 70, TgAsk(4, true), listOf(100)))
        assertEquals(100L, all<TdApi.ShareChatWithBot>().single().sharedChatId)
    }
}
