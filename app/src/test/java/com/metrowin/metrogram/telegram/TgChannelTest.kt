package com.metrowin.metrogram.telegram

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgChannelTest {
    private fun post(id: Long, text: String, reply: TgReply? = null, likes: Int = 0) = TgBubble(
        id, 0, false, "a", TgKind.Text, text, emptyList(), reply, null, false, TgSend.Sent,
        reactions = if (likes > 0) listOf(TgReaction("x", likes, false)) else emptyList(),
    )

    @Test fun data_survives_the_round_trip() {
        val d = TgChannelData(
            prefs = mapOf(1L to TgChannelPref(TgPostView.Titles, listOf("a"), listOf("b"), 5, true, true, true, "s", 3, listOf("c"))),
            kept = listOf(TgKeptPost(1, 2, "t", "x", 3, "f", "g", "n", "q", 4)), feed = setOf(1), byInterest = true, autoFolder = 2,
        ).watched(1, 15, 100).copy(faces = mapOf(1L to "n"), edits = mapOf("1:2" to listOf("a", "b")))
        assertEquals(d, TgChannelData.fromJson(d.toJson()))
        assertEquals(TgChannelData(), TgChannelData.fromJson(null))
    }

    @Test fun reading_time_and_cap() {
        assertEquals(1, readingMinutes("ciao"))
        assertEquals(3, readingMinutes("a ".repeat(401)))
        val d = TgChannelData(prefs = mapOf(1L to TgChannelPref(capMinutes = 1))).watched(1, 45, 10)
        assertTrue(!d.overCap(1, 10))
        assertTrue(d.watched(1, 15, 10).overCap(1, 10))
        assertTrue(!d.watched(1, 15, 11).overCap(1, 11))
        assertEquals(listOf(2L), rarelyRead(d.watched(1, 0, 50), listOf(1, 2), 50))
        assertEquals(emptyList<Long>(), rarelyRead(d, listOf(1, 2), 11))
    }

    @Test fun texts() {
        assertEquals("Uno. Due!\nhttps://x.it/a", summaryOf("Uno. Due! Tre https://x.it/a."))
        assertEquals(listOf(1L), shownPosts(listOf(post(1, "ok"), post(2, "SPOILER qui")), listOf("spoiler")).map { it.id })
        val long = "la stessa notizia inoltrata da tanti canali diversi oggi"
        assertEquals(listOf(long to 1, "x" to 0), withoutCopies(listOf("$long!", "x", long)) { it })
        assertEquals("Serie #4", nextInSeries(listOf("serie #3 bla", "Serie #1"), "Serie"))
        assertEquals(listOf("#aa", "#bb"), topTags(listOf("#aa #bb", "#aa c#no")))
        assertEquals("a,\"b,c\",'=1\n", csv(listOf(listOf("a", "b,c", "=1"))))
    }

    @Test fun replacing_a_link_keeps_the_styles_in_place() {
        val (t, p) = replaceWithPieces("vedi old.it ora", listOf(TgPiece(5, 6), TgPiece(12, 3)), "old.it", "nuovo.it")
        assertEquals("vedi nuovo.it ora", t)
        assertEquals(listOf(TgPiece(5, 8), TgPiece(14, 3)), p)
    }

    @Test fun edits_threads_saved_and_numbers() {
        val e = noteEdits(noteEdits(emptyMap(), listOf("k" to "a")), listOf("k" to "a"))
        assertEquals(listOf("a"), e["k"])
        assertEquals(listOf("a", "b"), noteEdits(e, listOf("k" to "b"))["k"])
        val root = post(1, "r")
        val list = listOf(root, post(2, "a", TgReply(1, "", TgKind.Text, ""), likes = 5), post(3, "b", TgReply(2, "", TgKind.Text, "")))
        assertEquals(listOf(1L, 2L), threadView(list, TgThreadView.Folded).map { it.id })
        assertEquals(listOf(1L, 3L, 2L), threadView(list, TgThreadView.Liked).map { it.id })
        val k = TgKeptPost(1, 1, "t", "testo", 0, expires = 5)
        assertEquals(emptyList<TgKeptPost>(), searchKept(listOf(k), "", 6))
        assertEquals(listOf(k), searchKept(listOf(k), "TEST", 5))
        assertEquals(7f to 7f, weekOverWeek(List(14) { 1f }))
        assertNull(weekOverWeek(listOf(1f)))
        assertEquals(1, bestIndex(listOf(1f, 3f, 2f)))
        val rome = ZoneId.of("Europe/Rome")
        // Across the change of the clocks the hour of the day stays.
        val before = java.time.LocalDateTime.of(2026, 3, 28, 10, 0).atZone(rome).toEpochSecond().toInt()
        assertEquals(before + 23 * 3600, movedDays(before, 1, rome))
    }

    @Test fun drafts() {
        assertEquals("ciao\n\n— io", signed("ciao", "— io"))
        assertEquals("ciao — io", signed("ciao — io", "— io"))
        assertEquals(listOf("http://x.it"), linkTrouble("http://x.it https://ok.it"))
        assertEquals("<b>a&lt;</b>b", htmlOf("a<b", listOf(TgSpan(0, 2, TgStyle.Bold))))
    }
}
