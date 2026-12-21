package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** The rich contents on the screens, with a made-up TDLib: panel of emoji, stickers and GIFs, polls, bots, the reader, translation, live location, offline reading and the page of settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1200dp")
class TgRichScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    @After fun end() { scope.cancel() }

    private var history: List<TdApi.Message> = emptyList()
    private var extra: (TdApi.Function<*>) -> TdApi.Object? = { null }
    private val chatsById = HashMap<Long, TdApi.Chat>()
    private lateinit var session: TgSession

    private fun start() {
        td.answer = { f ->
            extra(f) ?: when (f) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> f.fromMessageId == 0L || m.id < f.fromMessageId }.take(30).toTypedArray())
                is TdApi.GetChat -> chatsById[f.chatId] ?: TdApi.Error(404, "Not Found")
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }).also { session = it } } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chatsById[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun clickFirst(tag: String) { rule.onAllNodesWithTag(tag, useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun exists(tag: String) = count(tag) > 0
    private fun soon(tag: String) { rule.waitUntil(3000) { exists(tag) }; rule.waitForIdle() }
    // The tag sits on the frame of a field: the node that takes text is inside it.
    private fun fieldOf(tag: String) = rule.onNode(hasSetTextAction().and(hasTestTag(tag).or(hasAnyAncestor(hasTestTag(tag)))))
    private fun typeInBox(text: String) = typeIn("tg:field", text)
    private fun typeIn(tag: String, text: String) { fieldOf(tag).performTextReplacement(text); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private fun boxText() = fieldOf("tg:field").fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()

    private fun sticker(id: Int) = TdApi.Sticker(1, 7, 512, 512, "😀", TdApi.StickerFormatWebp(), null, null, tdFile(id))
    private fun animation(id: Int) = TdApi.Animation(3, 320, 240, "a.mp4", "video/mp4", false, null, null, tdFile(id))
    private fun inlineBtn(text: String, type: TdApi.InlineKeyboardButtonType) = TdApi.InlineKeyboardButton(text, 0, null, type)
    private fun botChat(): TdApi.Chat {
        push(TdApi.UpdateUser(userOf(77, "Helper").apply { type = TdApi.UserTypeBot() }))
        return chatOf(77, "Helper")
    }

    private fun openAda() { start(); chat(chatOf(1, "Ada")); open("Ada") }

    // ---- the panel

    @Test
    fun anEmojiOfThePanelGoesInTheBoxAndIsRememberedAsUsed() {
        openAda()
        click("tg:panelbtn")
        rule.onNodeWithTag("tg:panel").assertIsDisplayed()
        clickFirst("tg:emoji")
        assertTrue(boxText().isNotEmpty())
        assertEquals(1, session.content.rich.data.value.recentEmoji.size)
    }

    @Test
    fun aStickerOfTheRecentOnesIsSentFromThePanel() {
        extra = { if (it is TdApi.GetRecentStickers) TdApi.Stickers(arrayOf(sticker(30))) else null }
        openAda()
        click("tg:panelbtn"); click("tg:panel:t1")
        soon("tg:sticker:item")
        clickFirst("tg:sticker:item")
        assertTrue(all<TdApi.SendMessage>().last().inputMessageContent is TdApi.InputMessageSticker)
    }

    @Test
    fun aStickerHeldCanBeMadeFavorite() {
        extra = { if (it is TdApi.GetRecentStickers) TdApi.Stickers(arrayOf(sticker(30))) else null }
        openAda()
        click("tg:panelbtn"); click("tg:panel:t1")
        soon("tg:sticker:item")
        rule.onAllNodesWithTag("tg:sticker:item", useUnmergedTree = true)[0].performSemanticsAction(SemanticsActions.OnLongClick)
        rule.waitForIdle()
        click("tg:sticker:fav")
        assertEquals(30, (all<TdApi.AddFavoriteSticker>().single().sticker as TdApi.InputFileId).id)
    }

    @Test
    fun theSavedGifsAreListedAndOneIsSentAsAnAnimation() {
        extra = { if (it is TdApi.GetSavedAnimations) TdApi.Animations(arrayOf(animation(60))) else null }
        openAda()
        click("tg:panelbtn"); click("tg:panel:t2")
        soon("tg:gif:item")
        clickFirst("tg:gif:item")
        assertTrue(all<TdApi.SendMessage>().last().inputMessageContent is TdApi.InputMessageAnimation)
    }

    @Test
    fun theEmojiSearchShowsWhatTelegramFinds() {
        extra = { if (it is TdApi.SearchEmojis) TdApi.EmojiKeywords(arrayOf(TdApi.EmojiKeyword("🐈", "cat"))) else null }
        openAda()
        click("tg:panelbtn")
        typeIn("tg:panel:q", "cat")
        rule.waitUntil(3000) { all<TdApi.SearchEmojis>().isNotEmpty() }
        rule.waitForIdle()
        assertTrue(exists("tg:emoji"))
    }

    // ---- polls

    @Test
    fun aPollIsMadeFromTheAttachMenuAndSent() {
        openAda()
        click("tg:attach")
        click("tg:att:poll")
        click("tg:poll:new:send")
        assertTrue("an empty poll is not sent", all<TdApi.SendMessage>().isEmpty())
        assertTrue(exists("tg:poll:new:error"))
        typeIn("tg:poll:new:q", "Pizza?")
        typeIn("tg:poll:new:opt0", "Yes")
        typeIn("tg:poll:new:opt1", "No")
        click("tg:poll:new:send")
        val p = all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessagePoll
        assertEquals("Pizza?", p.question.text)
        assertEquals(listOf("Yes", "No"), p.options.map { it.text.text })
        assertFalse(exists("tg:poll:new:q"))
    }

    @Test
    fun anOutgoingOpenPollCanBeClosedAfterAnAsk() {
        history = listOf(media(7, 1, pollContent("Mon", "Tue"), outgoing = true))
        openAda()
        click("tg:poll:close")
        assertTrue(all<TdApi.StopPoll>().isEmpty())
        click("tg:poll:close:yes")
        assertEquals(7L, all<TdApi.StopPoll>().single().messageId)
    }

    @Test
    fun aClosedPollOrOneOfSomeoneElseHasNoCloseButton() {
        history = listOf(media(7, 1, pollContent("Mon", "Tue", closed = true), outgoing = true), media(8, 1, pollContent("A", "B", id = 100)))
        openAda()
        assertFalse(exists("tg:poll:close"))
    }

    @Test
    fun aPollThatShowsItsVotersListsThemByOption() {
        val pc = pollContent("Mon", "Tue")
        pc.poll.isAnonymous = false; pc.poll.canGetVoters = true
        history = listOf(media(7, 1, pc))
        extra = {
            when (it) {
                is TdApi.GetPollVoters -> TdApi.PollVoters(1, arrayOf(TdApi.PollVoter(TdApi.MessageSenderUser(8), 0)))
                is TdApi.GetUser -> userOf(8, "Grace")
                else -> null
            }
        }
        openAda()
        click("tg:poll:who")
        clickFirst("tg:poll:who:opt")
        soon("tg:voters:name")
        rule.onNodeWithText("Grace").assertIsDisplayed()
    }

    @Test
    fun anAnonymousPollDoesNotOfferTheVoters() {
        history = listOf(media(7, 1, pollContent("Mon", "Tue")))
        openAda()
        assertFalse(exists("tg:poll:who"))
    }

    // ---- lot L23

    @Test
    fun aPollTakesATimerAndTheWishToBeShuffledAndNoRevoting() {
        openAda()
        click("tg:attach"); click("tg:att:poll")
        typeIn("tg:poll:new:q", "Pizza?"); typeIn("tg:poll:new:opt0", "Yes"); typeIn("tg:poll:new:opt1", "No")
        click("tg:poll:new:timer60"); click("tg:poll:new:shuffle"); click("tg:poll:new:revote")
        click("tg:poll:new:send")
        val p = all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessagePoll
        assertEquals(60, p.openPeriod)
        assertTrue(p.shuffleOptions)
        assertFalse(p.allowsRevoting)
    }

    @Test
    fun aVoteCanBeTakenBackAndAnOptionAddedWhereThePollAllowsIt() {
        val c = pollContent("Mon", "Tue", voted = 0)
        c.poll.allowsRevoting = true; c.canAddOption = true
        history = listOf(media(7, 1, c))
        openAda()
        click("tg:poll:revote")
        assertEquals(0, all<TdApi.SetPollAnswer>().single().optionIds.size)
        rule.onNode(hasSetTextAction().and(hasAnyAncestor(hasTestTag("tg:poll:addtext"))), useUnmergedTree = true).performTextReplacement("Wed"); rule.waitForIdle()
        rule.onNodeWithTag("tg:poll:add", useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals("Wed", all<TdApi.AddPollOption>().single().option.text.text)
    }

    @Test
    fun aListOfTasksIsMadeFromTheAttachMenuAndSent() {
        openAda()
        click("tg:attach"); click("tg:att:check")
        click("tg:check:new:send")
        assertTrue(all<TdApi.SendMessage>().isEmpty())
        assertTrue(exists("tg:check:new:error"))
        typeIn("tg:check:new:title", "Shopping"); typeIn("tg:check:new:t0", "milk")
        click("tg:check:new:send")
        val i = (all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessageChecklist).checklist
        assertEquals("Shopping", i.title.text)
        assertEquals(listOf("milk"), i.tasks.map { it.text.text })
    }

    @Test
    fun aTaskOfAListInTheChatIsTickedWithATap() {
        val list = TdApi.Checklist(ft("To do"), arrayOf(TdApi.ChecklistTask(3, ft("milk"), null, 0)), false, false, true, true)
        history = listOf(media(7, 1, TdApi.MessageChecklist().apply { this.list = list }))
        openAda()
        rule.onNodeWithText("To do").assertExists()
        clickFirst("tg:check:task")
        val m = all<TdApi.MarkChecklistTasksAsDone>().single()
        assertEquals(listOf(3), m.markedAsDoneTaskIds.toList())
    }

    @Test
    fun aDieIsChosenFromTheAttachMenuAndThrown() {
        openAda()
        click("tg:attach"); click("tg:att:dice")
        click("tg:dice:🏀")
        assertEquals("🏀", (all<TdApi.SendMessage>().single().inputMessageContent as TdApi.InputMessageDice).emoji)
    }

    @Test
    fun aVoiceMessageAsksForItsWordsAndShowsThemWithAVote() {
        val v = TdApi.MessageVoiceNote(TdApi.VoiceNote(7, ByteArray(0), "audio/ogg", TdApi.SpeechRecognitionResultText("good morning"), tdFile(5, 100, "/v.ogg", true)), ft(""), true)
        history = listOf(media(7, 1, voiceContent(tdFile(4, 100, "/w.ogg", true))), media(8, 1, v))
        openAda()
        assertEquals("one voice shows the button, the other its words", 1, count("tg:voice:words"))
        rule.onNodeWithText("good morning").assertExists()
        clickFirst("tg:voice:words")
        assertEquals(7L, all<TdApi.RecognizeSpeech>().single().messageId)
        clickFirst("tg:voice:good")
        assertTrue(all<TdApi.RateSpeechRecognition>().single().isGood)
        assertEquals(0, count("tg:voice:good"))
    }

    @Test
    fun aGameShowsItsCardAndItsScores() {
        val g = TdApi.Game(1, "snake", "Snake", ft(""), "Eat the apples", null, null)
        history = listOf(media(7, 1, TdApi.MessageGame(g)))
        extra = { if (it is TdApi.GetGameHighScores) TdApi.GameHighScores(arrayOf(TdApi.GameHighScore(1, 8, 120))) else if (it is TdApi.GetUser) userOf(8, "Grace") else null }
        openAda()
        rule.onNodeWithText("Snake").assertExists()
        clickFirst("tg:game:scores")
        soon("tg:game:score")
        assertEquals(7L, all<TdApi.GetGameHighScores>().single().messageId)
    }

    @Test
    fun aChatSetToTranslateByItselfTranslatesWhatComesIn() {
        history = listOf(textMsg(7, 1, "ciao a tutti"))
        extra = { if (it is TdApi.TranslateMessageText) ft("hello everyone") else null }
        start(); chat(chatOf(1, "Ada"))
        session.store.local.autoTranslate(1, true)
        open("Ada")
        soon("tg:translated")
        rule.onNodeWithText("hello everyone").assertIsDisplayed()
        assertEquals(1, all<TdApi.TranslateMessageText>().size)
    }

    @Test
    fun aScreenReaderCanAnswerForwardOrDeleteAMessageWithoutTheMenu() {
        history = listOf(textMsg(7, 1, "hello there"))
        openAda()
        val actions = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions), useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.config[SemanticsActions.CustomActions] }
        assertEquals(listOf(str(R.string.tg_reply), str(R.string.tg_forward), str(R.string.tg_delete)), actions.map { it.label })
        rule.runOnIdle { actions.first { it.label == str(R.string.tg_reply) }.action() }
        rule.waitForIdle()
        assertTrue(exists("tg:replybar"))
    }

    @Test
    fun aLongPressWhileChoosingTakesTheMessagesBetween() {
        history = listOf(textMsg(4, 1, "four"), textMsg(3, 1, "three"), textMsg(2, 1, "two"), textMsg(1, 1, "one"))
        openAda()
        rule.onNodeWithText("one").performClick(); rule.waitForIdle()
        click("tg:act:select")
        rule.onNodeWithText("four").performTouchInput { longClick() }; rule.waitForIdle()
        rule.onNodeWithTag("tg:selbar:count").assertTextContains(context.resources.getQuantityString(R.plurals.tg_c_picked, 4, 4))
    }

    // ---- bots

    @Test
    fun aCallbackButtonAsksTheBotAndShowsItsAnswer() {
        val m = textMsg(5, 77, "Choose").apply { replyMarkup = TdApi.ReplyMarkupInlineKeyboard(arrayOf(arrayOf(inlineBtn("Press", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(1))))), false) }
        history = listOf(m)
        extra = { if (it is TdApi.GetCallbackQueryAnswer) TdApi.CallbackQueryAnswer("Pressed ok", true, "") else null }
        start(); chat(botChat()); open("Helper")
        soon("tg:botbtn")
        clickFirst("tg:botbtn")
        rule.waitUntil(3000) { all<TdApi.GetCallbackQueryAnswer>().isNotEmpty() }
        rule.waitForIdle()
        rule.onNodeWithText("Pressed ok").assertIsDisplayed()
    }

    @Test
    fun aMiniAppButtonAsksFirstAndSaysWhatItRisksAndNothingOpensWithoutAYes() {
        val m = textMsg(5, 77, "Play").apply { replyMarkup = TdApi.ReplyMarkupInlineKeyboard(arrayOf(arrayOf(inlineBtn("Game", TdApi.InlineKeyboardButtonTypeWebApp("https://game.example.org")))), false) }
        history = listOf(m)
        start(); chat(botChat()); open("Helper")
        soon("tg:botbtn")
        clickFirst("tg:botbtn")
        soon("tg:webask:risks")
        assertFalse(exists("tg:webask:unsafe"))
        assertTrue(all<TdApi.OpenWebApp>().isEmpty())
        click("tg:webask:no")
        assertFalse(exists("tg:webask:risks"))
        assertTrue(all<TdApi.OpenWebApp>().isEmpty())
    }

    @Test
    fun aMiniAppAddressThatIsNotPublicHttpsIsToldUnsafeAndCannotBeOpened() {
        val m = textMsg(5, 77, "Play").apply { replyMarkup = TdApi.ReplyMarkupInlineKeyboard(arrayOf(arrayOf(inlineBtn("Game", TdApi.InlineKeyboardButtonTypeWebApp("http://192.168.0.5/app")))), false) }
        history = listOf(m)
        start(); chat(botChat()); open("Helper")
        soon("tg:botbtn")
        clickFirst("tg:botbtn")
        soon("tg:webask:unsafe")
        assertFalse(exists("tg:webask:open"))
    }

    @Test
    fun theKeyboardOfABotAppearsAndATouchSendsItsWords() {
        val kb = textMsg(5, 77, "Menu").apply {
            replyMarkup = TdApi.ReplyMarkupShowKeyboard(arrayOf(arrayOf(TdApi.KeyboardButton("Start", 0, null, TdApi.KeyboardButtonTypeText()))), false, false, false, false, false, "")
        }
        history = listOf(kb)
        start()
        chat(botChat().apply { replyMarkupMessageId = 5 })
        open("Helper")
        soon("tg:botkeyboard")
        clickFirst("tg:botkey")
        assertEquals("Start", ((all<TdApi.SendMessage>().last().inputMessageContent) as TdApi.InputMessageText).text.text)
        click("tg:botkeyboard:hide")
        assertFalse(exists("tg:botkeyboard"))
    }

    @Test
    fun aKeyboardButtonThatAsksForPeopleOffersThemAndOnlyTheSendGivesThemToTheBot() {
        val kb = textMsg(5, 77, "Menu").apply {
            replyMarkup = TdApi.ReplyMarkupShowKeyboard(arrayOf(arrayOf(TdApi.KeyboardButton("Pick", 0, null, TdApi.KeyboardButtonTypeRequestUsers(1, false, false, false, false, 1, false, false, false)))), false, false, false, false, false, "")
        }
        history = listOf(kb)
        start()
        chat(botChat().apply { replyMarkupMessageId = 5 })
        chat(chatOf(7, "Ada", last = textMsg(1, 7, "hi")))
        open("Helper")
        soon("tg:botkeyboard")
        clickFirst("tg:botkey")
        soon("tg:askbot:row")
        rule.onNode(hasTestTag("tg:askbot:row") and hasText("Ada")).performClick(); rule.waitForIdle()
        assertTrue(all<TdApi.ShareUsersWithBot>().isEmpty())
        click("tg:askbot:send")
        rule.waitUntil(3000) { all<TdApi.ShareUsersWithBot>().isNotEmpty() }
        assertEquals(listOf(7L), all<TdApi.ShareUsersWithBot>().single().sharedUserIds.toList())
    }

    @Test
    fun anInlineQueryInTheBoxListsTheResultsAndAPickSendsThroughTheQuery() {
        extra = {
            when (it) {
                is TdApi.SearchPublicChat -> chatOf(88, "gifbot").apply { type = TdApi.ChatTypePrivate(88) }
                is TdApi.GetInlineQueryResults -> TdApi.InlineQueryResults(9, null, arrayOf(TdApi.InlineQueryResultArticle().apply { id = "a1"; title = "First hit"; description = "d" }), "")
                else -> null
            }
        }
        openAda()
        typeInBox("@gifbot cats")
        soon("tg:inline:hit")
        clickFirst("tg:inline:hit")
        assertEquals("a1", all<TdApi.SendInlineQueryResultMessage>().single().resultId)
    }

    // ---- the message actions: translation, reader, offline

    @Test
    fun aMessageIsTranslatedByTelegramAndTheTranslationCanBeHidden() {
        history = listOf(textMsg(7, 1, "ciao a tutti"))
        extra = { if (it is TdApi.TranslateMessageText) ft("hello everyone") else null }
        openAda()
        rule.onNodeWithText("ciao a tutti").performClick(); rule.waitForIdle()
        click("tg:act:translate")
        soon("tg:translated")
        rule.onNodeWithText("hello everyone").assertIsDisplayed()
        rule.onNodeWithText("ciao a tutti").performClick(); rule.waitForIdle()
        click("tg:act:translate")
        assertFalse(exists("tg:translated"))
    }

    @Test
    fun aLongPostOffersTheReader() {
        val long = (1..120).joinToString(" ") { "sentence$it." }
        history = listOf(textMsg(7, 1, long))
        openAda()
        rule.onNodeWithText("sentence1.", substring = true).performClick(); rule.waitForIdle()
        click("tg:act:read")
        rule.onNodeWithTag("tg:reader").assertIsDisplayed()
    }

    @Test
    fun aShortMessageHasNoReader() {
        history = listOf(textMsg(8, 1, "short one"))
        openAda()
        rule.onNodeWithText("short one").performClick(); rule.waitForIdle()
        assertTrue(exists("tg:act:reply"))
        assertFalse(exists("tg:act:read"))
    }

    @Test
    fun thePagedReaderMovesPageByPage() {
        val long = (1..400).joinToString(" ") { "sentence$it." }
        history = listOf(textMsg(7, 1, long))
        openAda()
        session.content.rich.setReading(3, 0, true)
        rule.onNodeWithText("sentence1.", substring = true).performClick(); rule.waitForIdle()
        click("tg:act:read")
        rule.onNodeWithTag("tg:reader:count").assertIsDisplayed()
        val first = rule.onNodeWithTag("tg:reader:text", useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty()
        click("tg:reader:next")
        val second = rule.onNodeWithTag("tg:reader:text", useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty()
        assertTrue(first != second)
        click("tg:reader:prev")
    }

    @Test
    fun aPostOfAChannelIsPutInTheQueueToReadOffline() {
        val ch = chatOf(5, "News", type = TdApi.ChatTypeSupergroup(5, true), last = textMsg(1, 5, "x"))
        history = listOf(textMsg(7, 5, "big news today"))
        start()
        push(TdApi.UpdateSupergroup(TdApi.Supergroup().apply { id = 5; isChannel = true }))
        chat(ch); open("News")
        rule.onNodeWithText("big news today").performClick(); rule.waitForIdle()
        click("tg:act:offline")
        assertEquals(listOf(7L), session.content.rich.data.value.offline.map { it.messageId })
    }

    @Test
    fun aSecretChatNeverOffersTheTranslation() {
        val secret = chatOf(1, "Eve", type = TdApi.ChatTypeSecret(4, 1))
        history = listOf(textMsg(7, 1, "psst"))
        start()
        push(TdApi.UpdateSecretChat(TdApi.SecretChat(4, 1, TdApi.SecretChatStateReady(), true, byteArrayOf(1, 2, 3, 4), 144)))
        chat(secret); open("Eve")
        rule.onNodeWithText("psst").performClick(); rule.waitForIdle()
        assertTrue(exists("tg:act:reply"))
        assertFalse(exists("tg:act:translate"))
    }

    // ---- live location (the dialog; the position itself comes from the phone and is not tried here)

    @Test
    fun theAttachMenuOffersTheLiveLocationAndThePoll() {
        openAda()
        click("tg:attach")
        assertTrue(exists("tg:att:live"))
        assertTrue(exists("tg:att:poll"))
    }

    @Test
    fun theLiveDialogStartsForTheChosenTime() {
        var started = 0
        rule.setContent { LiveDialog("45.1, 9.2", { started = it }, {}) }
        rule.onNodeWithTag("tg:live:here").assertIsDisplayed()
        rule.onNodeWithTag("tg:live:ask").assertIsDisplayed()
        rule.onNodeWithTag("tg:live:c2").performClick()
        rule.onNodeWithTag("tg:live:go").performClick()
        assertEquals(8 * 60 * 60, started)
    }

    // ---- the settings page of the rich contents

    private fun richPage() {
        start()
        rule.onNodeWithText(str(R.string.tg_tab_settings), ignoreCase = true).performClick(); rule.waitForIdle()
        rule.onNodeWithTag("tg:richhub").performScrollTo().performClick(); rule.waitForIdle()
    }

    @Test
    fun theLanguageButtonCyclesAndTheReadingSettingsAreKept() {
        richPage()
        click("tg:rich:lang")
        assertEquals("en", session.content.rich.data.value.translateTo)
        click("tg:rich:lang")
        assertEquals("it", session.content.rich.data.value.translateTo)
        rule.onNodeWithTag("tg:rich:size3").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("tg:rich:paged").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(3, session.content.rich.data.value.readSize)
        assertTrue(session.content.rich.data.value.readPaged)
    }

    @Test
    fun theLiveSharesAreListedAndOneCanBeStopped() {
        richPage()
        rule.onNodeWithTag("tg:rich:livenone").performScrollTo().assertIsDisplayed()
        rule.runOnIdle { session.content.rich.startLive(TgLiveShare(1, 10, System.currentTimeMillis() / 1000 + 600, "Ada")) }
        rule.waitForIdle()
        rule.onNodeWithTag("tg:rich:livestop").performScrollTo().performClick(); rule.waitForIdle()
        rule.waitUntil(3000) { all<TdApi.EditMessageLiveLocation>().isNotEmpty() }
        assertEquals(null, all<TdApi.EditMessageLiveLocation>().single().location)
        assertTrue(session.content.rich.data.value.live.isEmpty())
    }

    @Test
    fun theOfflinePageListsTheQueueAndTakesAPostOut() {
        richPage()
        rule.onNodeWithTag("tg:rich:offline").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("tg:off:empty").assertIsDisplayed()
        rule.runOnIdle { session.content.rich.queue(5, 7, "Big news") }
        rule.waitForIdle()
        rule.onNodeWithText("Big news", substring = true).assertIsDisplayed()
        click("tg:off:drop")
        assertTrue(session.content.rich.data.value.offline.isEmpty())
    }

    @Test
    fun theStickersPageListsTheSetsAndTheSavedGifs() {
        extra = {
            when (it) {
                is TdApi.GetInstalledStickerSets -> TdApi.StickerSets(1, arrayOf(TdApi.StickerSetInfo().apply { id = 7; title = "Cats"; size = 2; isInstalled = true }))
                is TdApi.GetSavedAnimations -> TdApi.Animations(arrayOf(animation(60)))
                else -> null
            }
        }
        richPage()
        rule.onNodeWithTag("tg:rich:stickers").performScrollTo().performClick(); rule.waitForIdle()
        soon("tg:sg:set")
        rule.onNodeWithText("Cats", substring = true).assertIsDisplayed()
        soon("tg:sg:gif")
        clickFirst("tg:sg:remove")
        assertFalse(all<TdApi.ChangeStickerSet>().single().isInstalled)
    }

    @Test
    fun theStickersPageMovesASetAndShowsTheTrendingOnesWhichAreAddedByAButton() {
        extra = {
            when (it) {
                is TdApi.GetInstalledStickerSets -> TdApi.StickerSets(2, arrayOf(TdApi.StickerSetInfo().apply { id = 7; title = "Cats"; size = 2; isInstalled = true }, TdApi.StickerSetInfo().apply { id = 8; title = "Dogs"; size = 3; isInstalled = true }))
                is TdApi.GetTrendingStickerSets -> TdApi.TrendingStickerSets(1, arrayOf(TdApi.StickerSetInfo().apply { id = 9; title = "Birds"; size = 5 }), false)
                else -> null
            }
        }
        richPage()
        rule.onNodeWithTag("tg:rich:stickers").performScrollTo().performClick(); rule.waitForIdle()
        soon("tg:sg:set")
        rule.onAllNodesWithTag("tg:sg:down")[0].performClick(); rule.waitForIdle()
        assertEquals(listOf(8L, 7L), all<TdApi.ReorderInstalledStickerSets>().single().stickerSetIds.toList())
        rule.onNodeWithTag("tg:sg:trending").performScrollTo().performClick(); rule.waitForIdle()
        soon("tg:trend:row")
        click("tg:trend:install")
        rule.waitUntil(3000) { all<TdApi.ChangeStickerSet>().isNotEmpty() }
        assertEquals(9L to true, all<TdApi.ChangeStickerSet>().single().let { it.setId to it.isInstalled })
    }

    @Test
    fun anEmojiAloneInTheBoxBringsTheSuggestedStickersAndATouchSendsOne() {
        extra = { if (it is TdApi.GetStickers) TdApi.Stickers(arrayOf(sticker(5))) else null }
        openAda()
        typeInBox("😀")
        soon("tg:suggest:item")
        assertEquals("😀", all<TdApi.GetStickers>().last().query)
        clickFirst("tg:suggest:item")
        assertTrue(all<TdApi.SendMessage>().last().inputMessageContent is TdApi.InputMessageSticker)
    }

    @Test
    fun aWordInTheBoxBringsNoSuggestedStickers() {
        extra = { if (it is TdApi.GetStickers) TdApi.Stickers(arrayOf(sticker(5))) else null }
        openAda()
        typeInBox("hello")
        rule.waitForIdle()
        assertTrue(all<TdApi.GetStickers>().isEmpty())
    }
}
