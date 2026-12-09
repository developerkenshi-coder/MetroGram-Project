package com.metrowin.metrogram.telegram

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules of the organization of chats. */
class TgOrganizeTest {
    @Test
    fun theArchiveRuleTakesOnlyMutedPrivateChatsOfStrangers() {
        assertTrue(TgArchive.wants(contact = false, regular = true, silenced = true, inMain = true, pinned = false, saved = false, exempt = false))
        assertFalse(TgArchive.wants(true, true, true, true, false, false, false))
        assertFalse(TgArchive.wants(false, true, false, true, false, false, false))
        assertFalse(TgArchive.wants(false, false, true, true, false, false, false))
        assertFalse(TgArchive.wants(false, true, true, false, false, false, false))
        assertFalse(TgArchive.wants(false, true, true, true, true, false, false))
        assertFalse(TgArchive.wants(false, true, true, true, false, true, false))
        assertFalse(TgArchive.wants(false, true, true, true, false, false, true))
    }

    private fun b(id: Long) = TgBubble(id, 0, false, null, TgKind.Text, "", emptyList(), null, null, false, TgSend.Sent)

    @Test
    fun pinnedMessagesFollowThePlacedOrderAndTheRestKeepTheirs() {
        val list = listOf(b(9), b(8), b(7), b(6))
        assertEquals(listOf(9L, 8L, 7L, 6L), TgPins.order(list, emptyList()).map { it.id })
        assertEquals(listOf(7L, 9L, 8L, 6L), TgPins.order(list, listOf(7, 9)).map { it.id })
    }

    @Test
    fun movingAPinStaysInsideTheList() {
        assertEquals(listOf(2L, 1L, 3L), TgPins.move(listOf(1, 2, 3), 2, -1))
        assertEquals(listOf(2L, 1L, 3L), TgPins.move(listOf(1, 2, 3), 2, -5))
        assertEquals(listOf(1L, 3L, 2L), TgPins.move(listOf(1, 2, 3), 2, 9))
        assertEquals(listOf(1L, 2L), TgPins.move(listOf(1, 2), 7, 1))
    }

    @Test
    fun daysAreWholeAndTheSameDayBackSurvivesALeapDay() {
        val z = ZoneId.of("Europe/Rome")
        val d = LocalDate.of(2024, 2, 29)
        assertEquals(86_399L, TgDays.endOf(d, z) - TgDays.startOf(d, z))
        assertEquals(d, TgDays.dayOf(TgDays.startOf(d, z) + 5, z))
        assertEquals(LocalDate.of(2023, 2, 28), TgDays.yearsBack(d, 1))
        assertEquals(LocalDate.of(2020, 2, 29), TgDays.yearsBack(d, 4))
    }
}
