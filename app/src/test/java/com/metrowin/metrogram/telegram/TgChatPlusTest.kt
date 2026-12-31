package com.metrowin.metrogram.telegram

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgChatPlusTest {
    @Test fun roundTrip() {
        val p = TgChatPlus(everyDays = 7, scale = 120, days = listOf(TgAnniversary("03-21", "x")), lists = mapOf("gift" to listOf(TgItem("libro", 5, true, 2))), stickers = listOf("id" to "🙂"), seen = listOf("a|b"), edits = mapOf(9L to listOf("old")))
        assertEquals(p, TgChatPlus.fromJson(p.toJson()))
        assertEquals(TgChatPlus(), TgChatPlus.fromJson(TgChatPlus().toJson()))
    }

    @Test fun days() {
        assertEquals("03-09", parseDay("9/3"))
        assertNull(parseDay("31/2"))
        assertEquals(listOf("a"), labelsToday(listOf(TgAnniversary("02-29", "a")), LocalDate.of(2027, 2, 28)))
        assertEquals(LocalDate.of(2028, 1, 1).atTime(9, 0).toEpochSecond(ZoneOffset.UTC), nextDay("01-01", LocalDate.of(2027, 1, 1), zone = ZoneOffset.UTC))
        assertEquals(8 * 3600L - 3600, morningThere(60, 0))
        assertEquals(20 * 3600L, nextHour(0, 20, ZoneOffset.UTC))
    }

    @Test fun texts() {
        assertEquals("Marco", wrongName("Ciao Marco, ci sei?", "Anna Rossi", listOf("Marco Bianchi")))
        assertNull(wrongName("Ciao Anna", "Anna Rossi", listOf("Anna Verdi")))
        assertEquals("IT60X0542811101000000123456", ibanIn("IBAN IT60 X054 2811 1010 0000 0123 456 grazie"))
        assertNull(ibanIn("IT00X0542811101000000123456"))
        assertEquals("1Z999AA10123456784", trackingIn("ups 1Z999AA10123456784"))
        assertNull(trackingIn("il numero 1234567890123"))
        assertEquals("via Roma 12", addressIn("ci vediamo in via Roma 12."))
        assertEquals(listOf("😀", "🎂"), topEmoji(listOf("😀🎂", "😀")))
    }

    @Test fun away() {
        val day = 24 * 3_600_000L
        assertEquals(listOf(true, false, false), listOf(awayDue("x", 0, day), awayDue("x", day, day + 3_600_000), awayDue("", 0, day)))
    }

    @Test fun talk() {
        assertEquals(TgTalk(1, 2, 10), talkStats(listOf(false to 0, false to 60, true to 600)))
        assertEquals(7 to 2, diceScore(listOf(true to 3, false to 2, true to 4)))
        assertEquals(1, rememberIdentity(listOf("2026-01-01|A||"), "2027-01-01|A||").size)
    }
}
