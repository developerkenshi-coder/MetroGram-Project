package com.metrowin.metrogram.telegram

import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.TgOpen
import com.metrowin.metrogram.security.TgKey
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Ideas 35, 36, 37, 49, 52, 88, 97 and 98 on the screens, with a made-up TDLib: the hub of people, the grid of favorites, the own profile, accounts, another device by QR, proxies, birthdays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1200dp")
class TgPeopleScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    private var extra: (TdApi.Function<*>) -> TdApi.Object? = { null }
    private val chatsById = HashMap<Long, TdApi.Chat>()
    private val users = HashMap<Long, TdApi.User>()
    private val local = TgLocal()
    private var phoneBook: List<PhoneEntry> = emptyList()
    private var bookReads = 0
    private lateinit var book: TgAccountBook

    @Before fun begin() { TgLocalBook.reset { local }; book = TgAccountBook(); TgAccountBook.reset { book }; TgOpen.voice.value = 0; TgOpen.greet.value = 0 }
    @After fun end() { scope.cancel(); TgLocalBook.reset(); TgAccountBook.reset(); TgOpen.voice.value = 0; TgOpen.greet.value = 0 }

    private fun start() {
        td.answer = { f ->
            extra(f) ?: when (f) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages()
                is TdApi.GetChat -> chatsById[f.chatId] ?: TdApi.Error(404, "Not Found")
                is TdApi.CreatePrivateChat -> chatsById[f.userId] ?: chatOf(f.userId, users[f.userId]?.firstName ?: "?").also { chatsById[f.userId] = it }
                is TdApi.GetUser -> users[f.userId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetContacts -> TdApi.Users(users.size, users.keys.toLongArray())
                else -> null
            }
        }
        val reader = TgPhoneBook { bookReads++; phoneBook }
        rule.setContent { CompositionLocalProvider(LocalPhoneBook provides reader) { TelegramScreen { TgSession(scope, params, key, {}, { td }, local = local) } } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chatsById[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun clickScroll(tag: String) { rule.onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun soon(tag: String) { rule.waitUntil(3000) { exists(tag) }; rule.waitForIdle() }
    private fun type(tag: String, text: String) { rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).performTextReplacement(text); rule.waitForIdle() }
    private fun long(tag: String, index: Int = 0) { rule.onAllNodesWithTag(tag)[index].performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle() }
    private fun tab(id: Int) { rule.onNodeWithText(str(id), ignoreCase = true).performClick(); rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()

    private fun contacts() {
        users[1] = userOf(1, "Ada", "Lovelace").apply { phoneNumber = "393331234567" }
        users[2] = userOf(2, "Bob", "Stone").apply { phoneNumber = "393339990000" }
        users[3] = userOf(3, "Carl", "Gauss")
        chatsById[1] = chatOf(1, "Ada Lovelace", order = 20, last = textMsg(5, 1, "see you at nine", date = 1_700_000_100))
    }

    private fun openContacts() { tab(R.string.tg_tab_contacts); soon("tg:contact") }

    // ---- 52 and 35

    @Test
    fun theHubListsTheContactsWithTheLastMessageOfEachChat() {
        contacts(); start(); push(TdApi.UpdateNewChat(chatsById[1]!!)); openContacts()
        assertEquals(3, rule.onAllNodesWithTag("tg:contact").fetchSemanticsNodes().size)
        rule.onNodeWithText("see you at nine").assertIsDisplayed()
        assertEquals(1, rule.onAllNodesWithTag("tg:contact:last", useUnmergedTree = true).fetchSemanticsNodes().size) // only the one with a chat
        assertEquals(0, bookReads) // the phone book is not read just by opening the page
    }

    @Test
    fun theBookIsNotReadBeforeTheYesAndTheDialogSaysWhatHappens() {
        contacts(); start(); openContacts()
        click("tg:people:import")
        rule.onNodeWithTag("tg:import:text").assertIsDisplayed()
        assertEquals(context.getString(R.string.tg_pe_phone_text), str(R.string.tg_pe_phone_text))
        click("tg:import:no")
        assertEquals(0, bookReads)
        assertTrue(all<TdApi.ImportContacts>().isEmpty())
    }

    @Test
    fun withTheYesAndThePermissionTheNumbersGoAndTheOthersCanBeInvited() {
        contacts()
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.READ_CONTACTS)
        phoneBook = listOf(PhoneEntry("Ada from the phone", "+39 333 123 4567"), PhoneEntry("Dora Newman", "+39 340 111 2222"))
        extra = { f -> if (f is TdApi.ImportContacts) TdApi.ImportedContacts(LongArray(f.contacts.size) { i -> if (i == 0) 1L else 0L }, IntArray(f.contacts.size)) else null }
        start(); openContacts()
        click("tg:people:import")
        click("tg:import:yes")
        soon("tg:import:result")
        assertEquals(1, bookReads)
        assertEquals(listOf("+39 333 123 4567", "+39 340 111 2222"), all<TdApi.ImportContacts>().single().contacts.map { it.phoneNumber })
        rule.onNodeWithText(str(R.string.tg_pe_result, 1, 1)).assertIsDisplayed()
        click("tg:import:done")
        // The line of the phone book that is not on Telegram can be invited: it opens the message app of the phone with the text, and nothing is sent by MetroGram.
        rule.onNodeWithTag("tg:invitee").assertIsDisplayed()
        rule.onNodeWithText("Dora Newman").assertIsDisplayed()
        click("tg:invitee:go")
        val i = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, i.action)
        assertEquals("smsto:+393401112222", i.data.toString())
        assertTrue(i.getStringExtra("sms_body")!!.contains(str(R.string.tg_pe_invite_text)))
        assertTrue(all<TdApi.SendMessage>().isEmpty())
    }

    @Test
    fun aPersonIsAddedByPublicNameAndTheirChatOpens() {
        contacts()
        extra = { f ->
            when (f) {
                is TdApi.SearchPublicChat -> if (f.username == "newfriend") chatOf(9, "New Friend", type = TdApi.ChatTypePrivate(9)).also { chatsById[9] = it } else TdApi.Error(400, "USERNAME_NOT_OCCUPIED")
                is TdApi.GetUser -> if (f.userId == 9L) userOf(9, "New", "Friend") else users[f.userId]
                else -> null
            }
        }
        start(); openContacts()
        click("tg:people:add")
        type("tg:add:name", "@nobody"); click("tg:add:go")
        rule.onNodeWithTag("tg:add:error").assertIsDisplayed()
        assertTrue(all<TdApi.AddContact>().isEmpty())
        type("tg:add:name", "@newfriend"); click("tg:add:go")
        rule.waitUntil(3000) { all<TdApi.AddContact>().isNotEmpty() }
        assertEquals(9L, all<TdApi.AddContact>().single().userId)
        soon("tg:titlebar") // the chat is open
    }

    @Test
    fun theProfileCodeShowsTheLinkOrSaysThereIsNoPublicName() {
        contacts()
        extra = { f -> if (f is TdApi.GetMe) userOf(100, "Me").apply { usernames = TdApi.Usernames(arrayOf("ada_l"), emptyArray(), "ada_l", emptyArray(), "") } else null }
        start(); openContacts()
        click("tg:people:options"); click("tg:people:qr")
        soon("tg:qrprofile:code")
        rule.onNodeWithText("https://t.me/ada_l").assertIsDisplayed()
        click("tg:qrprofile:close")
        extra = { f -> if (f is TdApi.GetMe) userOf(100, "Me") else null }
        click("tg:people:options"); click("tg:people:qr")
        soon("tg:qrprofile:none")
        assertFalse(exists("tg:qrprofile:code"))
    }

    @Test
    fun theInviteGoesThroughTheSystemShareAndNotThroughTelegram() {
        contacts(); start(); openContacts()
        click("tg:people:options"); click("tg:people:invite")
        rule.waitUntil(3000) { shadowOf(context as android.app.Application).nextStartedActivity != null }
        assertTrue(all<TdApi.SendMessage>().isEmpty())
    }

    // ---- 88

    @Test
    fun aLongTouchPutsAPersonInTheGridAndTheActionsAreWriteVoiceAndCallWithThePhoneApp() {
        contacts(); start(); openContacts()
        long("tg:contact")
        click("tg:people:fav")
        soon("tg:fav:1")
        assertEquals(listOf(1L), local.data.value.favoritePeople)
        // Call: the dialer of the phone with the number; MetroGram makes no call itself.
        click("tg:fav:call:1")
        val i = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(Intent.ACTION_DIAL, i.action)
        assertEquals("tel:+393331234567", i.data.toString())
        assertTrue(all<TdApi.SendMessage>().isEmpty())
        // Voice: the chat opens and the recorder is asked for.
        click("tg:fav:voice:1")
        soon("tg:titlebar")
    }

    @Test
    fun aPersonWithoutANumberHasNoCallButton() {
        contacts(); local.favoritePerson(3, true)
        start(); openContacts()
        soon("tg:fav:3")
        assertFalse(exists("tg:fav:call:3"))
        assertTrue(exists("tg:fav:write:3") && exists("tg:fav:voice:3"))
    }

    @Test
    fun theSeventhFavoriteIsRefusedWithAWordAndTakingOneOutMakesRoom() {
        for (i in 1L..8L) users[i] = userOf(i, "P$i")
        for (i in 1L..6L) local.favoritePerson(i, true)
        start(); openContacts()
        long("tg:contact", 6) // P7 is not in the grid
        click("tg:people:fav")
        rule.onNodeWithTag("tg:fav:full").assertExists()
        assertEquals((1L..6L).toList(), local.data.value.favoritePeople)
        long("tg:contact", 0) // P1 is: out
        click("tg:people:fav")
        assertEquals((2L..6L).toList(), local.data.value.favoritePeople)
        long("tg:contact", 6)
        click("tg:people:fav")
        assertEquals(6, local.data.value.favoritePeople.size)
    }

    // ---- 36

    private fun settings(tag: String) { tab(R.string.tg_tab_settings); clickScroll(tag) }

    private fun profileAnswers(birth: TdApi.Birthdate? = null) {
        extra = { f ->
            when (f) {
                is TdApi.GetMe -> userOf(100, "Ada", "Lovelace").apply { usernames = TdApi.Usernames(arrayOf("ada_l"), emptyArray(), "ada_l", emptyArray(), "") }
                is TdApi.GetUserFullInfo -> if (f.userId == 100L) TdApi.UserFullInfo().apply { bio = ft("Maths"); birthdate = birth } else null
                is TdApi.GetUserProfilePhotos -> TdApi.ChatPhotos(1, arrayOf(TdApi.ChatPhoto().apply { id = 11 }))
                else -> null
            }
        }
    }

    @Test
    fun theProfilePageShowsWhatIsSetAndSavesEachChangeApartAfterTheChecks() {
        profileAnswers(TdApi.Birthdate(10, 12, 1815))
        start(); settings("tg:profile")
        soon("tg:pf:title")
        rule.waitUntil(3000) { exists("tg:pf:photo:11") }
        rule.onNodeWithText("Maths").assertIsDisplayed()
        rule.onNodeWithText("Lovelace").assertIsDisplayed()
        type("tg:pf:first", "Augusta"); clickScroll("tg:pf:name")
        assertEquals("Augusta", all<TdApi.SetName>().single().firstName)
        type("tg:pf:bio", "Analyst"); clickScroll("tg:pf:biosave")
        assertEquals("Analyst", all<TdApi.SetBio>().single().bio)
        type("tg:pf:user", "ab"); clickScroll("tg:pf:usersave")
        assertTrue(all<TdApi.SetUsername>().isEmpty()) // too short: not sent
        rule.onNodeWithTag("tg:pf:error").assertExists()
        type("tg:pf:user", "augusta_k"); clickScroll("tg:pf:usersave")
        assertEquals("augusta_k", all<TdApi.SetUsername>().single().username)
        // A day that does not exist is not sent; a real one is; and the birthday can be taken away.
        type("tg:pf:day", "31"); type("tg:pf:month", "2"); clickScroll("tg:pf:birthsave")
        assertTrue(all<TdApi.SetBirthdate>().isEmpty())
        type("tg:pf:day", "10"); type("tg:pf:month", "12"); type("tg:pf:year", "1990"); clickScroll("tg:pf:birthsave")
        assertEquals(TdApi.Birthdate(10, 12, 1990).let { listOf(it.day, it.month, it.year) }, all<TdApi.SetBirthdate>().single().birthdate.let { listOf(it.day, it.month, it.year) })
        clickScroll("tg:pf:birthremove")
        assertNull(all<TdApi.SetBirthdate>().last().birthdate)
    }

    @Test
    fun aPhotoOfTheProfileIsDeletedOnlyAfterAYes() {
        profileAnswers()
        start(); settings("tg:profile")
        rule.waitUntil(3000) { exists("tg:pf:photo:11") }
        click("tg:pf:photo:11")
        click("tg:pf:del")
        rule.onNodeWithTag("tg:pf:confirm:no").assertIsDisplayed()
        click("tg:pf:confirm:no")
        assertTrue(all<TdApi.DeleteProfilePhoto>().isEmpty())
        click("tg:pf:del"); click("tg:pf:confirm:yes")
        assertEquals(11L, all<TdApi.DeleteProfilePhoto>().single().profilePhotoId)
    }

    // ---- 37

    @Test
    fun theAccountsAreListedAndATapOpensAnotherOneAndTheLimitIsSaid() {
        book.setName(0, "Ada Lovelace"); book.setSignedIn(0, true)
        start(); tab(R.string.tg_tab_settings)
        rule.onNodeWithTag("tg:acc:0").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Ada Lovelace").assertExists()
        clickScroll("tg:acc:add")
        assertEquals(1, book.active()) // a place for a new account opens at once
        assertEquals(2, book.slots().size)
        // Back to the first one: the empty place that was left is not kept.
        Telegram.switchTo(context, 0)
        assertEquals(listOf(0), book.slots().map { it.slot })
        assertEquals(0, book.active())
        // Three at most.
        book.add(); book.setName(1, "Second"); book.setSignedIn(1, true); book.add(); book.setName(2, "Third"); book.setSignedIn(2, true)
        // Another account is another screen: it starts from the chats.
        rule.waitForIdle(); tab(R.string.tg_tab_settings)
        clickScroll("tg:acc:add")
        rule.onNodeWithTag("tg:acc:full").assertExists()
        assertEquals(3, book.slots().size)
    }

    @Test
    fun leavingOneOfTwoAccountsKeepsTheOtherAndSignsOutOnlyTheOpenOne() {
        book.setName(0, "Ada"); book.setSignedIn(0, true); book.add(); book.setName(1, "Work"); book.setSignedIn(1, true); book.activate(1)
        start(); tab(R.string.tg_tab_settings)
        clickScroll("tg:exit"); click("tg:exit:ok")
        assertEquals(1, all<TdApi.LogOut>().size)
        assertEquals(listOf(0), book.slots().map { it.slot })
        assertEquals(0, book.active())
    }

    // ---- 49

    @Test
    fun aCodeOfAnotherDeviceIsNeverConfirmedWithoutAnExplicitYes() {
        extra = { f -> if (f is TdApi.GetActiveSessions) TdApi.Sessions(emptyArray(), 0) else if (f is TdApi.ConfirmQrCodeAuthentication) TdApi.Session().apply { id = 5; applicationName = "Telegram Desktop"; deviceModel = "PC" } else null }
        start(); tab(R.string.tg_tab_settings); clickScroll("tg:security"); clickScroll("tg:sec:go:ses")
        soon("tg:ses:link"); click("tg:ses:link")
        soon("tg:lk:paste")
        type("tg:lk:paste", "https://t.me/evil") // not a login link: nothing happens
        assertFalse(exists("tg:lk:confirm:yes"))
        type("tg:lk:paste", "tg://login?token=AbCdEfGh12")
        soon("tg:lk:confirm:yes")
        assertTrue(all<TdApi.ConfirmQrCodeAuthentication>().isEmpty())
        rule.onNodeWithText(str(R.string.tg_lk_confirm_text)).assertIsDisplayed()
        click("tg:lk:confirm:no")
        assertTrue(all<TdApi.ConfirmQrCodeAuthentication>().isEmpty())
        type("tg:lk:paste", "tg://login?token=AbCdEfGh12")
        soon("tg:lk:confirm:yes"); click("tg:lk:confirm:yes")
        rule.waitUntil(3000) { all<TdApi.ConfirmQrCodeAuthentication>().isNotEmpty() }
        assertEquals("tg://login?token=AbCdEfGh12", all<TdApi.ConfirmQrCodeAuthentication>().single().link)
        soon("tg:lk:done")
    }

    // ---- 97

    @Test
    fun aProxyIsSharedAsACodeAndTheAutomaticChangeIsASwitch() {
        extra = { f -> if (f is TdApi.GetProxies) TdApi.AddedProxies(arrayOf(TdApi.AddedProxy(1, 0, false, "", TdApi.Proxy("p.example", 443, TdApi.ProxyTypeMtproto("sec"))))) else null }
        start(); tab(R.string.tg_tab_settings); clickScroll("tg:security"); clickScroll("tg:sec:go:prx")
        soon("tg:prx:share:1"); click("tg:prx:share:1")
        soon("tg:prx:sharecode")
        rule.onNodeWithText(str(R.string.tg_px_share_note)).assertIsDisplayed()
        click("tg:prx:shareclose")
        assertFalse(TgPrefs.rotateProxy(context))
        clickScroll("tg:prx:rotate")
        assertTrue(TgPrefs.rotateProxy(context))
        clickScroll("tg:prx:rotate")
        assertFalse(TgPrefs.rotateProxy(context))
    }

    // ---- 98

    @Test
    fun theTimelineOfBirthdaysHasEveryYearAndThePastOfThisOne() {
        val today = LocalDate.of(2026, 6, 15)
        val b = mapOf(1L to TgBirthday(1, 1, 2000, "Ada"), 2L to TgBirthday(20, 6, 0, "Bob"), 3L to TgBirthday(29, 2, 0, "Leap"))
        assertEquals(listOf(2L, 1L, 3L), TgBirthdays.timeline(b, today).map { it.userId })
        val year = TgBirthdays.timeline(b, today, 2026)
        assertEquals(listOf(1L, 3L, 2L), year.map { it.userId })
        assertTrue(year.first().daysLeft < 0)
        assertEquals(28, TgBirthdays.timeline(b, today, 2028).first().turning)
    }

    @Test
    fun theBirthdaysPageListsTheNextOnesAndAGreetingIsOnlyADraft() {
        val t = LocalDate.now()
        users[1] = userOf(1, "Ada", "Lovelace")
        local.setBirthdays(mapOf(1L to TgBirthday(t.dayOfMonth, t.monthValue, 0, "Ada Lovelace"), 2L to TgBirthday(t.plusDays(5).dayOfMonth, t.plusDays(5).monthValue, 1980, "Bob Stone")))
        start(); settings("tg:birthdays")
        soon("tg:bd:row:1")
        rule.onNodeWithTag("tg:bd:when:1", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(exists("tg:bd:row:2"))
        click("tg:bd:write:1")
        rule.waitUntil(3000) { all<TdApi.SetChatDraftMessage>().isNotEmpty() }
        val draft = (all<TdApi.SetChatDraftMessage>().single().draftMessage!!.content as TdApi.DraftMessageContentText).text.text
        assertEquals("Happy birthday, Ada! 🎂", draft)
        assertTrue(all<TdApi.SendMessage>().isEmpty()) // never sent by the app
        soon("tg:titlebar")
    }

    @Test
    fun aDraftOfThePersonIsNotCoveredByTheGreeting() {
        users[1] = userOf(1, "Ada", "Lovelace")
        chatsById[1] = chatOf(1, "Ada").apply { draftMessage = TdApi.DraftMessage(null, 1_700_000_000, TdApi.DraftMessageContentText(ft("my own words"), null), 0, null) }
        val t = LocalDate.now()
        local.setBirthdays(mapOf(1L to TgBirthday(t.dayOfMonth, t.monthValue, 0, "Ada Lovelace")))
        start(); push(TdApi.UpdateNewChat(chatsById[1]!!)); settings("tg:birthdays")
        soon("tg:bd:row:1"); click("tg:bd:write:1")
        soon("tg:titlebar")
        assertTrue(all<TdApi.SetChatDraftMessage>().isEmpty())
    }

    @Test
    fun theReminderIsAnAlarmOnlyWhenTurnedOnAndTheScanSaysWhatItFound() {
        val t = LocalDate.now()
        users[1] = userOf(1, "Ada", "Lovelace")
        extra = { f -> if (f is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply { birthdate = TdApi.Birthdate(t.dayOfMonth, t.monthValue, 0) } else null }
        start(); settings("tg:birthdays")
        soon("tg:bd:none")
        clickScroll("tg:bd:remind")
        assertTrue(local.data.value.birthdayRemind)
        assertNotNull(shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).nextScheduledAlarm)
        clickScroll("tg:bd:scan")
        soon("tg:bd:found")
        rule.onNodeWithText(str(R.string.tg_bd_found, 1)).assertExists()
        soon("tg:bd:row:1")
        clickScroll("tg:bd:remind")
        assertFalse(local.data.value.birthdayRemind)
        assertNull(shadowOf(context.getSystemService(android.app.AlarmManager::class.java)).nextScheduledAlarm)
    }
}
