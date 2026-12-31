package com.metrowin.metrogram.telegram

import java.time.LocalDateTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgGroupKitTest {
    private fun b(id: Long, text: String = "x", sender: Long = 0, out: Boolean = false, join: Boolean = false, kind: TgKind = TgKind.Text) =
        TgBubble(id, 0, out, "s$sender", kind, text, emptyList(), null, null, false, TgSend.Sent, senderId = sender, join = join)

    @Test fun prefsSurviveTheFile() {
        val p = TgGroupPref(peers = mapOf(7L to TgPeer(muted = true, color = 3, nick = "n", warns = 2)), hiddenPins = setOf(9L), squads = mapOf("a" to "@b"), rota = listOf("x"), digest = true, quietFrom = 60, quietTo = 120, voiceSpeed = 1.5f)
        assertEquals(p, TgGroupPref.fromJson(JSONObject(p.toJson().toString())))
        val d = TgLocalData(groups = mapOf(5L to p))
        assertEquals(p, TgLocalData.fromJson(d.toJson()).groups[5L])
    }

    @Test fun nothingChosenLeavesNoEntry() {
        val l = TgLocal()
        l.editGroup(1) { it.with(2, TgPeer(muted = true)) }
        l.editGroup(1) { it.with(2, TgPeer()) }
        assertTrue(l.data.value.groups.isEmpty())
    }

    @Test fun filtersAndJoins() {
        val all = listOf(b(1, sender = 5), b(2, out = true), b(3, "see https://a.it", sender = 6), b(4, join = true, kind = TgKind.Service), b(5, "y", join = true, kind = TgKind.Service))
        assertEquals(listOf(1L), onlyOf(all, TgOnly.Admins, setOf(5L)).map { it.id })
        assertEquals(listOf(3L), onlyOf(all, TgOnly.Media, emptySet()).map { it.id })
        assertEquals("x · y", mergeJoins(all).last().text)
        assertEquals(3, shownBubbles(all, TgGroupPref(hideService = true), TgOnly.All, emptySet()).size)
    }

    @Test fun imitationOfAnAdmin() {
        assertEquals("Marco Rossi", imitates("Marco R0ssi", listOf("Marco Rossi")))
        assertEquals("Support", imitates("Ѕupport".replace('Ѕ', 'S').replace('o', 'о'), listOf("Support")))
        assertNull(imitates("Luca", listOf("Marco Rossi")))
        assertNull(imitates("Ann", listOf("Anna")))
    }

    @Test fun money() {
        assertEquals(1250L + 300, amountsIn("pizza 12,50€ e € 3, non 2024"))
        val s = splitExpenses(listOf("a" to 1000L, "b" to 0L, "c" to 1L))
        assertEquals(0L, s.sumOf { it.second })
        assertEquals(666L, s.first().second)
    }

    @Test fun calls() {
        assertTrue(callsEveryone("ciao @all"))
        assertTrue(callsEveryone("@aaaa @bbbb @cccc @dddd @eeee"))
        assertFalse(callsEveryone("mail a@all.it e @marco"))
    }

    @Test fun times() {
        val sent = LocalDateTime.of(2026, 12, 27, 20, 0)
        assertEquals(LocalDateTime.of(2026, 12, 28, 18, 30), eventTime("domani alle 18:30", sent))
        assertEquals(LocalDateTime.of(2027, 3, 5, 12, 0), eventTime("il 5/3", sent))
        assertEquals(LocalDateTime.of(2026, 12, 28, 9, 0), eventTime("ci vediamo alle 9", sent))
        assertNull(eventTime("ciao", sent))
        assertNull(eventTime("il 40/13", sent))
    }

    @Test fun whatNotifies() {
        val p = TgGroupPref()
        assertTrue(groupNotifies(p, 0, 1, false, false, false, false))
        assertFalse(groupNotifies(p, 0, 1, false, false, true, false))
        assertFalse(groupNotifies(p.copy(adminMentionsOnly = true), 0, 1, true, false, false, false))
        assertTrue(groupNotifies(p.copy(adminMentionsOnly = true), 0, 1, true, true, false, false))
        assertFalse(groupNotifies(p.copy(minUnread = 5), 0, 4, false, false, false, false))
        assertFalse(groupNotifies(p.copy(quietFrom = 22 * 60, quietTo = 7 * 60), 60, 1, false, false, false, false))
        assertFalse(groupNotifies(p.copy(noJoinPoll = true), 0, 1, false, false, false, true))
    }
}
