package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.R
import com.metrowin.metrogram.notify.TileOptions
import com.metrowin.metrogram.notify.TilePrefs
import com.metrowin.metrogram.notify.WidgetOptions
import com.metrowin.metrogram.notify.WidgetPrefs
import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page of integrations: the tile of the launcher set to a chat and a name, and what is saved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgIntegrationsScreenTest {
    @get:Rule val rule = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })

    @Before fun clean() { TilePrefs.save(context, TileOptions()); WidgetPrefs.save(context, WidgetOptions()) }
    @After fun end() = scope.cancel()

    private fun page() {
        td.push(TdApi.UpdateNewChat(chatOf(5, "Ada Lovelace", last = textMsg(1, 5, "x"))))
        td.push(TdApi.UpdateNewChat(chatOf(6, "Work")))
        rule.setContent { TgIntegrationsPage(session) }
        rule.waitForIdle()
    }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun type(tag: String, text: String) { rule.onAllNodes(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).onFirst().performTextReplacement(text); rule.waitForIdle() }

    @Test
    fun theTileShowsAllChatsAtFirst() {
        page()
        rule.onNodeWithTag("tg:tile:now").assertTextEquals(context.getString(R.string.tg_l10_tile_all))
        assertFalse(exists("tg:tile:warn")); assertFalse(exists("tg:tile:chat:5"))
    }

    @Test
    fun aChatIsPickedAndTheChoiceIsSaved() {
        page()
        click("tg:tile:pick")
        click("tg:tile:chat:5")
        assertEquals(5L, TilePrefs.load(context).chatId)
        rule.onNodeWithTag("tg:tile:now").assertTextEquals(context.getString(R.string.tg_l10_tile_one, "Ada Lovelace"))
        click("tg:tile:all")
        assertEquals(0L, TilePrefs.load(context).chatId)
    }

    @Test
    fun theNameIsTypedOrTakenFromTheChatAndTheWarningShowsWhileThereIsOne() {
        page()
        click("tg:tile:pick"); click("tg:tile:chat:5")
        click("tg:tile:use")
        assertEquals("Ada Lovelace", TilePrefs.load(context).title)
        rule.onNodeWithTag("tg:tile:warn").assertIsDisplayed()
        type("tg:tile:name", "Ada")
        assertEquals("Ada", TilePrefs.load(context).title)
        type("tg:tile:name", "")
        assertEquals("", TilePrefs.load(context).title)
        assertFalse(exists("tg:tile:warn"))
    }

    @Test
    fun aLongNameIsCut() {
        TilePrefs.save(context, TileOptions(0, "x".repeat(100) + "\n"))
        assertEquals(TilePrefs.MAX_TITLE, TilePrefs.load(context).title.length)
    }

    @Test
    fun theWidgetShowsNoNamesUntilTheSwitchIsOnAndItsNoteIsThere() {
        page()
        assertFalse(WidgetPrefs.flow(context).value.names)
        click("tg:int:wnames")
        assertTrue(WidgetPrefs.flow(context).value.names)
        click("tg:int:wnames")
        assertFalse(WidgetPrefs.flow(context).value.names)
        rule.onNodeWithTag("tg:int:qs:note").assertIsDisplayed()
    }
}
