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

/** Groups, channels, pinned messages, reactions, sponsored messages, topics and the wait Telegram asks for, as the store and [TgInfo] do them with a made-up TDLib. */
class TgGroupsStoreTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private var clock = 1_000_000L
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { clock })
    private val info = TgInfo(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun group(id: Long, status: TdApi.ChatMemberStatus?, channel: Boolean = false, forum: Boolean = false, protectedContent: Boolean = false): TdApi.Chat {
        status?.let { store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { this.id = id; this.status = it; isChannel = channel; isForum = forum })) }
        return chatOf(id, "G$id", type = TdApi.ChatTypeSupergroup(id, channel)).apply { hasProtectedContent = protectedContent }
    }

    private fun open(c: TdApi.Chat, topic: TgTopic? = null, vararg history: TdApi.Message, extra: (TdApi.Function<*>) -> TdApi.Object? = { null }) {
        store.onUpdate(TdApi.UpdateNewChat(c))
        answer = { f -> extra(f) ?: when (f) { is TdApi.GetChatHistory -> messages(*history); else -> TdApi.Ok() } }
        store.open(c.id, topic)
    }

    private fun admin(post: Boolean = true, pin: Boolean = true) = TdApi.ChatMemberStatusAdministrator(true, TdApi.ChatAdministratorRights().apply { canPostMessages = post; canPinMessages = pin; canDeleteMessages = true; canRestrictMembers = true; canInviteUsers = true; canPromoteMembers = true })

    @Test
    fun theConversationKnowsWhatThePersonMayDo() {
        open(group(5, TdApi.ChatMemberStatusMember(0), channel = true, protectedContent = true))
        val c = store.conv.value!!
        assertFalse(c.canWrite)
        assertTrue(c.protectedContent)
        store.close()
        open(group(6, admin(post = true), channel = true))
        assertTrue(store.conv.value!!.canWrite)
        assertTrue(store.conv.value!!.rights.canPin)
        // A status that comes later changes it at once.
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 6; status = TdApi.ChatMemberStatusMember(0); isChannel = true }))
        assertFalse(store.conv.value!!.canWrite)
    }

    @Test
    fun aPostShowsViewsSignatureReactionsAndTheNumberOfComments() {
        val post = textMsg(1, 5, "news").apply {
            authorSignature = "The editor"
            interactionInfo = TdApi.MessageInteractionInfo().apply {
                viewCount = 1200
                replyInfo = TdApi.MessageReplyInfo().apply { replyCount = 7 }
                reactions = TdApi.MessageReactions().apply {
                    reactions = arrayOf(TdApi.MessageReaction().apply { type = TdApi.ReactionTypeEmoji("👍"); totalCount = 3; isChosen = true }, TdApi.MessageReaction().apply { type = TdApi.ReactionTypeCustomEmoji(5); totalCount = 1 })
                }
            }
        }
        open(group(5, TdApi.ChatMemberStatusMember(0), channel = true), null, post)
        val b = store.conv.value!!.bubbles.single()
        assertEquals(1200, b.views)
        assertEquals("The editor", b.signature)
        assertEquals(7, b.replies)
        assertEquals(listOf(TgReaction("👍", 3, true), TgReaction("✦", 1, false, custom = 5)), b.reactions) // a custom emoji shows as a mark until its plain emoji is known
        store.onUpdate(TdApi.UpdateMessageInteractionInfo(5, 1, TdApi.MessageInteractionInfo().apply { viewCount = 1300 }))
        assertEquals(1300, store.conv.value!!.bubbles.single().views)
    }

    @Test
    fun sponsoredMessagesComeWithAChannelAreMarkedViewedOnceAndClickedOnlyWhenAsked() {
        val ad = TdApi.SponsoredMessage().apply {
            messageId = 77; title = "Shop"; buttonText = "Open"; additionalInfo = "Paid by Shop Ltd"; canBeReported = true
            content = TdApi.MessageText(ft("Buy things"), null, null); sponsor = TdApi.AdvertisementSponsor().apply { url = "https://example.org/shop"; info = "Shop Ltd" }
        }
        open(group(5, TdApi.ChatMemberStatusMember(0), channel = true), null, extra = { if (it is TdApi.GetChatSponsoredMessages) TdApi.SponsoredMessages(arrayOf(ad), 0) else null })
        assertEquals(1, all<TdApi.GetChatSponsoredMessages>().size)
        val s = store.conv.value!!.sponsored.single()
        assertEquals(TgSponsored(77, "Shop", "Buy things", "Open", "Shop Ltd", "Paid by Shop Ltd", "https://example.org/shop", true, false), s)
        assertTrue(all<TdApi.ClickChatSponsoredMessage>().isEmpty())
        store.sponsoredShown(77); store.sponsoredShown(77)
        assertEquals(1, all<TdApi.ViewMessages>().count { it.messageIds.contentEquals(longArrayOf(77)) })
        assertTrue(all<TdApi.ClickChatSponsoredMessage>().isEmpty())
        store.sponsoredClicked(77)
        assertEquals(77L, all<TdApi.ClickChatSponsoredMessage>().single().messageId)
        // Nothing filters or hides them: they stay until Telegram takes one away on a report.
        assertEquals(1, store.conv.value!!.sponsored.size)
    }

    @Test
    fun aGroupGetsNoSponsoredMessages() {
        open(group(6, TdApi.ChatMemberStatusMember(0)))
        assertTrue(all<TdApi.GetChatSponsoredMessages>().isEmpty())
    }

    @Test
    fun reportingASponsoredMessageGoesThroughTheOptionsOfTheApiAndRemovesItOnlyWhenTelegramTookTheReport() = runBlocking {
        val ad = TdApi.SponsoredMessage().apply { messageId = 77; content = TdApi.MessageText(ft("x"), null, null); canBeReported = true }
        open(group(5, TdApi.ChatMemberStatusMember(0), channel = true), null, extra = {
            when (it) {
                is TdApi.GetChatSponsoredMessages -> TdApi.SponsoredMessages(arrayOf(ad), 0)
                is TdApi.ReportChatSponsoredMessage -> if (it.optionId.isEmpty()) TdApi.ReportSponsoredResultOptionRequired("Why?", arrayOf(TdApi.ReportOption(byteArrayOf(1), "Spam"))) else TdApi.ReportSponsoredResultOk()
                else -> null
            }
        })
        val first = store.sponsoredReasons(77) as TdApi.ReportSponsoredResultOptionRequired
        assertEquals("Spam", first.options[0].text)
        assertEquals(1, store.conv.value!!.sponsored.size)
        assertTrue(store.sponsoredReport(77, first.options[0].id) is TdApi.ReportSponsoredResultOk)
        assertTrue(store.conv.value!!.sponsored.isEmpty())
    }

    @Test
    fun thePinnedMessageIsShownAndPinningNeedsTheRight() {
        val pinned = textMsg(9, 6, "rules")
        open(group(6, admin()), null, extra = { if (it is TdApi.GetChatPinnedMessage) pinned else null })
        assertEquals("rules", store.conv.value!!.pinned?.text)
        store.pin(4, true)
        assertEquals(4L, all<TdApi.PinChatMessage>().single().messageId)
        store.pin(4, false)
        assertEquals(1, all<TdApi.UnpinChatMessage>().size)
        store.close()
        sent.clear()
        open(group(7, TdApi.ChatMemberStatusMember(0)).apply { permissions.canPinMessages = false })
        store.pin(4, true)
        assertTrue(all<TdApi.PinChatMessage>().isEmpty())
    }

    @Test
    fun pinnedListUsesTheFilterOfPinnedMessages() = runBlocking {
        open(group(6, admin()), null, extra = { if (it is TdApi.SearchChatMessages) TdApi.FoundChatMessages(1, arrayOf(textMsg(9, 6, "rules")), 0) else null })
        assertEquals(listOf("rules"), store.pinnedList().map { it.text })
        assertTrue(all<TdApi.SearchChatMessages>().last().filter is TdApi.SearchMessagesFilterPinned)
    }

    @Test
    fun forwardGoesToEveryChatChosenAndWithoutAuthorAsACopy() {
        open(group(6, TdApi.ChatMemberStatusMember(0)))
        store.forward(listOf(4L, 5L), listOf(10L, 11L), true)
        val f = all<TdApi.ForwardMessages>()
        assertEquals(listOf(10L, 11L), f.map { it.chatId })
        assertTrue(f.all { it.sendCopy && it.fromChatId == 6L && it.messageIds.toList() == listOf(4L, 5L) })
        sent.clear()
        store.forward(4, 12)
        assertFalse(all<TdApi.ForwardMessages>().single().sendCopy)
    }

    @Test
    fun aChatWithProtectedContentForwardsNothing() {
        open(group(6, TdApi.ChatMemberStatusMember(0), protectedContent = true))
        store.forward(listOf(4L), listOf(10L), false)
        assertTrue(all<TdApi.ForwardMessages>().isEmpty())
    }

    @Test
    fun reactionsAreAddedRemovedAndListedWithoutThePremiumOnes() = runBlocking {
        open(group(6, TdApi.ChatMemberStatusMember(0)), null, extra = {
            if (it is TdApi.GetMessageAvailableReactions) TdApi.AvailableReactions(
                arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false), TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("🔥"), true)),
                arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("👍"), false)), arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("❤"), false)), false, false, null,
            ) else null
        })
        assertEquals(listOf("👍", "❤"), store.availableReactions(3))
        store.react(3, "👍", false)
        assertEquals("👍", (all<TdApi.AddMessageReaction>().single().reactionType as TdApi.ReactionTypeEmoji).emoji)
        store.react(3, "👍", true)
        assertEquals(1, all<TdApi.RemoveMessageReaction>().size)
        // A custom emoji reaction is toggled with its own id, not with the plain emoji it stands for.
        store.react(3, "😀", false, custom = 77)
        assertEquals(77L, (all<TdApi.AddMessageReaction>().last().reactionType as TdApi.ReactionTypeCustomEmoji).customEmojiId)
    }

    @Test
    fun aSilentSendSetsTheOptionAndATopicSendsToItsTopic() {
        open(group(6, TdApi.ChatMemberStatusMember(0), forum = true), TgTopic.Forum(12))
        store.send("hi", silent = true)
        val m = all<TdApi.SendMessage>().single()
        assertTrue(m.options.disableNotification)
        assertEquals(12, (m.topicId as TdApi.MessageTopicForum).forumTopicId)
        store.send("loud")
        assertNull(all<TdApi.SendMessage>().last().options)
    }

    @Test
    fun aForumTopicIsReadThroughASearchAndAThreadThroughItsOwnHistory() {
        val inTopic = textMsg(3, 6, "in topic").apply { topicId = TdApi.MessageTopicForum(12) }
        open(group(6, TdApi.ChatMemberStatusMember(0), forum = true), TgTopic.Forum(12), extra = { if (it is TdApi.SearchChatMessages) TdApi.FoundChatMessages(1, arrayOf(inTopic), 0) else null })
        assertTrue((all<TdApi.SearchChatMessages>().first().topicId as TdApi.MessageTopicForum).forumTopicId == 12)
        assertEquals(listOf("in topic"), store.conv.value!!.bubbles.map { it.text })
        // A message of another topic that arrives is not put here.
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(4, 6, "elsewhere").apply { topicId = TdApi.MessageTopicForum(99) }))
        assertEquals(1, store.conv.value!!.bubbles.size)
        store.onUpdate(TdApi.UpdateNewMessage(textMsg(5, 6, "also here").apply { topicId = TdApi.MessageTopicForum(12) }))
        assertEquals(2, store.conv.value!!.bubbles.size)
        store.close()
        open(group(8, TdApi.ChatMemberStatusMember(0)), TgTopic.Thread(40), extra = { if (it is TdApi.GetMessageThreadHistory) messages(textMsg(40, 8, "root"), textMsg(41, 8, "answer")) else null })
        assertEquals(40L, all<TdApi.GetMessageThreadHistory>().first().messageId)
        assertEquals(2, store.conv.value!!.bubbles.size)
    }

    @Test
    fun topicsAndThreadsAreAskedOfTelegram() = runBlocking {
        answer = {
            when (it) {
                is TdApi.GetForumTopics -> TdApi.ForumTopics(1, arrayOf(TdApi.ForumTopic().apply { info = TdApi.ForumTopicInfo().apply { forumTopicId = 12; name = "Rules"; isClosed = true }; unreadCount = 2; lastMessage = textMsg(1, 6, "pinned rules") }), 0, 0, 0)
                is TdApi.GetMessageThread -> TdApi.MessageThreadInfo().apply { chatId = 77; messageThreadId = 500 }
                else -> TdApi.Ok()
            }
        }
        val t = store.topics(6).single()
        assertEquals(TgTopicRow(12, "Rules", 2, true, false, t.preview, t.date, sender = t.sender, lastId = 1), t)
        assertEquals("pinned rules", t.preview?.text)
        assertEquals(77L to TgTopic.Thread(500), store.thread(6, 3))
    }

    @Test
    fun theWaitThatTelegramAsksForIsKeptAndNothingIsSentBeforeItEnds() {
        open(group(6, TdApi.ChatMemberStatusMember(0)), null, extra = { if (it is TdApi.SendMessage) TdApi.Error(429, "Too Many Requests: retry after 30") else null })
        store.send("a")
        assertEquals(TgError.FloodWait(30), store.notice.value)
        assertEquals(30, store.floodLeft())
        store.send("b")
        assertEquals(1, all<TdApi.SendMessage>().size)
        clock += 10_000
        store.send("c")
        assertEquals(1, all<TdApi.SendMessage>().size)
        assertEquals(TgError.FloodWait(20), store.notice.value)
        clock += 21_000
        assertEquals(0, store.floodLeft())
        store.send("d")
        assertEquals(2, all<TdApi.SendMessage>().size)
    }

    @Test
    fun mentionsAreCountedForTheListAndTheConversation() {
        val c = chatOf(2, "Team", type = TdApi.ChatTypeBasicGroup(2))
        store.onUpdate(TdApi.UpdateNewChat(c))
        store.onUpdate(TdApi.UpdateChatUnreadMentionCount(2, 3))
        assertEquals(3, store.main.value.single().mentions)
        store.open(2)
        assertEquals(3, store.conv.value!!.mentions)
    }

    // ---- TgInfo

    @Test
    fun silencingAChatSendsTheSettingsWithTheTimeAndNothingElseChanges() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(2, "Team", type = TdApi.ChatTypeBasicGroup(2))))
        assertTrue(info.mute(2, 3600))
        val s = all<TdApi.SetChatNotificationSettings>().single()
        assertEquals(3600, s.notificationSettings.muteFor)
        assertFalse(s.notificationSettings.useDefaultMuteFor)
    }

    @Test
    fun theInfoOfAPersonIsWhatTelegramGivesIncludingTheStatus() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        answer = {
            when (it) {
                is TdApi.GetUser -> userOf(1, "Ada").apply { status = TdApi.UserStatusRecently(false); usernames = TdApi.Usernames(arrayOf("ada"), emptyArray(), "ada", emptyArray(), "") }
                is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { bio = ft("maths"); groupInCommonCount = 2; blockList = TdApi.BlockListMain() }
                else -> TdApi.Ok()
            }
        }
        val d = info.info(1)!!
        assertEquals(TgPresence.Recently, d.presence)
        assertEquals("maths", d.description)
        assertEquals("ada", d.username)
        assertTrue(d.blocked)
        assertEquals(2, d.inCommon)
        assertTrue(info.block(1, false))
        assertNull(all<TdApi.SetMessageSenderBlockList>().single().blockList)
        assertTrue(info.block(1, true))
        assertTrue(all<TdApi.SetMessageSenderBlockList>().last().blockList is TdApi.BlockListMain)
    }

    @Test
    fun theInfoOfASupergroupHasMembersLinkAndDescription() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))))
        answer = {
            when (it) {
                is TdApi.GetSupergroup -> TdApi.Supergroup().apply { id = 5; memberCount = 40; status = TdApi.ChatMemberStatusMember(0) }
                is TdApi.GetSupergroupFullInfo -> TdApi.SupergroupFullInfo().apply { description = "Sundays"; memberCount = 41; canGetMembers = true; inviteLink = TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+AbCdEfGh12" } }
                else -> TdApi.Ok()
            }
        }
        val d = info.info(5)!!
        assertEquals(41, d.members)
        assertEquals("Sundays", d.description)
        assertEquals("https://t.me/+AbCdEfGh12", d.inviteLink)
        assertTrue(d.canSeeMembers)
        assertEquals(TgChatKind.Group, d.kind)
    }

    @Test
    fun membersComeInPagesWithTheirRolesAndAreSearchedByName() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))))
        fun member(id: Long, s: TdApi.ChatMemberStatus) = TdApi.ChatMember().apply { memberId = TdApi.MessageSenderUser(id); status = s }
        answer = {
            when (it) {
                is TdApi.GetSupergroupMembers -> TdApi.ChatMembers(2, arrayOf(member(1, TdApi.ChatMemberStatusCreator(false, true)), member(2, TdApi.ChatMemberStatusMember(0))))
                is TdApi.GetUser -> userOf(it.userId, if (it.userId == 1L) "Ada" else "Bob")
                else -> TdApi.Ok()
            }
        }
        val page = info.members(5, "", 0)
        assertEquals(listOf("Ada" to TgRole.Owner, "Bob" to TgRole.Member), page.map { it.name to it.role })
        assertTrue(all<TdApi.GetSupergroupMembers>().single().filter is TdApi.SupergroupMembersFilterRecent)
        info.members(5, "bo", 50)
        val q = all<TdApi.GetSupergroupMembers>().last()
        assertEquals(50, q.offset)
        assertEquals("bo", (q.filter as TdApi.SupergroupMembersFilterSearch).query)
    }

    @Test
    fun aMemberIsBannedRestrictedOrPromotedOnlyByWhoMay() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))))
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 5; status = TdApi.ChatMemberStatusMember(0) }))
        assertFalse(info.setMember(5, 2, TgMemberAction.Ban))
        assertTrue(all<TdApi.SetChatMemberStatus>().isEmpty())
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 5; status = admin() }))
        assertTrue(info.setMember(5, 2, TgMemberAction.Ban))
        assertTrue(all<TdApi.SetChatMemberStatus>().last().status is TdApi.ChatMemberStatusBanned)
        info.setMember(5, 2, TgMemberAction.Restrict)
        val r = all<TdApi.SetChatMemberStatus>().last().status as TdApi.ChatMemberStatusRestricted
        assertFalse(r.permissions.canSendBasicMessages)
        info.setMember(5, 2, TgMemberAction.Promote)
        val p = (all<TdApi.SetChatMemberStatus>().last().status as TdApi.ChatMemberStatusAdministrator).rights
        assertTrue(p.canDeleteMessages && p.canPinMessages && !p.canPromoteMembers && !p.canChangeInfo)
        info.setMember(5, 2, TgMemberAction.Unban)
        assertTrue(all<TdApi.SetChatMemberStatus>().last().status is TdApi.ChatMemberStatusLeft)
    }

    @Test
    fun aRefusalOfTelegramBecomesAPlainNoticeWithItsCode() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))))
        answer = { if (it is TdApi.AddChatMembers) TdApi.Error(400, "USER_PRIVACY_RESTRICTED") else TdApi.Ok() }
        assertFalse(info.addMembers(5, listOf(2)))
        assertEquals(TgError.Privacy, store.notice.value)
        assertFalse(info.addMembers(5, emptyList()))
    }

    @Test
    fun aGroupAndAChannelAreMadeAndAPublicNameIsCheckedFirst() = runBlocking {
        answer = {
            when (it) {
                is TdApi.CreateNewBasicGroupChat -> TdApi.CreatedBasicGroupChat(30, null)
                is TdApi.CreateNewSupergroupChat -> chatOf(31, "News", type = TdApi.ChatTypeSupergroup(31, true))
                is TdApi.CheckChatUsername -> if (it.username == "taken") TdApi.CheckChatUsernameResultUsernameOccupied() else TdApi.CheckChatUsernameResultOk()
                else -> TdApi.Ok()
            }
        }
        assertEquals(30L, info.createGroup("  Hikers ", listOf(1, 2)))
        assertEquals("Hikers", all<TdApi.CreateNewBasicGroupChat>().single().title)
        assertNull(info.createGroup("   ", listOf(1)))
        assertTrue(info.nameFree("")); assertTrue(info.nameFree("free_name")); assertFalse(info.nameFree("taken"))
        assertEquals(31L, info.createChannel("News", "daily", "free_name"))
        val c = all<TdApi.CreateNewSupergroupChat>().single()
        assertTrue(c.isChannel && !c.isForum)
        assertEquals("free_name", all<TdApi.SetSupergroupUsername>().single().username)
        sent.clear()
        info.createChannel("Private", "", "")
        assertTrue(all<TdApi.SetSupergroupUsername>().isEmpty())
    }

    @Test
    fun linksOfInvitationAreMadeAndRevokedOnlyByWhoMayInvite() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))))
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 5; status = TdApi.ChatMemberStatusMember(0) }))
        store.chatOf(5)!!.permissions.canInviteUsers = false
        assertNull(info.createInvite(5))
        assertFalse(info.revokeInvite(5, "https://t.me/+x"))
        assertTrue(all<TdApi.CreateChatInviteLink>().isEmpty() && all<TdApi.RevokeChatInviteLink>().isEmpty())
        store.onUpdate(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 5; status = admin() }))
        answer = { if (it is TdApi.CreateChatInviteLink) TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+NewLink123" } else TdApi.Ok() }
        assertEquals("https://t.me/+NewLink123", info.createInvite(5))
        assertTrue(info.revokeInvite(5, "https://t.me/+NewLink123"))
    }

    @Test
    fun aLinkIsCheckedBeforeItIsJoinedAndJoiningNeedsTheCallToJoin() = runBlocking {
        answer = {
            when (it) {
                is TdApi.CheckChatInviteLink -> TdApi.ChatInviteLinkInfo().apply { title = "Secret club"; memberCount = 12 }
                is TdApi.JoinChatByInviteLink -> chatOf(40, "Secret club", type = TdApi.ChatTypeSupergroup(40, false))
                else -> TdApi.Ok()
            }
        }
        assertEquals("Secret club", info.check("https://t.me/+AbCdEfGh12")?.title)
        assertTrue(all<TdApi.JoinChatByInviteLink>().isEmpty())
        assertEquals(40L, info.joinByLink("https://t.me/+AbCdEfGh12"))
        answer = { TdApi.Error(400, "INVITE_HASH_EXPIRED") }
        assertNull(info.check("https://t.me/+AbCdEfGh12"))
        assertEquals(TgError.BadLink, store.notice.value)
    }

    @Test
    fun leavingAGroupLeavesAndLeavingAPrivateChatOnlyTakesItOffTheList() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(5, "Hikers", type = TdApi.ChatTypeSupergroup(5, false))))
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        assertTrue(info.leave(5))
        assertEquals(5L, all<TdApi.LeaveChat>().single().chatId)
        assertTrue(info.leave(1))
        val d = all<TdApi.DeleteChatHistory>().single()
        assertTrue(d.removeFromChatList && !d.revoke)
        assertTrue(info.clear(5, false))
        assertFalse(all<TdApi.DeleteChatHistory>().last().removeFromChatList)
    }

    @Test
    fun whatIsSharedInATopicIsOfThatTopicOnlyAndCanBeSearched() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Forum")))
        answer = {
            if (it is TdApi.SearchChatMessages) TdApi.FoundChatMessages(2, arrayOf(textMsg(3, 1, "mine").apply { topicId = TdApi.MessageTopicForum(5) }, textMsg(4, 1, "other").apply { topicId = TdApi.MessageTopicForum(6) }), 0) else TdApi.Ok()
        }
        assertEquals(listOf(3L), info.shared(1, TgShared.Media, 0, 5, "sea").first.map { it.id })
        val asked = all<TdApi.SearchChatMessages>().single()
        assertEquals(5, (asked.topicId as TdApi.MessageTopicForum).forumTopicId)
        assertEquals("sea", asked.query)
    }

    @Test
    fun sharedThingsUseTheFilterOfTheirKindAndCommonGroupsAreChats() = runBlocking {
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        answer = {
            when (it) {
                is TdApi.SearchChatMessages -> TdApi.FoundChatMessages(1, arrayOf(textMsg(3, 1, "https://example.org")), 2)
                is TdApi.GetGroupsInCommon -> chatsOf(9)
                is TdApi.GetChat -> chatOf(9, "Hikers", type = TdApi.ChatTypeSupergroup(9, false))
                else -> TdApi.Ok()
            }
        }
        val (items, next) = info.shared(1, TgShared.Links, 0)
        assertEquals(1, items.size)
        assertEquals(2L, next)
        assertTrue(all<TdApi.SearchChatMessages>().single().filter is TdApi.SearchMessagesFilterUrl)
        info.shared(1, TgShared.Files, 0); info.shared(1, TgShared.Media, 0)
        assertTrue(all<TdApi.SearchChatMessages>()[1].filter is TdApi.SearchMessagesFilterDocument)
        assertTrue(all<TdApi.SearchChatMessages>()[2].filter is TdApi.SearchMessagesFilterPhotoAndVideo)
        assertEquals(listOf("Hikers"), info.inCommon(1).map { it.title })
        assertNotNull(store.chatOf(9))
    }
}
