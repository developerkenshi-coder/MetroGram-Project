package com.metrowin.metrogram.telegram

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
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

/** The blocks of [TgExtra] on screen, with a made-up TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h2000dp")
class TgExtraScreenTest {
    @get:Rule val rule = createComposeRule()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session by lazy { TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }) }

    @After fun end() = scope.cancel()

    private fun page(content: @androidx.compose.runtime.Composable (TgSession) -> Unit) { rule.setContent { androidx.compose.foundation.layout.Column { content(session) } }; rule.waitForIdle() }
    private fun click(tag: String) { rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
    private fun has(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private inline fun <reified T : TdApi.Function<*>> sent() = td.sent.filterIsInstance<T>()

    @Test fun thePrivacyBlockWritesWhatIsPicked() {
        td.answer = {
            when (it) {
                is TdApi.GetDefaultMessageAutoDeleteTime -> TdApi.MessageAutoDeleteTime(0)
                is TdApi.GetReadDatePrivacySettings -> TdApi.ReadDatePrivacySettings(true)
                is TdApi.GetNewChatPrivacySettings -> TdApi.NewChatPrivacySettings(true, 0)
                else -> null
            }
        }
        page { PrivacyExtras(it) }
        click("tg:d:autodel:86400"); click("tg:d:readdate"); click("tg:d:anyone")
        assertEquals(86_400, sent<TdApi.SetDefaultMessageAutoDeleteTime>().single().messageAutoDeleteTime.time)
        assertFalse(sent<TdApi.SetReadDatePrivacySettings>().single().settings.showReadDate)
        assertFalse(sent<TdApi.SetNewChatPrivacySettings>().single().settings.allowNewChatsFromUnknownUsers)
    }

    @Test fun resettingThePasswordAsksFirst() {
        page { PasswordExtras(it, TdApi.PasswordState().apply { hasPassword = true; loginEmailAddressPattern = "" }) {} }
        click("tg:d:reset")
        click("tg:d:ask:no")
        assertTrue(sent<TdApi.ResetPassword>().isEmpty())
        click("tg:d:reset"); click("tg:d:ask:yes")
        assertEquals(1, sent<TdApi.ResetPassword>().size)
    }

    @Test fun theSavedMessagesShowTheirSourcesAndPinOne() {
        page { SavedDialog(it) {} }
        session.extra.onUpdate(TdApi.UpdateSavedMessagesTopic(TdApi.SavedMessagesTopic().apply { id = 4; order = 1; type = TdApi.SavedMessagesTopicTypeMyNotes() }))
        rule.waitForIdle()
        assertTrue(has("tg:d:saved:topic"))
        click("tg:d:saved:pin")
        assertTrue(sent<TdApi.ToggleSavedMessagesTopicIsPinned>().single().isPinned)
    }
}
