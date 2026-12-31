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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Contacts (35), the hub People (52), the grid of favorites (88) and the own profile (36), with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgPeopleTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) })
    private val people = TgPeople(store)
    private val profile = TgProfile(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()

    // ---- 35

    @Test
    fun theBookGoesToTelegramInBatchesOfAHundredAndTheAnswerSaysWhoIsNotThere() = runBlocking {
        val book = (1..250).map { PhoneEntry("Name$it Family", "+39333${1000 + it}") }
        answer = { f ->
            when (f) {
                // Every third number is on Telegram.
                is TdApi.ImportContacts -> TdApi.ImportedContacts(LongArray(f.contacts.size) { i -> if (i % 3 == 0) 77L else 0L }, IntArray(f.contacts.size))
                is TdApi.GetContacts -> TdApi.Users(0, LongArray(0))
                else -> TdApi.Ok()
            }
        }
        val r = people.importBook(book).value!!
        assertEquals(listOf(100, 100, 50), all<TdApi.ImportContacts>().map { it.contacts.size })
        assertEquals(85, r.found) // 34 + 34 + 17: index 0 of each batch, then every third
        assertEquals(250 - 85, r.missing.size)
        // The name is split in first and last, and the number is sent as it is.
        val first = all<TdApi.ImportContacts>().first().contacts.first()
        assertEquals("Name1", first.firstName)
        assertEquals("Family", first.lastName)
        assertEquals("+393331001", first.phoneNumber)
        assertTrue(all<TdApi.GetContacts>().isNotEmpty()) // the contacts of the account are loaded again
    }

    @Test
    fun aRefusalOfTelegramStopsTheImportAndSaysWhy() = runBlocking {
        answer = { TdApi.Error(429, "Too Many Requests: retry after 30") }
        val r = people.importBook(listOf(PhoneEntry("Ada", "+393331234567"), PhoneEntry("Bob", "+393331234568")))
        assertEquals(TgError.FloodWait(30), r.error)
        assertNull(r.value)
        assertEquals(1, all<TdApi.ImportContacts>().size)
    }

    @Test
    fun anEmptyBookSendsNothing() = runBlocking {
        val r = people.importBook(emptyList()).value!!
        assertEquals(0, r.found)
        assertTrue(all<TdApi.ImportContacts>().isEmpty())
    }

    @Test
    fun aPublicNameBecomesAContactOnlyIfItIsAPerson() = runBlocking {
        answer = { f ->
            when (f) {
                is TdApi.SearchPublicChat -> when (f.username) {
                    "ada" -> chatOf(5, "Ada", type = TdApi.ChatTypePrivate(5))
                    "robot" -> chatOf(6, "Robot", type = TdApi.ChatTypePrivate(6))
                    "news" -> chatOf(7, "News", type = TdApi.ChatTypeSupergroup(7, true))
                    else -> TdApi.Error(400, "USERNAME_NOT_OCCUPIED")
                }
                is TdApi.GetUser -> if (f.userId == 6L) userOf(6, "Robot").apply { type = TdApi.UserTypeBot() } else userOf(f.userId, "Ada", "Lovelace")
                is TdApi.GetContacts -> TdApi.Users(0, LongArray(0))
                else -> TdApi.Ok()
            }
        }
        assertEquals(5L, people.addByUsername("@ada").value)
        val add = all<TdApi.AddContact>().single()
        assertEquals(5L, add.userId)
        assertEquals("Ada", add.contact.firstName)
        assertFalse(add.sharePhoneNumber) // the number of the person is not given away by an add
        for (bad in listOf("robot", "news", "nobody", "", "@", "with space", "x/y")) assertEquals(bad, TgError.BadLink, people.addByUsername(bad).error)
        assertEquals(1, all<TdApi.AddContact>().size)
    }

    @Test
    fun theProfileLinkIsThePublicNameOrNothing() = runBlocking {
        answer = { f -> if (f is TdApi.GetMe) userOf(1, "Me").apply { usernames = TdApi.Usernames(arrayOf("ada_l"), emptyArray(), "ada_l", emptyArray(), "") } else TdApi.Ok() }
        assertEquals("https://t.me/ada_l", people.profileLink())
        answer = { f -> if (f is TdApi.GetMe) userOf(1, "Me") else TdApi.Ok() }
        assertNull(people.profileLink())
    }

    @Test
    fun theInviteTextCarriesTheLinkWhenThereIsOne() {
        assertEquals("Come https://t.me/ada", TgPeople.inviteText("Come", "https://t.me/ada"))
        assertEquals("Come", TgPeople.inviteText("Come", null))
    }

    // ---- 52

    @Test
    fun theHubMergesContactsChatsAndTheBook() {
        val contacts = listOf(TgContact(1, "Ada", "+39 333 123 4567"), TgContact(2, "Bob", "+39 333 999 0000"), TgContact(3, "Carl", ""))
        val chats = listOf(
            chatRow(2, "Bob", date = 2000, text = "see you"), chatRow(1, "Ada", date = 1000, text = "hello"),
            chatRow(9, "Some group", TgChatKind.Group, date = 3000, text = "group"), // not a contact
        )
        val book = listOf(PhoneEntry("Ada from the phone", "0039333-123-4567"), PhoneEntry("Dora", "+39 340 111 2222"), PhoneEntry("Anna", "+39 340 000 1111"))
        val rows = mergePeople(contacts, chats, book)
        // With a message first (the latest on top), then the others, then those to invite by name.
        assertEquals(listOf("Bob", "Ada", "Carl", "Anna", "Dora"), rows.map { it.name })
        assertEquals("see you", rows[0].last?.text)
        assertTrue(rows[1].inBook) // the same number written another way
        assertFalse(rows[0].inBook)
        assertEquals(listOf(2L, 1L, 3L, 0L, 0L), rows.map { it.userId })
        assertNull(rows[3].last)
    }

    @Test
    fun aNumberIsTheSameWhateverWayItIsWritten() {
        assertEquals(TgPhones.key("+39 333 123 4567"), TgPhones.key("0039-333-1234567"))
        assertEquals(TgPhones.key("333 123 4567"), TgPhones.key("+393331234567"))
    }

    // ---- 88

    @Test
    fun theGridKeepsSixPeopleInTheOrderTheyWereAddedAndNoMore() {
        val contacts = (1L..8L).map { TgContact(it, "P$it") }
        for (i in 1L..6L) assertTrue(people.setFavorite(i, true))
        assertFalse(people.setFavorite(7, true)) // full
        assertEquals((1L..6L).toList(), people.favorites(contacts).map { it.id })
        assertTrue(people.setFavorite(3, false))
        assertTrue(people.setFavorite(7, true))
        assertEquals(listOf(1L, 2L, 4L, 5L, 6L, 7L), people.favorites(contacts).map { it.id })
        // A person who is no longer a contact is not in the grid; putting one in twice does not double it.
        assertEquals(listOf(1L, 2L), people.favorites(contacts.take(2)).map { it.id })
        assertTrue(people.setFavorite(1, true))
        assertEquals(6, store.local.data.value.favoritePeople.size)
        // The grid survives the sealed file.
        val again = TgLocalData.fromJson(store.local.data.value.toJson())
        assertEquals(store.local.data.value.favoritePeople, again.favoritePeople)
    }

    // ---- 36

    @Test
    fun theProfileIsReadWithItsPhotosAndBirthday() = runBlocking {
        answer = { f ->
            when (f) {
                is TdApi.GetMe -> userOf(1, "Ada", "Lovelace").apply { usernames = TdApi.Usernames(arrayOf("ada"), emptyArray(), "ada", emptyArray(), "") }
                is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { bio = ft("Maths"); birthdate = TdApi.Birthdate(10, 12, 1815) }
                is TdApi.GetUserProfilePhotos -> TdApi.ChatPhotos(2, arrayOf(TdApi.ChatPhoto().apply { id = 11 }, TdApi.ChatPhoto().apply { id = 12 }))
                else -> TdApi.Ok()
            }
        }
        val p = profile.load().value!!
        assertEquals("Ada", p.first)
        assertEquals("Lovelace", p.last)
        assertEquals("Maths", p.bio)
        assertEquals("ada", p.username)
        assertEquals(TgDate(10, 12, 1815), p.birthdate)
        assertEquals(listOf(11L, 12L), p.photos.map { it.id })
    }

    @Test
    fun theChangesOfTheProfileAreCheckedBeforeTheyGo() = runBlocking {
        assertNull(profile.setName(" Ada ", " Lovelace "))
        assertEquals("Ada", all<TdApi.SetName>().single().firstName)
        assertEquals("Lovelace", all<TdApi.SetName>().single().lastName)
        assertEquals(TgError.Other, profile.setName("  ", "x")) // a first name is needed
        assertEquals(TgError.Other, profile.setName("a".repeat(65), ""))
        assertNull(profile.setBio("x".repeat(70)))
        assertEquals(TgError.Other, profile.setBio("x".repeat(71)))
        assertNull(profile.setBirthdate(TgDate(29, 2)))
        assertEquals(TgError.Other, profile.setBirthdate(TgDate(29, 2, 2023)))
        assertEquals(TgError.Other, profile.setBirthdate(TgDate(31, 4)))
        assertEquals(TgError.Other, profile.setBirthdate(TgDate(1, 13)))
        assertEquals(TgError.Other, profile.setBirthdate(TgDate(1, 1, 1800)))
        assertNull(profile.setBirthdate(null)) // takes the birthday away
        val births = all<TdApi.SetBirthdate>()
        assertEquals(listOf(true, true), listOf(births[0].birthdate != null, births[1].birthdate == null))
        assertNull(profile.setUsername("ada_l"))
        assertNull(profile.setUsername("@ada_l2"))
        assertNull(profile.setUsername("")) // none
        for (bad in listOf("abc", "1ada_l", "ada-l", "a".repeat(33))) assertEquals(bad, TgError.BadLink, profile.setUsername(bad))
        assertEquals(listOf("ada_l", "ada_l2", ""), all<TdApi.SetUsername>().map { it.username })
        assertEquals(1, all<TdApi.SetBio>().size)
    }

    @Test
    fun aTakenPublicNameIsSaidAsSuch() = runBlocking {
        answer = { TdApi.Error(400, "USERNAME_OCCUPIED") }
        assertEquals(TgError.BadLink, profile.setUsername("taken_name"))
    }

    /** Only "make current" exists: the calls, replayed as Telegram does them (the one made current goes first), must give the order asked for. */
    @Test
    fun aPhotoMovesToAnyPlaceByMakingPhotosCurrent() = runBlocking {
        val ids = listOf(1L, 2L, 3L, 4L, 5L)
        for (from in ids.indices) for (to in ids.indices) {
            val before = all<TdApi.SetProfilePhoto>().size
            assertNull(profile.movePhoto(ids, from, to))
            val line = ids.toMutableList()
            all<TdApi.SetProfilePhoto>().drop(before).forEach { val id = (it.photo as TdApi.InputChatPhotoPrevious).chatPhotoId; line.remove(id); line.add(0, id) }
            assertEquals("$from to $to", ids.toMutableList().also { it.add(to, it.removeAt(from)) }, line)
        }
    }

    @Test
    fun aPhotoIsAddedFromAFileAndDeletedById() = runBlocking {
        assertNull(profile.addPhoto("/cache/photo.jpg"))
        val set = all<TdApi.SetProfilePhoto>().single()
        assertEquals("/cache/photo.jpg", ((set.photo as TdApi.InputChatPhotoStatic).photo as TdApi.InputFileLocal).path)
        assertFalse(set.isPublic)
        assertNull(profile.deletePhoto(12))
        assertEquals(12L, all<TdApi.DeleteProfilePhoto>().single().profilePhotoId)
    }

    @Test
    fun theDatesAreRealDays() {
        assertTrue(TgDates.valid(TgDate(29, 2, 2024)))
        assertFalse(TgDates.valid(TgDate(29, 2, 2023)))
        assertTrue(TgDates.valid(TgDate(29, 2)))
        assertFalse(TgDates.valid(TgDate(0, 5)))
        assertFalse(TgDates.valid(TgDate(5, 0)))
        assertFalse(TgDates.valid(TgDate(1, 1, 2100), thisYear = 2026))
    }

    @Test
    fun aGreetingIsOnlyADraftAndAnOwnDraftIsKept() = runBlocking {
        val chat = TdApi.Chat().apply { id = 7; type = TdApi.ChatTypePrivate(7); title = "Ada" }
        answer = { f -> if (f is TdApi.CreatePrivateChat) chat else TdApi.Ok() }
        assertEquals(7L, TgBirthdays(store).prepareGreeting(7, "Happy birthday, Ada!"))
        val d = all<TdApi.SetChatDraftMessage>().single()
        assertEquals("Happy birthday, Ada!", ((d.draftMessage.content) as TdApi.DraftMessageContentText).text.text)
        assertTrue(all<TdApi.SendMessage>().isEmpty())
        // The chat already holds the person's own words: they stay.
        store.onUpdate(TdApi.UpdateNewChat(TdApi.Chat().apply {
            id = 8; type = TdApi.ChatTypePrivate(8); title = "Bob"; positions = arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), 5, false, null))
            draftMessage = TdApi.DraftMessage(null, 1, TdApi.DraftMessageContentText(TdApi.FormattedText("mine", emptyArray()), null), 0, null)
        }))
        answer = { f -> if (f is TdApi.CreatePrivateChat) TdApi.Chat().apply { id = 8; type = TdApi.ChatTypePrivate(8); title = "Bob" } else TdApi.Ok() }
        TgBirthdays(store).prepareGreeting(8, "Happy birthday, Bob!")
        assertEquals(1, all<TdApi.SetChatDraftMessage>().size)
    }

    @Test
    fun theNewPagesSurviveTheRouteText() {
        for (r in listOf(TgRoute.Profile, TgRoute.LinkDevice, TgRoute.Birthdays)) assertEquals(r, TgRoute.decode(r.encode()))
    }

    private fun chatRow(id: Long, title: String, kind: TgChatKind = TgChatKind.Private, date: Int, text: String) =
        TgChatRow(id, title, kind, TgPreview(TgKind.Text, text), date, 0, false, false, null, null)
}
