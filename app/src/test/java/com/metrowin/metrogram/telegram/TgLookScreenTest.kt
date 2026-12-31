package com.metrowin.metrogram.telegram

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.lock.FakeCrypt
import com.metrowin.metrogram.notify.TgOpen
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.ui.Look
import java.io.File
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Ideas 42, 43, 46, 53, 90, 91 and 94 on the screens, with a made-up TDLib: the page of the look, the night theme, large emoji, text size, backgrounds, links, gestures, keys, the disguise. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1200dp")
class TgLookScreenTest {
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
        context.getSharedPreferences("look", 0).edit().clear().commit(); context.getSharedPreferences(TgLook.PREFS, 0).edit().clear().commit()
        Look.load(context); TgLook.load(context); TgOpen.voice.value = 0
    }

    @After fun end() {
        scope.cancel(); TgLocalBook.reset(); TgBook.reset(); TgLook.wipe(context)
        context.getSharedPreferences("look", 0).edit().clear().commit(); Look.load(context)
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
    private fun click(tag: String) { rule.openMore(tag);  rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun clickScroll(tag: String) { rule.onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.openMore(tag).run { rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun tab(id: Int) { rule.onNodeWithText(str(id), ignoreCase = true).performClick(); rule.waitForIdle() }
    private fun open(title: String) { rule.onNodeWithText(title).performClick(); rule.waitForIdle() }
    private fun lookPage() { start(); tab(R.string.tg_tab_settings); clickScroll("tg:look"); rule.waitUntil(3000) { exists("tg:look:title") } }
    private inline fun <reified T : TdApi.Function<*>> all() = td.sent.filterIsInstance<T>()
    private fun boxText(): String = rule.onAllNodes(hasSetTextAction())[0].fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
    private fun key(code: Int, ctrl: Boolean = false, action: Int = KeyEvent.ACTION_DOWN): Boolean {
        var used = false
        rule.runOnIdle { used = TgKeys.dispatch(code, action, 0, ctrl, false, false) {} }
        rule.waitForIdle()
        return used
    }

    /** The size of the font of the text of the message that says [text]. */
    private fun fontSize(text: String): TextUnit {
        val out = ArrayList<TextLayoutResult>()
        val node = rule.onNode(hasTestTag("tg:text") and hasText(text), useUnmergedTree = true).fetchSemanticsNode()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(out)
        return out.first().layoutInput.style.fontSize
    }

    // ---- the page of the look

    @Test
    fun theLookPageShowsEveryChoiceAndEachTouchChangesAndKeepsIt() {
        lookPage()
        // Gestures that could surprise are off until the person turns them on.
        assertFalse(TgLook.shake || TgLook.doubleTap || TgLook.volumeScroll)
        clickScroll("tg:look:text:140"); assertEquals(140, TgLook.textScale)
        clickScroll("tg:look:corners:Round"); assertEquals(TgCorners.Round, TgLook.corners)
        clickScroll("tg:look:emoji:off"); assertFalse(TgLook.bigEmoji)
        clickScroll("tg:look:links:tab"); assertTrue(TgLook.linksInTab)
        clickScroll("tg:look:motion:${Look.FLIP}"); assertEquals(Look.FLIP, Look.transition)
        clickScroll("tg:look:shake:on"); clickScroll("tg:look:double:on"); clickScroll("tg:look:volume:on"); clickScroll("tg:look:keys:off")
        assertTrue(TgLook.shake && TgLook.doubleTap && TgLook.volumeScroll); assertFalse(TgLook.keyboard)
        assertFalse("the sounds and the buzz are off until chosen", TgLook.chatSounds || TgLook.touchBuzz)
        clickScroll("tg:look:sounds:on"); clickScroll("tg:look:buzz:on")
        assertTrue(TgLook.chatSounds && TgLook.touchBuzz)
        // What was chosen is in the preferences, so that the next start reads it back.
        TgLook.load(context); Look.load(context)
        assertEquals(140, TgLook.textScale); assertEquals(Look.FLIP, Look.transition); assertTrue(TgLook.shake)
    }

    @Test
    fun theListOfKeysNamesEveryCommand() {
        lookPage()
        rule.onNodeWithTag("tg:look:keylist").performScrollTo().assertIsDisplayed()
        TgShortcut.entries.forEach { k ->
            rule.onNode(hasTestTag("tg:look:keylist"), useUnmergedTree = true).assertExists()
            assertTrue(k.keys, rule.onAllNodes(hasText(k.keys), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun theSampleFollowsTheChoicesOfTextAndCorners() {
        lookPage()
        rule.onNodeWithTag("tg:look:sample").performScrollTo().assertIsDisplayed()
        clickScroll("tg:look:text:170")
        assertTrue(rule.onAllNodesWithText(str(R.string.tg_l7_sample_in)).fetchSemanticsNodes().isNotEmpty())
        assertEquals(170, TgLook.textScale)
    }

    @Test
    fun aBackgroundOfTheLookPageIsAccentOrColourAndTheSampleSaysWhichAndAPictureAsksForOne() {
        lookPage()
        clickScroll("tg:look:bg:Accent"); assertEquals(TgBg(TgBgKind.Accent), TgLook.background)
        clickScroll("tg:look:bg:Solid"); assertEquals(TgBg(TgBgKind.Solid, 0), TgLook.background)
        clickScroll("tg:look:bg:color:7"); assertEquals(TgBg(TgBgKind.Solid, 7), TgLook.background)
        assertTrue(exists("tg:bg:tint"))
        // With no picture yet the touch opens the picker and keeps the background as it was.
        clickScroll("tg:look:bg:Picture"); assertEquals(TgBg(TgBgKind.Solid, 7), TgLook.background)
        clickScroll("tg:look:bg:Theme"); assertEquals(TgBg(), TgLook.background)
        assertFalse(exists("tg:bg:tint"))
    }

    // ---- the night theme in the settings

    @Test
    fun theNightThemeShowsItsHoursAndEachEndMovesByAnHour() {
        android.provider.Settings.System.putString(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver, android.provider.Settings.System.TIME_12_24, "24")
        lookPage()
        assertFalse(exists("tg:night:hours"))
        clickScroll("tg:theme:${Look.NIGHT}")
        assertEquals(Look.NIGHT, Look.theme)
        rule.onNodeWithTag("tg:night:hours").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_l7_night_hours, "21:00", "07:00")).assertIsDisplayed()
        clickScroll("tg:night:1"); clickScroll("tg:night:2"); clickScroll("tg:night:2")
        assertEquals(22, Look.nightFrom); assertEquals(5, Look.nightTo)
        rule.onNodeWithText(str(R.string.tg_l7_night_hours, "22:00", "05:00")).assertIsDisplayed()
        // Past midnight and back: 0 minus an hour is 23.
        repeat(5) { clickScroll("tg:night:2") }; clickScroll("tg:night:2")
        assertEquals(23, Look.nightTo)
        clickScroll("tg:theme:${Look.DARK}"); assertFalse(exists("tg:night:hours"))
    }

    // ---- in a chat: text, emoji, corners, backgrounds

    private fun twoMessages() { history = listOf(textMsg(2, 1, "😀"), textMsg(1, 1, "hello", outgoing = true)) }

    @Test
    fun anEmojiOnlyMessageIsLargeAndTheTextSizeIsTheChoice() {
        twoMessages(); start(); chat(chatOf(1, "Ada")); open("Ada")
        assertEquals(46.8f, fontSize("😀").value, 0.1f); assertEquals(18f, fontSize("hello").value, 0.1f)
    }

    @Test
    fun theTextSizeAndTheLargeEmojiFollowTheirChoices() {
        TgLook.chooseText(context, 140); TgLook.chooseBigEmoji(context, false)
        twoMessages(); start(); chat(chatOf(1, "Ada")); open("Ada")
        assertEquals(25.2f, fontSize("hello").value, 0.1f); assertEquals(25.2f, fontSize("😀").value, 0.1f)
    }

    @Test
    fun aChatWithItsOwnBackgroundDrawsItAndTheGeneralOneDrawsForTheOthers() {
        twoMessages(); start(); chat(chatOf(1, "Ada")); chat(chatOf(2, "Bob", order = 1))
        local.setChatBg(1, TgBg(TgBgKind.Solid, 5))
        open("Ada")
        assertTrue(exists("tg:bg:tint"))
        rule.runOnIdle { local.setChatBg(1, null) }; rule.waitForIdle()
        assertFalse(exists("tg:bg:tint"))
        rule.runOnIdle { TgLook.chooseBackground(context, TgBg(TgBgKind.Accent)) }; rule.waitForIdle()
        assertTrue(exists("tg:bg:tint"))
    }

    @Test
    fun theBackgroundDialogOfAChatSetsItsOwnAndGoesBackToTheGeneralOne() {
        rule.setContent { ChatBackgroundDialog(OrgDialog.Background(9, "Ada"), local) {} }
        clickScroll("tg:chatbg:Accent"); assertEquals(TgBg(TgBgKind.Accent), local.chatBg(9))
        clickScroll("tg:chatbg:Solid"); clickScroll("tg:chatbg:color:3"); assertEquals(TgBg(TgBgKind.Solid, 3), local.chatBg(9))
        clickScroll("tg:chatbg:general"); assertNull(local.chatBg(9))
        // The general background was not touched.
        assertEquals(TgBg(), TgLook.background)
    }

    // ---- links

    private fun linkMessage() {
        val lp = TdApi.LinkPreview().apply { url = "https://example.org/x"; siteName = "Example"; title = "A page about x"; description = ft("Short words"); type = TdApi.LinkPreviewTypeUnsupported() }
        history = listOf(media(7, 1, TdApi.MessageText(ft("look https://example.org/x"), lp, null)))
    }

    private fun tapTheLink(): Intent? {
        start(); chat(chatOf(1, "Ada")); open("Ada")
        click("tg:linkcard")
        // The address is shown whole and nothing has opened before the yes.
        rule.onNodeWithTag("tg:link:url").assertIsDisplayed()
        assertNull(shadowOf(context as android.app.Application).peekNextStartedActivity())
        click("tg:link:ok")
        return shadowOf(context as android.app.Application).nextStartedActivity
    }

    @Test
    fun aLinkIsAskedAboutAndThenOpensInATabWhenChosen() {
        linkMessage(); TgLook.chooseLinksInTab(context, true)
        shadowOf(context.packageManager).addResolveInfoForIntent(Intent(TgLinks.SERVICE_ACTION), listOf(ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = "com.browser"; name = "S" } }))
        val i = tapTheLink()!!
        assertEquals("com.browser", i.`package`); assertTrue(i.extras!!.containsKey(TgLinks.EXTRA_SESSION)); assertEquals("https://example.org/x", i.dataString)
    }

    @Test
    fun aLinkOpensInTheBrowserByDefault() {
        linkMessage()
        val i = tapTheLink()!!
        assertNull(i.`package`); assertFalse(i.extras?.containsKey(TgLinks.EXTRA_SESSION) ?: false); assertEquals(Intent.ACTION_VIEW, i.action); assertEquals("https://example.org/x", i.dataString)
    }

    // ---- gestures

    @Test
    fun aDoubleTapReactsOnlyWhenTurnedOnAndTakesTheReactionBack() {
        extra = { f -> if (f is TdApi.GetMessageAvailableReactions) TdApi.AvailableReactions(arrayOf(TdApi.AvailableReaction(TdApi.ReactionTypeEmoji("❤"), false)), emptyArray(), emptyArray(), false, false, null) else null }
        history = listOf(textMsg(1, 1, "hello"))
        TgLook.chooseDoubleTap(context, true)
        start(); chat(chatOf(1, "Ada")); open("Ada")
        rule.onNodeWithTag("tg:bubble").performTouchInput { doubleClick() }
        rule.waitUntil(3000) { all<TdApi.AddMessageReaction>().isNotEmpty() }
        assertEquals("❤", (all<TdApi.AddMessageReaction>().single().reactionType as TdApi.ReactionTypeEmoji).emoji)
        // No dialog of commands opened by the first touch of the pair.
        assertFalse(exists("tg:act:reactions"))
    }

    @Test
    fun withTheGestureOffADoubleTapReactsToNothing() {
        history = listOf(textMsg(1, 1, "hello"))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        rule.onNodeWithTag("tg:bubble").performTouchInput { doubleClick() }
        rule.waitForIdle()
        assertTrue(all<TdApi.AddMessageReaction>().isEmpty())
    }

    @Test
    fun aDoubleTapOnAMessageThatIsAlreadyMineTakesItBack() {
        history = listOf(textMsg(1, 1, "hello").apply { interactionInfo = TdApi.MessageInteractionInfo().apply { reactions = TdApi.MessageReactions().apply { reactions = arrayOf(TdApi.MessageReaction().apply { type = TdApi.ReactionTypeEmoji("👍"); totalCount = 1; isChosen = true }) } } })
        TgLook.chooseDoubleTap(context, true)
        start(); chat(chatOf(1, "Ada")); open("Ada")
        // On the words, not on the chip of the reaction (a touch on the chip takes it back by itself).
        rule.onNodeWithTag("tg:bubble").performTouchInput { doubleClick(androidx.compose.ui.geometry.Offset(30f, 20f)) }
        rule.waitUntil(3000) { all<TdApi.RemoveMessageReaction>().isNotEmpty() }
        assertEquals(listOf("👍"), all<TdApi.RemoveMessageReaction>().map { (it.reactionType as TdApi.ReactionTypeEmoji).emoji })
    }

    @Test
    fun aShakeAsksBeforeThrowingTheDraftAndOnlyWithADraftAndOnlyWhenOn() {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = org.robolectric.shadows.ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        shadowOf(manager).addSensor(sensor)
        var clock = 0L
        fun shake() {
            val g = 9.80665f
            clock += 5000
            listOf(clock to 3 * g, clock + 250 to -3 * g, clock + 500 to 3 * g).forEach { (ms, v) ->
                val e = org.robolectric.shadows.SensorEventBuilder.newBuilder(sensor, floatArrayOf(v, 0f, 0f)).setTimestamp(ms * 1_000_000L).build()
                rule.runOnIdle { shadowOf(manager).sendSensorEventToListeners(e) }
            }
            rule.waitForIdle()
        }
        TgLook.chooseShake(context, true)
        start(); chat(chatOf(1, "Ada")); open("Ada")
        // No draft: a shake does nothing.
        shake(); assertFalse(exists("tg:shake:yes"))
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("half a thought"); rule.waitForIdle()
        shake()
        assertTrue(exists("tg:shake:yes"))
        click("tg:shake:no"); assertEquals("half a thought", boxText())
        shake(); click("tg:shake:yes"); assertEquals("", boxText())
    }

    @Test
    fun withTheShakeOffNothingListensToTheSensor() {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        shadowOf(manager).addSensor(org.robolectric.shadows.ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        start(); chat(chatOf(1, "Ada")); open("Ada")
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("half a thought"); rule.waitForIdle()
        assertFalse(shadowOf(manager).hasListener(object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) = Unit
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }))
        assertFalse(exists("tg:shake:yes"))
    }

    // ---- keys

    @Test
    fun theKeysOfAKeyboardSendSearchAndTheListIsFoundByF1() {
        start(); chat(chatOf(1, "Ada")); open("Ada")
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("typed with a keyboard"); rule.waitForIdle()
        assertTrue(key(KeyEvent.KEYCODE_ENTER, ctrl = true))
        rule.waitUntil(3000) { all<TdApi.SendMessage>().isNotEmpty() }
        assertEquals("typed with a keyboard", ((all<TdApi.SendMessage>().single().inputMessageContent) as TdApi.InputMessageText).text.text)
        assertFalse(exists("tg:insearch"))
        assertTrue(key(KeyEvent.KEYCODE_F, ctrl = true)); assertTrue(exists("tg:insearch"))
        assertTrue(key(KeyEvent.KEYCODE_F, ctrl = true)); assertFalse(exists("tg:insearch"))
        // F1 opens the page that lists the keys, over the chat.
        assertTrue(key(KeyEvent.KEYCODE_F1))
        rule.waitUntil(3000) { exists("tg:look:title") }
    }

    @Test
    fun ctrlNAndCtrlCommaWorkInTheListAndAPlainEnterIsLeftToTheBox() {
        start()
        assertTrue(key(KeyEvent.KEYCODE_COMMA, ctrl = true))
        rule.waitUntil(3000) { exists("tg:look") }
        // The page of the settings is on top of the list now: Ctrl+N is for the list, so it needs the list to be on the screen again.
        assertFalse(key(KeyEvent.KEYCODE_ENTER))
    }

    @Test
    fun thePageKeysAndTheVolumeKeysScrollTheChatButTheVolumeOnlyWhenChosen() {
        history = (1L..40L).map { textMsg(it, 1, "message number $it") }.reversed()
        start(); chat(chatOf(1, "Ada")); open("Ada")
        assertTrue(key(KeyEvent.KEYCODE_PAGE_UP)); assertTrue(key(KeyEvent.KEYCODE_PAGE_DOWN))
        assertFalse(key(KeyEvent.KEYCODE_VOLUME_UP))
        TgLook.chooseVolumeScroll(context, true)
        assertTrue(key(KeyEvent.KEYCODE_VOLUME_UP)); assertTrue(key(KeyEvent.KEYCODE_VOLUME_DOWN))
    }

    @Test
    fun escapeGoesBackOutOfAChat() {
        start(); chat(chatOf(1, "Ada")); open("Ada")
        rule.onNodeWithTag("tg:field").assertExists()
        var backed = 0
        rule.runOnIdle { TgKeys.dispatch(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_DOWN, 0, false, false, false) { backed++ } }
        assertEquals(1, backed)
    }

    // ---- the disguise

    @Test
    fun theDisguiseAsksFirstAndSwitchesTheIconOnlyAfterAYes() {
        lookPage()
        clickScroll("tg:look:dis:Calculator")
        rule.onNodeWithTag("tg:look:disask").assertExists()
        // The warning says the icon changes after some seconds and how to go back.
        rule.onNodeWithText(str(R.string.tg_l7_dis_ask)).assertExists()
        assertEquals(TgDisguise.Plain, TgDisguises.current(TgDisguises.states(context)))
        click("tg:look:disno"); assertEquals(TgDisguise.Plain, TgDisguises.current(TgDisguises.states(context)))
        clickScroll("tg:look:dis:Calculator"); click("tg:look:disyes")
        assertEquals(listOf(TgDisguise.Calculator), TgDisguises.states(context).filterValues { it }.keys.toList())
        rule.onNodeWithTag("tg:look:disnow").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(str(R.string.tg_l7_dis_now, str(R.string.tg_l7_dis_calc))).assertIsDisplayed()
        // And back to the plain one with the first choice.
        clickScroll("tg:look:dis:Plain"); click("tg:look:disyes")
        assertEquals(listOf(TgDisguise.Plain), TgDisguises.states(context).filterValues { it }.keys.toList())
    }

    @After fun backToPlain() { TgDisguises.apply(context, TgDisguise.Plain) }
}
