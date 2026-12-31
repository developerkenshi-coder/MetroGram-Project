package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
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

/** The administrator tools, reports, post as and chats in common on the screens, with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1600dp")
class TgAdminScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    @After fun end() { scope.cancel(); TgIncoming.clear() }

    private var history: List<TdApi.Message> = emptyList()
    private var extra: (TdApi.Function<*>) -> TdApi.Object? = { null }
    private val chatsById = HashMap<Long, TdApi.Chat>()
    private val users = HashMap<Long, TdApi.User>()
    private val supers = mutableMapOf<Long, TdApi.Supergroup>()
    private var full: TdApi.SupergroupFullInfo.() -> Unit = {}

    private fun start() {
        td.answer = { f ->
            extra(f) ?: when (f) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> f.fromMessageId == 0L || m.id < f.fromMessageId }.take(30).toTypedArray())
                is TdApi.GetChat -> chatsById[f.chatId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetUser -> users[f.userId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetSupergroup -> (supers[f.supergroupId] ?: TdApi.Supergroup()).apply { id = f.supergroupId; memberCount = 41 }
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { canGetMembers = true; full() }
                is TdApi.GetUserFullInfo -> TdApi.UserFullInfo()
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chatsById[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private fun status(id: Long, s: TdApi.ChatMemberStatus, channel: Boolean = false) {
        val g = TdApi.Supergroup().apply { this.id = id; status = s; isChannel = channel }
        supers[id] = g
        push(TdApi.UpdateSupergroup(g))
    }
    private fun click(tag: String) { rule.openMore(tag);  rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.openMore(tag).run { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun soon(tag: String) { rule.openMore(tag);  rule.waitUntil(3000) { exists(tag) }; rule.waitForIdle() }
    private fun typeInBox(text: String, index: Int = 0) { rule.onAllNodes(hasSetTextAction())[index].performTextReplacement(text); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()
    private fun admin(invite: Boolean = true, restrict: Boolean = true, info: Boolean = true) = TdApi.ChatMemberStatusAdministrator(
        true, TdApi.ChatAdministratorRights().apply { canInviteUsers = invite; canRestrictMembers = restrict; canChangeInfo = info; canDeleteMessages = true },
    )
    private fun group(id: Long, title: String = "Hikers", channel: Boolean = false) =
        chatOf(id, title, type = TdApi.ChatTypeSupergroup(id, channel), last = textMsg(1, id, "hello all")).apply { canBeReported = true }
    private fun info(title: String) { open(title); click("tg:titlebar"); soon("tg:info:title") }

    // ---- 27

    @Test
    fun theTimeAfterWhichMessagesDisappearIsSetInAPrivateChat() {
        users[7] = userOf(7, "Ada")
        start(); chat(chatOf(7, "Ada", last = textMsg(1, 7, "hi")))
        info("Ada")
        click("tg:auto:604800")
        assertEquals(604_800, all<TdApi.SetChatMessageAutoDeleteTime>().single().messageAutoDeleteTime)
    }

    @Test
    fun aPlainMemberOfAGroupHasNoAutoDeleteNorSlowMode() {
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        info("Hikers")
        assertFalse(exists("tg:auto:86400") || exists("tg:slow:30") || exists("tg:admin:log") || exists("tg:admin:requests"))
    }

    // ---- 33

    @Test
    fun anAdminSetsSlowModeAndAutoDeleteOfAGroup() {
        start(); chat(group(5)); status(5, admin())
        info("Hikers")
        click("tg:slow:30")
        assertEquals(30, all<TdApi.SetChatSlowModeDelay>().single().slowModeDelay)
        click("tg:auto:86400")
        assertEquals(86_400, all<TdApi.SetChatMessageAutoDeleteTime>().single().messageAutoDeleteTime)
    }

    private fun members() {
        users[2] = userOf(2, "Bob")
        extra = { f -> if (f is TdApi.GetSupergroupMembers) TdApi.ChatMembers(1, arrayOf(TdApi.ChatMember().apply { memberId = TdApi.MessageSenderUser(2); status = TdApi.ChatMemberStatusMember(0) })) else null }
    }

    @Test
    fun aBanForATimeAsksFirstAndSendsTheDate() {
        members()
        start(); chat(group(5)); status(5, admin())
        info("Hikers"); click("tg:info:members")
        open("Bob"); click("tg:member:banfor")
        click("tg:banfor:86400")
        click("tg:member:ask:no")
        assertTrue(all<TdApi.SetChatMemberStatus>().isEmpty())
        open("Bob"); click("tg:member:banfor"); click("tg:banfor:86400"); click("tg:member:ask:yes")
        val b = all<TdApi.SetChatMemberStatus>().single().status as TdApi.ChatMemberStatusBanned
        assertTrue(b.bannedUntilDate > (System.currentTimeMillis() / 1000).toInt() + 80_000)
    }

    @Test
    fun thePermissionsOfAMemberAreSwitchedAndAppliedForATime() {
        members()
        extra = { f -> if (f is TdApi.GetChatMember) TdApi.ChatMember().apply { status = TdApi.ChatMemberStatusMember(0) } else members0(f) }
        start(); chat(group(5)); status(5, admin())
        info("Hikers"); click("tg:info:members")
        open("Bob"); click("tg:member:perms")
        soon("tg:perm:media")
        click("tg:perm:media"); click("tg:permfor:3600"); click("tg:perm:apply")
        val r = all<TdApi.SetChatMemberStatus>().single().status as TdApi.ChatMemberStatusRestricted
        assertFalse(r.permissions.canSendPhotos)
        assertTrue(r.permissions.canSendBasicMessages)
        assertTrue(r.restrictedUntilDate > 0)
    }

    private fun members0(f: TdApi.Function<*>): TdApi.Object? =
        if (f is TdApi.GetSupergroupMembers) TdApi.ChatMembers(1, arrayOf(TdApi.ChatMember().apply { memberId = TdApi.MessageSenderUser(2); status = TdApi.ChatMemberStatusMember(0) })) else null

    // ---- 32

    @Test
    fun aLinkWithATimeAndALimitIsMadeFromTheDialog() {
        extra = { f ->
            when (f) {
                is TdApi.CreateChatInviteLink -> TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+Made" }
                is TdApi.GetChatInviteLinks -> TdApi.ChatInviteLinks(1, arrayOf(TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+Made"; memberLimit = 10; expirationDate = 2_000_000_000 }))
                else -> null
            }
        }
        start(); chat(group(5)); status(5, admin())
        info("Hikers")
        click("tg:invite:newlimits")
        typeInBox("Friends")
        click("tg:newlink:expire:3600"); click("tg:newlink:limit:10"); click("tg:newlink:make")
        val c = all<TdApi.CreateChatInviteLink>().single()
        assertEquals("Friends", c.name)
        assertEquals(10, c.memberLimit)
        assertTrue(c.expirationDate > 0)
        assertFalse(c.createsJoinRequest)
        click("tg:invite:list")
        soon("tg:invite:detail")
    }

    @Test
    fun aLinkThatAsksForApprovalHidesTheLimit() {
        start(); chat(group(5)); status(5, admin())
        info("Hikers")
        click("tg:invite:newlimits")
        click("tg:newlink:approve")
        assertFalse(exists("tg:newlink:limit:10"))
        click("tg:newlink:make")
        assertTrue(all<TdApi.CreateChatInviteLink>().single().createsJoinRequest)
    }

    @Test
    fun requestsToJoinAreAcceptedOneByOneAndRefusedAllAfterAQuestion() {
        users[9] = userOf(9, "Grace")
        extra = { f -> if (f is TdApi.GetChatJoinRequests) TdApi.ChatJoinRequests(2, arrayOf(TdApi.ChatJoinRequest(9, 1_700_000_000, "I fix compilers"), TdApi.ChatJoinRequest(10, 1_700_000_100, ""))) else null }
        users[10] = userOf(10, "Hal")
        start(); chat(group(5).apply { pendingJoinRequests = TdApi.ChatJoinRequestsInfo(2, longArrayOf(9, 10)) }); status(5, admin())
        info("Hikers")
        rule.onNodeWithText(str(R.string.tg_a_req_btn, 2)).assertExists()
        click("tg:admin:requests")
        soon("tg:request")
        rule.onNodeWithText("I fix compilers").assertIsDisplayed()
        rule.onAllNodesWithTag("tg:request:yes")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        all<TdApi.ProcessChatJoinRequest>().single().let { assertEquals(9L, it.userId); assertTrue(it.approve) }
        assertEquals(1, count("tg:request"))
        click("tg:requests:allno")
        click("tg:requests:ask:no")
        assertTrue(all<TdApi.ProcessChatJoinRequests>().isEmpty())
        click("tg:requests:allno"); click("tg:requests:ask:yes")
        assertFalse(all<TdApi.ProcessChatJoinRequests>().single().approve)
        soon("tg:requests:empty")
    }

    // ---- 31

    @Test
    fun theLogOfActionsListsWhoDidWhatAndFiltersByGroup() {
        users[1] = userOf(1, "Ada")
        extra = { f ->
            if (f is TdApi.GetChatEventLog) TdApi.ChatEvents(arrayOf(TdApi.ChatEvent(5, 1_700_000_000, TdApi.MessageSenderUser(1), TdApi.ChatEventTitleChanged("Old", "New name")))) else null
        }
        start(); chat(group(5)); status(5, admin())
        info("Hikers")
        click("tg:admin:log")
        soon("tg:log:item")
        rule.onNodeWithText(str(R.string.tg_a_ev_title, "Ada")).assertIsDisplayed()
        rule.onNodeWithText("New name").assertIsDisplayed()
        click("tg:log:Messages")
        rule.waitUntil(3000) { all<TdApi.GetChatEventLog>().any { it.filters?.messageEdits == true } }
    }

    @Test
    fun aChannelAdminWithoutStatisticsRightsSeesNoStatisticsButton() {
        start(); chat(group(5, "News", channel = true)); status(5, admin(), channel = true)
        info("News")
        assertFalse(exists("tg:admin:stats"))
    }

    // ---- 30

    @Test
    fun theStatisticsShowNumbersGrowthAndTopListsButNoGraphs() {
        users[9] = userOf(9, "Grace")
        full = { canGetStatistics = true }
        extra = { f ->
            if (f is TdApi.GetChatStatistics) TdApi.ChatStatisticsSupergroup().apply {
                period = TdApi.DateRange(1_700_000_000, 1_700_600_000)
                memberCount = TdApi.StatisticalValue(300.0, 290.0, 3.4); messageCount = TdApi.StatisticalValue(900.0, 800.0, 12.5)
                viewerCount = TdApi.StatisticalValue(200.0, 200.0, 0.0); senderCount = TdApi.StatisticalValue(50.0, 40.0, 25.0)
                topSenders = arrayOf(TdApi.ChatStatisticsMessageSenderInfo(9, 40, 12))
            } else null
        }
        start(); chat(group(5)); status(5, admin())
        info("Hikers")
        click("tg:admin:stats")
        soon("tg:stats:number")
        assertEquals(4, count("tg:stats:number"))
        rule.onNodeWithText("+3.4%").assertExists()
        rule.onNodeWithText("Grace").assertExists()
        rule.onNodeWithText(str(R.string.tg_a_st_sender_line, 40, 12)).assertExists()
        rule.onNodeWithTag("tg:stats:period").assertExists()
    }

    @Test
    fun refusedStatisticsSayTheyAreNotThere() {
        full = { canGetStatistics = true }
        extra = { f -> if (f is TdApi.GetChatStatistics) TdApi.Error(400, "BROADCAST_REQUIRED") else null }
        start(); chat(group(5)); status(5, admin())
        info("Hikers"); click("tg:admin:stats")
        soon("tg:stats:none")
    }

    // ---- 34

    private fun reportAnswers() {
        val spam = byteArrayOf(1)
        val other = byteArrayOf(2)
        extra = { f ->
            val r = f as? TdApi.ReportChat
            when {
                r == null -> null
                r.optionId.isEmpty() -> TdApi.ReportChatResultOptionRequired("What is wrong?", arrayOf(TdApi.ReportOption(spam, "Spam"), TdApi.ReportOption(other, "Something else")))
                r.optionId.contentEquals(other) && r.text.isEmpty() -> TdApi.ReportChatResultTextRequired(other, false)
                else -> TdApi.ReportChatResultOk()
            }
        }
    }

    @Test
    fun aChatIsReportedWithTheReasonsTelegramGives() {
        reportAnswers()
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        info("Hikers")
        click("tg:info:report")
        soon("tg:report:title")
        rule.onNodeWithText("What is wrong?").assertIsDisplayed()
        rule.onAllNodesWithTag("tg:report:option")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        soon("tg:report:done")
        assertEquals(listOf(0, 1), all<TdApi.ReportChat>().map { it.optionId.size })
    }

    @Test
    fun aReportThatAsksForWordsNeedsThemAndSendsThem() {
        reportAnswers()
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        info("Hikers"); click("tg:info:report"); soon("tg:report:title")
        rule.onAllNodesWithTag("tg:report:option")[1].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        soon("tg:report:text")
        click("tg:report:send")
        assertEquals(2, all<TdApi.ReportChat>().size) // empty words: nothing sent
        typeInBox("rude")
        click("tg:report:send")
        assertEquals("rude", all<TdApi.ReportChat>().last().text)
        soon("tg:report:done")
    }

    @Test
    fun aMessageIsReportedFromItsMenuWithItsNumber() {
        reportAnswers()
        history = listOf(textMsg(7, 5, "buy now!!!", from = 3))
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        rule.onNodeWithText("buy now!!!").performClick(); rule.waitForIdle()
        click("tg:act:report")
        soon("tg:report:title")
        assertEquals(listOf(7L), all<TdApi.ReportChat>().first().messageIds.toList())
    }

    @Test
    fun aChatTelegramDoesNotTakeReportsOfShowsNoReportButton() {
        start(); chat(group(5).apply { canBeReported = false }); status(5, TdApi.ChatMemberStatusMember(0))
        info("Hikers")
        assertFalse(exists("tg:info:report"))
    }

    @Test
    fun aMemberIsReportedThroughHisPrivateChat() {
        members()
        reportAnswers()
        extra = { f ->
            when (f) {
                is TdApi.CreatePrivateChat -> chatOf(2, "Bob").also { chatsById[2] = it }.apply { canBeReported = true }
                else -> members0(f) ?: run { val r = f as? TdApi.ReportChat; if (r != null) TdApi.ReportChatResultOk() else null }
            }
        }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        info("Hikers"); click("tg:info:members")
        open("Bob"); click("tg:member:report")
        soon("tg:report:done")
        assertEquals(2L, all<TdApi.ReportChat>().single().chatId)
    }

    // ---- 38

    @Test
    fun thePersonPostsAsHisChannelAndTheConversationSaysSo() {
        val c = group(5).apply { messageSenderId = TdApi.MessageSenderUser(99) }
        users[99] = userOf(99, "Me")
        extra = { f ->
            when (f) {
                is TdApi.GetChatAvailableMessageSenders -> TdApi.ChatMessageSenders(arrayOf(TdApi.ChatMessageSender(TdApi.MessageSenderUser(99), false), TdApi.ChatMessageSender(TdApi.MessageSenderChat(8), false)))
                is TdApi.GetChat -> if (f.chatId == 8L) chatOf(8, "My channel", type = TdApi.ChatTypeSupergroup(8, true)) else chatsById[f.chatId]
                else -> null
            }
        }
        start(); chat(c); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        assertFalse(exists("tg:sendas:line"))
        click("tg:panelbtn"); click("tg:panel:t3")
        click("tg:sendas")
        soon("tg:sendas:item")
        rule.onNodeWithText("My channel").performClick(); rule.waitForIdle()
        assertEquals(8L, (all<TdApi.SetChatMessageSender>().single().messageSenderId as TdApi.MessageSenderChat).chatId)
        push(TdApi.UpdateChatMessageSender(5, TdApi.MessageSenderChat(8)))
        soon("tg:sendas:line")
        rule.onNodeWithText(str(R.string.tg_a_as_line, "My channel")).assertExists()
    }

    @Test
    fun aChatWithoutTheChoiceHasNoPostAsButton() {
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        click("tg:panelbtn"); click("tg:panel:t3")
        assertFalse(exists("tg:sendas"))
    }

    // ---- 40

    @Test
    fun theChatsInCommonWithAPersonAreListedAndOpenedWithATap() {
        users[7] = userOf(7, "Ada")
        extra = { f ->
            when (f) {
                is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { groupInCommonCount = 1 }
                is TdApi.GetGroupsInCommon -> chatsOf(5)
                else -> null
            }
        }
        start(); chat(chatOf(7, "Ada", last = textMsg(1, 7, "hi"))); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        info("Ada")
        rule.onNodeWithText(str(R.string.tg_g_commons, 1)).assertExists()
        click("tg:info:commons")
        soon("tg:common")
        assertEquals(7L, all<TdApi.GetGroupsInCommon>().single().userId)
        rule.onAllNodesWithTag("tg:common")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        soon("tg:field")
        assertTrue(all<TdApi.OpenChat>().any { it.chatId == 5L })
    }
}
