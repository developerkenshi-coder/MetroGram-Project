package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tools for contacts and the profile (lot L12): what they ask of Telegram, and how the list of people is ordered. */
class TgPeopleToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val people = TgPeople(store)
    private val profile = TgProfile(store)

    @After fun end() = scope.cancel()

    private fun user(id: Long) = TdApi.User().apply { this.id = id; firstName = "Ann"; lastName = "B"; type = TdApi.UserTypeRegular() }

    @Test
    fun aNumberFindsThePersonAndTheSwitchDecidesIfTheOwnNumberGoes() = runBlocking {
        answer = { f -> when (f) { is TdApi.SearchUserByPhoneNumber -> user(9); is TdApi.GetContacts -> TdApi.Users(0, LongArray(0)); else -> TdApi.Ok() } }
        val r = people.addByUsername("+39 333 123 4567", share = true)
        assertEquals(9L, r.value)
        assertEquals("+393331234567", sent.filterIsInstance<TdApi.SearchUserByPhoneNumber>().single().phoneNumber)
        val add = sent.filterIsInstance<TdApi.AddContact>().single()
        assertTrue(add.sharePhoneNumber); assertEquals("+393331234567", add.contact.phoneNumber)
        people.addByUsername("+393331234567")
        assertFalse(sent.filterIsInstance<TdApi.AddContact>().last().sharePhoneNumber)
    }

    @Test
    fun aNumberNobodyHasIsABadLink() = runBlocking {
        answer = { f -> if (f is TdApi.SearchUserByPhoneNumber) TdApi.Error(404, "USER_NOT_FOUND") else TdApi.Ok() }
        assertEquals(TgError.BadLink, people.addByUsername("+393331234567").error)
        assertTrue(sent.none { it is TdApi.AddContact })
    }

    @Test
    fun theCommandsGoWithTheRightArguments() = runBlocking {
        answer = { f -> if (f is TdApi.GetContacts) TdApi.Users(0, LongArray(0)) else TdApi.Ok() }
        assertNull(people.sharePhone(4))
        assertEquals(4L, sent.filterIsInstance<TdApi.SharePhoneNumber>().single().userId)
        assertNull(people.remove(listOf(1, 2, 3)))
        assertEquals(listOf(1L, 2L, 3L), sent.filterIsInstance<TdApi.RemoveContacts>().single().userIds.toList())
        sent.clear(); assertNull(people.remove(emptyList())); assertTrue("nothing to remove asks nothing", sent.isEmpty())
        assertNull(people.forgetImported()); assertTrue(sent.any { it is TdApi.ClearImportedContacts })
        assertNull(people.addToGroup(8, 4))
        val m = sent.filterIsInstance<TdApi.AddChatMember>().single(); assertEquals(8L, m.chatId); assertEquals(4L, m.userId)
    }

    @Test
    fun joinedNoticesAreTheOppositeOfTheOptionOfTelegram() = runBlocking {
        answer = { f -> if (f is TdApi.GetOption) TdApi.OptionValueBoolean(true) else TdApi.Ok() }
        assertFalse(people.joinedNotices())
        answer = { f -> if (f is TdApi.GetOption) TdApi.OptionValueEmpty() else TdApi.Ok() }
        assertTrue(people.joinedNotices())
        assertNull(people.setJoinedNotices(false))
        val o = sent.filterIsInstance<TdApi.SetOption>().single()
        assertEquals("disable_contact_registered_notifications", o.name); assertTrue((o.value as TdApi.OptionValueBoolean).value)
    }

    @Test
    fun usernamesAreToggledAndReordered() = runBlocking {
        assertNull(profile.setUsernameActive("fancy", false))
        assertNull(profile.reorderUsernames(listOf("b", "a")))
        assertEquals(false, sent.filterIsInstance<TdApi.ToggleUsernameIsActive>().single().isActive)
        assertEquals(listOf("b", "a"), sent.filterIsInstance<TdApi.ReorderActiveUsernames>().single().usernames.toList())
    }

    @Test
    fun lastSeenAndOrder() {
        assertEquals(500L, seenOf(TdApi.UserStatusOnline(900), 500))
        assertEquals(40L, seenOf(TdApi.UserStatusOffline(40), 500))
        assertEquals(0L, seenOf(null, 500))
        assertTrue(seenOf(TdApi.UserStatusRecently(), 1_000_000) > seenOf(TdApi.UserStatusLastWeek(), 1_000_000))
        val rows = listOf(
            TgPeopleRow(1, "Zed", "", null, 5, null, false), TgPeopleRow(2, "Abe", "", null, 0, null, false),
            TgPeopleRow(0, "Inv", "1", null, 0, null, true), TgPeopleRow(3, "Moe", "", null, 0, null, false),
        )
        assertEquals(listOf("Abe", "Moe", "Zed", "Inv"), orderPeople(rows, TgPeopleSort.Name, emptyMap()).map { it.name })
        assertEquals(listOf("Moe", "Zed", "Abe", "Inv"), orderPeople(rows, TgPeopleSort.Seen, mapOf(3L to 90L, 1L to 80L)).map { it.name })
        assertEquals(rows, orderPeople(rows, TgPeopleSort.Chats, emptyMap()))
    }
}
