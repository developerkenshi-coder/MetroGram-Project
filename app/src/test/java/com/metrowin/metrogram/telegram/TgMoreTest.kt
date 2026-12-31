package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgMoreTest {
    @Test
    fun textRules() {
        assertEquals(86_400L, promiseIn("Te lo mando domani"))
        assertEquals(4 * 3600L, promiseIn("I'll call you tonight"))
        assertNull(promiseIn("domani piove"))
        assertTrue(mentionsAttachment("In allegato il file"))
        assertFalse(mentionsAttachment("che allegria"))
        assertEquals("it", languageOf("ciao, non sono sicuro che sia per domani"))
        assertEquals("en", languageOf("thanks, I will not have that for you"))
        assertNull(languageOf("ok"))
        assertEquals(baseName("Report (2).pdf"), baseName("report v3.pdf"))
        assertEquals(1250L, cents("12,50"))
        assertEquals(-300L, cents("-3"))
        assertEquals(0L, cents("abc"))
        assertTrue(nightThere(9 * 60, 14 * 3600L))
        assertFalse(nightThere(0, 14 * 3600L))
    }

    @Test
    fun storedDataRoundTripsAndBudgetCounts() {
        val local = TgLocal()
        local.pin(TgPin(1, 2, "trip", "Anna", "ticket", 3, 500))
        local.pin(TgPin(1, 2, "trip", "Anna", "ticket", 3, 700))
        local.voiceMark("1:2", 500)
        local.voiceMark("1:2", 800)
        local.voiceMark("1:2", 510)
        local.more { it.copy(zones = mapOf(1L to -90), budget = mapOf(1L to 1), snaps = listOf(TgSnap(9, listOf(1L to "Anna")))) }
        local.addSpent(1, 45, 100)
        assertFalse(local.data.value.more.over(1, 100))
        local.addSpent(1, 15, 100)
        assertTrue(local.data.value.more.over(1, 100))
        assertFalse(local.data.value.more.over(1, 101))
        val read = TgLocalData.fromJson(local.data.value.toJson())
        assertEquals(local.data.value.more, read.more)
        assertEquals(listOf(800), read.more.marks["1:2"])
        assertEquals(700L, read.more.pins.single().cents)
    }

    @Test
    fun waitingForMeKeepsOnlyWhatNeedsAReply() {
        fun row(id: Long, text: String, unread: Int = 0, kind: TgKind = TgKind.Text) =
            TgChatRow(id, "c$id", TgChatKind.Private, TgPreview(kind, text), 1000 + id.toInt(), unread, false, false, null, null)
        val rows = listOf(
            row(1, "ci vediamo domani?"), row(2, "arrivo alle otto"), row(3, "arrivo alle otto", unread = 1), row(4, "ok grazie 👍", unread = 1),
            row(5, "👍", unread = 1), row(6, "😀", unread = 1, kind = TgKind.Sticker), row(7, "fammi sapere"), row(8, "", unread = 1, kind = TgKind.Voice),
            row(9, "", kind = TgKind.Photo), row(10, "guarda https://a.it/?x=1"),
        )
        assertEquals(listOf(1L, 3L, 7L, 8L), waitingForMe(rows, 2000).map { it.id })
        // Set aside: gone until a newer message.
        assertEquals(listOf(3L, 7L, 8L), waitingForMe(rows, 2000, mapOf(1L to 1001)).map { it.id })
        assertEquals(listOf(1L, 3L, 7L, 8L), waitingForMe(rows, 2000, mapOf(1L to 1000)).map { it.id })
        val local = TgLocal()
        local.more { it.copy(done = mapOf(1L to 1001)) }
        assertEquals(mapOf(1L to 1001), TgLocalData.fromJson(local.data.value.toJson()).more.done)
    }

    @Test
    fun aSwipeOfARowIsOffUnlessChosen() {
        assertEquals(TgSwipe.None, TgLocalData().swipeRight)
        // Written by an older version: "Read" was the default there.
        assertEquals(TgSwipe.None, TgLocalData.fromJson("""{"v":1,"swipeRight":"Read"}""").swipeRight)
        assertEquals(TgSwipe.Mute, TgLocalData.fromJson("""{"v":1,"swipeRight":"Mute"}""").swipeRight)
        assertEquals(TgSwipe.Read, TgLocalData.fromJson(TgLocalData(swipeRight = TgSwipe.Read).toJson()).swipeRight)
    }
}
