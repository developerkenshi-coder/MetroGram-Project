package com.metrowin.metrogram.notify

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.TgKey
import com.metrowin.metrogram.telegram.ConnLog
import com.metrowin.metrogram.telegram.FakeTd
import com.metrowin.metrogram.telegram.TgParams
import com.metrowin.metrogram.telegram.TgSession
import com.metrowin.metrogram.telegram.textMsg
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The notifications of an account that is not the open one, and the log of the connection. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgSideNotifierTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val nm: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val td = FakeTd()

    @After fun end() { scope.cancel() }

    @Test fun anotherAccountHasItsOwnTagsAndSaysItsNameOnce() {
        val session = TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }, quiet = true)
        TgNotifier(context, scope, session, account = NotifyAccount(2, open = false) { "Work" })
        td.auth(TdApi.AuthorizationStateReady())
        NotifyPrefs.save(context, NotifyOptions())
        val n = TdApi.Notification(5, 1_700_000_000, false, TdApi.NotificationTypeNewMessage(textMsg(1, 7, "hi", from = 7, date = 1_700_000_000), true))
        td.push(TdApi.UpdateNotificationGroup(3, TdApi.NotificationGroupTypeMessages(), 7, 7, 1, 1, arrayOf(n), IntArray(0)))
        val shown = nm.activeNotifications.single { it.tag == "acc2:tg" }
        assertEquals("acc2:tg", shown.tag)
        assertEquals("Work", shown.notification.extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT).toString())
        // Swiped away, then the client opens anew: it does not come back.
        nm.cancelAll()
        td.push(TdApi.UpdateActiveNotifications(arrayOf(TdApi.NotificationGroup(3, TdApi.NotificationGroupTypeMessages(), 7, 1, arrayOf(n)))))
        assertTrue(nm.activeNotifications.isEmpty())
        td.push(TdApi.UpdateNotificationGroup(3, TdApi.NotificationGroupTypeMessages(), 7, 7, 1, 2, arrayOf(TdApi.Notification(6, 1_700_000_100, false, TdApi.NotificationTypeNewMessage(textMsg(2, 7, "again", from = 7, date = 1_700_000_100), true))), IntArray(0)))
        assertTrue(nm.activeNotifications.any { it.tag == "acc2:tg" })
        assertEquals(2, shadowOf(shown.notification.contentIntent).savedIntent.getIntExtra(NotifyIds.EXTRA_SLOT, -1))
        // No chat list is asked for: the client is only listened to.
        assertTrue(td.sent.none { it is TdApi.LoadChats })
    }

    @Test fun theConnectionLogKeepsTheLastLinesAcrossRestarts() {
        val f = File(context.noBackupFilesDir, "c.log")
        ConnLog.open(f)
        repeat(2_000) { ConnLog.add("network: WiFi $it", 0) }
        assertTrue(ConnLog.lines().size <= ConnLog.KEEP)
        assertEquals("01-01 00:00:00 network: WiFi 1999", ConnLog.lines().last())
        assertTrue(f.length() <= ConnLog.KEEP * 80L + 80)
        ConnLog.clear()
        assertTrue(ConnLog.lines().isEmpty())
    }
}
