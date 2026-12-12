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

/** The small tools of the conversation (lot L11): what they ask of Telegram, and the words, quotes and times they read. */
class TgConvToolsTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val tools = TgConvTools(store)

    @After fun end() = scope.cancel()

    private fun user(id: Long, name: String) = TdApi.User().apply { this.id = id; firstName = name; lastName = ""; type = TdApi.UserTypeRegular() }

    @Test
    fun whoReactedAsksForOneEmojiOrAllAndNamesThePeople() = runBlocking {
        answer = { f ->
            when (f) {
                is TdApi.GetMessageAddedReactions -> TdApi.AddedReactions(2, arrayOf(
                    TdApi.AddedReaction(TdApi.ReactionTypeEmoji("👍"), TdApi.MessageSenderUser(7), false, 100),
                    TdApi.AddedReaction(TdApi.ReactionTypeEmoji("❤"), TdApi.MessageSenderUser(8), false, 90),
                ), "")
                is TdApi.GetUser -> user(f.userId, if (f.userId == 7L) "Ann" else "Bob")
                else -> TdApi.Ok()
            }
        }
        val all = tools.reactors(5, 11)
        assertEquals(listOf("Ann", "Bob"), all.map { it.name })
        assertNull((sent.filterIsInstance<TdApi.GetMessageAddedReactions>().single()).reactionType)
        tools.reactors(5, 11, "👍")
        assertEquals("👍", ((sent.filterIsInstance<TdApi.GetMessageAddedReactions>().last()).reactionType as TdApi.ReactionTypeEmoji).emoji)
    }

    @Test
    fun theCommandsGoToTelegramWithTheRightArguments() = runBlocking {
        assertTrue(tools.readAllMentions(5))
        assertTrue(tools.readAllReactions(5))
        assertTrue(tools.deleteAllBy(5, 7))
        assertTrue(tools.deleteByDate(5, 10, 20, true))
        assertFalse("an empty period asks nothing", tools.deleteByDate(5, 20, 20, true))
        assertTrue(tools.setQuickReaction("🔥"))
        assertEquals("🔥", store.defaultReaction)
        assertEquals(7L, ((sent.filterIsInstance<TdApi.DeleteChatMessagesBySender>().single()).senderId as TdApi.MessageSenderUser).userId)
        val d = sent.filterIsInstance<TdApi.DeleteChatMessagesByDate>().single()
        assertEquals(10, d.minDate); assertEquals(20, d.maxDate); assertTrue(d.revoke)
    }

    @Test
    fun aRefusalOfTelegramIsNotASuccess() = runBlocking {
        answer = { TdApi.Error(400, "CHAT_ADMIN_REQUIRED") }
        assertFalse(tools.deleteAllBy(5, 7))
        assertFalse(tools.setQuickReaction("🔥"))
        assertNull(store.defaultReaction)
    }

    @Test
    fun theLinkOfAMomentCarriesTheSeconds() = runBlocking {
        answer = { f -> if (f is TdApi.GetMessageLink) TdApi.MessageLink("https://t.me/c/1/2?t=83", true) else TdApi.Ok() }
        assertEquals("https://t.me/c/1/2?t=83", tools.linkAt(5, 2, 83))
        assertEquals(83, sent.filterIsInstance<TdApi.GetMessageLink>().single().mediaTimestamp)
    }

    @Test
    fun aPhoneNumberFindsItsChatOrNothing() = runBlocking {
        answer = { f -> when (f) { is TdApi.SearchUserByPhoneNumber -> TdApi.Error(404, "none"); else -> TdApi.Ok() } }
        assertNull(tools.chatOfPhone("+39 333 1234567"))
        assertEquals("393331234567", sent.filterIsInstance<TdApi.SearchUserByPhoneNumber>().single().phoneNumber)
    }

    @Test
    fun clocksAreReadAsSeconds() {
        assertEquals(83, parseClock("1:23"))
        assertEquals(3723, parseClock("1:02:03"))
        assertEquals(90, parseClock("90"))
        assertNull(parseClock("1:75"))
        assertNull(parseClock("a:10"))
        assertNull(parseClock(""))
        assertNull(parseClock("1:2:3:4"))
    }

    @Test
    fun theWordsGetTheirNewTargets() {
        val text = "call +39 333 1234567 or 4111111111111111 at 1:23 $" + "TON"
        fun e(type: TdApi.TextEntityType, from: String): TdApi.TextEntity = TdApi.TextEntity(text.indexOf(from), from.length, type)
        val spans = spansOf(TdApi.FormattedText(text, arrayOf(
            e(TdApi.TextEntityTypePhoneNumber(), "+39 333 1234567"), e(TdApi.TextEntityTypeBankCardNumber(), "4111111111111111"),
            e(TdApi.TextEntityTypeMediaTimestamp(83), "1:23"), e(TdApi.TextEntityTypeCashtag(), "$" + "TON"),
        )))
        assertEquals(TgTarget.Phone("+393331234567"), spans[0].target)
        assertEquals(TgTarget.Card("4111111111111111"), spans[1].target)
        assertEquals(TgTarget.Time(83), spans[2].target)
        assertEquals(TgTarget.Hashtag("$" + "TON"), spans[3].target)
    }

    @Test
    fun anExpandableQuoteShowsItsStartAndTheStylesFollowTheText() {
        val long = "word ".repeat(80).trim()
        val text = "before $long after"
        val q = text.indexOf(long)
        val spans = listOf(TgSpan(q, q + long.length, TgStyle.Quote, expandable = true), TgSpan(text.indexOf("after"), text.length, TgStyle.Bold))
        val (shown, moved) = collapseQuotes(text, spans, 160)
        assertTrue(shown.length < text.length)
        assertTrue(shown.contains("…"))
        assertTrue(shown.startsWith("before word") && shown.endsWith("after"))
        val bold = moved.single { it.style == TgStyle.Bold }
        assertEquals("after", shown.substring(bold.start, bold.end))
        val quote = moved.single { it.style == TgStyle.Quote }
        assertTrue(shown.substring(quote.start, quote.end).endsWith("…"))
        // A short quote, or one that is not expandable, is left as it is.
        assertEquals(text, collapseQuotes(text, listOf(TgSpan(q, q + 10, TgStyle.Quote, expandable = true)), 160).first)
        assertEquals(text, collapseQuotes(text, listOf(TgSpan(q, q + long.length, TgStyle.Quote)), 160).first)
    }

    @Test
    fun aForwardWithoutCaptionIsACopy() {
        store.onUpdate(TdApi.UpdateNewChat(TdApi.Chat().apply { id = 5; title = "C"; type = TdApi.ChatTypePrivate(9); positions = emptyArray() }))
        store.open(5)
        store.forward(listOf(1L, 2L), listOf(6L), withoutAuthor = false, removeCaption = true)
        val f = sent.filterIsInstance<TdApi.ForwardMessages>().single()
        assertTrue(f.sendCopy); assertTrue(f.removeCaption)
    }
}
