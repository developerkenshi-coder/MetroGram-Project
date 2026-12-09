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

/** The administrator tools (auto-delete, slow mode, timed bans, requests and links, log, statistics, reports, post as) with a made-up TDLib. */
class TgAdminTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val clock = 1_000_000L // 1000 seconds
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { clock })
    private val admin = TgAdmin(store) { clock }
    private val info = TgInfo(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()

    private fun owner() = TdApi.ChatMemberStatusCreator(false, true)
    private fun adminStatus(restrict: Boolean = true, invite: Boolean = true, changeInfo: Boolean = true) =
        TdApi.ChatMemberStatusAdministrator(true, TdApi.ChatAdministratorRights().apply { canRestrictMembers = restrict; canInviteUsers = invite; canChangeInfo = changeInfo })

    private fun group(id: Long, status: TdApi.ChatMemberStatus, channel: Boolean = false): TdApi.Chat {
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { this.id = id; this.status = status; isChannel = channel }))
        return chatOf(id, "G$id", type = TdApi.ChatTypeSupergroup(id, channel)).also { store.onUpdate(TdApi.UpdateNewChat(it)) }
    }

    // ---- 27

    @Test
    fun autoDeleteGoesOnlyWithAValueTelegramOffersAndWhereThePersonMay() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(7, "Ada")))
        assertTrue(admin.setAutoDelete(7, 86_400))
        assertEquals(86_400, all<TdApi.SetChatMessageAutoDeleteTime>().single().messageAutoDeleteTime)
        assertFalse(admin.setAutoDelete(7, 1234)) // not one of the choices
        assertEquals(1, all<TdApi.SetChatMessageAutoDeleteTime>().size)
        group(5, TdApi.ChatMemberStatusMember(0))
        assertFalse(admin.setAutoDelete(5, 7 * 86_400)) // a plain member may not
        group(6, adminStatus(changeInfo = true))
        assertTrue(admin.setAutoDelete(6, 0))
        assertEquals(listOf(86_400, 0), all<TdApi.SetChatMessageAutoDeleteTime>().map { it.messageAutoDeleteTime })
    }

    @Test
    fun theRuleOfAutoDeleteByKind() {
        assertTrue(autoDeleteAllowed(TgChatKind.Private, TgRights()))
        assertTrue(autoDeleteAllowed(TgChatKind.Bot, TgRights()))
        assertFalse(autoDeleteAllowed(TgChatKind.Secret, TgRights(canChangeInfo = true)))
        assertFalse(autoDeleteAllowed(TgChatKind.Group, TgRights()))
        assertTrue(autoDeleteAllowed(TgChatKind.Channel, TgRights(canChangeInfo = true)))
    }

    @Test
    fun theInfoCarriesWhatTheToolsNeed() = runBlocking {
        val c = group(5, owner()).apply { messageAutoDeleteTime = 604_800; canBeReported = true; pendingJoinRequests = TdApi.ChatJoinRequestsInfo(3, longArrayOf(1)) }
        store.onUpdate(TdApi.UpdateNewChat(c))
        answer = { f ->
            when (f) {
                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 5; status = owner() }
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { slowModeDelay = 30; canGetStatistics = true }
                else -> TdApi.Ok()
            }
        }
        val d = info.info(5)!!
        assertEquals(604_800, d.autoDelete)
        assertEquals(30, d.slowMode)
        assertEquals(3, d.pendingRequests)
        assertTrue(d.canStats && d.canReport && d.supergroup)
    }

    // ---- 33

    @Test
    fun slowModeIsForSupergroupsOnlyAndForWhoMayRestrict() = runBlocking {
        group(5, adminStatus())
        group(6, adminStatus(), channel = true)
        group(7, TdApi.ChatMemberStatusMember(0))
        assertTrue(admin.setSlowMode(5, 30))
        assertEquals(30, all<TdApi.SetChatSlowModeDelay>().single().slowModeDelay)
        assertFalse(admin.setSlowMode(5, 31))
        assertFalse(admin.setSlowMode(6, 30)) // a channel has none
        assertFalse(admin.setSlowMode(7, 30))
        assertEquals(1, all<TdApi.SetChatSlowModeDelay>().size)
    }

    @Test
    fun aBanForATimeEndsWhenTheTimeIsOverAndForGoodHasNoDate() = runBlocking {
        group(5, adminStatus())
        assertTrue(admin.banFor(5, 9, 86_400))
        assertTrue(admin.banFor(5, 9, 0))
        val s = all<TdApi.SetChatMemberStatus>().map { (it.status as TdApi.ChatMemberStatusBanned).bannedUntilDate }
        assertEquals(listOf(1000 + 86_400, 0), s)
        group(6, TdApi.ChatMemberStatusMember(0))
        assertFalse(admin.banFor(6, 9, 3600))
        assertEquals(2, all<TdApi.SetChatMemberStatus>().size)
    }

    @Test
    fun permissionsOfOneMemberKeepTheRestAsTheGroupHasItAndAllOnLiftsTheRestriction() = runBlocking {
        val c = group(5, adminStatus())
        c.permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true; canReactToMessages = true; canCreateTopics = false; canEditTag = false }
        assertTrue(admin.setMemberPerms(5, 9, TgPerms(messages = true, media = false, polls = false), 3600))
        val r = all<TdApi.SetChatMemberStatus>().single().status as TdApi.ChatMemberStatusRestricted
        assertEquals(1000 + 3600, r.restrictedUntilDate)
        assertTrue(r.permissions.canSendBasicMessages)
        assertFalse(r.permissions.canSendPhotos || r.permissions.canSendVideos || r.permissions.canSendDocuments || r.permissions.canSendVoiceNotes || r.permissions.canSendPolls)
        assertTrue(r.permissions.canReactToMessages)
        assertFalse(r.permissions.canCreateTopics) // not touched by the eight switches
        assertTrue(admin.setMemberPerms(5, 9, TgPerms(), 0))
        assertTrue(all<TdApi.SetChatMemberStatus>().last().status is TdApi.ChatMemberStatusMember)
    }

    @Test
    fun theSwitchesOfAMemberComeFromHisRestrictionOrFromTheGroup() = runBlocking {
        val c = group(5, adminStatus())
        c.permissions = TdApi.ChatPermissions().apply { canSendBasicMessages = true; canSendPhotos = true }
        answer = { f -> if (f is TdApi.GetChatMember) TdApi.ChatMember().apply { status = TdApi.ChatMemberStatusRestricted(true, 0, TdApi.ChatPermissions().apply { canPinMessages = true }) } else TdApi.Ok() }
        val p = admin.memberPerms(5, 9)!!
        assertTrue(p.pin)
        assertFalse(p.messages || p.media)
        answer = { f -> if (f is TdApi.GetChatMember) TdApi.ChatMember().apply { status = TdApi.ChatMemberStatusMember(0) } else TdApi.Ok() }
        val q = admin.memberPerms(5, 9)!!
        assertTrue(q.messages && q.media)
        assertFalse(q.pin)
    }

    // ---- 32

    @Test
    fun aLinkWithATimeAndALimitAndAnotherThatAsksForApproval() = runBlocking {
        group(5, adminStatus())
        answer = { f -> if (f is TdApi.CreateChatInviteLink) TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+AAAAAAAA${f.memberLimit}" } else TdApi.Ok() }
        assertEquals("https://t.me/+AAAAAAAA10", admin.createInvite(5, "  Friends of Ada  ", 86_400, 10, false))
        val a = all<TdApi.CreateChatInviteLink>().single()
        assertEquals("Friends of Ada", a.name)
        assertEquals(1000 + 86_400, a.expirationDate)
        assertEquals(10, a.memberLimit)
        assertFalse(a.createsJoinRequest)
        admin.createInvite(5, "", 0, 100, true)
        val b = all<TdApi.CreateChatInviteLink>().last()
        assertTrue(b.createsJoinRequest)
        assertEquals(0, b.memberLimit) // Telegram does not mix a limit with approval
        assertEquals(0, b.expirationDate)
    }

    @Test
    fun aMemberMakesNoLinks() = runBlocking {
        group(5, TdApi.ChatMemberStatusMember(0))
        assertNull(admin.createInvite(5, "", 0, 0, false))
        assertTrue(all<TdApi.CreateChatInviteLink>().isEmpty())
    }

    @Test
    fun requestsToJoinAreListedWithNamesAndAnsweredOneByOneOrAll() = runBlocking {
        group(5, adminStatus())
        store.onUpdate(TdApi.UpdateUser(userOf(9, "Grace", "Hopper")))
        answer = { f ->
            when (f) {
                is TdApi.GetChatJoinRequests -> TdApi.ChatJoinRequests(1, arrayOf(TdApi.ChatJoinRequest(9, 500, "I fix compilers")))
                is TdApi.GetUser -> userOf(f.userId, "Someone")
                else -> TdApi.Ok()
            }
        }
        val r = admin.requests(5).single()
        assertEquals(TgJoinRequest(9, "Grace Hopper", 500, "I fix compilers", null), r)
        admin.requests(5, after = r)
        assertEquals(9, all<TdApi.GetChatJoinRequests>().last().offsetRequest.userId)
        assertTrue(admin.answerRequest(5, 9, true))
        assertTrue(all<TdApi.ProcessChatJoinRequest>().single().approve)
        assertTrue(admin.answerAll(5, false, "https://t.me/+X"))
        all<TdApi.ProcessChatJoinRequests>().single().let { assertFalse(it.approve); assertEquals("https://t.me/+X", it.inviteLink) }
    }

    @Test
    fun aMemberSeesAndAnswersNoRequests() = runBlocking {
        group(5, TdApi.ChatMemberStatusMember(0))
        assertTrue(admin.requests(5).isEmpty())
        assertFalse(admin.answerRequest(5, 9, true))
        assertFalse(admin.answerAll(5, true))
        assertTrue(all<TdApi.GetChatJoinRequests>().isEmpty() && all<TdApi.ProcessChatJoinRequest>().isEmpty())
    }

    @Test
    fun theListOfLinksShowsTimeLimitAndWhoWaits() = runBlocking {
        group(5, owner())
        answer = { f ->
            when (f) {
                is TdApi.GetMe -> TdApi.User().apply { id = 1 }
                is TdApi.GetChatInviteLinks -> TdApi.ChatInviteLinks(1, arrayOf(TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+A"; expirationDate = 5000; memberLimit = 7; createsJoinRequest = false; pendingJoinRequestCount = 2 }))
                else -> TdApi.Ok()
            }
        }
        val i = info.invites(5).single()
        assertEquals(5000, i.expires)
        assertEquals(7, i.limit)
        assertEquals(2, i.pending)
    }

    // ---- 31

    private fun event(id: Long, user: Long, a: TdApi.ChatEventAction) = TdApi.ChatEvent(id, 100 + id.toInt(), TdApi.MessageSenderUser(user), a)

    @Test
    fun theLogShowsWhoDidWhatAndIsAskedByGroupAndPage() = runBlocking {
        group(5, adminStatus())
        store.onUpdate(TdApi.UpdateUser(userOf(1, "Ada")))
        store.onUpdate(TdApi.UpdateUser(userOf(9, "Grace")))
        answer = { f ->
            if (f is TdApi.GetChatEventLog) TdApi.ChatEvents(
                arrayOf(
                    event(30, 1, TdApi.ChatEventMessageDeleted(textMsg(4, 5, "spam spam", from = 9), false)),
                    event(29, 1, TdApi.ChatEventMemberRestricted(TdApi.MessageSenderUser(9), TdApi.ChatMemberStatusMember(0), TdApi.ChatMemberStatusBanned(7000))),
                    event(28, 1, TdApi.ChatEventSlowModeDelayChanged(0, 30)),
                    event(27, 9, TdApi.ChatEventTitleChanged("Old", "New title")),
                    event(26, 9, TdApi.ChatEventMemberLeft()),
                ),
            ) else TdApi.Ok()
        }
        val l = admin.events(5, TgEventGroup.All, "", 0)
        assertEquals(listOf(TgEventKind.Deleted, TgEventKind.Restricted, TgEventKind.SlowMode, TgEventKind.Title, TgEventKind.Left), l.map { it.kind })
        assertEquals(TgEvent(30, 130, "Ada", TgEventKind.Deleted, "Grace", "spam spam"), l[0])
        assertEquals("Grace", l[1].subject)
        assertEquals("7000", l[1].detail)
        assertEquals(TgRole.Banned.ordinal, l[1].number)
        assertEquals(30, l[2].number)
        assertEquals("New title", l[3].detail)
        assertNull(all<TdApi.GetChatEventLog>().last().filters) // all: no filter
        admin.events(5, TgEventGroup.Messages, " spam ", 26)
        all<TdApi.GetChatEventLog>().last().let {
            assertEquals("spam", it.query); assertEquals(26L, it.fromEventId)
            assertTrue(it.filters.messageEdits && it.filters.messageDeletions && it.filters.messagePins)
            assertFalse(it.filters.memberJoins || it.filters.infoChanges)
        }
        admin.events(5, TgEventGroup.Settings, "", 0)
        assertTrue(all<TdApi.GetChatEventLog>().last().filters.settingChanges)
    }

    @Test
    fun theLogIsForAdministratorsOfASupergroupOnly() = runBlocking {
        group(5, TdApi.ChatMemberStatusMember(0))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(6, "Family", type = TdApi.ChatTypeBasicGroup(6))))
        assertTrue(admin.events(5, TgEventGroup.All, "", 0).isEmpty())
        assertTrue(admin.events(6, TgEventGroup.All, "", 0).isEmpty())
        assertTrue(all<TdApi.GetChatEventLog>().isEmpty())
    }

    @Test
    fun anActionThatIsNotKnownIsShownAsOtherNotDropped() = runBlocking {
        group(5, owner())
        answer = { f -> if (f is TdApi.GetChatEventLog) TdApi.ChatEvents(arrayOf(event(1, 1, TdApi.ChatEventAccentColorChanged(1, 0L, 2, 0L)))) else TdApi.Ok() }
        assertEquals(TgEventKind.Other, admin.events(5, TgEventGroup.All, "", 0).single().kind)
    }

    // ---- 30

    @Test
    fun theStatisticsOfAChannelAndOfAGroup() = runBlocking {
        group(5, owner(), channel = true)
        store.onUpdate(TdApi.UpdateUser(userOf(9, "Grace")))
        fun v(x: Double, g: Double) = TdApi.StatisticalValue(x, 0.0, g)
        answer = { f ->
            if (f is TdApi.GetChatStatistics) {
                if (f.chatId == 5L) TdApi.ChatStatisticsChannel().apply { period = TdApi.DateRange(10, 20); memberCount = v(120.0, 5.0); meanMessageViewCount = v(80.0, -2.0); meanMessageShareCount = v(3.0, 0.0); meanMessageReactionCount = v(9.0, 1.0); enabledNotificationsPercentage = 41.5 }
                else TdApi.ChatStatisticsSupergroup().apply {
                    period = TdApi.DateRange(10, 20); memberCount = v(300.0, 1.0); messageCount = v(900.0, 4.0); viewerCount = v(200.0, 0.0); senderCount = v(50.0, 2.0)
                    topSenders = arrayOf(TdApi.ChatStatisticsMessageSenderInfo(9, 40, 12)); topAdministrators = arrayOf(TdApi.ChatStatisticsAdministratorActionsInfo(9, 3, 2, 1)); topInviters = arrayOf(TdApi.ChatStatisticsInviterInfo(9, 7))
                }
            } else TdApi.Ok()
        }
        val c = admin.statistics(5)!!
        assertTrue(c.channel)
        assertEquals(10, c.from)
        assertEquals(listOf(TgStatKey.Members, TgStatKey.MeanViews, TgStatKey.MeanShares, TgStatKey.MeanReactions, TgStatKey.Notifications), c.numbers.map { it.key })
        assertEquals(41.5, c.numbers.last().value, 0.0)
        assertNull(c.numbers.last().growth)
        assertEquals(-2.0, c.numbers[1].growth!!, 0.0)
        val g = admin.statistics(6)!!
        assertFalse(g.channel)
        assertEquals(listOf(TgStatKey.Members, TgStatKey.Messages, TgStatKey.Viewers, TgStatKey.Senders), g.numbers.map { it.key })
        assertEquals(
            listOf(TgStatTop(TgTopKind.Senders, "Grace", listOf(40, 12)), TgStatTop(TgTopKind.Admins, "Grace", listOf(3, 2, 1)), TgStatTop(TgTopKind.Inviters, "Grace", listOf(7))),
            g.top,
        )
        assertFalse(all<TdApi.GetChatStatistics>().any { it.isDark })
    }

    @Test
    fun aRefusedStatisticIsNullAndTheNoticeSaysWhy() = runBlocking {
        answer = { TdApi.Error(400, "STATS_NOT_ALLOWED") }
        assertNull(admin.statistics(5))
        assertNotNull(store.notice.value)
    }

    // ---- 34

    @Test
    fun aReportGoesStepByStepAsTelegramAsks() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(7, "Spammer")))
        val spam = byteArrayOf(1)
        val other = byteArrayOf(2)
        answer = { f ->
            val r = f as? TdApi.ReportChat
            when {
                r == null -> TdApi.Ok()
                r.optionId.isEmpty() -> TdApi.ReportChatResultOptionRequired("What is wrong?", arrayOf(TdApi.ReportOption(spam, "Spam"), TdApi.ReportOption(other, "Something else")))
                r.optionId.contentEquals(other) && r.text.isEmpty() -> TdApi.ReportChatResultTextRequired(other, false)
                r.optionId.contentEquals(spam) && r.messageIds.isEmpty() -> TdApi.ReportChatResultMessagesRequired()
                else -> TdApi.ReportChatResultOk()
            }
        }
        val first = admin.report(7) as TgReport.Options
        assertEquals("What is wrong?", first.title)
        assertEquals(listOf("Spam", "Something else"), first.options.map { it.text })
        assertTrue(admin.report(7, other) is TgReport.Text)
        assertTrue(admin.report(7, spam) is TgReport.Messages)
        assertEquals(TgReport.Done, admin.report(7, spam, listOf(5, 6)))
        all<TdApi.ReportChat>().last().let { assertEquals(listOf(5L, 6L), it.messageIds.toList()); assertEquals("", it.text) }
        assertEquals(TgReport.Done, admin.report(7, other, text = "  rude words  "))
        assertEquals("rude words", all<TdApi.ReportChat>().last().text)
    }

    @Test
    fun aRefusedReportIsFailedWithANotice() = runBlocking {
        answer = { TdApi.Error(400, "PEER_ID_INVALID") }
        assertEquals(TgReport.Failed, admin.report(7))
        assertNotNull(store.notice.value)
    }

    // ---- 38

    @Test
    fun theChoicesOfWhoToPostAsMarkTheCurrentOneAndBlockPremiumOnes() = runBlocking {
        val c = group(5, owner())
        c.messageSenderId = TdApi.MessageSenderChat(5)
        store.onUpdate(TdApi.UpdateUser(userOf(1, "Ada")))
        answer = { f ->
            when (f) {
                is TdApi.GetChatAvailableMessageSenders -> TdApi.ChatMessageSenders(
                    arrayOf(
                        TdApi.ChatMessageSender(TdApi.MessageSenderUser(1), false), TdApi.ChatMessageSender(TdApi.MessageSenderChat(5), false), TdApi.ChatMessageSender(TdApi.MessageSenderChat(8), true),
                    ),
                )
                is TdApi.GetChat -> chatOf(f.chatId, "My channel", type = TdApi.ChatTypeSupergroup(f.chatId, true))
                else -> TdApi.Ok()
            }
        }
        val l = admin.senders(5)
        assertEquals(listOf("Ada", "G5", "My channel"), l.map { it.name })
        assertEquals(listOf(false, true, false), l.map { it.current })
        assertEquals(listOf(false, false, true), l.map { it.premium })
        assertTrue(admin.setSender(5, l[0]))
        assertTrue(all<TdApi.SetChatMessageSender>().single().messageSenderId is TdApi.MessageSenderUser)
        assertFalse(admin.setSender(5, l[2])) // needs Premium: not asked
        assertEquals(1, all<TdApi.SetChatMessageSender>().size)
    }

    @Test
    fun theConversationSaysWhenThePersonPostsAsAChat() {
        val c = group(5, owner()).apply { messageSenderId = TdApi.MessageSenderUser(1) }
        store.onUpdate(TdApi.UpdateNewChat(c))
        store.open(5, null)
        assertTrue(store.conv.value!!.sendAs)
        assertNull(store.conv.value!!.sendAsChat)
        store.onUpdate(TdApi.UpdateChatMessageSender(5, TdApi.MessageSenderChat(5)))
        assertEquals("G5", store.conv.value!!.sendAsChat)
        store.close()
    }
}
