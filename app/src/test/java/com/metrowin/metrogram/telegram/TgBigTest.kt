package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TgBigTest {
    @Test fun webmWithTransparencyIsRead() {
        // Recorded by Chrome from a canvas: unknown sizes, block groups with a second VP9 stream.
        val v = parseWebm(javaClass.classLoader!!.getResourceAsStream("demo_sticker.webm")!!.readBytes())!!
        assertEquals(128, v.width)
        assertEquals(128, v.height)
        assertEquals(12, v.frames.size)
        assertTrue(v.frames.all { it.alpha != null && it.data.isNotEmpty() })
        assertTrue(v.frames.zipWithNext().all { (a, b) -> a.timeMs < b.timeMs })
    }

    @Test fun brokenWebmIsNothing() {
        assertNull(parseWebm(ByteArray(0)))
        assertNull(parseWebm(ByteArray(64) { -1 }))
        assertNull(parseWebm(byteArrayOf(0x1A, 0x45, -33, -93, 0x41)))
    }

    @Test fun openingHours() {
        assertEquals(listOf(540 to 1080, 1980 to 2520), hoursOf(setOf(1, 0), "9", "18:00"))
        // A closing not after the opening is the next morning.
        assertEquals(listOf(6 * 1440 + 1320 to 6 * 1440 + 1560), hoursOf(setOf(6), "22:00", "02:00"))
        assertNull(hoursOf(setOf(0), "25:00", "26"))
        assertNull(hoursOf(setOf(0), "nine", "18"))
        val days = dayHours(listOf(540 to 1080, 6 * 1440 + 1320 to 6 * 1440 + 1560))
        assertEquals("09:00–18:00", days[0])
        assertEquals("22:00–02:00", days[6])
        assertEquals("", days[2])
        assertTrue(dayHours(listOf(0 to 7 * 1440)).all { it == "00:00–24:00" })
    }

    @Test fun smallRules() {
        assertTrue(isTag("#android"))
        assertFalse(isTag("#two words"))
        assertFalse(isTag("#"))
        assertEquals(5L, effectFor(5, TgChatKind.Private))
        assertEquals(0L, effectFor(5, TgChatKind.Group))
        assertTrue(leftOut("pt-BR", setOf("pt")))
        assertFalse(leftOut(null, setOf("pt")))
    }

    @Test fun articleKeepsItsMarks() {
        val (text, spans) = styled(TdApi.RichTexts(arrayOf(TdApi.RichTextPlain("see "), TdApi.RichTextUrl(TdApi.RichTextBold(TdApi.RichTextPlain("here")), "https://a.example", false))))
        assertEquals("see here", text)
        assertEquals(listOf(TgSpan(4, 8, TgStyle.Bold), TgSpan(4, 8, TgStyle.Link, TgTarget.Url("https://a.example"))), spans)
    }
}
