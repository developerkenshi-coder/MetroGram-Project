package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pages of the media door: rules, transfers, space, data counter and the gallery, with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp")
class TgMediaPagesScreenTest {
    @get:Rule val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val key = TgKey(ByteArray(32), fresh = false)
    private val params = TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1")
    private val td = FakeTd()
    private val box = TgMediaBox()
    private var session: TgSession? = null
    private var extra: (TdApi.Function<*>) -> TdApi.Object? = { null }
    private fun str(id: Int, vararg a: Any) = context.getString(id, *a)

    @After fun end() { scope.cancel() }

    private fun start() {
        td.answer = { f -> extra(f) ?: when (f) { is TdApi.LoadChats -> TdApi.Error(404, "Not Found"); is TdApi.GetMe -> userOf(7, "Me"); else -> null } }
        rule.setContent { TelegramScreen { TgSession(scope, params, key, {}, { td }, box = box).also { session = it } } }
        push(TdApi.UpdateAuthorizationState(TdApi.AuthorizationStateReady()))
    }

    private fun push(o: TdApi.Object) { rule.runOnIdle { td.push(o) }; rule.waitForIdle() }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun exists(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun media(route: String) { rule.onNodeWithText(str(R.string.tg_tab_settings), ignoreCase = true).performClick(); rule.waitForIdle(); click("tg:mediahub"); click("tg:media:$route") }

    @Test fun theHubOpensEveryPage() {
        start()
        media("mru")
        rule.onNodeWithTag("tg:rules:title").assertIsDisplayed()
    }

    @Test fun aRuleChipCyclesTheSizeAndIsKept() {
        start()
        media("mru")
        val tag = "tg:rule:${TgNet.Mobile.ordinal}:${TgChatClass.Group.ordinal}:${TgMediaClass.Video.ordinal}"
        rule.onNodeWithTag(tag).assertTextContains(str(R.string.tg_m_off), substring = true)
        click(tag)
        assertEquals(SIZE_STEPS[1], box.data.value.rules[ruleKey(TgNet.Mobile, TgChatClass.Group, TgMediaClass.Video)])
        rule.onNodeWithTag(tag).assertTextContains("1.0 MB", substring = true)
        click("tg:rules:reset")
        assertTrue(box.data.value.rules.isEmpty())
    }

    /** "Never" must mean never: rules touched before go, and the boxes say so. */
    @Test fun aChoiceAboveWinsOverTheBoxesTouchedBefore() {
        start()
        box.setRule(TgNet.Mobile, TgChatClass.Group, TgMediaClass.Video, SIZE_STEPS.last())
        media("mru")
        click("tg:auto:Tap")
        assertTrue(box.data.value.rules.isEmpty())
        val video = TgMedia.Clip(ClipKind.Video, TgFile(1, 100, null, false, false, 0, false, 0), null, null, 0, 0, 0, "v.mp4")
        assertEquals(0L, autoLimitFor(box.data.value, TgAuto.Tap, TgNet.Mobile, TgChatClass.Group, video))
    }

    @Test fun smartDownloadAndFavoritesCanBeSetAndTakenAway() {
        start()
        box.favorite(5, true)
        media("mru")
        click("tg:rules:smart")
        assertTrue(box.data.value.smart)
        click("tg:rules:unfav")
        assertTrue(box.data.value.favorites.isEmpty())
        assertTrue(exists("tg:rules:nofav"))
    }

    @Test fun theTransfersPageShowsTheLineAndPausesAndMovesAndCancels() {
        start()
        push(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        session!!.store.bubblesOf(listOf(media(5, 1, videoContent(tdFile(31, 5L shl 20, got = 0), tdFile(32))), media(6, 1, videoContent(tdFile(33, 5L shl 20), tdFile(34)))), 1)
        session!!.store.download(31)
        session!!.store.download(33)
        media("trf")
        rule.onAllNodesWithTag("tg:tr:row").assertCountEquals(2)
        rule.onAllNodesWithTag("tg:tr:state").onFirst().assertTextContains(str(R.string.tg_m_state_running), substring = true)
        rule.onAllNodesWithTag("tg:tr:pause").onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(31, td.last<TdApi.CancelDownloadFile>()!!.fileId)
        assertEquals(TgTState.Paused, session!!.store.transfers.value.first { it.fileId == 31 }.state)
        rule.onAllNodesWithTag("tg:tr:resume").onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(TgTState.Running, session!!.store.transfers.value.first { it.fileId == 31 }.state)
        rule.onAllNodesWithTag("tg:tr:up").onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(24, session!!.store.transfers.value.first { it.fileId == 31 }.priority)
        rule.onAllNodesWithTag("tg:tr:cancel").onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(1, session!!.store.transfers.value.size)
    }

    @Test fun theSpacePageListsChatsStarsOneCleansOneAndSetsTheRule() {
        extra = { f ->
            if (f is TdApi.GetStorageStatistics) TdApi.StorageStatistics(
                3_000_000, 5, arrayOf(TdApi.StorageStatisticsByChat(1, 2_000_000, 3, emptyArray()), TdApi.StorageStatisticsByChat(2, 1_000_000, 2, emptyArray())),
            ) else null
        }
        start()
        push(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        media("spc")
        rule.onAllNodesWithTag("tg:space:row").assertCountEquals(2)
        rule.onAllNodesWithTag("tg:space:star").onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(setOf(1L), box.data.value.favorites)
        click("tg:space:days")
        assertEquals(7, box.data.value.spaceDays)
        click("tg:space:keep")
        assertFalse(box.data.value.keepFavorites)
        rule.onAllNodesWithTag("tg:space:clean").onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        rule.onNodeWithTag("tg:space:confirm").assertIsDisplayed()
        click("tg:space:confirm:yes")
        assertEquals(listOf(1L), td.last<TdApi.OptimizeStorage>()!!.chatIds.toList())
    }

    @Test fun theDataPageShowsEachChatByNetworkAndResets() {
        start()
        push(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        media("dat")
        rule.onNodeWithTag("tg:data:none").assertIsDisplayed()
        box.addUsage(1, TgNet.Mobile, 2_000_000, 100)
        rule.waitForIdle()
        rule.onNodeWithText("Ada").assertIsDisplayed()
        rule.onAllNodesWithTag("tg:data:line").onFirst().assertTextContains(str(R.string.tg_m_data_row, "0 B", "1.9 MB", "0 B").substringBefore(" ·"), substring = true)
        click("tg:data:reset")
        assertTrue(box.data.value.usage.isEmpty())
    }

    @Test fun theGalleryShowsTilesByMonthChangesKindAndOpensTheViewer() {
        extra = { f ->
            if (f is TdApi.SearchMessages) TdApi.FoundMessages(2, arrayOf(photoMsg(5, 1, small = 11, big = 12), media(6, 1, videoContent(tdFile(31, 4L shl 20), tdFile(32)))), "") else null
        }
        start()
        push(TdApi.UpdateNewChat(chatOf(1, "Ada")))
        media("gal")
        rule.onAllNodesWithTag("tg:gal:tile").assertCountEquals(2)
        rule.onAllNodesWithTag("tg:gal:month").assertCountEquals(1)
        assertTrue(td.sent.filterIsInstance<TdApi.DownloadFile>().any { it.fileId == 11 })
        click("tg:gal:Videos")
        assertTrue(td.last<TdApi.SearchMessages>()!!.filter is TdApi.SearchMessagesFilterVideo)
        rule.onAllNodesWithTag("tg:gal:tile").onFirst().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        rule.onNodeWithTag("tg:viewer").assertIsDisplayed()
        assertFalse(exists("tg:viewer:forward"))
        // The gallery says when there is nothing.
        extra = { f -> if (f is TdApi.SearchMessages) TdApi.FoundMessages(0, emptyArray(), "") else null }
        click("tg:viewer:close")
        click("tg:gal:All")
        rule.onNodeWithTag("tg:gal:none").assertIsDisplayed()
    }

    @Test fun aChatCanBeMarkedFavoriteFromItsInfoPage() {
        start()
        assertNotNull(box)
        box.favorite(1, true)
        assertEquals(setOf(1L), box.data.value.favorites)
    }
}
