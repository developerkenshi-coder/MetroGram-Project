package com.metrowin.metrogram.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The calls of [TgExtra] to a made-up TDLib. */
class TgExtraTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private val store: TgStore = TgStore(scope, { f -> sent += f; answer(f) }, { 1_000_000L })
    private val extra = TgExtra(store)

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> last() = sent.filterIsInstance<T>().last()

    private fun topic(id: Long, order: Long, pinned: Boolean) = TdApi.UpdateSavedMessagesTopic(
        TdApi.SavedMessagesTopic().apply { this.id = id; this.order = order; isPinned = pinned; type = TdApi.SavedMessagesTopicTypeSavedFromChat(id * 10) },
    )

    @Test fun savedTopicsComePinnedFirstThenNewestAndAnOrderOfZeroTakesOneAway() {
        extra.onUpdate(topic(1, 5, false)); extra.onUpdate(topic(2, 9, false)); extra.onUpdate(topic(3, 1, true))
        assertEquals(listOf(3L, 2L, 1L), extra.saved.value.map { it.id })
        assertEquals(20L, extra.saved.value[1].chatId)
        extra.onUpdate(topic(2, 0, false))
        assertEquals(listOf(3L, 1L), extra.saved.value.map { it.id })
    }

    @Test fun aSourceAloneReadsItsHistoryAndWordsOrATagAskForASearch() = runBlocking {
        answer = {
            when (it) {
                is TdApi.GetSavedMessagesTopicHistory -> TdApi.Messages(0, arrayOf(TdApi.Message()))
                is TdApi.SearchSavedMessages -> TdApi.FoundChatMessages(0, emptyArray(), 0)
                else -> TdApi.Ok()
            }
        }
        assertEquals(1, extra.savedSearch(7, null, " ").value!!.size)
        assertEquals(7L, last<TdApi.GetSavedMessagesTopicHistory>().savedMessagesTopicId)
        assertTrue(extra.savedSearch(0, TdApi.ReactionTypeEmoji("x"), " a ").value!!.isEmpty())
        assertEquals("a", last<TdApi.SearchSavedMessages>().query)
        // Words without a tag go through the plain search, which needs no Premium.
        extra.savedSearch(7, null, "b")
        assertEquals("b", last<TdApi.SearchChatMessages>().query)
        assertEquals(7L, (last<TdApi.SearchChatMessages>().topicId as TdApi.MessageTopicSavedMessages).savedMessagesTopicId)
    }

    @Test fun theBarOfAStrangerSaysWhatMayBeDone() = runBlocking {
        store.knowChat(TdApi.Chat().apply { id = 5; type = TdApi.ChatTypePrivate(5); actionBar = TdApi.ChatActionBarReportAddBlock() })
        assertEquals(TgBar(add = true, block = true, report = true, share = false, userId = 5), extra.bar(5))
        assertNull(extra.bar(6))
    }

    @Test fun whatIsNotADateIsNotSuggestedAndATagIsCut() = runBlocking {
        assertEquals(TgError.Other, extra.suggestBirthdate(5, 32, 1, 0))
        assertTrue(sent.none { it is TdApi.SuggestUserBirthdate })
        assertNull(extra.setMemberTag(-100, 5, "  abcdefghijklmnopqrstu "))
        assertEquals("abcdefghijklmnop", last<TdApi.SetChatMemberTag>().tag)
    }

    @Test fun aForgottenPasswordResetSaysWhenItWillHappen() = runBlocking {
        answer = { TdApi.ResetPasswordResultPending(123) }
        assertEquals(123, extra.resetPassword().value)
        answer = { TdApi.ResetPasswordResultDeclined(45) }
        assertEquals(-45, extra.resetPassword().value)
    }

    @Test fun aCustomEmojiIsKeptAsASpanOfItsPlainCharacters() {
        val t = TdApi.FormattedText("a😀", arrayOf(TdApi.TextEntity(1, 2, TdApi.TextEntityTypeCustomEmoji(9))))
        assertEquals(listOf(TgSpan(1, 3, TgStyle.Emoji, TgTarget.Emoji(9))), spansOf(t))
    }

    @Test fun theMainAppOfABotIsAskedByItsAddress() = runBlocking {
        answer = { TdApi.MainWebApp(TdApi.WebAppUrl().apply { url = "https://x.test/a" }, TdApi.WebAppOpenModeFullSize()) }
        assertEquals("https://x.test/a", extra.mainApp(1, 2))
    }

    @Test fun anArticleBecomesBlocksOfWords() {
        val bold = TdApi.RichTexts(arrayOf(TdApi.RichTextPlain("a "), TdApi.RichTextBold(TdApi.RichTextPlain("b"))))
        val blocks = blocksOf(arrayOf(TdApi.PageBlockParagraph(bold), TdApi.PageBlockDivider())) { null }
        assertEquals(listOf(TgBlock(0, "a b", spans = listOf(TgSpan(2, 3, TgStyle.Bold)))), blocks)
    }

    @Test fun aNewPackTakesItsNameFromTelegramAndAnEmptyTitleMakesNone() = runBlocking {
        answer = { if (it is TdApi.GetSuggestedStickerSetName) TdApi.Text("cats") else TdApi.Ok() }
        assertEquals(TgError.Other, extra.createPack("  ", "/p.webp", ""))
        assertNull(extra.createPack("Cats", "/p.webp", ""))
        val made = last<TdApi.CreateNewStickerSet>()
        assertEquals("cats", made.name)
        assertEquals("🙂", made.stickers.single().emojis)
    }
}
