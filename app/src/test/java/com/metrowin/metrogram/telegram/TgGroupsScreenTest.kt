package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.center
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** Groups and channels on the screens, with a made-up TDLib: information, members, creation, links, rights, sponsored messages, pins, reactions, topics, forwarding. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1200dp")
class TgGroupsScreenTest {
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

    private fun start() {
        td.answer = { f ->
            extra(f) ?: when (f) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> f.fromMessageId == 0L || m.id < f.fromMessageId }.take(30).toTypedArray())
                is TdApi.GetChat -> chatsById[f.chatId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetUser -> users[f.userId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetContacts -> TdApi.Users(users.size, users.keys.toLongArray())
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chatsById[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private val supers = mutableMapOf<Long, TdApi.Supergroup>()
    private fun status(id: Long, s: TdApi.ChatMemberStatus, channel: Boolean = false, forum: Boolean = false) {
        val g = TdApi.Supergroup().apply { this.id = id; status = s; isChannel = channel; isForum = forum }
        supers[id] = g
        push(TdApi.UpdateSupergroup(g))
    }
    private fun click(tag: String) { rule.openMore(tag);  rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.openMore(tag).run { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun soon(tag: String) { rule.openMore(tag);  rule.waitUntil(3000) { exists(tag) }; rule.waitForIdle() }
    private fun typeInBox(text: String, index: Int = 0) { rule.onAllNodes(hasSetTextAction())[index].performTextReplacement(text); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()
    private fun admin(post: Boolean = true) = TdApi.ChatMemberStatusAdministrator(true, TdApi.ChatAdministratorRights().apply { canPostMessages = post; canPinMessages = true; canDeleteMessages = true; canRestrictMembers = true; canInviteUsers = true; canPromoteMembers = true })
    private fun group(id: Long, title: String = "Hikers", channel: Boolean = false) = chatOf(id, title, type = TdApi.ChatTypeSupergroup(id, channel), last = textMsg(1, id, "hello all")).apply { viewAsTopics = true }

    private fun supergroupAnswers(description: String = "Sundays", username: String = "hikers_club") {
        val prev = extra
        extra = { f ->
            when (f) {
                is TdApi.GetSupergroup -> (supers[f.supergroupId] ?: TdApi.Supergroup()).apply { id = f.supergroupId; memberCount = 41; usernames = TdApi.Usernames(arrayOf(username), emptyArray(), username, emptyArray(), "") }
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { this.description = description; memberCount = 41; canGetMembers = true }
                else -> prev(f)
            }
        }
    }

    // ---- information

    @Test
    fun theInfoPageBringsTheBigPhotoAndNotOnlyItsBlurredPreview() {
        supergroupAnswers()
        start()
        chat(group(5).apply { photo = TdApi.ChatPhotoInfo().apply { small = tdFile(71); big = tdFile(72) } })
        status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        click("tg:titlebar")
        soon("tg:info:photo")
        rule.waitUntil(3000) { all<TdApi.DownloadFile>().any { it.fileId == 72 } }
    }

    @Test
    fun aTapOnTheTitleOpensTheInfoOfAGroupWithNameDescriptionLinkAndMembers() {
        supergroupAnswers()
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        click("tg:titlebar")
        rule.onNodeWithTag("tg:info:title").assertIsDisplayed()
        rule.onNodeWithTag("tg:info:description").assertIsDisplayed()
        rule.onNodeWithText("@hikers_club").assertIsDisplayed()
        rule.onNodeWithText(context.resources.getQuantityString(R.plurals.tg_g_members_n, 41, 41)).assertIsDisplayed()
        rule.onNodeWithTag("tg:info:members").assertExists()
    }

    @Test
    fun theInfoOfAChannelCountsWhatIsSharedAndListsSimilarChannels() {
        supergroupAnswers()
        val prev = extra
        extra = { f -> when (f) {
            is TdApi.GetChatMessageCount -> TdApi.Count(if (f.filter is TdApi.SearchMessagesFilterDocument) 12 else 0)
            is TdApi.GetChatSimilarChats -> TdApi.Chats(1, longArrayOf(6))
            else -> prev(f)
        } }
        start(); chat(group(5, "News", channel = true)); chat(group(6, "Other news", channel = true)); status(5, TdApi.ChatMemberStatusMember(0))
        open("News"); click("tg:titlebar")
        rule.waitUntil(3000) { rule.onAllNodesWithText(str(R.string.tg_g_files) + " (12)").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("tg:info:similar").performScrollTo(); click("tg:info:similar")
        rule.waitUntil(3000) { rule.onAllNodesWithTag("tg:similar").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Other news").assertExists()
    }

    @Test
    fun theInfoOfABotShowsItsDescriptionItsCommandsAndItsPrivacyPolicy() {
        users[7] = userOf(7, "Helper").apply { type = TdApi.UserTypeBot() }
        extra = { f -> if (f is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply {
            botInfo = TdApi.BotInfo().apply { description = "Does things"; commands = arrayOf(TdApi.BotCommand("start", "Begin", false)); privacyPolicyUrl = "https://bot.example/privacy" }
        } else null }
        start(); chat(chatOf(7, "Helper", last = textMsg(1, 7, "hi")))
        open("Helper"); click("tg:titlebar")
        rule.onNodeWithText("Does things").assertExists()
        rule.onNodeWithText("/start: Begin").assertExists()
        rule.onNodeWithTag("tg:info:botprivacy").assertExists()
    }

    @Test
    fun theStatusOfAPersonIsShownAsTelegramGivesItAndNothingIsInvented() {
        users[7] = userOf(7, "Ada").apply { status = TdApi.UserStatusRecently(false) }
        extra = { f -> if (f is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply { bio = ft("maths"); groupInCommonCount = 0 } else null }
        start(); chat(chatOf(7, "Ada", last = textMsg(1, 7, "hi")))
        open("Ada"); click("tg:titlebar")
        rule.onNodeWithText(str(R.string.tg_g_recently)).assertIsDisplayed()
        rule.onNodeWithText("maths").assertIsDisplayed()
        assertFalse(exists("tg:info:commons"))
    }

    @Test
    fun silencingAChatForAnHourSendsTheSetting() {
        supergroupAnswers()
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers"); click("tg:titlebar")
        click("tg:info:quickmute"); click("tg:mute:3600")
        assertEquals(3600, all<TdApi.SetChatNotificationSettings>().single().notificationSettings.muteFor)
    }

    @Test
    fun blockingAskedFirstAndOnlyDoneOnYes() {
        users[7] = userOf(7, "Ada")
        extra = { f -> if (f is TdApi.GetUserFullInfo) TdApi.UserFullInfo() else null }
        start(); chat(chatOf(7, "Ada", last = textMsg(1, 7, "hi")))
        open("Ada"); click("tg:titlebar")
        click("tg:info:block")
        click("tg:ask:no")
        assertTrue(all<TdApi.SetMessageSenderBlockList>().isEmpty())
        click("tg:info:block"); click("tg:ask:yes")
        assertTrue(all<TdApi.SetMessageSenderBlockList>().single().blockList is TdApi.BlockListMain)
    }

    @Test
    fun leavingAGroupAsksAndGoesBackToTheList() {
        supergroupAnswers()
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers"); click("tg:titlebar")
        click("tg:info:leave"); click("tg:ask:no")
        assertTrue(all<TdApi.LeaveChat>().isEmpty())
        click("tg:info:leave"); click("tg:ask:yes")
        assertEquals(5L, all<TdApi.LeaveChat>().single().chatId)
        rule.onNodeWithTag("tg:chats").assertExists()
    }

    @Test
    fun clearingTheHistoryAsksFirst() {
        supergroupAnswers()
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers"); click("tg:titlebar")
        click("tg:info:clear")
        assertTrue(all<TdApi.DeleteChatHistory>().isEmpty())
        click("tg:ask:yes")
        assertEquals(5L, all<TdApi.DeleteChatHistory>().single().chatId)
    }

    @Test
    fun sharedMediaFilesAndLinksAreListedWithTheirFilter() {
        supergroupAnswers()
        extra = { f -> if (f is TdApi.SearchChatMessages) TdApi.FoundChatMessages(1, arrayOf(textMsg(3, 5, "https://example.org/a")), 0) else extra0(f) }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers"); click("tg:titlebar")
        click("tg:shared:Links")
        rule.onAllNodesWithTag("tg:shared:item").assertCountEquals(1)
        assertTrue(all<TdApi.SearchChatMessages>().last().filter is TdApi.SearchMessagesFilterUrl)
    }

    @Test
    fun aPlainMemberGetsNoInvitationLinkCommands() {
        supergroupAnswers()
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers"); click("tg:titlebar")
        soon("tg:info:title")
        assertFalse(exists("tg:invite:new") || exists("tg:invite:list"))
    }

    @Test
    fun anAdminMakesAndRevokesInvitationLinksAndRevokingAsksFirst() {
        supergroupAnswers()
        val prev = extra
        extra = { f ->
            when (f) {
                is TdApi.GetMe -> TdApi.User().apply { id = 99; firstName = "Me"; lastName = "" }
                is TdApi.CreateChatInviteLink -> TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+NewOne" }
                is TdApi.GetChatInviteLinks -> TdApi.ChatInviteLinks(1, arrayOf(TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+Old"; memberCount = 3 }))
                is TdApi.RevokeChatInviteLink -> TdApi.ChatInviteLinks(0, emptyArray())
                else -> prev(f)
            }
        }
        start(); chat(group(5)); status(5, admin())
        open("Hikers"); click("tg:titlebar")
        soon("tg:invite:new")
        click("tg:invite:new")
        assertEquals(5L, all<TdApi.CreateChatInviteLink>().single().chatId)
        click("tg:invite:list")
        soon("tg:invite:item")
        click("tg:invite:revoke"); click("tg:ask:no")
        assertTrue(all<TdApi.RevokeChatInviteLink>().isEmpty())
        click("tg:invite:revoke"); click("tg:ask:yes")
        assertEquals("https://t.me/+Old", all<TdApi.RevokeChatInviteLink>().single().inviteLink)
    }

    private fun extra0(f: TdApi.Function<*>): TdApi.Object? = when (f) {
        is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 5; memberCount = 41 }
        is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { canGetMembers = true }
        else -> null
    }

    // ---- members

    private fun members(vararg m: Triple<Long, String, TdApi.ChatMemberStatus>) {
        for ((id, name, _) in m) users[id] = userOf(id, name)
        val prev = extra
        extra = { f ->
            if (f is TdApi.GetSupergroupMembers) TdApi.ChatMembers(m.size, m.map { (id, _, s) -> TdApi.ChatMember().apply { memberId = TdApi.MessageSenderUser(id); this.status = s } }.toTypedArray()) else prev(f)
        }
    }

    private fun openMembers() { open("Hikers"); click("tg:titlebar"); click("tg:info:members") }

    @Test
    fun membersAreListedWithTheirRolesAndSearchedByName() {
        supergroupAnswers()
        members(Triple(1, "Ada", TdApi.ChatMemberStatusCreator(false, true)), Triple(2, "Bob", TdApi.ChatMemberStatusMember(0)), Triple(3, "Cy", admin()))
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        openMembers()
        rule.onNodeWithText("Ada").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_g_role_owner)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_g_role_admin)).assertIsDisplayed()
        typeInBox("bo")
        rule.waitUntil(3000) { all<TdApi.GetSupergroupMembers>().any { (it.filter as? TdApi.SupergroupMembersFilterSearch)?.query == "bo" } }
    }

    @Test
    fun anAdminOfAChannelSeesWhereAPostWasShared() {
        supergroupAnswers()
        history = listOf(textMsg(7, 5, "big news").apply { interactionInfo = TdApi.MessageInteractionInfo(10, 0, null, null) })
        val prev = extra
        extra = { f -> if (f is TdApi.GetMessagePublicForwards) TdApi.PublicForwards(1, arrayOf(TdApi.PublicForwardMessage(textMsg(30, 8, "look at this"))), "") else prev(f) }
        start(); chat(group(5, "News", channel = true)); chat(group(8, "Fans")); status(5, admin(), channel = true)
        open("News")
        rule.onNodeWithText("big news").performClick(); rule.waitForIdle()
        click("tg:act:forwards")
        rule.waitUntil(3000) { exists("tg:fwds:hit") }
        rule.onNodeWithText("look at this").assertExists()
    }

    @Test
    fun theMembersCanBeListedByKindAndTheBannedOnlyForWhoMayRestrict() {
        supergroupAnswers()
        members(Triple(2, "Bob", TdApi.ChatMemberStatusMember(0)))
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        openMembers()
        assertFalse("a plain member does not see who is banned", exists("tg:members:f:Banned"))
        click("tg:members:f:Admins")
        rule.waitUntil(3000) { all<TdApi.GetSupergroupMembers>().any { it.filter is TdApi.SupergroupMembersFilterAdministrators } }
        click("tg:members:f:Bots")
        rule.waitUntil(3000) { all<TdApi.GetSupergroupMembers>().any { it.filter is TdApi.SupergroupMembersFilterBots } }
    }

    @Test
    fun anAdminSeesTheBannedList() {
        supergroupAnswers()
        members(Triple(2, "Bob", TdApi.ChatMemberStatusBanned(0)))
        start(); chat(group(5)); status(5, admin())
        openMembers()
        click("tg:members:f:Banned")
        rule.waitUntil(3000) { all<TdApi.GetSupergroupMembers>().any { it.filter is TdApi.SupergroupMembersFilterBanned } }
    }

    @Test
    fun theOwnerHandsTheChatOverAfterTheQuestionAndThePassword() {
        supergroupAnswers()
        members(Triple(2, "Bob", TdApi.ChatMemberStatusMember(0)))
        val prev = extra
        extra = { f -> if (f is TdApi.CanTransferOwnership) TdApi.CanTransferOwnershipResultOk() else prev(f) }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusCreator(false, true))
        openMembers()
        open("Bob"); click("tg:member:owner")
        rule.waitUntil(3000) { exists("tg:owner:yes") }
        click("tg:owner:no")
        assertTrue(all<TdApi.TransferChatOwnership>().isEmpty())
        open("Bob"); click("tg:member:owner")
        rule.waitUntil(3000) { exists("tg:owner:password") }
        click("tg:owner:yes")
        assertTrue("no password, no call", all<TdApi.TransferChatOwnership>().isEmpty())
        rule.onNode(hasSetTextAction() and (hasTestTag("tg:owner:password") or hasAnyAncestor(hasTestTag("tg:owner:password")))).performTextReplacement("secret"); rule.waitForIdle()
        click("tg:owner:yes")
        val t = all<TdApi.TransferChatOwnership>().single()
        assertEquals(2L, t.userId); assertEquals("secret", t.password)
    }

    @Test
    fun anAdminCannotHandTheChatOverAndATooFreshSessionSaysWhy() {
        supergroupAnswers()
        members(Triple(2, "Bob", TdApi.ChatMemberStatusMember(0)))
        val prev = extra
        extra = { f -> if (f is TdApi.CanTransferOwnership) TdApi.CanTransferOwnershipResultSessionTooFresh(0) else prev(f) }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusCreator(false, true))
        openMembers()
        open("Bob"); click("tg:member:owner")
        rule.waitUntil(3000) { exists("tg:owner:why") }
        assertFalse(exists("tg:owner:yes"))
        click("tg:owner:ok")
        assertTrue(all<TdApi.TransferChatOwnership>().isEmpty())
    }

    @Test
    fun aMemberWithoutRightsGetsNoBanOrPromote() {
        supergroupAnswers()
        members(Triple(2, "Bob", TdApi.ChatMemberStatusMember(0)))
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        openMembers()
        open("Bob")
        rule.onNodeWithTag("tg:member:chat").assertExists()
        assertFalse(exists("tg:member:ban") || exists("tg:member:promote") || exists("tg:member:restrict"))
        assertFalse(exists("tg:add:go"))
    }

    @Test
    fun anAdminBansAfterTheQuestionAndPromotesWithTheBaseRights() {
        supergroupAnswers()
        members(Triple(2, "Bob", TdApi.ChatMemberStatusMember(0)))
        start(); chat(group(5)); status(5, admin())
        openMembers()
        open("Bob")
        click("tg:member:ban")
        click("tg:member:ask:no")
        assertTrue(all<TdApi.SetChatMemberStatus>().isEmpty())
        open("Bob"); click("tg:member:ban"); click("tg:member:ask:yes")
        assertTrue(all<TdApi.SetChatMemberStatus>().single().status is TdApi.ChatMemberStatusBanned)
        open("Bob"); click("tg:member:promote"); click("tg:member:ask:yes")
        val p = (all<TdApi.SetChatMemberStatus>().last().status as TdApi.ChatMemberStatusAdministrator).rights
        assertTrue(p.canDeleteMessages && !p.canPromoteMembers)
    }

    @Test
    fun membersAreAddedFromTheContacts() {
        supergroupAnswers()
        members(Triple(2, "Bob", TdApi.ChatMemberStatusMember(0)))
        users[9] = userOf(9, "Dora")
        start(); chat(group(5)); status(5, admin())
        openMembers()
        rule.onAllNodesWithContentDescription(str(R.string.tg_g_add_members)).onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Dora").performClick()
        click("tg:add:go")
        assertEquals(listOf(9L), all<TdApi.AddChatMembers>().single().userIds.toList())
    }

    // ---- creating

    @Test
    fun aGroupIsMadeWithThePickedContacts() {
        users[2] = userOf(2, "Bob"); users[3] = userOf(3, "Cy")
        extra = { f -> if (f is TdApi.CreateNewBasicGroupChat) TdApi.CreatedBasicGroupChat(30, null) else null }
        start()
        chatsById[30] = chatOf(30, "Trip", type = TdApi.ChatTypeBasicGroup(30))
        rule.onAllNodesWithContentDescription(str(R.string.tg_g_new_title)).onFirst().performClick()
        rule.waitForIdle()
        typeInBox("Trip")
        rule.onNodeWithText("Bob").performClick()
        click("tg:create:go")
        val c = all<TdApi.CreateNewBasicGroupChat>().single()
        assertEquals("Trip", c.title)
        assertEquals(listOf(2L), c.userIds.toList())
    }

    @Test
    fun aPublicChannelIsMadeOnlyWithAFreeName() {
        extra = { f ->
            when (f) {
                is TdApi.CheckChatUsername -> if (f.username == "taken_name") TdApi.CheckChatUsernameResultUsernameOccupied() else TdApi.CheckChatUsernameResultOk()
                is TdApi.CreateNewSupergroupChat -> chatOf(31, "News", type = TdApi.ChatTypeSupergroup(31, true))
                else -> null
            }
        }
        start()
        chatsById[31] = chatOf(31, "News", type = TdApi.ChatTypeSupergroup(31, true))
        rule.onAllNodesWithContentDescription(str(R.string.tg_g_new_title)).onFirst().performClick()
        rule.waitForIdle()
        click("tg:create:channel")
        typeInBox("News", 0); typeInBox("about", 1); typeInBox("taken_name", 2)
        click("tg:create:go")
        rule.onNodeWithTag("tg:create:taken").assertIsDisplayed()
        assertTrue(all<TdApi.CreateNewSupergroupChat>().isEmpty())
        typeInBox("free_name", 2)
        click("tg:create:go")
        val c = all<TdApi.CreateNewSupergroupChat>().single()
        assertTrue(c.isChannel)
        assertEquals("free_name", all<TdApi.SetSupergroupUsername>().single().username)
    }

    // ---- links

    private fun linkMessage(link: String) = textMsg(9, 5, link, entities = arrayOf(TdApi.TextEntity(0, link.length, TdApi.TextEntityTypeUrl())))

    @Test
    fun aTmeInviteIsAskedThenCheckedThenAskedAgainBeforeJoining() {
        history = listOf(linkMessage("https://t.me/+AbCdEfGh12"))
        extra = { f ->
            when (f) {
                is TdApi.CheckChatInviteLink -> TdApi.ChatInviteLinkInfo().apply { title = "Secret club"; memberCount = 12 }
                is TdApi.JoinChatByInviteLink -> chatOf(40, "Secret club", type = TdApi.ChatTypeSupergroup(40, false)).also { chatsById[40] = it }
                else -> null
            }
        }
        start(); chat(chatOf(5, "Ada", last = history.first()))
        open("Ada")
        rule.onNodeWithTag("tg:text", useUnmergedTree = true).performTouchInput { click(center) }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:tme:url").assertIsDisplayed()
        assertTrue(all<TdApi.CheckChatInviteLink>().isEmpty())
        click("tg:tme:ok")
        assertEquals(1, all<TdApi.CheckChatInviteLink>().size)
        rule.onNodeWithTag("tg:tme:count").assertIsDisplayed()
        assertTrue(all<TdApi.JoinChatByInviteLink>().isEmpty())
        click("tg:tme:join")
        assertEquals(1, all<TdApi.JoinChatByInviteLink>().size)
    }

    @Test
    fun anOrdinaryLinkStillGoesToTheBrowserAfterItsOwnQuestion() {
        history = listOf(textMsg(9, 5, "https://example.org/x", entities = arrayOf(TdApi.TextEntity(0, 21, TdApi.TextEntityTypeUrl()))))
        start(); chat(chatOf(5, "Ada", last = history.first()))
        open("Ada")
        rule.onNodeWithTag("tg:text", useUnmergedTree = true).performTouchInput { click(center) }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:link:url").assertIsDisplayed()
        assertFalse(exists("tg:tme:url"))
    }

    @Test
    fun aLinkHandedToTheAppByAndroidOnlyShowsTheQuestion() {
        extra = { f -> if (f is TdApi.CheckChatInviteLink) TdApi.ChatInviteLinkInfo().apply { title = "Club"; memberCount = 3 } else null }
        start()
        rule.runOnUiThread { TgIncoming.offer("https://t.me/+AbCdEfGh12") }
        rule.waitForIdle()
        rule.onNodeWithText("https://t.me/+AbCdEfGh12").assertIsDisplayed()
        assertTrue(all<TdApi.CheckChatInviteLink>().isEmpty() && all<TdApi.JoinChatByInviteLink>().isEmpty())
        click("tg:tme:no")
        assertTrue(all<TdApi.CheckChatInviteLink>().isEmpty())
        assertNull(TgIncoming.link.value)
    }

    @Test
    fun aLinkToASharedFolderIsAskedThenLookedAtThenAskedAgainBeforeAnythingIsAdded() {
        start(); chat(chatOf(5, "Ada", last = textMsg(1, 5, "hi")))
        extra = { f ->
            when (f) {
                is TdApi.CheckChatFolderInviteLink -> TdApi.ChatFolderInviteLinkInfo(TdApi.ChatFolderInfo().apply { name = TdApi.ChatFolderName(ft("Shared"), false) }, longArrayOf(5), longArrayOf())
                else -> null
            }
        }
        rule.runOnUiThread { TgIncoming.offer("https://t.me/addlist/AbCdEfGh12") }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:tme:url").assertIsDisplayed()
        assertTrue(all<TdApi.CheckChatFolderInviteLink>().isEmpty())
        click("tg:tme:ok"); soon("tg:finv:add")
        assertTrue(all<TdApi.AddChatFolderByInviteLink>().isEmpty())
        click("tg:finv:add")
        rule.waitUntil(3000) { all<TdApi.AddChatFolderByInviteLink>().isNotEmpty() }
        assertEquals(listOf(5L), all<TdApi.AddChatFolderByInviteLink>().single().chatIds.toList())
    }

    @Test
    fun aStartGroupLinkOffersTheGroupsWhereTheBotCanBeAdded() {
        users[60] = userOf(60, "Helper").apply { type = TdApi.UserTypeBot() }
        extra = { f -> if (f is TdApi.SearchPublicChat) chatOf(60, "Helper", type = TdApi.ChatTypePrivate(60)).also { chatsById[60] = it } else null }
        start(); chat(group(5)); status(5, admin())
        rule.runOnUiThread { TgIncoming.offer("https://t.me/helper_bot?startgroup") }
        rule.waitForIdle()
        click("tg:tme:ok"); soon("tg:addbot:row")
        click("tg:addbot:row")
        rule.waitUntil(3000) { all<TdApi.AddChatMember>().isNotEmpty() }
        assertEquals(5L to 60L, all<TdApi.AddChatMember>().single().let { it.chatId to it.userId })
    }

    @Test
    fun aLinkToASetOfStickersShowsItAndOnlyTheButtonInstallsIt() {
        start()
        extra = { f ->
            when (f) {
                is TdApi.GetInternalLinkType -> TdApi.InternalLinkTypeStickerSet("cats", false)
                is TdApi.SearchStickerSet -> TdApi.StickerSet().apply { id = 7; title = "Cats"; name = "cats"; stickers = arrayOf() }
                else -> null
            }
        }
        rule.runOnUiThread { TgIncoming.offer("https://t.me/addstickers/cats") }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:tme:url").assertIsDisplayed()
        assertTrue(all<TdApi.GetInternalLinkType>().isEmpty())
        click("tg:tme:ok"); soon("tg:set:install")
        assertTrue(all<TdApi.ChangeStickerSet>().isEmpty())
        click("tg:set:install")
        rule.waitUntil(3000) { all<TdApi.ChangeStickerSet>().isNotEmpty() }
        assertEquals(7L to true, all<TdApi.ChangeStickerSet>().single().let { it.setId to it.isInstalled })
    }

    @Test
    fun aLinkToAProxyAddsItOnlyByAButtonAndMayLeaveItOff() {
        start()
        extra = { f -> if (f is TdApi.GetInternalLinkType) TdApi.InternalLinkTypeProxy(TdApi.Proxy("p.example.org", 443, TdApi.ProxyTypeMtproto("ee00"))) else null }
        rule.runOnUiThread { TgIncoming.offer("tg://proxy?server=p.example.org&port=443&secret=ee00") }
        rule.waitForIdle()
        click("tg:tme:ok"); soon("tg:iproxy:add")
        rule.onNodeWithTag("tg:iproxy:server").assertIsDisplayed()
        assertTrue(all<TdApi.AddProxy>().isEmpty())
        click("tg:iproxy:add")
        rule.waitUntil(3000) { all<TdApi.AddProxy>().isNotEmpty() }
        assertFalse(all<TdApi.AddProxy>().single().enable)
    }

    @Test
    fun aLinkThatMeansNothingTheAppCanOpenSaysSo() {
        start()
        extra = { f -> if (f is TdApi.GetInternalLinkType) TdApi.InternalLinkTypeUnknownDeepLink("x") else null }
        rule.runOnUiThread { TgIncoming.offer("https://t.me/addstickers/cats") }
        rule.waitForIdle()
        click("tg:tme:ok"); soon("tg:ilink:unsupported")
    }

    @Test
    fun anAddressThatIsNotAChatLinkIsNeverKept() {
        TgIncoming.offer("https://evil.example/https://t.me/durov")
        TgIncoming.offer("https://t.me/setlanguage/x")
        assertNull(TgIncoming.link.value)
    }

    // ---- channels

    private fun ad() = TdApi.SponsoredMessage().apply {
        messageId = 77; title = "Shop"; buttonText = "Open"; additionalInfo = "Paid by Shop Ltd"; canBeReported = true
        content = TdApi.MessageText(ft("Buy things"), null, null); sponsor = TdApi.AdvertisementSponsor().apply { url = "https://example.org/shop"; info = "Shop Ltd" }
    }

    private fun channelWithAd() {
        extra = { f -> if (f is TdApi.GetChatSponsoredMessages) TdApi.SponsoredMessages(arrayOf(ad()), 0) else null }
        start(); chat(group(5, "Daily news", channel = true)); status(5, TdApi.ChatMemberStatusMember(0), channel = true)
        open("Daily news")
    }

    @Test
    fun aSponsoredMessageIsShownMarkedAndToldAsViewedButNotClicked() {
        channelWithAd()
        rule.onNodeWithTag("tg:sponsored").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_g_sponsored).uppercase()).assertIsDisplayed()
        rule.onNodeWithText("Buy things").assertIsDisplayed()
        assertEquals(1, all<TdApi.ViewMessages>().count { it.messageIds.contentEquals(longArrayOf(77)) })
        assertTrue(all<TdApi.ClickChatSponsoredMessage>().isEmpty())
    }

    @Test
    fun theClickOfASponsoredMessageIsRecordedOnlyWhenTheAddressIsConfirmed() {
        channelWithAd()
        rule.onNodeWithTag("tg:sponsored:body").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("tg:sponsored:url").assertIsDisplayed()
        click("tg:sponsored:no")
        assertTrue(all<TdApi.ClickChatSponsoredMessage>().isEmpty())
        rule.onNodeWithTag("tg:sponsored:body").performClick()
        rule.waitForIdle()
        click("tg:sponsored:open")
        assertEquals(77L, all<TdApi.ClickChatSponsoredMessage>().single().messageId)
    }

    @Test
    fun whyAmISeeingThisShowsTheSponsorAndTheInformationAndTheReportGoesThroughTheApi() {
        extra = { f ->
            when (f) {
                is TdApi.GetChatSponsoredMessages -> TdApi.SponsoredMessages(arrayOf(ad()), 0)
                is TdApi.ReportChatSponsoredMessage -> if (f.optionId.isEmpty()) TdApi.ReportSponsoredResultOptionRequired("Why?", arrayOf(TdApi.ReportOption(byteArrayOf(1), "Spam"))) else TdApi.ReportSponsoredResultOk()
                else -> null
            }
        }
        start(); chat(group(5, "Daily news", channel = true)); status(5, TdApi.ChatMemberStatusMember(0), channel = true)
        open("Daily news")
        click("tg:sponsored:why")
        rule.onNodeWithText("Shop Ltd").assertIsDisplayed()
        rule.onNodeWithText("Paid by Shop Ltd").assertIsDisplayed()
        click("tg:sponsored:report")
        click("tg:sponsored:reason")
        assertEquals(1, all<TdApi.ReportChatSponsoredMessage>().count { it.optionId.isNotEmpty() })
        assertFalse(exists("tg:sponsored"))
    }

    @Test
    fun aChannelPostShowsViewsSignatureAndCommentsAndTheCommentsOpenTheThread() {
        val post = textMsg(3, 5, "big news").apply {
            authorSignature = "Editor"
            interactionInfo = TdApi.MessageInteractionInfo().apply { viewCount = 321; replyInfo = TdApi.MessageReplyInfo().apply { replyCount = 4 } }
        }
        history = listOf(post)
        extra = { f ->
            when (f) {
                is TdApi.GetMessageThread -> TdApi.MessageThreadInfo().apply { chatId = 77; messageThreadId = 500 }
                is TdApi.GetMessageThreadHistory -> messages(textMsg(501, 77, "first comment"))
                else -> null
            }
        }
        chatsById[77] = chatOf(77, "Discussion", type = TdApi.ChatTypeSupergroup(77, false))
        start(); chat(group(5, "Daily news", channel = true)); status(5, TdApi.ChatMemberStatusMember(0), channel = true)
        open("Daily news")
        rule.onNodeWithText("Editor", substring = true).assertIsDisplayed()
        rule.onNodeWithText(context.resources.getQuantityString(R.plurals.tg_g_views, 321, 321), substring = true).assertIsDisplayed()
        click("tg:replies")
        assertEquals(500L, all<TdApi.GetMessageThreadHistory>().first().messageId)
        rule.onNodeWithText("first comment").assertIsDisplayed()
    }

    // ---- rights

    @Test
    fun aSubscriberOfAChannelCannotWriteButAnAdminCan() {
        channelWithAd()
        assertTrue(exists("tg:channelmute"))
        assertFalse(exists("tg:field"))
        status(5, admin(), channel = true)
        assertTrue(exists("tg:field"))
        assertFalse(exists("tg:channelmute"))
    }

    @Test
    fun aChannelThatIsNotJoinedOffersJoinInsteadOfTheBox() {
        extra = { f -> if (f is TdApi.JoinChat) TdApi.Ok() else null }
        start(); chat(group(5, "Daily news", channel = true)); status(5, TdApi.ChatMemberStatusLeft(), channel = true)
        open("Daily news")
        assertFalse(exists("tg:field"))
        click("tg:joinchannel")
        assertEquals(5L, all<TdApi.JoinChat>().single().chatId)
    }

    @Test
    fun withoutTheRightToSendMediaThePlusIsNotShown() {
        start()
        val c = group(5); c.permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true }
        chat(c); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        assertTrue(exists("tg:field"))
        assertFalse(exists("tg:attach"))
    }

    @Test
    fun pinningIsOfferedOnlyToWhoMayPin() {
        history = listOf(textMsg(7, 5, "rules"))
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        rule.onNodeWithText("rules").performClick(); rule.waitForIdle()
        assertFalse(exists("tg:act:pin"))
        status(5, admin())
        assertTrue(exists("tg:act:pin"))
        click("tg:act:pin")
        assertEquals(7L, all<TdApi.PinChatMessage>().single().messageId)
    }

    @Test
    fun aChatWithProtectedContentHidesCopyForwardAndSave() {
        history = listOf(textMsg(7, 5, "secret plans"))
        start()
        chat(group(5).apply { hasProtectedContent = true }); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        rule.onNodeWithText("secret plans").performClick(); rule.waitForIdle()
        assertTrue(exists("tg:act:reply"))
        assertFalse(exists("tg:act:copy") || exists("tg:act:forward"))
    }

    // ---- pins, reactions, forwarding, mentions

    @Test
    fun thePinnedBarShowsTheMessageAndItsListCanUnpin() {
        extra = { f -> if (f is TdApi.GetChatPinnedMessage) textMsg(9, 5, "house rules") else if (f is TdApi.SearchChatMessages) TdApi.FoundChatMessages(1, arrayOf(textMsg(9, 5, "house rules")), 0) else null }
        start(); chat(group(5)); status(5, admin())
        open("Hikers")
        soon("tg:pinbar:text")
        click("tg:pinbar")
        rule.onAllNodesWithTag("tg:list:item").assertCountEquals(1)
        click("tg:list:unpin")
        assertEquals(9L, all<TdApi.UnpinChatMessage>().single().messageId)
    }

    @Test
    fun reactionsShowUnderTheBubbleAndAreAddedAndRemovedWithATap() {
        val m = textMsg(7, 5, "nice trip").apply {
            interactionInfo = TdApi.MessageInteractionInfo().apply {
                reactions = TdApi.MessageReactions().apply { reactions = arrayOf(TdApi.MessageReaction().apply { type = TdApi.ReactionTypeEmoji("👍"); totalCount = 2; isChosen = false }) }
            }
        }
        history = listOf(m)
        extra = { f -> if (f is TdApi.GetMessageAvailableReactions) TdApi.AvailableReactions(arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("❤"), false)), emptyArray(), emptyArray(), false, false, null) else null }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        rule.onNodeWithText("👍 2").assertIsDisplayed()
        rule.onNodeWithText("👍 2").performClick(); rule.waitForIdle()
        assertEquals("👍", (all<TdApi.AddMessageReaction>().single().reactionType as TdApi.ReactionTypeEmoji).emoji)
        rule.onNodeWithText("nice trip").performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        soon("tg:act:react")
        click("tg:act:react")
        assertEquals(2, all<TdApi.AddMessageReaction>().size)
    }

    @Test
    fun aMessageIsForwardedToTwoChatsAsACopyWithoutTheAuthor() {
        history = listOf(textMsg(7, 5, "share me"))
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0)); chat(chatOf(6, "Bob")); chat(chatOf(8, "Cy"))
        open("Hikers")
        rule.onNodeWithText("share me").performClick(); rule.waitForIdle()
        click("tg:act:forward")
        rule.onAllNodesWithTag("tg:fwd:chat").let { n -> n[0].performClick(); n[1].performClick() }
        rule.waitForIdle()
        click("tg:fwd:copy")
        click("tg:fwd:send")
        val f = all<TdApi.ForwardMessages>()
        assertEquals(2, f.size)
        assertTrue(f.all { it.sendCopy && it.fromChatId == 5L && it.messageIds.single() == 7L })
    }

    @Test
    fun aMentionIsMarkedInTheListAndListedInTheChat() {
        extra = { f -> if (f is TdApi.SearchChatMessages) TdApi.FoundChatMessages(1, arrayOf(textMsg(4, 5, "hey @me look")), 0) else null }
        start(); chat(group(5).apply { unreadMentionCount = 2 }); status(5, TdApi.ChatMemberStatusMember(0))
        soon("tg:mention")
        open("Hikers")
        click("tg:mentions")
        rule.onAllNodesWithTag("tg:list:item").assertCountEquals(1)
        assertTrue(all<TdApi.SearchChatMessages>().last().filter is TdApi.SearchMessagesFilterUnreadMention)
    }

    @Test
    fun aMentionThatCountsButIsNotThereIsClearedWhenTheListComesUpEmpty() {
        extra = { f -> if (f is TdApi.SearchChatMessages) TdApi.FoundChatMessages(0, emptyArray(), 0) else null }
        start(); chat(group(5).apply { unreadMentionCount = 1 }); status(5, TdApi.ChatMemberStatusMember(0))
        soon("tg:mention")
        open("Hikers")
        click("tg:mentions")
        rule.onAllNodesWithTag("tg:list:item").assertCountEquals(0)
        // The counter had no message behind it: Telegram is asked to read all the mentions of the chat, which drops it.
        assertEquals(5L, all<TdApi.ReadAllChatMentions>().single().chatId)
    }

    // ---- forum, silent sending

    @Test
    fun aForumOpensOnItsTopicsAndASendGoesToTheChosenTopic() {
        extra = { f ->
            when (f) {
                is TdApi.GetForumTopics -> TdApi.ForumTopics(1, arrayOf(TdApi.ForumTopic().apply { info = TdApi.ForumTopicInfo().apply { forumTopicId = 12; name = "Rules" }; unreadCount = 2 }), 0, 0, 0)
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(0, emptyArray(), 0)
                else -> null
            }
        }
        start(); chat(group(5, "Hub")); status(5, TdApi.ChatMemberStatusMember(0), forum = true)
        open("Hub")
        soon("tg:topics:title")
        click("tg:topic")
        typeInBox("hello topic")
        click("tg:send")
        assertEquals(12, (all<TdApi.SendMessage>().single().topicId as TdApi.MessageTopicForum).forumTopicId)
    }

    @Test
    fun aSilentMessageIsSentWithoutNotification() {
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        click("tg:panelbtn"); click("tg:panel:t3")
        click("tg:silent")
        typeInBox("quiet one")
        click("tg:send")
        assertTrue(all<TdApi.SendMessage>().single().options.disableNotification)
    }

    // ---- errors and the log

    @Test
    fun aRefusalOfTelegramIsToldInPlainWordsAndTheWaitCountsDown() {
        extra = { f -> if (f is TdApi.SendMessage) TdApi.Error(429, "Too Many Requests: retry after 30") else null }
        start(); chat(group(5)); status(5, TdApi.ChatMemberStatusMember(0))
        open("Hikers")
        typeInBox("hello"); click("tg:send")
        rule.onNodeWithTag("tg:notice").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_err_flood, "30 s"), substring = true).assertExists()
    }

    @Test
    fun aPermissionErrorShowsItsCodeAndNoContent() {
        extra = { f -> if (f is TdApi.PinChatMessage) TdApi.Error(400, "CHAT_ADMIN_REQUIRED") else null }
        history = listOf(textMsg(7, 5, "rules"))
        start(); chat(group(5)); status(5, admin())
        open("Hikers")
        rule.onNodeWithText("rules").performClick(); rule.waitForIdle()
        click("tg:act:pin")
        rule.onNodeWithText(str(R.string.tg_err_forbidden, "CHAT_ADMIN_REQUIRED")).assertExists()
    }

    @Test
    fun noNameOrWordOfAGroupReachesTheLog() {
        supergroupAnswers("secret-description", "secret_username")
        history = listOf(textMsg(9, 5, "zebra-secret-words", from = 5))
        ShadowLog.clear()
        start(); chat(group(5, "Mallory-group")); status(5, admin())
        open("Mallory-group")
        click("tg:titlebar")
        click("tg:info:quickmute"); click("tg:mute:3600")
        click("tg:info:clear"); click("tg:ask:no")
        val log = ShadowLog.getLogs().joinToString("\n") { "${it.tag} ${it.msg} ${it.throwable?.message}" }
        listOf("zebra-secret-words", "Mallory-group", "secret-description", "secret_username").forEach { assertFalse("$it in the log", log.contains(it)) }
        assertNotNull(log)
    }
}
