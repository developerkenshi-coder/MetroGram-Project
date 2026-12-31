package com.metrowin.metrogram.telegram

import java.time.LocalDate
import java.time.ZoneId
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

/** Folders, marks, the archive and its rule, links, pins, the timeline, searches and the topics of a forum, as the store does them, with a made-up TDLib. */
class TgOrganizeStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val local = TgLocal()
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L }, local = local)
    private val organize = TgOrganize(store)
    private val zone = ZoneId.of("UTC")

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun chats(vararg c: TdApi.Chat) = c.forEach { store.onUpdate(TdApi.UpdateNewChat(it)) }
    private fun folder(id: Int, name: String) = TdApi.ChatFolderInfo(id, TdApi.ChatFolderName(ft(name), false), null, 0, false, false)
    private fun muted(c: TdApi.Chat) = c.apply { notificationSettings = TdApi.ChatNotificationSettings().apply { useDefaultMuteFor = false; muteFor = 3600 } }
    private fun stranger(id: Long, contact: Boolean = false) = store.knowUser(userOf(id, "S$id").apply { isContact = contact })

    // ---- folders

    @Test
    fun foldersComeFromTheAccountInItsOrderAndAFolderShowsItsChats() {
        store.onUpdate(TdApi.UpdateChatFolders(arrayOf(folder(1, "Work"), folder(2, "Fun")), 1, false))
        assertEquals(listOf("Work", "Fun"), store.folders.value.items.map { it.name })
        assertEquals(1, store.folders.value.mainAt)
        val c = chatOf(10, "Ada")
        c.positions = arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), 10, false, null), TdApi.ChatPosition(TdApi.ChatListFolder(1), 10, false, null))
        chats(c, chatOf(11, "Bob"))
        store.selectFolder(1)
        assertEquals(1, (all<TdApi.LoadChats>().last().chatList as TdApi.ChatListFolder).chatFolderId)
        assertEquals(listOf("Ada"), store.folder.value.map { it.title })
        store.selectFolder(0)
        assertTrue(store.folder.value.isEmpty())
        // The chats of the other folder are not here, and a folder that went away is let go.
        store.selectFolder(2)
        store.onUpdate(TdApi.UpdateChatFolders(arrayOf(folder(1, "Work")), 0, false))
        assertTrue(store.folder.value.isEmpty())
    }

    @Test
    fun theOrderOfFoldersGoesToTelegram() {
        store.reorderFolders(listOf(2, 1), 1)
        val r = all<TdApi.ReorderChatFolders>().single()
        assertEquals(listOf(2, 1), r.chatFolderIds.toList())
        assertEquals(1, r.mainChatListPosition)
        store.reorderFolders(listOf(2, 1), 9)
        assertEquals(2, all<TdApi.ReorderChatFolders>().last().mainChatListPosition)
    }

    // ---- read, unread, pin, mute

    @Test
    fun readAndUnreadByHand() {
        chats(chatOf(5, "Ada", unread = 3, last = textMsg(50, 5, "hi")))
        store.markRead(5)
        val v = all<TdApi.ViewMessages>().single()
        assertTrue(v.forceRead)
        assertEquals(listOf(50L), v.messageIds.toList())
        assertFalse(all<TdApi.ToggleChatIsMarkedAsUnread>().single().isMarkedAsUnread)
        store.markUnread(5)
        assertTrue(all<TdApi.ToggleChatIsMarkedAsUnread>().last().isMarkedAsUnread)
        store.onUpdate(TdApi.UpdateChatIsMarkedAsUnread(5, true))
        assertTrue(store.main.value.single().markedUnread)
        store.onUpdate(TdApi.UpdateChatIsMarkedAsUnread(5, false))
        assertFalse(store.main.value.single().markedUnread)
    }

    @Test
    fun pinAndMuteAChat() {
        chats(chatOf(5, "Ada"))
        store.pinChat(5, true)
        assertTrue(all<TdApi.ToggleChatIsPinned>().last().isPinned)
        store.pinChat(5, false, inArchive = true)
        assertTrue(all<TdApi.ToggleChatIsPinned>().last().chatList is TdApi.ChatListArchive)
        store.mute(5, TgMute.FOREVER)
        assertEquals(TgMute.FOREVER, all<TdApi.SetChatNotificationSettings>().last().notificationSettings.muteFor)
        store.mute(5, 0)
        assertEquals(0, all<TdApi.SetChatNotificationSettings>().last().notificationSettings.muteFor)
    }

    // ---- the archive

    @Test
    fun theRuleArchivesAMutedChatOfAStrangerAndNothingElse() {
        local.setArchiveRule(true)
        stranger(5); stranger(6, contact = true); stranger(7)
        chats(muted(chatOf(5, "Stranger")), muted(chatOf(6, "Friend")), chatOf(7, "Loud"))
        assertEquals(listOf(5L), all<TdApi.AddChatToList>().map { it.chatId })
        assertTrue(all<TdApi.AddChatToList>().single().chatList is TdApi.ChatListArchive)
        // Muted later: the update of the settings is enough, once.
        store.onUpdate(TdApi.UpdateChatNotificationSettings(7, muted(chatOf(7, "Loud")).notificationSettings))
        store.onUpdate(TdApi.UpdateChatNotificationSettings(7, muted(chatOf(7, "Loud")).notificationSettings))
        assertEquals(listOf(5L, 7L), all<TdApi.AddChatToList>().map { it.chatId })
    }

    @Test
    fun theRuleIsOffByDefaultAndLeavesPinnedChatsAndTheSavedMessages() {
        stranger(5)
        chats(muted(chatOf(5, "Stranger")))
        assertTrue(all<TdApi.AddChatToList>().isEmpty())
        local.setArchiveRule(true)
        stranger(8)
        chats(muted(chatOf(8, "Pinned", pinned = true)))
        assertTrue(all<TdApi.AddChatToList>().isEmpty())
        // Turning it on looks at the chats that are already here.
        store.applyArchiveRule()
        assertEquals(listOf(5L), all<TdApi.AddChatToList>().map { it.chatId })
    }

    @Test
    fun aChatBroughtBackByHandIsNotArchivedAgain() {
        local.setArchiveRule(true)
        stranger(5)
        chats(muted(chatOf(5, "Stranger")))
        store.archive(5, false)
        assertTrue(all<TdApi.AddChatToList>().last().chatList is TdApi.ChatListMain)
        assertTrue(5L in local.data.value.exempt)
        sent.clear()
        store.applyArchiveRule()
        assertTrue(all<TdApi.AddChatToList>().isEmpty())
        // Archived by hand again: the rule may take it again later.
        store.archive(5, true)
        assertFalse(5L in local.data.value.exempt)
    }

    @Test
    fun aUserWhoBecomesAContactIsNotArchived() {
        local.setArchiveRule(true)
        chats(muted(chatOf(5, "Stranger")))
        store.onUpdate(TdApi.UpdateUser(userOf(5, "S").apply { isContact = true }))
        assertTrue(all<TdApi.AddChatToList>().isEmpty())
        store.onUpdate(TdApi.UpdateUser(userOf(5, "S").apply { isContact = false }))
        assertEquals(listOf(5L), all<TdApi.AddChatToList>().map { it.chatId })
    }

    // ---- links and pins

    @Test
    fun theLinkOfAMessageComesFromTelegram() = runBlocking {
        answer = { if (it is TdApi.GetMessageLink) TdApi.MessageLink("https://t.me/x/12", true) else TdApi.Ok() }
        assertEquals("https://t.me/x/12", store.messageLink(5, 12))
        assertFalse(all<TdApi.GetMessageLink>().single().inMessageThread)
        answer = { TdApi.Error(400, "MESSAGE_LINK_NOT_AVAILABLE") }
        assertNull(store.messageLink(5, 12))
    }

    private fun open(chat: TdApi.Chat): Unit {
        chats(chat)
        store.open(chat.id)
    }

    @Test
    fun aPrivateChatPinsForBothOrForMeOnlyAndAGroupForEveryone() {
        open(chatOf(5, "Ada"))
        store.pin(9, true)
        assertFalse(all<TdApi.PinChatMessage>().last().onlyForSelf)
        store.pin(9, true, onlySelf = true)
        assertTrue(all<TdApi.PinChatMessage>().last().onlyForSelf)
        store.pin(9, false)
        assertEquals(9L, all<TdApi.UnpinChatMessage>().single().messageId)
    }

    @Test
    fun aMemberWithoutTheRightCannotPinAnything() {
        val g = chatOf(-100, "Group", type = TdApi.ChatTypeBasicGroup(100))
        store.knowGroups(null, TdApi.BasicGroup().apply { id = 100; status = TdApi.ChatMemberStatusMember() })
        open(g)
        store.pin(9, true); store.unpinAll()
        assertTrue(all<TdApi.PinChatMessage>().isEmpty())
        assertTrue(all<TdApi.UnpinAllChatMessages>().isEmpty())
    }

    @Test
    fun unpinAllAndTheOrderOfThePinnedList() = runBlocking {
        open(chatOf(5, "Ada"))
        answer = { if (it is TdApi.SearchChatMessages) TdApi.FoundChatMessages(3, arrayOf(textMsg(3, 5, "c"), textMsg(2, 5, "b"), textMsg(1, 5, "a")), 0) else TdApi.Ok() }
        assertEquals(listOf(3L, 2L, 1L), store.pinnedList().map { it.id })
        store.movePinned(2, -1)
        assertEquals(listOf(2L, 3L, 1L), store.pinnedList().map { it.id })
        store.movePinned(1, -9)
        assertEquals(listOf(1L, 2L, 3L), store.pinnedList().map { it.id })
        store.unpinAll()
        assertEquals(5L, all<TdApi.UnpinAllChatMessages>().single().chatId)
        assertTrue(local.data.value.pinOrder.isEmpty())
    }

    // ---- the timeline

    private fun at(day: LocalDate, hour: Int = 12) = (TgDays.startOf(day, zone) + hour * 3600).toInt()

    @Test
    fun theCalendarGivesDaysNewestFirstAndWhereToContinue() = runBlocking {
        val d1 = LocalDate.of(2026, 3, 2); val d2 = LocalDate.of(2026, 2, 27)
        answer = { if (it is TdApi.GetChatMessageCalendar) TdApi.MessageCalendar(5, arrayOf(TdApi.MessageCalendarDay(2, textMsg(40, 5, "a", date = at(d1))), TdApi.MessageCalendarDay(3, textMsg(30, 5, "b", date = at(d2))))) else TdApi.Ok() }
        val c = organize.calendar(5, 0, zone)
        assertEquals(listOf(d1, d2), c.days.map { it.day })
        assertEquals(listOf(2, 3), c.days.map { it.count })
        assertEquals(30L, c.next)
        organize.calendar(5, 30, zone)
        assertEquals(30L, all<TdApi.GetChatMessageCalendar>().last().fromMessageId)
        answer = { TdApi.Error(400, "no") }
        assertEquals(TgCalendar(emptyList(), 0), organize.calendar(5, 0, zone))
    }

    @Test
    fun theCalendarNeverAsksForTheFilterTdlibRefusesAndTheFirstMessagesAreNotLookedForByDate() = runBlocking {
        TgFind.entries.forEach { organize.calendar(5, 0, zone, it) }
        assertTrue(all<TdApi.GetChatMessageCalendar>().none { it.filter is TdApi.SearchMessagesFilterEmpty })
        val old = oldestOf(5, 30)
        assertEquals(listOf(1L shl 20, -29L, 30L), listOf(old.fromMessageId, old.offset.toLong(), old.limit.toLong()))
    }

    @Test
    fun aDayShowsOnlyItsOwnMessagesOldestFirst() = runBlocking {
        chats(chatOf(5, "Ada"))
        val d = LocalDate.of(2026, 3, 2)
        val msgs = listOf(textMsg(31, 5, "late", date = at(d, 20)), textMsg(30, 5, "noon", date = at(d, 12)), textMsg(29, 5, "yesterday", date = at(d.minusDays(1), 23)))
        answer = {
            when (it) {
                is TdApi.GetChatMessageByDate -> msgs.first()
                is TdApi.GetChatHistory -> messages(*msgs.toTypedArray())
                else -> TdApi.Ok()
            }
        }
        assertEquals(listOf("noon", "late"), organize.day(5, d, zone).map { it.text })
        assertEquals(TgDays.endOf(d, zone).toInt(), all<TdApi.GetChatMessageByDate>().single().date)
        // A day with nothing: the last message before it is older than the day.
        answer = { if (it is TdApi.GetChatMessageByDate) textMsg(1, 5, "old", date = at(d.minusDays(9))) else TdApi.Ok() }
        assertTrue(organize.day(5, d, zone).isEmpty())
        answer = { TdApi.Error(404, "no") }
        assertTrue(organize.day(5, d, zone).isEmpty())
    }

    @Test
    fun onThisDayShowsOnlyTheYearsThatHaveSomething() = runBlocking {
        chats(chatOf(5, "Ada"))
        val today = LocalDate.of(2026, 3, 2)
        val then = LocalDate.of(2024, 3, 2)
        val m = textMsg(7, 5, "two years ago", date = at(then))
        answer = {
            when (it) {
                is TdApi.GetChatMessageByDate -> if (it.date in TgDays.startOf(then, zone)..TgDays.endOf(then, zone)) m else textMsg(1, 5, "x", date = 1)
                is TdApi.GetChatHistory -> messages(m)
                else -> TdApi.Ok()
            }
        }
        val r = organize.thatDay(5, today, 3, zone)
        assertEquals(listOf(2024), r.map { it.year })
        assertEquals("two years ago", r.single().bubbles.single().text)
    }

    // ---- searches

    @Test
    fun aSearchHasATypeAPersonAndAPageToContinueFrom() = runBlocking {
        chats(chatOf(-1, "Group", type = TdApi.ChatTypeBasicGroup(1)))
        answer = { if (it is TdApi.SearchChatMessages) TdApi.FoundChatMessages(2, arrayOf(textMsg(9, -1, "pic", from = 7)), 8) else TdApi.Ok() }
        val r = organize.find(-1, " cat ", TgFind.Photo, from = 7, fromMessage = 20)
        val q = all<TdApi.SearchChatMessages>().single()
        assertEquals("cat", q.query)
        assertTrue(q.filter is TdApi.SearchMessagesFilterPhoto)
        assertEquals(7L, (q.senderId as TdApi.MessageSenderUser).userId)
        assertEquals(20L, q.fromMessageId)
        assertEquals(listOf(9L), r.bubbles.map { it.id })
        assertEquals(8L, r.next)
        organize.find(-1, "", TgFind.All)
        assertNull(all<TdApi.SearchChatMessages>().last().senderId)
        assertTrue(all<TdApi.SearchChatMessages>().last().filter is TdApi.SearchMessagesFilterEmpty)
    }

    @Test
    fun thePeopleOfAChatArePickedByName() = runBlocking {
        store.onUpdate(TdApi.UpdateUser(userOf(7, "Ada")))
        chats(chatOf(-1, "Group", type = TdApi.ChatTypeBasicGroup(1)), chatOf(5, "Bob"), chatOf(-1001, "News", type = TdApi.ChatTypeSupergroup(1001, true)))
        answer = { if (it is TdApi.GetMe) userOf(3, "Me") else if (it is TdApi.SearchChatMembers) TdApi.ChatMembers(1, arrayOf(TdApi.ChatMember(TdApi.MessageSenderUser(7), "", 0, 0, TdApi.ChatMemberStatusMember()))) else TdApi.Ok() }
        store.start()
        assertEquals(listOf("Ada"), organize.people(-1, "a").map { it.name })
        assertEquals(listOf(3L to "", 5L to "Bob"), organize.people(5, "").map { it.userId to it.name })
        assertTrue(organize.people(-1001, "").isEmpty())
    }

    // ---- the topics

    @Test
    fun topicsAreMadeRenamedClosedAndSilencedThroughTelegram() = runBlocking {
        assertTrue(organize.createTopic(-1001, "  Ideas "))
        val c = all<TdApi.CreateForumTopic>().single()
        assertEquals("Ideas", c.name)
        assertFalse(organize.createTopic(-1001, "  "))
        assertTrue(organize.renameTopic(-1001, 4, "Plans"))
        assertEquals(4, all<TdApi.EditForumTopic>().single().forumTopicId)
        assertTrue(organize.closeTopic(-1001, 4, true))
        assertTrue(all<TdApi.ToggleForumTopicIsClosed>().single().isClosed)
        assertTrue(organize.muteTopic(-1001, 4, true))
        val n = all<TdApi.SetForumTopicNotificationSettings>().single().notificationSettings
        assertEquals(TgMute.FOREVER, n.muteFor)
        assertTrue(n.useDefaultSound)
        answer = { TdApi.Error(400, "CHAT_ADMIN_REQUIRED") }
        assertFalse(organize.closeTopic(-1001, 4, false))
        assertTrue(store.notice.value != null)
    }

    @Test
    fun aMemberMakesTopicsOnlyWhereTheGroupLetsAndRenamesNone() {
        val g = chatOf(-1001, "Forum", type = TdApi.ChatTypeSupergroup(1001, false))
        chats(g)
        store.knowGroups(TdApi.Supergroup().apply { id = 1001; isForum = true; status = TdApi.ChatMemberStatusMember() }, null)
        assertFalse(organize.canCreateTopic(-1001))
        assertFalse(store.rightsIn(-1001).canTopics)
        g.permissions.canCreateTopics = true
        assertTrue(organize.canCreateTopic(-1001))
        store.knowGroups(TdApi.Supergroup().apply { id = 1001; isForum = true; status = TdApi.ChatMemberStatusCreator(true, true) }, null)
        assertTrue(store.rightsIn(-1001).canTopics)
    }
}
