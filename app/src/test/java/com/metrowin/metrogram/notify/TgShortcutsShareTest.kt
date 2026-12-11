package com.metrowin.metrogram.notify

import android.content.Context
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.chatOf
import com.metrowin.metrogram.telegram.textMsg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Direct Share: chats in the share sheet only when asked for, with a limit, never with the app locked, and gone with the choice or the sign out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgShortcutsShareTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })
    private val share = MutableStateFlow(ShareOptions())
    private val locked = MutableStateFlow(false)
    @After fun end() = scope.cancel()

    private fun made() = TgShortcuts(context, scope, session, settle = 0, share = share, hidden = { locked.value }, locked = locked)
    private fun shares() = ShortcutManagerCompat.getDynamicShortcuts(context).filter { it.id.startsWith("share:") }
    private fun chats(vararg names: String) = names.forEachIndexed { i, n -> td.push(TdApi.UpdateNewChat(chatOf(i + 1L, n, order = 100L - i, last = textMsg(i + 1L, i + 1L, "private words of $n", date = 1_700_000_000 + 100 - i)))) }

    @Test
    fun nothingIsInTheShareSheetUntilTheChoiceIsOn() {
        made(); chats("Ada", "Bob")
        assertTrue(shares().isEmpty())
        assertEquals(2, ShortcutManagerCompat.getDynamicShortcuts(context).size)
    }

    @Test
    fun withTheChoiceOnTheLatestChatsShowWithTheCategoryAndTheNameOnly() {
        made(); chats("Ada", "Bob", "Cy", "Di", "Ed")
        share.value = ShareOptions(direct = true, max = 3)
        val s = shares()
        assertEquals(listOf("Ada", "Bob", "Cy"), s.sortedBy { it.id }.map { it.shortLabel.toString() })
        s.forEach {
            assertEquals(setOf(TgShortcuts.CATEGORY), it.categories)
            assertEquals("android.intent.action.SEND", it.intent.action)
            assertFalse(it.longLabel.toString().contains("private words"))
        }
    }

    @Test
    fun theLimitIsClampedToFour() {
        made(); chats("A", "B", "C", "D", "E", "F")
        share.value = ShareOptions(direct = true, max = 99)
        assertEquals(4, shares().size)
    }

    @Test
    fun theLockTakesTheNamesAwayAtOnceAndUnlockingBringsThemBack() {
        made(); chats("Ada")
        share.value = ShareOptions(direct = true)
        assertEquals(1, shares().size)
        locked.value = true
        assertTrue(shares().isEmpty())
        locked.value = false
        assertEquals(1, shares().size)
    }

    @Test
    fun turningTheChoiceOffOrSigningOutRemovesThem() {
        made(); chats("Ada")
        share.value = ShareOptions(direct = true)
        share.value = ShareOptions(direct = false)
        assertTrue(shares().isEmpty())
        share.value = ShareOptions(direct = true)
        td.auth(TdApi.AuthorizationStateLoggingOut())
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(context).isEmpty())
    }

    @Test
    fun thePreferencesRoundTripAndKeepToTheLimits() {
        SharePrefs.save(context, ShareOptions(true, 9))
        assertEquals(ShareOptions(true, 4), SharePrefs.load(context))
        SharePrefs.save(context, ShareOptions())
        assertEquals(ShareOptions(), SharePrefs.flow(context).value)
    }
}
