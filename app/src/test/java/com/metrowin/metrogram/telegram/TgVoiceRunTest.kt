package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class TgVoiceRunTest {
    private fun voice(id: Long, who: Long, out: Boolean = false, once: Boolean = false) = TgBubble(
        id, 0, out, null, TgKind.Voice, "", emptyList(), null, null, false, TgSend.Sent,
        media = TgMedia.Voice(TgFile(id.toInt(), 1, "p", true, false, 1, false, 0), 3), senderId = who, oneView = once,
    )

    @Test
    fun theVoicesOfTheSamePersonFollowUntilSomebodyElseSpeaks() {
        val text = TgBubble(3, 0, false, null, TgKind.Text, "ciao", emptyList(), null, null, false, TgSend.Sent, senderId = 8)
        val all = listOf(voice(1, 7), voice(2, 7), text, voice(4, 7), voice(5, 7, once = true), voice(6, 8), voice(7, 7))
        assertEquals(listOf(2L, 4L), voicesAfter(all, all[0]).map { it.id })
        assertEquals(emptyList<Long>(), voicesAfter(all, all.last()).map { it.id })
    }
}
