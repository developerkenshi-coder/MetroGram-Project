package com.metrowin.metrogram.telegram

import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The queue of voice messages: its order, what it tells Telegram and the notification of the service, with a made-up player. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgVoiceQueueTest {
    class FakePlayer : VqPlayer {
        val log = mutableListOf<String>()
        override fun play(item: VqItem) { log += "play ${item.fileId}" }
        override fun pause() { log += "pause" }
        override fun resume() { log += "resume" }
        override fun stop() { log += "stop" }
    }

    private val player = FakePlayer()
    private val heard = mutableListOf<Long>()
    private var starts = 0
    private var ends = 0
    private val q = TgVoiceQueue(player, { heard += it.messageId }, { starts++ }, { ends++ })
    private fun item(n: Int) = VqItem(n, "/v/$n.ogg", 5, n * 10L, 4)

    @After fun end() = TgVoiceQueue.reset()

    @Test fun addingToAnEmptyQueueStartsItAndMarksTheMessageAsHeard() {
        q.add(item(1))
        assertEquals(listOf("play 1"), player.log)
        assertEquals(listOf(10L), heard)
        assertEquals(1, starts)
        assertTrue(q.state.value.playing)
        // The same file twice is one; another one waits its turn.
        q.add(item(1)); q.add(item(2))
        assertEquals(2, q.state.value.items.size)
        assertEquals(1, starts)
        assertEquals(1, player.log.size)
    }

    @Test fun whenOneEndsTheNextStartsAndTheLastClosesTheQueue() {
        q.playFrom(listOf(item(1), item(2)))
        q.onTrackEnd()
        assertEquals(1, q.state.value.index)
        assertEquals(listOf(10L, 20L), heard)
        q.onTrackEnd()
        assertTrue(q.state.value.items.isEmpty())
        assertEquals("stop", player.log.last())
        assertEquals(1, ends)
        assertFalse(TgVoiceQueue.active)
    }

    @Test fun previousNeverGoesBeforeTheFirstAndNextPastTheLastEnds() {
        q.playFrom(listOf(item(1), item(2)))
        q.previous()
        assertEquals(0, q.state.value.index)
        q.next(); q.next()
        assertTrue(q.state.value.items.isEmpty())
    }

    @Test fun pauseAndGoOnKeepTheMessage() {
        q.playFrom(listOf(item(1)))
        q.toggle()
        assertFalse(q.state.value.playing)
        assertEquals("pause", player.log.last())
        q.toggle()
        assertTrue(q.state.value.playing)
        assertEquals("resume", player.log.last())
        assertEquals(listOf(10L), heard)
    }

    @Test fun stopClosesAtOnceAndAnEmptyQueueIgnoresTheButtons() {
        q.toggle(); q.next(); q.previous(); q.stop()
        assertEquals(0, ends)
        assertTrue(player.log.isEmpty())
        q.playFrom(listOf(item(1)))
        q.stop()
        assertEquals(1, ends)
        assertEquals(-1, q.state.value.index)
        assertNull(q.state.value.current)
    }

    @Test fun onlyTheVoiceMessagesThatAreDownAndNotHeardOfSomeoneElseGoIn() {
        fun voice(id: Long, done: Boolean, listened: Boolean, outgoing: Boolean = false) =
            TgBubble(id, 0, outgoing, null, TgKind.Voice, "", emptyList(), null, null, false, TgSend.Sent, media = TgMedia.Voice(TgFile(id.toInt(), 10, if (done) "/v/$id" else null, done, false, 0, false, 0), 3, listened))
        val bubbles = listOf(voice(1, true, true), voice(2, true, false), voice(3, false, false), voice(4, true, false, outgoing = true), voice(5, true, false))
        assertEquals(listOf(2L, 5L), unheardFrom(bubbles, 9, 2).map { it.messageId })
        assertEquals(listOf(5L), unheardFrom(bubbles, 9, 5).map { it.messageId })
        assertEquals(9L, unheardFrom(bubbles, 9, 2).first().chatId)
    }

    @Test fun theServiceShowsOnlyAGenericTitleAndTheButtonsAndStopsWithTheQueue() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        TgVoiceQueue.install(q)
        q.playFrom(listOf(item(1), item(2)))
        val svc = Robolectric.buildService(TgVoiceService::class.java).create().get()
        val n = shadowOf(svc).lastForegroundNotification
        assertEquals(app.getString(com.metrowin.metrogram.R.string.tg_m_vq_title), n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(app.getString(com.metrowin.metrogram.R.string.tg_m_vq_count, 1, 2), n.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertEquals(3, n.actions.size)
        q.next()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(app.getString(com.metrowin.metrogram.R.string.tg_m_vq_count, 2, 2), shadowOf(svc).lastForegroundNotification.extras.getString(Notification.EXTRA_TEXT))
        q.stop()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue(shadowOf(svc).isStoppedBySelf)
    }
}
