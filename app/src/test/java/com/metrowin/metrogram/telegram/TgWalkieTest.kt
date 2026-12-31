package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class TgWalkieTest {
    private fun voice(id: Long, date: Int, outgoing: Boolean = false, listened: Boolean = false) =
        TgBubble(id, date, outgoing, null, TgKind.Voice, "", emptyList(), null, null, false, TgSend.Read, TgMedia.Voice(TgFile(id.toInt(), 1, null, false, false, 0, false, 0), 2, listened))

    @Test
    fun onlyNewUnheardVoiceMessagesOfOthersPlayByThemselves() {
        val all = listOf(voice(1, 50), voice(2, 100), voice(3, 100, outgoing = true), voice(4, 100, listened = true))
        assertEquals(listOf(2L), walkieFresh(all, 90).map { it.id })
    }

    @Test
    fun theChoiceOfTheGroupIsKept() {
        assertEquals(setOf(7L), TgLocalData.fromJson(TgLocalData(walkie = setOf(7L)).toJson()).walkie)
    }
}
