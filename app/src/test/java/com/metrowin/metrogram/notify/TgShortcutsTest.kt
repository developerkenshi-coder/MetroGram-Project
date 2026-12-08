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
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The dynamic shortcuts to the latest chats: names only, at most four, none when the user wants no names, gone on log out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgShortcutsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()
    private val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td })

    @After fun end() = scope.cancel()

    private fun shortcuts() = ShortcutManagerCompat.getDynamicShortcuts(context).sortedBy { it.rank }

    private fun chats(vararg names: String) = names.forEachIndexed { i, n ->
        td.push(TdApi.UpdateNewChat(chatOf(i + 1L, n, order = 100L - i, last = textMsg(i + 1L, i + 1L, "private words of $n"))))
    }

    @Test
    fun theLatestFourChatsGetAShortcutWithTheNameAndNothingElse() {
        TgShortcuts(context, scope, session, settle = 0)
        chats("Ada", "Bob", "Cy", "Di", "Ed")
        assertEquals(listOf("Ada", "Bob", "Cy", "Di"), shortcuts().map { it.shortLabel.toString() })
        shortcuts().forEach {
            assertFalse(it.longLabel.toString().contains("private words"))
            assertEquals(NotifyIds.ACTION_OPEN, it.intent.action)
            assertTrue(it.intent.getLongExtra(NotifyIds.EXTRA_CHAT, 0) in 1L..4L)
        }
    }

    @Test
    fun noNamesAnywhereMeansNoShortcuts() {
        NotifyPrefs.save(context, NotifyOptions(reveal = Reveal.Never))
        TgShortcuts(context, scope, session, settle = 0)
        chats("Ada", "Bob")
        assertTrue(shortcuts().isEmpty())
    }

    @Test
    fun logOutRemovesThem() {
        TgShortcuts(context, scope, session, settle = 0)
        chats("Ada")
        assertEquals(1, shortcuts().size)
        td.auth(TdApi.AuthorizationStateLoggingOut())
        assertTrue(shortcuts().isEmpty())
    }
}
