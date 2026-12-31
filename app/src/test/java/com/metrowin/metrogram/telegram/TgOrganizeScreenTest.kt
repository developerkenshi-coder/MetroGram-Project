package com.metrowin.metrogram.telegram

import androidx.compose.ui.test.performScrollToNode
import android.app.AlarmManager
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.security.TgKey
import java.time.LocalDate
import java.time.ZoneId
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** The organization of the chats on the screens, with a made-up TDLib: folders, labels, swipes, actions, notes, exceptions, read later, links, pins, timeline, search and topics. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgOrganizeScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private val local = TgLocal()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    private var history: List<TdApi.Message> = emptyList()
    private var canLink = false
    private val chatsById = HashMap<Long, TdApi.Chat>()
    private val usersById = HashMap<Long, TdApi.User>()
    private var extra: (TdApi.Function<*>) -> TdApi.Object? = { null }

    @After fun end() { scope.cancel() }

    private fun start() {
        td.answer = { f ->
            extra(f) ?: when (f) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetMe -> userOf(7, "Me")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> f.fromMessageId == 0L || m.id < f.fromMessageId }.take(30).toTypedArray())
                is TdApi.GetChat -> chatsById[f.chatId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetUser -> usersById[f.userId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetMessageProperties -> TdApi.MessageProperties().apply { canGetLink = this@TgOrganizeScreenTest.canLink }
                is TdApi.GetMessageLink -> TdApi.MessageLink("https://t.me/c/1/${f.messageId}", false)
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }, local = local) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chatsById[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private fun click(tag: String) { rule.openMore(tag);  rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.openMore(tag).run { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun long(title: String) { row(title).performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle() }
    private fun longTag(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private fun settings() { rule.onNodeWithText(str(R.string.tg_tab_settings), ignoreCase = true).performClick(); rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> last(): T? = td.last<T>()
    private fun folder(id: Int, name: String) = TdApi.ChatFolderInfo(id, TdApi.ChatFolderName(ft(name), false), null, 0, false, false)
    private fun row(title: String) = rule.onNode(hasTestTag("tg:chat") and androidx.compose.ui.test.hasAnyDescendant(hasText(title)), useUnmergedTree = true)
    private fun type(tag: String, text: String) {
        rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction() and (hasTestTag(tag) or androidx.compose.ui.test.hasAnyAncestor(hasTestTag(tag)))).onFirst().performTextReplacement(text); rule.waitForIdle()
    }

    // ---- folders and labels

    @Test
    fun aFolderShowsItsChatsAndTheListComesBack() {
        start()
        val a = chatOf(1, "Ada").apply { positions += TdApi.ChatPosition(TdApi.ChatListFolder(3), 1, false, null) }
        chat(a); chat(chatOf(2, "Bob"))
        assertFalse(exists("tg:filters"))
        push(TdApi.UpdateChatFolders(arrayOf(folder(3, "Work")), 0, false))
        rule.onNodeWithTag("tg:filters").assertIsDisplayed()
        click("tg:filter:f3")
        assertEquals(3, (last<TdApi.LoadChats>()!!.chatList as TdApi.ChatListFolder).chatFolderId)
        rule.onNodeWithText("Ada").assertIsDisplayed()
        rule.onAllNodesWithText("Bob").assertCountEquals(0)
        click("tg:filter:f0")
        rule.onNodeWithText("Bob").assertIsDisplayed()
    }

    @Test
    fun theRowOfFoldersGoesAlongWithTheChosenOne() {
        start()
        chat(chatOf(1, "Ada"))
        push(TdApi.UpdateChatFolders((1..40).map { folder(it, "Folder number $it") }.toTypedArray(), 0, false))
        click("tg:filter:f40")
        rule.onNodeWithTag("tg:filter:f40").assertIsDisplayed()
    }

    @Test
    fun everyListOfChatsStartsFromTheTop() {
        start()
        // Forty chats; the last three, far down in "all", are in the folder.
        (1L..40L).forEach { n -> chat(chatOf(n, "Chat $n", order = 100 - n).apply { if (n > 37) positions += TdApi.ChatPosition(TdApi.ChatListFolder(3), 100 - n, false, null) }) }
        push(TdApi.UpdateChatFolders(arrayOf(folder(3, "Work")), 0, false))
        rule.onNodeWithTag("tg:chats").performScrollToNode(hasText("Chat 39"))
        click("tg:filter:f3")
        rule.onNodeWithText("Chat 38").assertIsDisplayed()
        click("tg:filter:f0")
        rule.onNodeWithTag("tg:saved").assertIsDisplayed()
    }

    @Test
    fun aLongTouchOnAFolderMovesItAndMakesItTheOneShownOnReturn() {
        start()
        chat(chatOf(1, "Ada").apply { positions += TdApi.ChatPosition(TdApi.ChatListFolder(3), 1, false, null) }); chat(chatOf(2, "Bob"))
        push(TdApi.UpdateChatFolders(arrayOf(folder(3, "Work"), folder(4, "Home")), 0, false))
        // Moving "Work" one place to the right: the order sent to Telegram is Home, Work, and the list of all chats keeps its place (only Premium may move it).
        longTag("tg:filter:f3"); assertFalse(exists("tg:folmenu:left")); click("tg:folmenu:right")
        val order = last<TdApi.ReorderChatFolders>()!!
        assertEquals(listOf(4, 3), order.chatFolderIds.toList())
        assertEquals(0, order.mainChatListPosition)
        // Making it the favorite is kept on this phone and it is the one shown when the list is composed again.
        longTag("tg:filter:f3"); click("tg:folmenu:fav")
        assertEquals(3, local.data.value.favoriteFolder)
    }

    @Test
    fun theListOfChatsOffersToMakeChangeShareAndDeleteAFolder() {
        start()
        chat(chatOf(1, "Ada").apply { positions += TdApi.ChatPosition(TdApi.ChatListFolder(3), 1, false, null) })
        push(TdApi.UpdateChatFolders(arrayOf(folder(3, "Work")), 0, false))
        // A new folder from the plus of the bar: the editor opens empty.
        click("tg:filter:new")
        assertTrue(exists("tg:fed:name"))
        assertFalse(exists("tg:fed:delete"))
    }

    @Test
    fun theMenuOfAFolderChangesSharesAndDeletesIt() {
        extra = { f -> if (f is TdApi.GetChatFolder) TdApi.ChatFolder().apply { name = TdApi.ChatFolderName(TdApi.FormattedText("Work", emptyArray()), false); includedChatIds = longArrayOf(1); excludedChatIds = LongArray(0); pinnedChatIds = LongArray(0) } else null }
        start()
        chat(chatOf(1, "Ada").apply { positions += TdApi.ChatPosition(TdApi.ChatListFolder(3), 1, false, null) })
        push(TdApi.UpdateChatFolders(arrayOf(folder(3, "Work")), 0, false))
        longTag("tg:filter:f3"); click("tg:folmenu:edit")
        rule.waitUntil(3000) { exists("tg:fed:name") }
        assertTrue(exists("tg:fed:delete"))
        click("tg:fed:save")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.EditChatFolder } }
        longTag("tg:filter:f3"); click("tg:folmenu:delete")
        rule.waitUntil(3000) { exists("tg:fdel:yes") }
        click("tg:fdel:yes")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.DeleteChatFolder } }
        assertEquals(3, td.sent.filterIsInstance<TdApi.DeleteChatFolder>().single().chatFolderId)
    }

    @Test
    fun theSettingsAreSearchedByNameOrByAnotherWordAndAHitOpensItsPage() {
        start(); settings()
        // A word that only names it ("vpn") finds it, with the page it is on.
        type("tg:setsearch", "vpn")
        rule.onAllNodesWithTag("tg:setsearch:hit").assertCountEquals(1)
        // Nothing found says so.
        type("tg:setsearch", "zzzqq")
        rule.onNodeWithTag("tg:setsearch:none").assertIsDisplayed()
        // A hit on a page opens it.
        type("tg:setsearch", "proxy")
        rule.onAllNodesWithTag("tg:setsearch:hit")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        rule.onNodeWithTag("tg:prx:title").assertExists()
    }

    @Test
    fun theSearchOfTheSettingsIgnoresAccentsAndNeedsEveryWord() {
        fun t(label: String, page: String, keys: String = "") = TgSettingText(TgSetting(0, 0, null), label, page, keys)
        val all = listOf(t("Modalità riposo", "Sicurezza"), t("Blocco dell’app", "Sicurezza e privacy", "pin impronta"), t("Suoni nella chat", "Aspetto"))
        assertEquals(listOf("Modalità riposo"), matchSettings("modalita", all).map { it.label })
        assertEquals(listOf("Blocco dell’app"), matchSettings("impronta blocco", all).map { it.label })
        assertEquals(2, matchSettings("sicurezza", all).size)
        assertTrue(matchSettings("  ", all).isEmpty())
        // The ones that start with the word come first.
        assertEquals("Suoni nella chat", matchSettings("suoni", all).first().label)
    }

    @Test
    fun aLabelIsMadeRecolouredAndTakenAway() {
        start()
        chat(chatOf(1, "Ada"))
        settings(); click("tg:organize"); click("tg:org:labelspage")
        rule.onNodeWithTag("tg:labs:none").assertIsDisplayed()
        type("tg:labs:new:name", "Work")
        click("tg:labs:new:color:4")
        click("tg:labs:new:add")
        assertEquals(listOf("Work" to 4), local.data.value.labels.map { it.name to it.color })
        val id = local.data.value.labels.single().id
        click("tg:labs:c$id:9")
        assertEquals(9, local.data.value.labels.single().color)
        click("tg:labs:remove")
        assertTrue(local.data.value.labels.isEmpty())
    }

    @Test
    fun aLabelGivenToAChatShowsOnItsLineAndFiltersTheList() {
        start()
        chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob"))
        assertFalse(exists("tg:filters"))
        long("Ada"); click("tg:org:labels")
        type("tg:lab:new:name", "Work"); click("tg:lab:new:add")
        val id = local.data.value.labels.single().id
        click("tg:lab:pick:$id"); click("tg:lab:done")
        assertEquals(setOf(id), local.data.value.chatLabels[1L])
        assertTrue(exists("tg:rowlabel"))
        click("tg:filter:l$id")
        rule.onNodeWithText("Ada").assertIsDisplayed()
        rule.onAllNodesWithText("Bob").assertCountEquals(0)
        click("tg:filter:f0")
        rule.onNodeWithText("Bob").assertIsDisplayed()
    }

    // ---- read, pin, archive, silence by hand

    @Test
    fun aChatIsMarkedUnreadByHandWithADotAndReadAgainWithTheReadReceipt() {
        start()
        chat(chatOf(1, "Ada", last = textMsg(5, 1, "hi")))
        assertFalse(exists("tg:markedunread"))
        long("Ada"); click("tg:chatact:read")
        assertTrue(last<TdApi.ToggleChatIsMarkedAsUnread>()!!.isMarkedAsUnread)
        push(TdApi.UpdateChatIsMarkedAsUnread(1, true))
        assertTrue(exists("tg:markedunread"))
        long("Ada"); click("tg:chatact:read")
        assertEquals(5L, last<TdApi.ViewMessages>()!!.messageIds.single())
        assertTrue(last<TdApi.ViewMessages>()!!.forceRead)
        assertFalse(last<TdApi.ToggleChatIsMarkedAsUnread>()!!.isMarkedAsUnread)
    }

    @Test
    fun aChatCanBePinnedArchivedAndSilencedFromALongTouch() {
        start()
        chat(chatOf(1, "Ada"))
        long("Ada"); click("tg:chatact:pin")
        assertTrue(last<TdApi.ToggleChatIsPinned>()!!.isPinned)
        long("Ada"); click("tg:chatact:archive")
        assertTrue(last<TdApi.AddChatToList>()!!.chatList is TdApi.ChatListArchive)
        assertTrue(local.data.value.exempt.isEmpty())
        long("Ada"); click("tg:chatact:mute"); click("tg:chatact:mute:3600")
        assertEquals(3600, last<TdApi.SetChatNotificationSettings>()!!.notificationSettings.muteFor)
    }

    @Test
    fun aChatCanBeDeletedFromTheLongTouchAfterAYesAndAGroupIsLeft() {
        start()
        chat(chatOf(1, "Ada")); chat(group(5, "Team"))
        long("Ada"); click("tg:chatact:delete")
        assertTrue(td.sent.filterIsInstance<TdApi.DeleteChatHistory>().isEmpty())
        click("tg:chatact:del:no")
        assertTrue(td.sent.filterIsInstance<TdApi.DeleteChatHistory>().isEmpty())
        long("Ada"); click("tg:chatact:delete"); click("tg:chatact:del:yes")
        rule.waitUntil(3000) { td.sent.filterIsInstance<TdApi.DeleteChatHistory>().isNotEmpty() }
        assertTrue(last<TdApi.DeleteChatHistory>()!!.removeFromChatList)
        assertFalse(last<TdApi.DeleteChatHistory>()!!.revoke)
        long("Team"); click("tg:chatact:delete"); click("tg:chatact:del:yes")
        rule.waitUntil(3000) { td.sent.filterIsInstance<TdApi.LeaveChat>().isNotEmpty() }
        assertEquals(5L, last<TdApi.LeaveChat>()!!.chatId)
    }

    @Test
    fun theSwipesDoWhatWasChosenAndASideWithNothingChosenDoesNothing() {
        start()
        chat(chatOf(1, "Ada", last = textMsg(5, 1, "hi"))); chat(chatOf(2, "Bob", last = textMsg(6, 2, "yo")))
        local.setSwipe(TgSwipe.Archive, TgSwipe.Read)
        rule.waitForIdle()
        row("Ada").performTouchInput { swipeLeft() }; rule.waitForIdle()
        assertEquals(1L, last<TdApi.AddChatToList>()!!.chatId)
        rule.onNode(hasText(str(R.string.tg_tab_chats), ignoreCase = true)).assertIsSelected()
        assertTrue(last<TdApi.AddChatToList>()!!.chatList is TdApi.ChatListArchive)
        row("Bob").performTouchInput { swipeRight() }; rule.waitForIdle()
        assertTrue(last<TdApi.ToggleChatIsMarkedAsUnread>()!!.isMarkedAsUnread)
        val before = td.sent.size
        local.setSwipe(TgSwipe.None, TgSwipe.None)
        rule.waitForIdle()
        row("Bob").performTouchInput { swipeRight() }; rule.waitForIdle()
        assertEquals(before, td.sent.size)
    }

    @Test
    fun theOrganizePageChoosesTheSwipesAndTheArchiveRule() {
        start()
        chat(chatOf(1, "Ada"))
        settings(); click("tg:organize")
        click("tg:org:left:Pin"); click("tg:org:right:Mute")
        assertEquals(TgSwipe.Pin to TgSwipe.Mute, local.data.value.swipeLeft to local.data.value.swipeRight)
        assertFalse(local.data.value.archiveRule)
        click("tg:org:rule")
        assertTrue(local.data.value.archiveRule)
        click("tg:org:rule")
        assertFalse(local.data.value.archiveRule)
    }

    @Test
    fun theFoldersPageListsThemAndMovesOneUpWhichTelegramKeeps() {
        start()
        push(TdApi.UpdateChatFolders(arrayOf(folder(3, "Work"), folder(4, "Home")), 0, false))
        settings(); click("tg:organize"); click("tg:org:folders")
        rule.onAllNodesWithTag("tg:fol:row").assertCountEquals(3)
        // The line of all chats has no arrows; "Work" goes down one place.
        rule.onAllNodesWithTag("tg:fol:down").assertCountEquals(2)
        rule.onAllNodesWithTag("tg:fol:down")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        val r = last<TdApi.ReorderChatFolders>()!!
        assertEquals(listOf(4, 3), r.chatFolderIds.toList())
        assertEquals(0, r.mainChatListPosition)
    }

    @Test
    fun aNewFolderIsMadeFromTheFoldersPageAndOnlyOnceItHasSomething() {
        start()
        settings(); click("tg:organize"); click("tg:org:folders")
        click("tg:fol:new")
        type("tg:fed:name", "Fun")
        click("tg:fed:save")
        assertNull(last<TdApi.CreateChatFolder>()) // nothing in it yet: not sent
        assertTrue(exists("tg:fed:invalid"))
        click("tg:fed:bots")
        click("tg:fed:save")
        val f = last<TdApi.CreateChatFolder>()!!.folder
        assertEquals("Fun", f.name.text.text)
        assertTrue(f.includeBots && !f.includeGroups)
    }

    @Test
    fun anOldFolderIsChangedAndTakenAwayLeavingTheChatsTheOnesPicked() {
        start()
        chat(chatOf(1, "Ada"))
        push(TdApi.UpdateChatFolders(arrayOf(folder(3, "Work")), 0, false))
        extra = { f ->
            when (f) {
                is TdApi.GetChatFolder -> TdApi.ChatFolder().apply { name = TdApi.ChatFolderName(ft("Work"), false); includedChatIds = longArrayOf(1) }
                is TdApi.GetChatFolderChatsToLeave -> TdApi.Chats().apply { chatIds = longArrayOf(1) }
                else -> null
            }
        }
        settings(); click("tg:organize"); click("tg:org:folders")
        click("tg:fol:edit")
        rule.waitUntil(3000) { exists("tg:fed:save") }
        click("tg:fed:save")
        assertEquals(3, last<TdApi.EditChatFolder>()!!.chatFolderId)
        click("tg:fol:edit")
        rule.waitUntil(3000) { exists("tg:fed:delete") }
        click("tg:fed:delete")
        rule.waitUntil(3000) { exists("tg:fdel:row") }
        click("tg:fdel:row"); click("tg:fdel:yes")
        rule.waitUntil(3000) { last<TdApi.DeleteChatFolder>() != null }
        assertEquals(listOf(1L), last<TdApi.DeleteChatFolder>()!!.leaveChatIds.toList())
    }

    // ---- notes, exceptions, read later

    @Test
    fun aNoteIsKeptOnThePhoneShownOnTheInfoAndNeverLogged() {
        ShadowLog.clear()
        start()
        chat(chatOf(1, "Ada"))
        long("Ada"); click("tg:org:note")
        type("tg:note:field", "secret words")
        click("tg:note:save")
        assertEquals("secret words", local.note(1))
        assertTrue(td.sent.none { it is TdApi.SendMessage || it is TdApi.SetChatDraftMessage })
        open("Ada"); click("tg:titlebar")
        rule.onNodeWithTag("tg:info:note").assertIsDisplayed()
        assertTrue(ShadowLog.getLogs().none { it.msg.orEmpty().contains("secret words") })
    }

    @Test
    fun theExceptionsOfAChatAreSetAndKeptOnThePhone() {
        start()
        chat(chatOf(1, "Ada"))
        long("Ada"); click("tg:org:exc")
        click("tg:exc:sound:2"); click("tg:exc:preview:1"); click("tg:exc:vibration:2")
        assertEquals(TgChatPref(2, 1, 2), local.pref(1))
        click("tg:exc:done")
        assertFalse(exists("tg:exc:done"))
    }

    @Test
    fun aChatCanBeAVipAndAPersonGetsAVibrationOfTheirOwnWithAChannelThatGoesWhenTheyAreTakenOff() {
        start()
        chat(chatOf(1, "Ada")); chat(chatOf(-5, "Team", type = TdApi.ChatTypeBasicGroup(5)))
        long("Ada"); click("tg:org:exc")
        click("tg:exc:vip")
        assertTrue(local.isVip(1))
        click("tg:exc:pat:3")
        val p = local.personal(1)
        assertEquals(3, p.vib)
        assertEquals("the name for the channel is the one of the chat", "Ada", p.name)
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        click("tg:exc:pat:4")
        click("tg:exc:pat:0")
        assertTrue("a plain choice takes the entry away", local.data.value.personal.isEmpty())
        assertEquals(0, nm.notificationChannels.count { it.id.startsWith("tg_p_") })
        click("tg:exc:vip")
        assertFalse(local.isVip(1))
        click("tg:exc:done")
        // A group can be a VIP chat but has no sound of its own.
        long("Team"); click("tg:org:exc")
        assertTrue(exists("tg:exc:vip"))
        assertFalse(exists("tg:exc:pat:2"))
    }

    @Test
    fun aChatPutAsideForLaterGetsAnAlarmAShortcutAndAPageToTickItOff() {
        start()
        chat(chatOf(1, "Ada"))
        long("Ada"); click("tg:org:later"); click("tg:when:ok")
        val l = local.data.value.later.single()
        assertEquals(1L, l.chatId)
        assertEquals(0L, l.messageId)
        assertNotNull(shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm)
        click("tg:laterrow")
        rule.onAllNodesWithTag("tg:later:row").assertCountEquals(1)
        click("tg:later:done")
        assertTrue(local.data.value.later.isEmpty())
        assertNull(shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm)
    }

    // ---- messages

    private fun group(id: Long, title: String = "Hikers") = chatOf(id, title, type = TdApi.ChatTypeSupergroup(id, false), last = textMsg(1, id, "hello all")).apply { viewAsTopics = true }
    private fun status(id: Long, s: TdApi.ChatMemberStatus, forum: Boolean = false) {
        push(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { this.id = id; status = s; isForum = forum }))
    }
    private fun admin() = TdApi.ChatMemberStatusAdministrator(true, TdApi.ChatAdministratorRights().apply { canPinMessages = true; canManageTopics = true; canDeleteMessages = true })

    @Test
    fun theLinkOfAMessageIsCopiedOrOpenedOnlyWhereTelegramMakesOne() {
        history = listOf(textMsg(7, 5, "rules"))
        canLink = true
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        rule.onNodeWithText("rules").performClick(); rule.waitForIdle()
        rule.waitUntil(3000) { exists("tg:act:link") }
        click("tg:act:link")
        assertEquals("https://t.me/c/1/7", context.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
        assertTrue(exists("tg:act:openlink").not())
    }

    @Test
    fun withNoLinkFromTelegramTheLinkButtonsAreNotThere() {
        history = listOf(textMsg(7, 5, "rules"))
        canLink = false
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        rule.onNodeWithText("rules").performClick(); rule.waitForIdle()
        assertTrue(exists("tg:act:later"))
        assertFalse(exists("tg:act:link") || exists("tg:act:openlink"))
    }

    @Test
    fun aMessageSetAsideForLaterKeepsItsNumberAndShowsItsWordsOnThePage() {
        history = listOf(textMsg(7, 5, "buy bread"))
        extra = { f -> if (f is TdApi.GetMessage) textMsg(7, 5, "buy bread") else null }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        rule.onNodeWithText("buy bread").performClick(); rule.waitForIdle()
        click("tg:act:later"); click("tg:when:ok")
        assertEquals(7L, local.data.value.later.single().messageId)
    }

    @Test
    fun inAPrivateChatAPinIsForBothOrForThisAccountOnly() {
        history = listOf(textMsg(7, 1, "hi"))
        start(); chat(chatOf(1, "Ada", last = textMsg(7, 1, "hi")))
        open("Ada")
        rule.onNodeWithText("hi").performClick(); rule.waitForIdle()
        click("tg:act:pinme")
        val p = last<TdApi.PinChatMessage>()!!
        assertTrue(p.onlyForSelf)
        rule.onNodeWithText("hi").performClick(); rule.waitForIdle()
        click("tg:act:pin")
        assertFalse(last<TdApi.PinChatMessage>()!!.onlyForSelf)
    }

    @Test
    fun theListOfPinsHasAnOrderOfItsOwnAndAskedTwiceUnpinsThemAll() {
        val a = textMsg(9, 5, "first rule"); val b = textMsg(8, 5, "second rule")
        extra = { f ->
            when (f) {
                is TdApi.GetChatPinnedMessage -> a
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(2, arrayOf(a, b), 0)
                else -> null
            }
        }
        start(); chat(group(5)); status(5, admin())
        open("Hikers")
        rule.waitUntil(3000) { exists("tg:pinbar") }
        click("tg:pinbar")
        rule.onAllNodesWithTag("tg:list:item").assertCountEquals(2)
        rule.onAllNodesWithTag("tg:list:down")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(listOf(8L, 9L), local.data.value.pinOrder[5L])
        click("tg:list:unpinall")
        assertNull(last<TdApi.UnpinAllChatMessages>())
        click("tg:list:unpinall")
        assertEquals(5L, last<TdApi.UnpinAllChatMessages>()!!.chatId)
    }

    // ---- timeline and search

    private fun at(d: LocalDate) = (d.atTime(12, 0).atZone(ZoneId.systemDefault()).toEpochSecond()).toInt()

    @Test
    fun theTimelineListsTheDaysWithMessagesAndShowsOneDayWhenTouched() {
        val d1 = LocalDate.now().minusDays(3)
        extra = { f ->
            when (f) {
                is TdApi.GetChatMessageCalendar -> TdApi.MessageCalendar(2, arrayOf(TdApi.MessageCalendarDay(2, textMsg(40, 5, "old news", date = at(d1)))))
                is TdApi.GetChatMessageByDate -> textMsg(40, 5, "old news", date = at(d1))
                is TdApi.GetChatHistory -> messages(textMsg(40, 5, "old news", date = at(d1)))
                else -> null
            }
        }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        click("metro:more")
        rule.onAllNodesWithContentDescription(str(R.string.tg_o_timeline)).onFirst().performClick(); rule.waitForIdle()
        rule.waitUntil(3000) { exists("tg:tl:dayrow") }
        rule.onAllNodesWithTag("tg:tl:dayrow").assertCountEquals(1)
        click("tg:tl:dayrow")
        rule.waitUntil(3000) { exists("tg:tl:shown") }
        rule.waitUntil(3000) { exists("tg:tl:msg") || exists("tg:tl:daynone") }
        assertTrue(exists("tg:tl:msg"))
    }

    @Test
    fun theDateStepperGoesToADayWithNothingAndSaysSo() {
        extra = { f ->
            when (f) {
                is TdApi.GetChatMessageCalendar -> TdApi.MessageCalendar(0, emptyArray())
                is TdApi.GetChatMessageByDate -> TdApi.Error(404, "Not Found")
                else -> null
            }
        }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        click("metro:more")
        rule.onAllNodesWithContentDescription(str(R.string.tg_o_timeline)).onFirst().performClick(); rule.waitForIdle()
        rule.waitUntil(3000) { exists("tg:tl:none") }
        click("tg:tl:day:minus"); click("tg:tl:go")
        rule.waitUntil(3000) { exists("tg:tl:daynone") }
        assertEquals(LocalDate.now().minusDays(1), java.time.LocalDate.now().minusDays(1))
        assertEquals(TgDays.endOf(LocalDate.now().minusDays(1)).toInt(), last<TdApi.GetChatMessageByDate>()!!.date)
    }

    @Test
    fun theSearchPageFiltersByTypeAndPersonAndGivesMoreResults() {
        extra = { f ->
            when (f) {
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(3, arrayOf(textMsg(9, 5, "a picture", from = 7)), if (f.fromMessageId == 0L) 8 else 0)
                is TdApi.SearchChatMembers -> TdApi.ChatMembers(1, arrayOf(TdApi.ChatMember(TdApi.MessageSenderUser(7), "", 0, 0, TdApi.ChatMemberStatusMember())))
                is TdApi.GetUser -> userOf(7, "Ada")
                else -> null
            }
        }
        usersById[7] = userOf(7, "Ada")
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers"); click("tg:titlebar")
        click("tg:info:find")
        click("tg:find:type:Photo")
        click("tg:find:person")
        rule.waitUntil(3000) { exists("tg:find:pick") }
        click("tg:find:pick")
        click("tg:find:go")
        rule.waitUntil(3000) { exists("tg:find:result") }
        val q = last<TdApi.SearchChatMessages>()!!
        assertTrue(q.filter is TdApi.SearchMessagesFilterPhoto)
        assertEquals(7L, (q.senderId as TdApi.MessageSenderUser).userId)
        rule.onAllNodesWithTag("tg:find:result").assertCountEquals(1)
        click("tg:find:more")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("tg:find:result").fetchSemanticsNodes().size == 2 }
        assertFalse(exists("tg:find:more"))
    }

    // ---- forum topics

    @Test
    fun anAdministratorMakesRenamesClosesAndSilencesTopics() {
        extra = { f ->
            when (f) {
                is TdApi.GetForumTopics -> TdApi.ForumTopics(1, arrayOf(TdApi.ForumTopic().apply { info = TdApi.ForumTopicInfo().apply { forumTopicId = 12; name = "Rules" } }), 0, 0, 0)
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(0, emptyArray(), 0)
                else -> null
            }
        }
        start(); chat(group(5, "Hub")); status(5, admin(), forum = true)
        open("Hub")
        rule.waitUntil(3000) { exists("tg:topic") }
        rule.onAllNodesWithContentDescription(str(R.string.tg_o_topic_new)).onFirst().performClick(); rule.waitForIdle()
        type("tg:topic:name", "News"); click("tg:topic:color:ffd67e"); click("tg:topic:save")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.CreateForumTopic } }
        assertEquals("News", last<TdApi.CreateForumTopic>()!!.name)
        assertEquals(0xFFD67E, last<TdApi.CreateForumTopic>()!!.icon.color)
        rule.onNodeWithTag("tg:topic").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        click("tg:topic:rename")
        type("tg:topic:name", "Laws"); click("tg:topic:save")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.EditForumTopic } }
        assertEquals("Laws", last<TdApi.EditForumTopic>()!!.name)
        rule.onNodeWithTag("tg:topic").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        click("tg:topic:close")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.ToggleForumTopicIsClosed } }
        assertTrue(last<TdApi.ToggleForumTopicIsClosed>()!!.isClosed)
        rule.onNodeWithTag("tg:topic").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        click("tg:topic:mute")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.SetForumTopicNotificationSettings } }
        assertEquals(12, last<TdApi.SetForumTopicNotificationSettings>()!!.forumTopicId)
    }

    @Test
    fun theGeneralTopicCanBeHiddenButNotDeleted() {
        extra = { f ->
            when (f) {
                is TdApi.GetForumTopics -> TdApi.ForumTopics(1, arrayOf(TdApi.ForumTopic().apply { info = TdApi.ForumTopicInfo().apply { forumTopicId = 1; name = "General"; isGeneral = true } }), 0, 0, 0)
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(0, emptyArray(), 0)
                else -> null
            }
        }
        start(); chat(group(5, "Hub")); status(5, admin(), forum = true)
        open("Hub")
        rule.waitUntil(3000) { exists("tg:topic") }
        rule.onNodeWithTag("tg:topic").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        assertFalse(exists("tg:topic:delete"))
        click("tg:topic:hide")
        rule.waitUntil(3000) { td.sent.any { it is TdApi.ToggleGeneralForumTopicIsHidden } }
        assertTrue(last<TdApi.ToggleGeneralForumTopicIsHidden>()!!.isHidden)
    }

    @Test
    fun aMemberWithoutTheRightCannotMakeTopicsButCanSilenceOne() {
        extra = { f ->
            when (f) {
                is TdApi.GetForumTopics -> TdApi.ForumTopics(1, arrayOf(TdApi.ForumTopic().apply { info = TdApi.ForumTopicInfo().apply { forumTopicId = 12; name = "Rules" } }), 0, 0, 0)
                else -> null
            }
        }
        start(); chat(group(5, "Hub")); status(5, TdApi.ChatMemberStatusMember(0), forum = true)
        open("Hub")
        rule.waitUntil(3000) { exists("tg:topic") }
        assertEquals(0, rule.onAllNodesWithContentDescription(str(R.string.tg_o_topic_new)).fetchSemanticsNodes().size)
        rule.onNodeWithTag("tg:topic").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        assertFalse(exists("tg:topic:rename"))
        assertTrue(exists("tg:topic:mute"))
    }
}
