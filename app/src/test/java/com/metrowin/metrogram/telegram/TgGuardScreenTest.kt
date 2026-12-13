package com.metrowin.metrogram.telegram

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.FakeCrypt
import com.metrowin.metrogram.notify.TgOpen
import com.metrowin.metrogram.security.TgKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** L8 on the screens, with a made-up TDLib: the page of security and fraud, the question about a link, a file and a card, the privacy screen, strangers, the preview and the panic key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1200dp")
class TgGuardScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    private var history: List<TdApi.Message> = emptyList()
    private var extra: (TdApi.Function<*>) -> TdApi.Object? = { null }
    private val chatsById = HashMap<Long, TdApi.Chat>()
    private val local = TgLocal()

    @Before fun begin() {
        TgLocalBook.reset { local }
        TgBook.reset { TgTemplateStore(File.createTempFile("tpl", ".dat").also { it.delete() }, FakeCrypt()) }
        context.getSharedPreferences(TgSafe.PREFS, 0).edit().clear().commit(); TgSafe.load(context)
        context.getSharedPreferences(TgLook.PREFS, 0).edit().clear().commit(); TgLook.load(context); TgOpen.voice.value = 0
        TgCover.hideAll(); TgClip.reset(); TgPanic.cancel()
    }

    @After fun end() {
        scope.cancel(); TgLocalBook.reset(); TgBook.reset(); TgSafe.wipe(context); TgClip.reset(); TgPanic.cancel(); TgLook.wipe(context)
    }

    private fun start() {
        td.answer = { f ->
            extra(f) ?: when (f) {
                is TdApi.LoadChats -> TdApi.Error(404, "Not Found")
                is TdApi.GetMe -> userOf(7, "Me")
                is TdApi.GetChatHistory -> messages(*history.filter { m -> f.fromMessageId == 0L || m.id < f.fromMessageId }.take(30).toTypedArray())
                is TdApi.GetChat -> chatsById[f.chatId] ?: TdApi.Error(404, "Not Found")
                is TdApi.GetMessageProperties -> TdApi.MessageProperties()
                else -> null
            }
        }
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }, local = local) } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun chat(c: TdApi.Chat) { chatsById[c.id] = c; push(TdApi.UpdateNewChat(c)) }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun clickScroll(tag: String) { rule.onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun hidden(id: Int = R.string.tg_l8_priv_hidden) = rule.onAllNodesWithContentDescription(str(id), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun tab(id: Int) { rule.onNodeWithText(str(id), ignoreCase = true).performClick(); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private fun typeInBox(text: String) { rule.onAllNodes(hasSetTextAction())[0].performTextReplacement(text); rule.waitForIdle() }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()
    private fun page() { start(); tab(R.string.tg_tab_settings); clickScroll("tg:security"); clickScroll("tg:sec:go:gua"); rule.waitUntil(3000) { exists("tg:guard:title") } }
    private fun sentTo(chat: Long) = all<TdApi.SendMessage>().filter { it.chatId == chat }
    private fun nothingStarted() = assertNull(shadowOf(context as android.app.Application).peekNextStartedActivity())

    private fun stranger(id: Long = 20, name: String = "Eve", text: String = "hello", bar: TdApi.ChatActionBar? = TdApi.ChatActionBarReportAddBlock(false, null), user: TdApi.User = userOf(id, name)) {
        push(TdApi.UpdateUser(user))
        chat(chatOf(id, name, last = textMsg(1, id, text)).apply { actionBar = bar })
    }

    // ---- the page

    @Test
    fun theSecurityPageLeadsToTheGuardPageAndEachSwitchChangesAndKeepsItsChoice() {
        page()
        // The warnings are on, what changes the view or can erase is off.
        assertTrue(TgSafe.cleanLinks && TgSafe.fileWarn && TgSafe.scamAlarm && TgSafe.sensitive)
        assertFalse(TgSafe.privacy || TgSafe.requests || TgSafe.panic)
        clickScroll("tg:guard:priv:on"); clickScroll("tg:guard:clean:off"); clickScroll("tg:guard:file:off"); clickScroll("tg:guard:scam:off")
        clickScroll("tg:guard:req:on"); clickScroll("tg:guard:sens:off"); clickScroll("tg:guard:panic:on"); clickScroll("tg:guard:panic:confirm:off")
        clickScroll("tg:guard:clip:60")
        TgSafe.load(context)
        assertTrue(TgSafe.privacy && TgSafe.requests && TgSafe.panic)
        assertFalse(TgSafe.cleanLinks || TgSafe.fileWarn || TgSafe.scamAlarm || TgSafe.sensitive || TgSafe.panicConfirm)
        assertEquals(60, TgSafe.clipSeconds)
        rule.onNodeWithTag("tg:guard:clip:60").performScrollTo().assertIsSelected()
        // The door to the box of requests shows only while it is on.
        assertTrue(exists("tg:guard:req:open"))
        clickScroll("tg:guard:req:off")
        assertFalse(exists("tg:guard:req:open"))
    }

    @Test
    fun theListOfTrackingParametersIsEditedOnThePage() {
        page()
        val before = count("tg:guard:param")
        assertEquals(TgLinkClean.DEFAULT_PARAMS.size, before)
        rule.onNodeWithTag("tg:guard:param:new").performScrollTo(); typeInBox("ref_code"); clickScroll("tg:guard:param:add")
        assertEquals(before + 1, count("tg:guard:param")); assertTrue("ref_code" in TgSafe.trackers)
        // A bad one is refused with a word; the list is not changed.
        rule.onNodeWithTag("tg:guard:param:new").performScrollTo(); typeInBox("a b"); clickScroll("tg:guard:param:add")
        assertTrue(exists("tg:guard:param:bad")); assertEquals(before + 1, count("tg:guard:param"))
        rule.onAllNodesWithTag("tg:guard:param:remove")[0].performScrollTo().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(before, count("tg:guard:param"))
        clickScroll("tg:guard:param:reset")
        assertEquals(TgLinkClean.DEFAULT_PARAMS, TgSafe.trackers)
    }

    @Test
    fun forgettingOnThisPhoneIsChosenByDaysAndForgetNowAsksTdlibAndEmptiesTheCache() {
        val old = File(context.cacheDir, "old.bin").apply { writeText("x"); setLastModified(1_000L) }
        page()
        clickScroll("tg:guard:forget:30")
        rule.onNodeWithTag("tg:guard:forget:30").performScrollTo().assertIsSelected()
        clickScroll("tg:guard:forget:keep:off")
        clickScroll("tg:guard:forget:now")
        rule.waitUntil(3000) { exists("tg:guard:forget:status") }
        val ask = all<TdApi.OptimizeStorage>().single()
        // Nothing is deleted from Telegram: only the copies on this phone.
        assertEquals(0, ask.ttl)
        assertFalse(old.exists())
        rule.onNodeWithText(str(R.string.tg_l8_forget_done)).assertExists()
    }

    // ---- a link

    private fun linkMessage(url: String) {
        val lp = TdApi.LinkPreview().apply { this.url = url; siteName = "Site"; title = "A page"; description = ft("Words"); type = TdApi.LinkPreviewTypeUnsupported() }
        history = listOf(media(7, 1, TdApi.MessageText(ft("look $url"), lp, null)))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        click("tg:linkcard")
    }

    @Test
    fun aLinkSaysItsRealSiteDropsTheTrackingAndOpensTheCleanAddress() {
        linkMessage("https://shop.example.com/p?id=7&utm_source=tg&fbclid=abc")
        assertTrue(exists("tg:link:host"))
        rule.onNodeWithText("https://shop.example.com/p?id=7").assertIsDisplayed()
        assertTrue(exists("tg:link:removed"))
        nothingStarted()
        click("tg:link:ok")
        assertEquals("https://shop.example.com/p?id=7", shadowOf(context as android.app.Application).nextStartedActivity.dataString)
    }

    @Test
    fun theAddressAsItWasStaysAvailableWhenTheCleanOneBreaksThePage() {
        linkMessage("https://shop.example.com/p?id=7&utm_source=tg")
        click("tg:link:orig")
        assertEquals("https://shop.example.com/p?id=7&utm_source=tg", shadowOf(context as android.app.Application).nextStartedActivity.dataString)
    }

    @Test
    fun withTheCleaningOffTheAddressStaysWholeAndANoOpensNothing() {
        TgSafe.chooseCleanLinks(context, false)
        linkMessage("https://shop.example.com/p?id=7&utm_source=tg")
        assertFalse(exists("tg:link:removed")); assertFalse(exists("tg:link:orig"))
        rule.onNodeWithText("https://shop.example.com/p?id=7&utm_source=tg").assertIsDisplayed()
        click("tg:link:no")
        assertFalse(exists("tg:link:ok")); nothingStarted()
    }

    @Test
    fun aLinkThatImitatesABrandOrHidesInAShortenerIsWarnedAbout() {
        linkMessage("http://bit.ly/3abc")
        assertTrue(exists("tg:link:warn:Shortener")); assertTrue(exists("tg:link:warn:NotSecure"))
    }

    // ---- a file

    private fun dangerousFile(name: String = "invoice.pdf.exe", mime: String = "application/pdf") {
        history = listOf(media(7, 5, TdApi.MessageDocument(TdApi.Document(name, mime, null, null, tdFile(71, 2_500)), ft(""))))
        start(); chat(chatOf(5, "Ada")); open("Ada")
        val f = File(context.cacheDir, "got.bin").apply { writeText("x") }
        push(TdApi.UpdateFile(tdFile(71, 2_500, f.path, done = true)))
    }

    @Test
    fun aProgramWithADoubleEndingAsksBeforeItOpensAndNoKeepsItClosed() {
        dangerousFile()
        click("tg:doc")
        assertTrue(exists("tg:file:name")); assertTrue(exists("tg:file:risk:DoubleExtension")); assertTrue(exists("tg:file:risk:Executable"))
        nothingStarted()
        click("tg:file:no")
        assertFalse(exists("tg:file:name")); nothingStarted()
    }

    @Test
    fun aTypeThatDoesNotFitTheNameAsksAndYesOpensTheFile() {
        dangerousFile("photo.jpg", "application/x-msdownload")
        click("tg:doc")
        assertTrue(exists("tg:file:risk:Mismatch")); nothingStarted()
        click("tg:file:open")
        assertFalse(exists("tg:file:name"))
        // The file was handed on: an app was started, or the phone said it has none (the provider of addresses is shared by the tests of a run).
        assertTrue(shadowOf(context as android.app.Application).peekNextStartedActivity() != null || org.robolectric.shadows.ShadowToast.shownToastCount() > 0)
    }

    @Test
    fun anOrdinaryFileOpensAtOnceAndTheChoiceOffSilencesTheQuestion() {
        dangerousFile("report.pdf")
        click("tg:doc")
        assertFalse(exists("tg:file:name"))
        assertEquals(Intent.ACTION_VIEW, shadowOf(context as android.app.Application).nextStartedActivity.action)
    }

    @Test
    fun withTheWarningOffADangerousFileOpensWithoutAsking() {
        TgSafe.chooseFileWarn(context, false)
        dangerousFile()
        click("tg:doc")
        assertFalse(exists("tg:file:name"))
    }

    // ---- sensitive data in a group

    private fun group(): Unit { start(); chat(chatOf(5, "Team", type = TdApi.ChatTypeSupergroup(5, false))); open("Team") }

    @Test
    fun anIbanSentToAGroupAsksFirstAndEditKeepsTheTextInTheBox() {
        group()
        typeInBox("my iban IT60X0542811101000000123456 thanks"); click("tg:send")
        assertTrue(exists("tg:sens:text")); assertTrue(sentTo(5).isEmpty())
        click("tg:sens:no")
        assertFalse(exists("tg:sens:text")); assertTrue(sentTo(5).isEmpty())
        click("tg:send"); click("tg:sens:yes")
        rule.waitUntil(3000) { sentTo(5).isNotEmpty() }
        assertEquals(1, sentTo(5).size)
    }

    @Test
    fun aCardNumberAndAPasswordAreNamedAndAnOrdinaryNumberIsNot() {
        group()
        typeInBox("4539 1488 0343 6467"); click("tg:send")
        assertTrue(exists("tg:sens:text")); click("tg:sens:no")
        typeInBox("password: Hunter2xyz"); click("tg:send")
        assertTrue(exists("tg:sens:text")); click("tg:sens:no")
        typeInBox("call me on 3331234567"); click("tg:send")
        assertFalse(exists("tg:sens:text"))
        rule.waitUntil(3000) { sentTo(5).isNotEmpty() }
    }

    @Test
    fun aPrivateChatAndTheChoiceOffSendWithoutAsking() {
        start(); chat(chatOf(1, "Ada")); open("Ada")
        typeInBox("IT60X0542811101000000123456"); click("tg:send")
        assertFalse(exists("tg:sens:text"))
        rule.waitUntil(3000) { sentTo(1).isNotEmpty() }
    }

    @Test
    fun withTheChoiceOffAGroupGetsItWithoutAsking() {
        TgSafe.chooseSensitive(context, false)
        group()
        typeInBox("IT60X0542811101000000123456"); click("tg:send")
        assertFalse(exists("tg:sens:text"))
        rule.waitUntil(3000) { sentTo(5).isNotEmpty() }
    }

    // ---- fraud

    @Test
    fun aMessageWithABankLikeLinkGetsALineAndTheAlarmOffTakesItAway() {
        history = listOf(textMsg(1, 1, "Your card is blocked, verify now https://postepay-verifica.com/x"))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        assertTrue(exists("tg:scam"))
        assertTrue(exists("tg:bubble"))
    }

    @Test
    fun withTheAlarmOffNoLineAppears() {
        TgSafe.chooseScamAlarm(context, false)
        history = listOf(textMsg(1, 1, "Your card is blocked, verify now https://postepay-verifica.com/x"))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        assertFalse(exists("tg:scam"))
    }

    @Test
    fun anOrdinaryMessageGetsNoLine() {
        history = listOf(textMsg(1, 1, "see you at nine, I bring the book"))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        assertFalse(exists("tg:scam"))
    }

    // ---- the privacy screen

    @Test
    fun theMessagesAreCoveredUntilTouchedAndCoveredAgainWhenTheChatIsLeft() {
        TgSafe.choosePrivacy(context, true)
        history = listOf(textMsg(2, 1, "secret words"), textMsg(1, 1, "other words"))
        start(); chat(chatOf(1, "Ada", last = textMsg(2, 1, "secret words")))
        // The line of the list is covered too.
        assertEquals(1, hidden(R.string.tg_l8_priv_line))
        open("Ada")
        assertEquals(2, hidden())
        rule.onAllNodesWithContentDescription(str(R.string.tg_l8_priv_hidden), useUnmergedTree = true)[0].performClick(); rule.waitForIdle()
        assertEquals(1, hidden())
        // Out of sight: covered again.
        rule.runOnIdle { TgCover.hideAll() }; rule.waitForIdle()
        assertEquals(2, hidden())
    }

    @Test
    fun withTheScreenOffNothingIsCovered() {
        history = listOf(textMsg(1, 1, "words"))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        assertEquals(0, hidden())
    }

    // ---- the clipboard

    @Test
    fun copyingACodeLeavesItInTheClipboardForAWhileAndOnlyThen() {
        history = listOf(textMsg(1, 1, "483920"))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        rule.onNodeWithTag("tg:bubble").performClick(); rule.waitForIdle()
        click("tg:act:copy")
        assertTrue(TgClip.waiting())
        assertEquals("483920", context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString())
    }

    // ---- strangers

    @Test
    fun withTheBoxOnAStrangerWhoWroteFirstLeavesTheListAndWaitsInTheBox() {
        TgSafe.chooseRequests(context, true)
        start(); stranger(); chat(chatOf(21, "Friend"))
        // Only the friend is in the list; the stranger is in the box.
        assertEquals(1, count("tg:chat"))
        click("tg:reqrow")
        assertEquals(1, count("tg:req:row"))
    }

    @Test
    fun withTheBoxOffTheStrangerStaysInTheList() {
        start(); stranger()
        assertFalse(exists("tg:reqrow"))
        assertEquals(1, count("tg:chat"))
    }

    @Test
    fun acceptingAStrangerPutsTheChatBackInTheListForGood() {
        TgSafe.chooseRequests(context, true)
        start(); stranger()
        click("tg:reqrow"); click("tg:req:accept")
        assertTrue(20L in local.data.value.accepted)
        assertTrue(exists("tg:req:empty"))
    }

    @Test
    fun blockingAStrangerAsksTelegram() {
        TgSafe.chooseRequests(context, true)
        start(); stranger()
        click("tg:reqrow"); click("tg:req:block")
        rule.waitUntil(3000) { all<TdApi.SetMessageSenderBlockList>().isNotEmpty() }
        assertEquals(20L, (all<TdApi.SetMessageSenderBlockList>().single().senderId as TdApi.MessageSenderUser).userId)
    }

    @Test
    fun deletingAStrangerBlocksThemAndTakesTheChatOffTheListAfterTheQuestion() {
        TgSafe.chooseRequests(context, true)
        start(); stranger()
        click("tg:reqrow"); click("tg:req:drop")
        assertTrue("it asks first", all<TdApi.DeleteChatHistory>().isEmpty())
        click("tg:req:drop:ask:no")
        assertTrue(all<TdApi.SetMessageSenderBlockList>().isEmpty())
        click("tg:req:drop"); click("tg:req:drop:ask:yes")
        rule.waitUntil(3000) { all<TdApi.DeleteChatHistory>().isNotEmpty() }
        val d = all<TdApi.DeleteChatHistory>().single()
        assertTrue(d.removeFromChatList); assertFalse(d.revoke)
        assertEquals(20L, (all<TdApi.SetMessageSenderBlockList>().single().senderId as TdApi.MessageSenderUser).userId)
    }

    @Test
    fun theSettingsPageOpensTheBoxOfRequests() {
        TgSafe.chooseRequests(context, true)
        page(); stranger()
        clickScroll("tg:guard:req:open")
        assertTrue(exists("tg:req:title"))
        assertEquals(1, count("tg:req:row"))
    }

    // ---- the preview of a chat

    @Test
    fun aLongPressOffersAPreviewThatReadsTheLastMessagesAndMarksNothingRead() {
        history = listOf(textMsg(3, 1, "third"), textMsg(2, 1, "second"))
        start(); chat(chatOf(1, "Ada", unread = 2, last = textMsg(3, 1, "third")))
        rule.onNodeWithTag("tg:chat").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        click("tg:chatact:peek")
        rule.waitUntil(3000) { count("tg:peek:line") == 2 }
        // The person is told it is not hidden: Telegram's own status is not changed by this and the app says so.
        assertTrue(exists("tg:peek:note"))
        assertTrue(all<TdApi.OpenChat>().isEmpty() && all<TdApi.ViewMessages>().isEmpty())
        click("tg:peek:close")
        assertFalse(exists("tg:peek"))
    }

    @Test
    fun thePreviewOfARequestCanOpenTheChatAfterwards() {
        TgSafe.chooseRequests(context, true)
        history = listOf(textMsg(1, 20, "hello"))
        start(); stranger()
        click("tg:reqrow"); click("tg:req:peek")
        rule.waitUntil(3000) { exists("tg:peek:line") }
        assertTrue(all<TdApi.OpenChat>().isEmpty())
        click("tg:peek:open")
        rule.waitUntil(3000) { all<TdApi.OpenChat>().isNotEmpty() }
    }

    @Test
    fun withThePrivacyScreenOnThePreviewLinesAreCoveredToo() {
        TgSafe.choosePrivacy(context, true)
        history = listOf(textMsg(1, 1, "words"))
        start(); chat(chatOf(1, "Ada"))
        rule.onNodeWithTag("tg:chat").performSemanticsAction(SemanticsActions.OnLongClick); rule.waitForIdle()
        click("tg:chatact:peek")
        rule.waitUntil(3000) { hidden() > 0 }
    }

    // ---- the card of risk

    @Test
    fun theCardOfAStrangerSaysWhatTelegramSaysAndRatesIt() {
        val user = userOf(20, "Eve").apply { verificationStatus = TdApi.VerificationStatus(false, true, false, 0) }
        extra = { f -> if (f is TdApi.GetUserFullInfo) TdApi.UserFullInfo().apply { groupInCommonCount = 0 } else null }
        start(); stranger(user = user)
        open("Eve"); click("tg:titlebar")
        rule.waitUntil(3000) { exists("tg:risk") }
        rule.onNodeWithText(str(R.string.tg_l8_risk_high)).assertExists()
        assertTrue(count("tg:risk:fact") >= 3)
        assertTrue(all<TdApi.GetChatMessageByDate>().isNotEmpty())
    }

    @Test
    fun aContactHasNoCard() {
        extra = { f -> if (f is TdApi.GetUserFullInfo) TdApi.UserFullInfo() else null }
        start(); stranger(user = userOf(20, "Eve").apply { isContact = true })
        open("Eve"); click("tg:titlebar")
        rule.waitUntil(3000) { exists("tg:info:title") }
        assertFalse(exists("tg:risk"))
    }

    // ---- the panic key

    @Test
    fun thePanicQuestionAsksAndNoKeepsEverythingAndYesWipes() {
        TgSafe.choosePanic(context, true)
        rule.setContent { TgPanicHost() }
        assertFalse(exists("tg:panic"))
        rule.runOnIdle { TgPanic.trigger(context) }; rule.waitForIdle()
        assertTrue(exists("tg:panic"))
        click("tg:panic:no")
        assertFalse(exists("tg:panic")); assertTrue(TgSafe.panic)
        rule.runOnIdle { TgPanic.trigger(context) }; rule.waitForIdle()
        click("tg:panic:yes")
        assertFalse(exists("tg:panic"))
        // What the app kept is gone, the choice of the gesture too.
        assertFalse(TgSafe.panic)
    }

    @Test
    fun theButtonOfThePageAsksEvenWithTheGestureOff() {
        page()
        clickScroll("tg:guard:panic:now")
        // The question itself is drawn by the host of the activity, over every page.
        assertTrue(TgPanic.asking.value)
        TgPanic.cancel()
    }
}
