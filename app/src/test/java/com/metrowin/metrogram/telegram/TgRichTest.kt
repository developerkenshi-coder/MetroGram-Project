package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.lock.FakeCrypt
import java.io.File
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The rich contents without a screen: pure rules (pages, polls, bot buttons, the guard of the mini app, the sealed file) and the calls to TDLib that the store makes, with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgRichTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val sent = mutableListOf<TdApi.Function<*>>()
    private var answer: (TdApi.Function<*>) -> TdApi.Object? = { null }
    private var clock = 1_000_000_000L
    private val store = TgStore(scope, { f -> sent += f; answer(f) ?: TdApi.Ok() }, { clock })
    private val content = TgContent(store, store.rich) { clock }

    @After fun end() = scope.cancel()

    private inline fun <reified T : TdApi.Function<*>> all() = sent.filterIsInstance<T>()
    private fun open(chat: TdApi.Chat = chatOf(1, "Ada")) {
        store.onUpdate(TdApi.UpdateNewChat(chat))
        val before = answer
        answer = { if (it is TdApi.GetChatHistory) messages() else before(it) }
        store.open(chat.id)
    }

    private fun file() = File.createTempFile("rich", ".dat").also { it.delete() }
    private fun sticker(id: Int, emoji: String = "😀") = TdApi.Sticker(1, 7, 512, 512, emoji, TdApi.StickerFormatWebp(), null, null, tdFile(id))
    private fun ib(text: String, type: TdApi.InlineKeyboardButtonType) = TdApi.InlineKeyboardButton(text, 0, null, type)
    private fun kb(text: String, type: TdApi.KeyboardButtonType = TdApi.KeyboardButtonTypeText()) = TdApi.KeyboardButton(text, 0, null, type)
    private fun animation(id: Int) = TdApi.Animation(3, 320, 240, "a.mp4", "video/mp4", false, null, null, tdFile(id))

    // ---- lot L23: polls with a timer, lists of tasks, voice into words, dice, games

    @Test
    fun aPollKeepsItsTimerAndRevotingAndShuffleAndAQuizCannotBeRevoted() {
        val reg = TgPolls.input(TgPolls.check(TgPollDraft("Q", listOf("a", "b"), timer = 60, revoting = true, shuffle = true)).first!!)
        assertEquals(60, reg.openPeriod)
        assertTrue(reg.allowsRevoting && reg.shuffleOptions)
        assertEquals("a timer out of the range Telegram takes is dropped", 0, TgPolls.check(TgPollDraft("Q", listOf("a", "b"), timer = 2)).first!!.timer)
        val quiz = TgPolls.input(TgPolls.check(TgPollDraft("Q", listOf("a", "b"), quiz = true, correct = 0, revoting = true)).first!!)
        assertFalse(quiz.allowsRevoting)
    }

    @Test
    fun aPollOfTheServerShowsRevotingAddingAndTheClosingTime() {
        val c = pollContent("Mon", "Tue", voted = 0)
        c.poll.allowsRevoting = true; c.poll.closeDate = 1_700_000_500; c.canAddOption = true
        val m = mediaOf(c) { f -> f?.let { TgFile(it.id, it.size, it.local?.path, false, false, 0, false, 0) } } as TgMedia.Poll
        assertTrue(m.revoting && m.canAdd)
        assertEquals(1_700_000_500, m.closeDate)
    }

    @Test
    fun anOptionIsAddedToAPollOfTheOpenChat() {
        open()
        store.addPollOption(9, "  Wed  ")
        assertEquals("Wed", all<TdApi.AddPollOption>().single().option.text.text)
        store.addPollOption(9, "  ")
        assertEquals(1, all<TdApi.AddPollOption>().size)
    }

    @Test
    fun aListOfTasksNeedsATitleAndATaskAndKeepsTheOrderOfTheTasks() {
        assertNull(TgChecklists.check(TgChecklistDraft("", listOf("a"))))
        assertNull(TgChecklists.check(TgChecklistDraft("T", listOf(" ", ""))))
        val d = TgChecklists.check(TgChecklistDraft(" T ", listOf("a", "", " b "), othersAdd = true))!!
        val i = TgChecklists.input(d).checklist
        assertEquals("T", i.title.text)
        assertEquals(listOf("a", "b"), i.tasks.map { it.text.text })
        assertEquals(listOf(1, 2), i.tasks.map { it.id })
        assertTrue(i.othersCanAddTasks && i.othersCanMarkTasksAsDone)
    }

    @Test
    fun aListOfTasksIsSentTickedAndAddedTo() = runBlocking {
        open()
        assertFalse(content.sendChecklist(TgChecklistDraft("", listOf("a"))))
        assertTrue(content.sendChecklist(TgChecklistDraft("T", listOf("a"))))
        assertTrue(all<TdApi.SendMessage>().single().inputMessageContent is TdApi.InputMessageChecklist)
        content.tick(5, 2, true)
        val on = all<TdApi.MarkChecklistTasksAsDone>().last()
        assertEquals(listOf(2), on.markedAsDoneTaskIds.toList()); assertTrue(on.markedAsNotDoneTaskIds.isEmpty())
        content.tick(5, 2, false)
        assertEquals(listOf(2), all<TdApi.MarkChecklistTasksAsDone>().last().markedAsNotDoneTaskIds.toList())
        content.addTask(5, "  more  ")
        assertEquals("more", all<TdApi.AddChecklistTasks>().single().tasks.single().text.text)
        content.addTask(5, "  ")
        assertEquals(1, all<TdApi.AddChecklistTasks>().size)
    }

    @Test
    fun aListOfTasksReadsAsTasksWithTheirState() {
        val list = TdApi.Checklist(TdApi.FormattedText("To do", emptyArray()), arrayOf(TdApi.ChecklistTask(1, TdApi.FormattedText("milk", emptyArray()), null, 0), TdApi.ChecklistTask(2, TdApi.FormattedText("eggs", emptyArray()), null, 5)), false, true, true, true)
        val m = mediaOf(TdApi.MessageChecklist().apply { this.list = list }) { null } as TgMedia.Checklist
        assertEquals("To do", m.title)
        assertEquals(listOf(false, true), m.tasks.map { it.done })
        assertTrue(m.canMark && m.canAdd)
    }

    @Test
    fun theWordsOfAVoiceMessageAreAskedForAndRated() = runBlocking {
        open()
        content.recognize(1, 7)
        assertEquals(7L, all<TdApi.RecognizeSpeech>().single().messageId)
        content.rateSpeech(1, 7, false)
        assertFalse(all<TdApi.RateSpeechRecognition>().single().isGood)
    }

    @Test
    fun aSecretChatNeverSendsAVoiceMessageToBeRead() = runBlocking {
        val secret = chatOf(9, "Eve").also { it.type = TdApi.ChatTypeSecret(3, 7) }
        open(secret)
        content.recognize(9, 7)
        assertTrue(all<TdApi.RecognizeSpeech>().isEmpty())
    }

    @Test
    fun aVoiceMessageShowsWhatTelegramHeardAndWhenItIsStillAtIt() {
        fun voice(r: TdApi.SpeechRecognitionResult?) = TdApi.MessageVoiceNote(TdApi.VoiceNote(7, ByteArray(0), "audio/ogg", r, tdFile(3)), TdApi.FormattedText("", emptyArray()), false)
        val f: (TdApi.File?) -> TgFile? = { x -> x?.let { TgFile(it.id, it.size, it.local?.path, false, false, 0, false, 0) } }
        assertEquals("hello", (mediaOf(voice(TdApi.SpeechRecognitionResultText("hello")), f) as TgMedia.Voice).words)
        val part = mediaOf(voice(TdApi.SpeechRecognitionResultPending("hel")), f) as TgMedia.Voice
        assertTrue(part.pending); assertEquals("hel", part.words)
        assertTrue((mediaOf(voice(TdApi.SpeechRecognitionResultError(TdApi.Error(500, "x"))), f) as TgMedia.Voice).failed)
        assertEquals("", (mediaOf(voice(null), f) as TgMedia.Voice).words)
    }

    @Test
    fun aDieIsThrownIntoTheOpenChat() {
        open()
        content.throwDie("🎯")
        assertEquals("🎯", (all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessageDice).emoji)
    }

    @Test
    fun aGameOpensOnlyAnAddressOfHttpsAndListsItsBestScores() = runBlocking {
        open()
        answer = { f -> when (f) {
            is TdApi.GetCallbackQueryAnswer -> TdApi.CallbackQueryAnswer("", false, "https://game.example/x")
            is TdApi.GetGameHighScores -> TdApi.GameHighScores(arrayOf(TdApi.GameHighScore(1, 8, 120), TdApi.GameHighScore(2, 9, 90)))
            else -> null
        } }
        assertEquals("https://game.example/x", content.gameUrl(5, "snake"))
        assertEquals("snake", ((all<TdApi.GetCallbackQueryAnswer>().single().payload) as TdApi.CallbackQueryPayloadGame).gameShortName)
        assertEquals(2, content.gameScores(5).size)
        answer = { f -> if (f is TdApi.GetCallbackQueryAnswer) TdApi.CallbackQueryAnswer("", false, "http://insecure/x") else null }
        assertNull(content.gameUrl(5, "snake"))
    }

    @Test
    fun aGameInTheChatReadsAsAGameCard() {
        val g = TdApi.Game(1, "snake", "Snake", TdApi.FormattedText("", emptyArray()), "Eat the apples", null, null)
        val m = mediaOf(TdApi.MessageGame(g)) { null } as TgMedia.Game
        assertEquals("Snake", m.title); assertEquals("snake", m.short)
    }

    @Test
    fun aDateInTheWordsIsATapThatKnowsItsTime() {
        val t = TdApi.FormattedText("see you tomorrow 9:00", arrayOf(TdApi.TextEntity(8, 13, TdApi.TextEntityTypeDateTime(1_800_000_000, null))))
        assertEquals(TgTarget.When(1_800_000_000), spansOf(t).single().target)
    }

    // ---- idea 79: reading mode

    @Test
    fun aTextIsLongFromFiveHundredLetters() {
        assertFalse(TgReading.isLong("a".repeat(499)))
        assertTrue(TgReading.isLong("a".repeat(500)))
    }

    @Test
    fun pagesLoseNoLetterAndCutAtTheEndOfAParagraphFirst() {
        val para = "word ".repeat(40).trim()
        val text = listOf(para, para, para, para).joinToString("\n\n")
        val pages = TgReading.pages(text, 450)
        assertTrue(pages.size > 1)
        assertTrue(pages.all { it.length <= 450 })
        assertEquals(text.filterNot { it.isWhitespace() }, pages.joinToString("").filterNot { it.isWhitespace() })
        assertTrue("the cut is at a paragraph", pages.first().endsWith("word") && !pages.first().contains("\n\n\n"))
        assertEquals(listOf("short"), TgReading.pages("  short  ", 450))
        assertTrue(TgReading.pages("   ", 450).isEmpty())
    }

    @Test
    fun aWordLongerThanThePageIsCutAndNothingIsLost() {
        val pages = TgReading.pages("x".repeat(1000), 300)
        assertEquals(1000, pages.joinToString("").length)
        assertTrue(pages.all { it.length <= 300 })
    }

    @Test
    fun biggerLettersAndANarrowerColumnPutFewerLettersOnAPage() {
        assertTrue(TgReading.perPage(3, 1) < TgReading.perPage(0, 1))
        assertTrue(TgReading.perPage(1, 0) < TgReading.perPage(1, 2))
    }

    // ---- ideas 9: polls

    @Test
    fun aPollWithoutAQuestionOrWithOneOptionIsRefused() {
        assertEquals(TgPollProblem.Question, TgPolls.check(TgPollDraft("  ", listOf("a", "b"))).second)
        assertEquals(TgPollProblem.Options, TgPolls.check(TgPollDraft("Q", listOf("a", "  "))).second)
        assertEquals(TgPollProblem.Correct, TgPolls.check(TgPollDraft("Q", listOf("a", "b"), quiz = true)).second)
    }

    @Test
    fun blankOptionsGoAwayAndTheRightAnswerKeepsItsPlace() {
        val (d, p) = TgPolls.check(TgPollDraft(" Q ", listOf("a", "", "b", " c "), quiz = true, multiple = true, correct = 2, explanation = " why "))
        assertNull(p)
        d!!
        assertEquals(listOf("a", "b", "c"), d.options)
        assertEquals(1, d.correct)
        assertFalse("a quiz has one answer", d.multiple)
        assertEquals("why", d.explanation)
    }

    @Test
    fun aQuizWhoseRightAnswerWasBlankIsRefused() {
        assertEquals(TgPollProblem.Correct, TgPolls.check(TgPollDraft("Q", listOf("a", "", "b"), quiz = true, correct = 1)).second)
    }

    @Test
    fun theLimitsOfTelegramAreKept() {
        val d = TgPolls.check(TgPollDraft("q".repeat(400), (1..15).map { "o".repeat(150) + it })).first!!
        assertEquals(TgPolls.MAX_QUESTION, d.question.length)
        assertEquals(TgPolls.MAX_OPTIONS, d.options.size)
        assertTrue(d.options.all { it.length == TgPolls.MAX_OPTION })
    }

    @Test
    fun aRegularPollGoesWithItsFlagsAndAQuizWithItsAnswer() {
        val reg = TgPolls.input(TgPolls.check(TgPollDraft("Q", listOf("a", "b"), anonymous = false, multiple = true)).first!!)
        assertFalse(reg.isAnonymous)
        assertTrue(reg.allowsMultipleAnswers)
        assertTrue(reg.type is TdApi.InputPollTypeRegular)
        val quiz = TgPolls.input(TgPolls.check(TgPollDraft("Q", listOf("a", "b"), quiz = true, correct = 1, explanation = "because")).first!!)
        val t = quiz.type as TdApi.InputPollTypeQuiz
        assertEquals(listOf(1), t.correctOptionIds.toList())
        assertEquals("because", t.explanation.text)
        assertFalse(quiz.allowsMultipleAnswers)
    }

    @Test
    fun aGoodPollIsSentToTheOpenChatAndABadOneIsNot() {
        open()
        assertEquals(TgPollProblem.Options, content.sendPoll(TgPollDraft("Q", listOf("only"))))
        assertTrue(all<TdApi.SendMessage>().isEmpty())
        assertNull(content.sendPoll(TgPollDraft("Q", listOf("a", "b"))))
        assertTrue(all<TdApi.SendMessage>().single().inputMessageContent is TdApi.InputMessagePoll)
    }

    @Test
    fun aPollIsStoppedInTheOpenChatAndARefusalIsToldAsANotice() = runBlocking {
        open()
        assertTrue(content.stopPoll(5))
        assertEquals(5L, all<TdApi.StopPoll>().single().messageId)
        answer = { if (it is TdApi.StopPoll) TdApi.Error(400, "Poll is closed") else null }
        assertFalse(content.stopPoll(5))
        assertNotNull(store.notice.value)
    }

    @Test
    fun theVotersAreNamedFromTheUsersAndTheChatsThatVoted() = runBlocking {
        open()
        answer = {
            when (it) {
                is TdApi.GetPollVoters -> TdApi.PollVoters(2, arrayOf(TdApi.PollVoter(TdApi.MessageSenderUser(8), 0), TdApi.PollVoter(TdApi.MessageSenderUser(9), 0)))
                is TdApi.GetUser -> userOf(it.userId, "User${it.userId}")
                else -> null
            }
        }
        assertEquals(listOf("User8", "User9"), content.voters(5, 1))
        assertEquals(1, all<TdApi.GetPollVoters>().single().optionId)
    }

    // ---- idea 8: translation

    @Test
    fun aTranslationIsAskedOfTelegramInTheChosenLanguageAndKept() = runBlocking {
        open()
        store.rich.setTranslateTo("it")
        answer = { if (it is TdApi.TranslateMessageText) ft("ciao") else null }
        assertEquals("ciao", content.translate(1, 5))
        assertEquals("ciao", content.translate(1, 5))
        val ask = all<TdApi.TranslateMessageText>().single()
        assertEquals("it", ask.toLanguageCode)
        assertEquals(5L, ask.messageId)
    }

    @Test
    fun aSecretChatIsNeverSentToTheServersToBeTranslated() = runBlocking {
        val secret = chatOf(1, "Ada").apply { type = TdApi.ChatTypeSecret(4, 1) }
        open(secret)
        assertNull(content.translate(1, 5))
        assertTrue(all<TdApi.TranslateMessageText>().isEmpty())
    }

    @Test
    fun aTranslationTelegramRefusesIsNullAndATheNextTryAsksAgain() = runBlocking {
        open()
        answer = { if (it is TdApi.TranslateMessageText) TdApi.Error(400, "Same language") else null }
        assertNull(content.translate(1, 5))
        answer = { if (it is TdApi.TranslateMessageText) ft("hello") else null }
        assertEquals("hello", content.translate(1, 5))
        assertEquals(2, all<TdApi.TranslateMessageText>().size)
    }

    @Test
    fun theLanguageCyclesThroughTheListAndBackToThePhone() {
        assertEquals("en", TgLanguages.next(""))
        assertEquals("it", TgLanguages.next("en"))
        assertEquals("", TgLanguages.next(TgLanguages.CODES.last()))
        assertEquals("Italiano", TgLanguages.name("it"))
    }

    @Test
    fun withoutAChoiceTheLanguageIsTheOneOfThePhone() {
        assertEquals(java.util.Locale.getDefault().language, content.language())
        store.rich.setTranslateTo("de")
        assertEquals("de", content.language())
    }

    // ---- idea 10: stickers

    @Test
    fun theInstalledSetsAndTheirStickersAreRead() = runBlocking {
        answer = {
            when (it) {
                is TdApi.GetInstalledStickerSets -> TdApi.StickerSets(1, arrayOf(TdApi.StickerSetInfo().apply { id = 7; title = "Cats"; size = 2; isInstalled = true; covers = arrayOf(sticker(30)) }))
                is TdApi.GetStickerSet -> TdApi.StickerSet().apply { id = 7; stickers = arrayOf(sticker(30), sticker(31, "🐱")) }
                else -> null
            }
        }
        val s = content.installedSets().single()
        assertEquals("Cats", s.title)
        assertTrue(s.installed)
        assertEquals(30, s.cover!!.id)
        assertEquals(listOf(30, 31), content.setStickers(7).map { it.id })
    }

    @Test
    fun recentAndFavoriteStickersComeFromTelegram() = runBlocking {
        answer = {
            when (it) {
                is TdApi.GetRecentStickers -> TdApi.Stickers(listOf(sticker(40)).toTypedArray())
                is TdApi.GetFavoriteStickers -> TdApi.Stickers(listOf(sticker(41), sticker(42)).toTypedArray())
                else -> null
            }
        }
        assertEquals(listOf(40), content.recentStickers().map { it.id })
        assertEquals(listOf(41, 42), content.favoriteStickers().map { it.id })
    }

    @Test
    fun aSearchByEmojiAsksForTheEmojiAndByWordForTheWord() = runBlocking {
        answer = { if (it is TdApi.SearchStickers) TdApi.Stickers(arrayOf(sticker(50))) else null }
        assertEquals(1, content.searchStickers("😀").size)
        assertEquals(1, content.searchStickers("cat").size)
        val (byEmoji, byWord) = all<TdApi.SearchStickers>()
        assertEquals("😀", byEmoji.emojis)
        assertEquals("", byEmoji.query)
        assertEquals("", byWord.emojis)
        assertEquals("cat", byWord.query)
    }

    @Test
    fun theSearchOfSetsJoinsTheOwnAndThePublicOnesOnce() = runBlocking {
        val info = TdApi.StickerSetInfo().apply { id = 7; title = "Cats"; size = 2 }
        answer = {
            when (it) {
                is TdApi.SearchInstalledStickerSets -> TdApi.StickerSets(1, arrayOf(info))
                is TdApi.SearchStickerSets -> TdApi.StickerSets(2, arrayOf(info, TdApi.StickerSetInfo().apply { id = 8; title = "Dogs" }))
                else -> null
            }
        }
        assertEquals(listOf(7L, 8L), content.searchSets("c").map { it.id })
    }

    @Test
    fun aStickerIsMadeFavoriteInstalledAndTheRecentOnesAreCleared() = runBlocking {
        val s = TgSticker(30, 7, "😀", store.fileOfTd(tdFile(30))!!, null, false, 512, 512)
        assertTrue(content.favorite(s, true))
        assertTrue(content.favorite(s, false))
        assertTrue(content.install(7, false))
        assertTrue(content.clearRecentStickers())
        assertEquals(1, all<TdApi.AddFavoriteSticker>().size)
        assertEquals(1, all<TdApi.RemoveFavoriteSticker>().size)
        assertFalse(all<TdApi.ChangeStickerSet>().single().isInstalled)
        assertEquals(1, all<TdApi.ClearRecentStickers>().size)
    }

    @Test
    fun aStickerIsSentAsAnAnswerWhenAskedTo() {
        open()
        content.sendSticker(TgSticker(30, 7, "😀", store.fileOfTd(tdFile(30))!!, null, false, 512, 512), replyTo = 4)
        val m = all<TdApi.SendMessage>().single()
        assertTrue(m.inputMessageContent is TdApi.InputMessageSticker)
        assertNotNull(m.replyTo)
    }

    // ---- idea 11: GIFs

    @Test
    fun savedGifsAreReadSavedAndRemoved() = runBlocking {
        answer = { if (it is TdApi.GetSavedAnimations) TdApi.Animations(arrayOf(animation(60), animation(61))) else null }
        assertEquals(listOf(60, 61), content.savedGifs().map { it.fileId })
        assertTrue(content.saveGif(62))
        assertTrue(content.removeGif(60))
        assertEquals(1, all<TdApi.AddSavedAnimation>().size)
        assertEquals(1, all<TdApi.RemoveSavedAnimation>().size)
    }

    @Test
    fun theSearchOfGifsGoesThroughTheBotThatTelegramNamesAndNoOtherService() = runBlocking {
        open()
        answer = {
            when (it) {
                is TdApi.GetOption -> TdApi.OptionValueString("gif")
                is TdApi.SearchPublicChat -> chatOf(77, "gif").apply { type = TdApi.ChatTypePrivate(77) }
                is TdApi.GetInlineQueryResults -> TdApi.InlineQueryResults(55, null, arrayOf(TdApi.InlineQueryResultAnimation().apply { id = "r1"; animation = animation(70) }), "")
                else -> null
            }
        }
        val g = content.searchGifs("cat").single()
        assertEquals(55L, g.queryId)
        assertEquals("animation_search_bot_username", all<TdApi.GetOption>().single().name)
        assertEquals("gif", all<TdApi.SearchPublicChat>().single().username)
        content.sendGif(g)
        val s = all<TdApi.SendInlineQueryResultMessage>().single()
        assertEquals(55L, s.queryId)
        assertEquals("r1", s.resultId)
    }

    @Test
    fun withoutASearchBotThereAreNoGifsAndASavedGifGoesAsItIs() = runBlocking {
        open()
        answer = { if (it is TdApi.GetOption) TdApi.OptionValueEmpty() else null }
        assertTrue(content.searchGifs("cat").isEmpty())
        content.sendGif(TgGif(60, store.fileOfTd(tdFile(60))!!, null, 320, 240, 3))
        assertTrue(all<TdApi.SendMessage>().single().inputMessageContent is TdApi.InputMessageAnimation)
    }

    // ---- idea 12: emoji

    @Test
    fun theEmojiSearchPutsWhatTelegramKnowsFirstThenTheTableOfTheApp() = runBlocking {
        answer = { if (it is TdApi.SearchEmojis) TdApi.EmojiKeywords(arrayOf(TdApi.EmojiKeyword("🐈", "cat"))) else null }
        val r = content.searchEmoji("cat")
        assertEquals("🐈", r.first())
        assertEquals(r.distinct(), r)
        assertTrue(content.searchEmoji("   ").isEmpty())
    }

    @Test
    fun theEmojiUsedLastComeFirstOnceEachAndNotMoreThanThirtyTwo() {
        val r = TgRich()
        r.usedEmoji("😀"); r.usedEmoji("😂"); r.usedEmoji("😀")
        assertEquals(listOf("😀", "😂"), r.data.value.recentEmoji)
        (1..40).forEach { r.usedEmoji("e$it") }
        assertEquals(TgRich.MAX_RECENT, r.data.value.recentEmoji.size)
        assertEquals("e40", r.data.value.recentEmoji.first())
    }

    @Test
    fun theEmojiTableHasGroupsAndFindsByName() {
        assertTrue(TgEmojiSet.groups.size >= 8)
        assertTrue(TgEmojiSet.groups.all { it.second.size >= 20 })
        assertTrue(TgContentText.isEmoji("😀"))
        assertFalse(TgContentText.isEmoji("hello"))
        assertFalse(TgContentText.isEmoji(""))
    }

    // ---- idea 17: bots

    @Test
    fun anInlineKeyboardGivesCallbackUrlAndMiniAppButtons() {
        val kb = TdApi.ReplyMarkupInlineKeyboard(arrayOf(
            arrayOf(
                ib("Yes", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(1, 0xab.toByte()))),
                ib("Site", TdApi.InlineKeyboardButtonTypeUrl("https://example.org")),
            ),
            arrayOf(ib("App", TdApi.InlineKeyboardButtonTypeWebApp("https://app.example.org"))),
        ), false)
        val m = markupOf(kb)!!
        assertTrue(m.inline)
        assertEquals(listOf(2, 1), m.rows.map { it.size })
        assertEquals(TgButton("Yes", TgBtnKind.Callback, "01ab"), m.rows[0][0])
        assertEquals(TgBtnKind.Url, m.rows[0][1].kind)
        assertEquals(TgBtnKind.WebApp, m.rows[1][0].kind)
        assertEquals(listOf<Byte>(1, 0xab.toByte()), unhex("01ab").toList())
    }

    @Test
    fun aKeyboardOfTheBotKeepsItsTextButtonsAndHidesWhenTheBotRemovesIt() {
        val kb = TdApi.ReplyMarkupShowKeyboard(arrayOf(arrayOf(kb("A"), kb("Phone", TdApi.KeyboardButtonTypeRequestPhoneNumber()))), false, false, true, false, false, "Pick")
        val m = markupOf(kb)!!
        assertFalse(m.inline)
        assertTrue(m.oneTime)
        assertEquals("Pick", m.placeholder)
        assertEquals(listOf(TgBtnKind.Text, TgBtnKind.Other), m.rows.single().map { it.kind })
        assertNull(markupOf(TdApi.ReplyMarkupRemoveKeyboard(false)))
        assertNull(markupOf(null))
        assertNull(markupOf(TdApi.ReplyMarkupInlineKeyboard(emptyArray(), false)))
    }

    @Test
    fun aBubbleCarriesTheInlineButtonsOfItsMessage() {
        val m = textMsg(5, 1, "choose").apply {
            replyMarkup = TdApi.ReplyMarkupInlineKeyboard(arrayOf(arrayOf(ib("Go", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(9))))), false)
        }
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        assertEquals("Go", store.bubbleOf(m).markup!!.rows.single().single().text)
    }

    @Test
    fun theKeyboardOfABotShowsInItsChatAndGoesWhenTheBotTakesItAway() {
        val bot = chatOf(1, "Bot")
        val kbMsg = textMsg(5, 1, "menu").apply {
            replyMarkup = TdApi.ReplyMarkupShowKeyboard(arrayOf(arrayOf(kb("One"))), false, false, false, false, false, "")
        }
        bot.replyMarkupMessageId = 5
        store.onUpdate(TdApi.UpdateNewChat(bot))
        answer = { if (it is TdApi.GetChatHistory) messages(kbMsg) else null }
        store.open(1)
        assertEquals("One", store.conv.value!!.keyboard!!.rows.single().single().text)
        store.onUpdate(TdApi.UpdateChatReplyMarkup(1, null))
        assertNull(store.conv.value!!.keyboard)
    }

    @Test
    fun theAnswerOfABotToAButtonIsReadFromTelegramWithTheDataOfTheButton() = runBlocking {
        open()
        answer = { if (it is TdApi.GetCallbackQueryAnswer) TdApi.CallbackQueryAnswer("Done", true, "") else null }
        val a = content.callback(5, "01ab")!!
        assertEquals("Done", a.text)
        assertTrue(a.alert)
        val ask = all<TdApi.GetCallbackQueryAnswer>().single()
        assertEquals(5L, ask.messageId)
        assertEquals(listOf<Byte>(1, 0xab.toByte()), (ask.payload as TdApi.CallbackQueryPayloadData).data.toList())
    }

    @Test
    fun anInlineQueryNeedsABotNameAndASpace() {
        assertEquals("gifbot" to "cats", TgInline.parse("@gifbot cats"))
        assertEquals("GifBot" to "two words", TgInline.parse("@GifBot two words"))
        assertEquals("gifbot" to "", TgInline.parse("@gifbot "))
        assertNull(TgInline.parse("@gifbot"))
        assertNull(TgInline.parse("@ada hello"))
        assertNull(TgInline.parse("hi @gifbot cats"))
    }

    @Test
    fun theResultsOfAnInlineBotAreListedAndOneIsSentThroughItsQuery() = runBlocking {
        open()
        answer = {
            when (it) {
                is TdApi.SearchPublicChat -> chatOf(77, "bot").apply { type = TdApi.ChatTypePrivate(77) }
                is TdApi.GetInlineQueryResults -> TdApi.InlineQueryResults(9, null, arrayOf(TdApi.InlineQueryResultArticle().apply { id = "a1"; title = "First"; description = "text" }, TdApi.InlineQueryResultGame().apply { id = "g1" }), "")
                else -> null
            }
        }
        val l = content.inlineResults("@gifbot", "cats")!!
        assertEquals("gifbot", all<TdApi.SearchPublicChat>().single().username)
        assertEquals(9L, l.queryId)
        assertEquals(listOf(TgInlineHit("a1", "article", "First", "text")), l.hits.filter { it.kind == "article" })
        content.sendInlineResult(l.queryId, "a1")
        assertEquals("a1", all<TdApi.SendInlineQueryResultMessage>().single().resultId)
    }

    @Test
    fun aNameThatIsNotABotGivesNoInlineResults() = runBlocking {
        open()
        answer = { if (it is TdApi.SearchPublicChat) chatOf(77, "group").apply { type = TdApi.ChatTypeSupergroup(3, false) } else null }
        assertNull(content.inlineResults("@somebot", "x"))
        assertTrue(all<TdApi.GetInlineQueryResults>().isEmpty())
    }

    @Test
    fun theCommandsOfTheBotOfAChatCanBeListed() = runBlocking {
        val bot = chatOf(1, "Bot").apply { type = TdApi.ChatTypePrivate(77) }
        store.onUpdate(TdApi.UpdateUser(userOf(77, "Bot").apply { usernames = TdApi.Usernames(arrayOf("helpbot"), emptyArray(), "helpbot", emptyArray(), "") }))
        store.onUpdate(TdApi.UpdateNewChat(bot))
        answer = {
            when (it) {
                is TdApi.GetChatHistory -> messages()
                is TdApi.GetUserFullInfo -> TdApi.UserFullInfo().apply { botInfo = TdApi.BotInfo().apply { commands = arrayOf(TdApi.BotCommand("start", "Begin", false), TdApi.BotCommand("help", "Help", false)) } }
                else -> null
            }
        }
        store.open(1)
        val c = store.botCommands()
        assertEquals(2, c.size)
        assertTrue(c.first().insert.startsWith("/start"))
    }

    // ---- idea 18: mini apps

    @Test
    fun aMiniAppIsOpenedByTelegramAndClosedByItsLaunchId() = runBlocking {
        open()
        answer = { if (it is TdApi.OpenWebApp) TdApi.WebAppInfo(31, TdApi.WebAppUrl("https://app.example.org/x?tgWebAppData=1", false)) else null }
        val (id, url) = content.openWebApp(77, "https://app.example.org/x")!!
        assertEquals(31L, id)
        assertEquals("https://app.example.org/x?tgWebAppData=1", url)
        content.closeWebApp(id)
        assertEquals(31L, all<TdApi.CloseWebApp>().single().webAppLaunchId)
    }

    @Test
    fun theMenuButtonOfABotWithoutAnAddressIsNotAMiniApp() = runBlocking {
        answer = { if (it is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply { botInfo = TdApi.BotInfo().apply { menuButton = TdApi.BotMenuButton("Play", "https://game.example.org") } } else null }
        assertEquals("Play" to "https://game.example.org", content.menuApp(77))
        answer = { if (it is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply { botInfo = TdApi.BotInfo().apply { menuButton = TdApi.BotMenuButton("Menu", "") } } else null }
        assertNull(content.menuApp(77))
    }

    @Test
    fun theGuardOfTheMiniAppLetsOnlyPublicHttpsThrough() {
        listOf("https://app.example.org/x", "https://app.example.org:443/x?a=1#b", "https://sub.domain.example.org").forEach { assertTrue(it, TgWebGuard.allowed(it)) }
        listOf(
            "http://app.example.org", "file:///data/data/x", "content://x/y", "javascript:alert(1)", "intent://x#Intent;end", "ftp://example.org",
            "https://localhost/x", "https://printer.local/", "https://nas.internal/", "https://router.lan/", "https://x.home.arpa/", "https://intranet/",
            "https://192.168.1.1/", "https://127.0.0.1/", "https://[::1]/", "https://10.0.0.5/", "https://user:pw@example.org/", "https://example.org:8443/", "", "not a url",
        ).forEach { assertFalse(it, TgWebGuard.allowed(it)) }
    }

    // ---- idea 19: live location

    @Test
    fun aLiveLocationIsSentThenListedWhenTelegramGivesItsFinalNumber() = runBlocking {
        open()
        answer = { if (it is TdApi.SendMessage) TdApi.Message().apply { id = 900; chatId = 1 } else null }
        assertTrue(content.startLive(900, 45.0, 9.0, 10.0))
        val c = all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessageLiveLocation
        assertEquals(900, c.location.livePeriod)
        assertTrue("not listed until it has its own number", content.liveNow().isEmpty())
        store.onUpdate(TdApi.UpdateMessageSendSucceeded(TdApi.Message().apply { id = 910; chatId = 1 }, 900))
        val s = content.liveNow().single()
        assertEquals(910L, s.messageId)
        assertEquals(clock / 1000 + 900, s.until)
    }

    @Test
    fun theTimeOfALiveLocationIsKeptBetweenAMinuteAndADay() = runBlocking {
        open()
        answer = { if (it is TdApi.SendMessage) TdApi.Message().apply { id = 900; chatId = 1 } else null }
        content.startLive(5, 0.0, 0.0, 0.0)
        content.startLive(10_000_000, 0.0, 0.0, 0.0)
        assertEquals(listOf(60, 86_400), all<TdApi.SendMessage>().map { (it.inputMessageContent as TdApi.InputMessageLiveLocation).location.livePeriod })
    }

    @Test
    fun aChatThatRefusesALiveLocationStartsNothing() = runBlocking {
        open()
        answer = { if (it is TdApi.SendMessage) TdApi.Error(400, "CHAT_WRITE_FORBIDDEN") else null }
        assertFalse(content.startLive(900, 1.0, 1.0, 1.0))
        assertTrue(content.liveNow().isEmpty())
    }

    @Test
    fun everyRunningShareGetsTheNewPlaceAndAnEndedOrRefusedOneIsDropped() = runBlocking {
        store.rich.startLive(TgLiveShare(1, 10, clock / 1000 + 600, "Ada"))
        store.rich.startLive(TgLiveShare(1, 11, clock / 1000 - 5, "Old"))
        store.rich.startLive(TgLiveShare(2, 12, clock / 1000 + 600, "Gone"))
        answer = { if (it is TdApi.EditMessageLiveLocation && it.messageId == 12L) TdApi.Error(400, "MESSAGE_ID_INVALID") else null }
        assertEquals(1, content.updateLive(45.5, 9.5, 5.0, heading = 400))
        val edits = all<TdApi.EditMessageLiveLocation>()
        assertEquals(listOf(10L, 12L), edits.map { it.messageId })
        assertEquals(45.5, edits.first().location.location.latitude, 0.0)
        assertEquals(360, edits.first().location.heading)
        assertEquals(listOf(10L), store.rich.data.value.live.map { it.messageId })
    }

    @Test
    fun stoppingAShareSendsNoPlaceAndTakesItOffTheList() = runBlocking {
        store.rich.startLive(TgLiveShare(1, 10, clock / 1000 + 600, "Ada"))
        store.rich.startLive(TgLiveShare(1, 11, clock / 1000 + 600, "Bob"))
        assertTrue(content.stopLive(1, 10))
        assertNull(all<TdApi.EditMessageLiveLocation>().single().location)
        content.stopAllLive()
        assertTrue(store.rich.data.value.live.isEmpty())
        assertEquals(2, all<TdApi.EditMessageLiveLocation>().count { it.location == null })
    }

    // ---- idea 80: offline reading

    @Test
    fun aPostIsQueuedOnceAndTheQueueHoldsAHundred() {
        val r = TgRich()
        assertTrue(r.queue(1, 5, "x".repeat(200)))
        assertTrue(r.queue(1, 5, "again"))
        assertEquals(1, r.data.value.offline.size)
        assertEquals(80, r.data.value.offline.single().title.length)
        (6L..104L).forEach { assertTrue(r.queue(1, it, "t")) }
        assertEquals(TgRich.MAX_QUEUE, r.data.value.offline.size)
        assertFalse(r.queue(1, 999, "no room"))
        r.unqueue(1, 5)
        assertTrue(r.queue(1, 999, "room"))
    }

    @Test
    fun aPostIsReadyOnlyWhenAllItsFilesAreWhole() = runBlocking {
        content.queuePost(1, 5, "Post")
        val withPhoto = photoMsg(5, 1, small = 11, big = 12)
        answer = { if (it is TdApi.GetMessage) withPhoto else null }
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Channel")))
        assertEquals(0, content.prefetch())
        assertFalse(store.rich.data.value.offline.single().ready)
        assertTrue("it asked for the files", all<TdApi.DownloadFile>().isNotEmpty())
        answer = { if (it is TdApi.GetMessage) withPhoto else if (it is TdApi.DownloadFile) tdFile(it.fileId, path = "/x/${it.fileId}", done = true) else null }
        assertEquals(1, content.prefetch())
        assertTrue(store.rich.data.value.offline.single().ready)
    }

    @Test
    fun aTextPostIsReadyAtOnceAndAGoneOneIsNotReady() = runBlocking {
        content.queuePost(1, 5, "Text")
        content.queuePost(1, 6, "Gone")
        answer = { if (it is TdApi.GetMessage) (if (it.messageId == 5L) textMsg(5, 1, "hello") else TdApi.Error(404, "Not Found")) else null }
        store.onUpdate(TdApi.UpdateNewChat(chatOf(1, "Channel")))
        assertEquals(1, content.prefetch())
        assertEquals(listOf(true, false), store.rich.data.value.offline.map { it.ready })
        assertEquals("hello", content.post(1, 5)!!.text)
    }

    // ---- the sealed file

    @Test
    fun theRichDataSurvivesTheSealedFileAndItsWordsAreNotPlain() {
        val f = file()
        val a = TgRich(f, FakeCrypt())
        a.setTranslateTo("it")
        a.setReading(3, 2, true)
        a.setOfflineWifi(false)
        a.queue(1, 5, "A secret channel post")
        a.ready(1, 5, true)
        a.usedEmoji("😀")
        a.startLive(TgLiveShare(1, 10, 99, "Private chat title"))
        assertFalse(f.readText().contains("secret channel"))
        assertFalse(f.readText().contains("Private chat"))
        val b = TgRich(f, FakeCrypt())
        assertEquals(a.data.value, b.data.value)
        assertEquals("it", b.data.value.translateTo)
        assertTrue(b.data.value.readPaged)
        assertFalse(b.data.value.offlineWifi)
    }

    @Test
    fun theReadingSettingsStayInsideTheirSteps() {
        val r = TgRich()
        r.setReading(99, -4, false)
        assertEquals(TgReading.SIZES.lastIndex, r.data.value.readSize)
        assertEquals(0, r.data.value.readWidth)
    }

    @Test
    fun aFileThatCannotBeReadIsAsEmptyAndTheWipeTakesFileAndDataAway() {
        val f = file()
        TgRich(f, FakeCrypt()).setTranslateTo("de")
        assertTrue(TgRich(f, FakeCrypt(broken = true)).data.value == TgRichData())
        val r = TgRich(f, FakeCrypt())
        assertEquals("de", r.data.value.translateTo)
        assertTrue(f.exists())
        r.wipe()
        assertFalse(f.exists())
        assertEquals(TgRichData(), r.data.value)
    }

    @Test
    fun aLiveShareStartedAgainReplacesItsOldLine() {
        val r = TgRich()
        r.startLive(TgLiveShare(1, 10, 50, "Ada"))
        r.startLive(TgLiveShare(1, 10, 90, "Ada"))
        assertEquals(listOf(90L), r.data.value.live.map { it.until })
        r.endLive(1, 10)
        assertTrue(r.data.value.live.isEmpty())
    }
}
