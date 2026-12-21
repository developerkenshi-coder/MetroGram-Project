package com.metrowin.metrogram.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The buttons of a notification: what must not start the client (no chat, an empty answer) only takes the notification away or does nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotifyReceiverTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val nm: NotificationManager get() = context.getSystemService(NotificationManager::class.java)

    private fun post(group: Int) {
        NotifyChannels.ensure(context, NKind.Private, sound = false, vibration = false).let { channel ->
            NotificationManagerCompat.from(context).apply {
                // The permission of notifications is granted by Robolectric for the target 34 only when asked; the shadow of the manager keeps what is posted either way.
                nm.notify(NotifyIds.TAG, group, NotificationCompat.Builder(context, channel).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Ada").build())
            }
        }
    }

    private fun shown() = shadowOf(nm).allNotifications

    @Test fun anEmptyAnswerTakesTheNotificationAwayAndStartsNothing() {
        post(3)
        assertEquals(1, shown().size)
        // The answer comes from the box of the notification: blank words go nowhere, but what the person did is shown at once.
        runBlocking { NotifyActions.run(context, NotifyIds.ACTION_REPLY, 5, 3, 0, LongArray(0), 0, "  ") }
        assertTrue(shown().isEmpty())
    }

    @Test fun anAnswerWithNoTextAtAllIsTheSame() {
        post(4)
        runBlocking { NotifyActions.run(context, NotifyIds.ACTION_REPLY, 5, 4, 0, LongArray(0), 0, null) }
        assertTrue(shown().isEmpty())
    }

    @Test fun aReceiverWithNoActionOrNoChatDoesNothing() {
        post(3)
        val r = NotifyReceiver()
        r.onReceive(context, Intent())
        r.onReceive(context, Intent(NotifyIds.ACTION_REPLY).putExtra(NotifyIds.EXTRA_CHAT, 0L).putExtra(NotifyIds.EXTRA_GROUP, 0))
        assertEquals(1, shown().size)
    }
}
