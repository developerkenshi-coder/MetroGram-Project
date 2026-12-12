package com.metrowin.metrogram.telegram

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** In a group the name of the sender is over the first of a run of messages of the same person, not over each one. */
class TgSameSenderTest {
    private fun b(id: Long, who: Long, name: String? = "P$who", date: Int = 1_700_000_000, out: Boolean = false) =
        TgBubble(id, date, out, name, TgKind.Text, "t", emptyList(), null, null, false, TgSend.Sent, senderId = who)

    @Test fun aRunOfOnePersonShowsTheNameOnlyOnce() {
        assertTrue(sameSenderAsOlder(b(2, 7), b(1, 7)))
        assertFalse(sameSenderAsOlder(b(2, 7), b(1, 8)))
        assertFalse(sameSenderAsOlder(b(2, 7), null))
    }

    @Test fun aNewDayOrNoPersonShowsItAgain() {
        assertFalse(sameSenderAsOlder(b(2, 7, date = 1_700_000_000 + 2 * 86_400), b(1, 7)))
        assertFalse(sameSenderAsOlder(b(2, 0), b(1, 0)))
    }
}
