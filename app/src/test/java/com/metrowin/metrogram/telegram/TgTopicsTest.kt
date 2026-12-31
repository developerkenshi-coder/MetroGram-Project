package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgTopicsTest {
    private fun row(id: Int, name: String, unread: Int = 0, pinned: Boolean = false, date: Int = 0) = TgTopicRow(id, name, unread, false, pinned, null, date)

    @Test fun thePinnedStayOnTopAndTheRestFollowTheChoice() {
        val rows = listOf(row(1, "Zeta", date = 3), row(2, "Alfa", unread = 5, date = 1), row(3, "Pin", pinned = true))
        assertEquals(listOf(3, 1, 2), sortedTopics(rows, 0).map { it.id })
        assertEquals(listOf(3, 2, 1), sortedTopics(rows, 1).map { it.id })
        assertEquals(listOf(3, 2, 1), sortedTopics(rows, 2).map { it.id })
    }

    @Test fun theTopicBesideAndTheNextUnreadOne() {
        val rows = listOf(row(1, "a", unread = 1), row(2, "b"), row(3, "c"))
        assertEquals(3L, nextTopic(rows, 2, 1))
        assertNull(nextTopic(rows, 3, 1))
        assertEquals(1L, nextUnreadTopic(rows, 2))
        assertNull(nextUnreadTopic(rows, 1))
    }

    @Test fun whatIsKeptOfATopicComesBackAndAnEmptyChoiceIsNotKept() {
        val local = TgLocal()
        local.editTopic(-100, 7) { it.copy(name = "n", note = "x", labels = listOf("a"), sound = 2) }
        val back = TgLocalData.fromJson(local.data.value.toJson())
        assertEquals(local.data.value.topics, back.topics)
        assertEquals(-100L to 7L, topicOfKey(back.topics.keys.single()))
        local.editTopic(-100, 7) { TgTopicPref(name = "n") }
        assertTrue(local.data.value.topics.isEmpty())
        assertFalse(TgTopicPref(favorite = true).plain)
    }
}
