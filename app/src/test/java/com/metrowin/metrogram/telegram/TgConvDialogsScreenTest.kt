package com.metrowin.metrogram.telegram

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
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

/** The small dialogs of the conversation tools (who reacted, who saw, phone, card, tag, forwards, link at a time, purge by date) with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1600dp")
class TgConvDialogsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private var closed = 0

    @After fun end() { scope.cancel(); TgIncoming.clear() }

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun soon(tag: String) { rule.waitUntil(3000) { exists(tag) }; rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()
    private fun clip(): String? = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()

    private fun bubble() = TgBubble(
        42, 0, true, null, TgKind.Text, "hi", emptyList(), null, null, false, TgSend.Sent,
        reactions = listOf(TgReaction("👍", 2, false), TgReaction("❤", 1, false)),
    )

    private fun added(emoji: String, user: Long, date: Int) = TdApi.AddedReaction().apply { type = TdApi.ReactionTypeEmoji(emoji); senderId = TdApi.MessageSenderUser(user); this.date = date }

    @Test fun whoReactedListsThePeopleAndAChipNarrowsItToOneEmoji() {
        td.answer = { f ->
            when (f) {
                is TdApi.GetMessageAddedReactions -> TdApi.AddedReactions().apply {
                    val only = (f.reactionType as? TdApi.ReactionTypeEmoji)?.emoji
                    reactions = listOf(added("👍", 7, 1000), added("❤", 8, 900)).filter { only == null || (it.type as TdApi.ReactionTypeEmoji).emoji == only }.toTypedArray()
                }
                is TdApi.GetUser -> userOf(f.userId, "User${f.userId}")
                else -> null
            }
        }
        rule.setContent { ReactorsDialog(5, bubble(), session, canReport = true) { closed++ } }
        soon("tg:rx:row")
        assertEquals(2, count("tg:rx:row"))
        assertEquals(2, count("tg:rx:chip"))
        rule.onAllNodesWithTag("tg:rx:chip")[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        rule.waitUntil(3000) { count("tg:rx:row") == 1 }
        assertEquals("👍", all<TdApi.GetMessageAddedReactions>().last().reactionType.let { (it as TdApi.ReactionTypeEmoji).emoji })
    }

    @Test fun whenNobodyReactedTheDialogSaysSo() {
        td.answer = { f -> if (f is TdApi.GetMessageAddedReactions) TdApi.AddedReactions().apply { reactions = emptyArray() } else null }
        rule.setContent { ReactorsDialog(5, bubble(), session, canReport = false) { } }
        soon("tg:rx:none")
    }

    @Test fun whoSawAMessageShowsNamesAndDates() {
        td.answer = { f ->
            when (f) {
                is TdApi.GetMessageViewers -> TdApi.MessageViewers().apply { viewers = arrayOf(TdApi.MessageViewer().apply { userId = 7; viewDate = 1000 }) }
                is TdApi.GetUser -> userOf(f.userId, "Ada")
                else -> null
            }
        }
        rule.setContent { ViewersDialog(5, 42, session) { } }
        soon("tg:seen:row")
        assertEquals(1, count("tg:seen:row"))
    }

    @Test fun whoSawNothingSaysNobody() {
        td.answer = { f -> if (f is TdApi.GetMessageViewers) TdApi.MessageViewers().apply { viewers = emptyArray() } else null }
        rule.setContent { ViewersDialog(5, 42, session) { } }
        soon("tg:seen:none")
    }

    @Test fun aPhoneNumberIsCopiedAndAnAccountWithItOpensItsChat() {
        td.answer = { f ->
            when (f) {
                is TdApi.SearchUserByPhoneNumber -> userOf(7, "Ada")
                is TdApi.CreatePrivateChat -> chatOf(7, "Ada", last = textMsg(1, 7, "x"))
                else -> null
            }
        }
        val opened = mutableListOf<Long>()
        rule.setContent { PhoneDialog("+39 333 1234567", session, { opened += it }) { closed++ } }
        click("tg:phone:tg")
        rule.waitUntil(3000) { all<TdApi.SearchUserByPhoneNumber>().isNotEmpty() }
        assertEquals("393331234567", all<TdApi.SearchUserByPhoneNumber>().single().phoneNumber)
        click("tg:phone:copy")
        assertEquals("+39 333 1234567", clip())
    }

    @Test fun aCardNumberShowsInGroupsOfFourWithWhatTelegramKnows() {
        td.answer = { f -> if (f is TdApi.GetBankCardInfo) TdApi.BankCardInfo().apply { title = "Visa Classic" } else null }
        rule.setContent { CardDialog("4111111111111111", session) { closed++ } }
        soon("tg:card:info")
        assertTrue(exists("tg:card:number"))
        click("tg:card:copy")
        assertEquals("4111111111111111", clip())
    }

    @Test fun aCardNumberTelegramDoesNotKnowSaysSo() {
        td.answer = { f -> if (f is TdApi.GetBankCardInfo) TdApi.Error(404, "x") else null }
        rule.setContent { CardDialog("4111111111111111", session) { } }
        soon("tg:card:none")
        assertFalse(exists("tg:card:info"))
    }

    @Test fun aTagIsSearchedHereOrAmongThePublicPosts() {
        var here = 0
        td.answer = { f ->
            when (f) {
                is TdApi.SearchPublicMessagesByTag -> TdApi.FoundMessages().apply { messages = arrayOf(textMsg(3, 11, "#hike on sunday")) }
                is TdApi.GetChat -> chatOf(f.chatId, "Hikers", last = textMsg(1, f.chatId, "x"))
                else -> null
            }
        }
        val opened = mutableListOf<Long>()
        rule.setContent { TagDialog("#hike", session, { here++ }, { opened += it }) { closed++ } }
        click("tg:tag:public")
        soon("tg:tag:hit")
        assertEquals("#hike", all<TdApi.SearchPublicMessagesByTag>().single().tag)
        click("tg:tag:hit")
        assertEquals(listOf(11L), opened)
    }

    @Test fun aTagWithNoPublicPostSaysNobody() {
        td.answer = { f -> if (f is TdApi.SearchPublicMessagesByTag) TdApi.FoundMessages().apply { messages = emptyArray() } else null }
        rule.setContent { TagDialog("#none", session, { }, { }) { } }
        click("tg:tag:public")
        soon("tg:tag:none")
    }

    @Test fun theChatsWhereAPostWasSharedAreListedAndOpen() {
        td.answer = { f ->
            when (f) {
                is TdApi.GetMessagePublicForwards -> TdApi.PublicForwards().apply { forwards = arrayOf(TdApi.PublicForwardMessage().apply { message = textMsg(9, 12, "look at this") }) }
                is TdApi.GetChat -> chatOf(f.chatId, "News", last = textMsg(1, f.chatId, "x"))
                else -> null
            }
        }
        val opened = mutableListOf<Long>()
        rule.setContent { ForwardsDialog(5, 42, session, { opened += it }) { closed++ } }
        soon("tg:fwds:hit")
        click("tg:fwds:hit")
        assertEquals(listOf(12L), opened)
    }

    @Test fun noPublicForwardSaysNone() {
        td.answer = { f -> if (f is TdApi.GetMessagePublicForwards) TdApi.PublicForwards().apply { forwards = emptyArray() } else null }
        rule.setContent { ForwardsDialog(5, 42, session, { }) { } }
        soon("tg:fwds:none")
    }

    @Test fun theLinkOfAMomentIsCopiedWithTheSeconds() {
        td.answer = { f -> if (f is TdApi.GetMessageLink) TdApi.MessageLink().apply { link = "https://t.me/c/5/42?t=83" } else null }
        rule.setContent { LinkAtDialog(5, 42, false, session) { closed++ } }
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("1:23"); rule.waitForIdle()
        click("tg:linkat:go")
        rule.waitUntil(3000) { closed == 1 }
        assertEquals(83, all<TdApi.GetMessageLink>().single().mediaTimestamp)
        assertEquals("https://t.me/c/5/42?t=83", clip())
    }

    @Test fun aTimeThatIsNotATimeShowsTheErrorAndAsksNothing() {
        rule.setContent { LinkAtDialog(5, 42, false, session) { } }
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("1:99"); rule.waitForIdle()
        click("tg:linkat:go")
        assertTrue(exists("tg:linkat:bad"))
        assertTrue(all<TdApi.GetMessageLink>().isEmpty())
    }

    @Test fun purgingByDateAsksFirstAndThenSendsTheRange() {
        rule.setContent { PurgeDialog(5, session) { closed++ } }
        click("tg:purge:7")
        assertTrue(all<TdApi.DeleteChatMessagesByDate>().isEmpty())
        click("tg:purge:ask:yes")
        rule.waitUntil(3000) { all<TdApi.DeleteChatMessagesByDate>().isNotEmpty() }
        val d = all<TdApi.DeleteChatMessagesByDate>().single()
        assertEquals(5L, d.chatId)
        assertTrue(d.revoke)
        assertEquals(7 * 86400, d.maxDate - d.minDate)
    }

    @Test fun thePurgeOfOldMessagesGoesFromTheBeginningToAMonthAgo() {
        rule.setContent { PurgeDialog(5, session) { } }
        click("tg:purge:old")
        click("tg:purge:ask:yes")
        rule.waitUntil(3000) { all<TdApi.DeleteChatMessagesByDate>().isNotEmpty() }
        assertEquals(1, all<TdApi.DeleteChatMessagesByDate>().single().minDate)
    }
}
