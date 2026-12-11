package com.metrowin.metrogram.notify

import com.metrowin.metrogram.telegram.TgLocal
import com.metrowin.metrogram.telegram.TgLocalData
import com.metrowin.metrogram.telegram.TgPersonal
import com.metrowin.metrogram.telegram.TgRoute
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
/** The rules of focus and alerts, without a phone: hours, VIP, calendar, words, bursts, summary, battery, reading aloud, channels of people, and what is kept sealed. */
class CalmRulesTest {
    // 2026-12-07 is a Monday.
    private fun at(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, 6 + day, h, m)
    private fun days(vararg d: Int) = d.fold(0) { a, x -> a or (1 shl (x - 1)) }

    @Test
    fun aDaytimeWindowCoversItsHoursOnItsDaysOnly() {
        val o = CalmOptions(focus = true, days = days(1, 2, 3, 4, 5), from = 9 * 60, to = 17 * 60)
        assertTrue(CalmRules.inWindow(o, at(1, 9)))
        assertTrue(CalmRules.inWindow(o, at(5, 16, 59)))
        assertFalse(CalmRules.inWindow(o, at(1, 17)))
        assertFalse(CalmRules.inWindow(o, at(1, 8, 59)))
        assertFalse("Saturday is not a day", CalmRules.inWindow(o, at(6, 10)))
    }

    @Test
    fun aNightGoesOverMidnightAndBelongsToTheDayItBegan() {
        val o = CalmOptions(focus = true, days = days(5), from = 22 * 60, to = 7 * 60) // Friday night only
        assertTrue(CalmRules.inWindow(o, at(5, 23)))
        assertTrue("Saturday 3:00 is still Friday's night", CalmRules.inWindow(o, at(6, 3)))
        assertFalse(CalmRules.inWindow(o, at(6, 7)))
        assertFalse("Friday morning is Thursday's night, which is not chosen", CalmRules.inWindow(o, at(5, 3)))
        assertFalse(CalmRules.inWindow(o, at(6, 23)))
        assertTrue("Sunday night reaches Monday", CalmRules.inWindow(CalmOptions(days = days(7), from = 22 * 60, to = 7 * 60), at(1, 2)))
    }

    @Test
    fun equalTimesMeanTheWholeDay() {
        val o = CalmOptions(days = days(3), from = 0, to = 0)
        assertTrue(CalmRules.inWindow(o, at(3, 15)))
        assertFalse(CalmRules.inWindow(o, at(4, 15)))
    }

    @Test
    fun aVipPassesEverythingElseIsHushedByTheFocusOrTheCalendar() {
        val focus = CalmOptions(focus = true, from = 0, to = 0)
        assertTrue(CalmRules.hush(focus, vip = false, now = at(1, 12), busy = false))
        assertFalse(CalmRules.hush(focus, vip = true, now = at(1, 12), busy = false))
        assertFalse("off is off", CalmRules.hush(CalmOptions(from = 0, to = 0), vip = false, now = at(1, 12), busy = true))
        val cal = CalmOptions(calendar = true)
        assertTrue(CalmRules.hush(cal, false, at(1, 12), busy = true))
        assertFalse(CalmRules.hush(cal, false, at(1, 12), busy = false))
        assertFalse(CalmRules.hush(cal, true, at(1, 12), busy = true))
    }

    @Test
    fun onlyABusyEventUnderWayCountsAndNeverAWholeDayOne() {
        val slots = listOf(
            CalmRules.Slot(100, 200, busy = true, allDay = false),
            CalmRules.Slot(0, 10_000, busy = true, allDay = true),
            CalmRules.Slot(100, 200, busy = false, allDay = false),
        )
        assertTrue(CalmRules.busyAt(slots.take(1), 150))
        assertFalse("the end is free", CalmRules.busyAt(slots.take(1), 200))
        assertFalse("before", CalmRules.busyAt(slots.take(1), 99))
        assertFalse("all day", CalmRules.busyAt(slots.drop(1).take(1), 150))
        assertFalse("marked free", CalmRules.busyAt(slots.drop(2), 150))
        assertFalse(CalmRules.busyAt(emptyList(), 150))
    }

    @Test
    fun wordsAreMatchedWhateverTheCaseAndKeptCleanAndFew() {
        assertTrue(CalmRules.mentions("Please call ME back, URGENT!", listOf("urgent")))
        assertFalse(CalmRules.mentions("nothing here", listOf("urgent")))
        assertFalse(CalmRules.mentions("", listOf("urgent")))
        assertFalse(CalmRules.mentions("anything", emptyList()))
        assertEquals("deadline", CalmRules.cleanWord("  DeadLine \n"))
        assertNull(CalmRules.cleanWord("   "))
        assertEquals(CalmRules.MAX_KEYWORD, CalmRules.cleanWord("x".repeat(100))!!.length)
    }

    @Test
    fun aChatIsMutedByItsOwnSettingOrByItsKindWhenItHasNone() {
        assertTrue(CalmRules.mutedChat(useDefault = false, muteFor = 60, scopeMuteFor = 0))
        assertFalse(CalmRules.mutedChat(useDefault = false, muteFor = 0, scopeMuteFor = 999))
        assertTrue(CalmRules.mutedChat(useDefault = true, muteFor = 0, scopeMuteFor = 999))
        assertFalse(CalmRules.mutedChat(useDefault = true, muteFor = 999, scopeMuteFor = 0))
    }

    @Test
    fun aBurstGoesQuietAtTheLimitStaysQuietAndComesBackAlone() {
        val b = CalmRules.Burst(limit = 3, windowMs = 1000, quietMs = 5000)
        assertFalse(b.add(1, 0)); assertFalse(b.add(1, 100))
        assertTrue("the third in the window", b.add(1, 200))
        assertTrue(b.hushed(1, 5199))
        assertEquals(setOf(1L), b.now(300))
        assertFalse("back after the quiet time", b.hushed(1, 5200))
        assertFalse("another chat is untouched", b.hushed(2, 300))
        // Slow messages never add up.
        val c = CalmRules.Burst(3, 1000, 5000)
        (0..20).forEach { assertFalse(c.add(7, it * 2000L)) }
    }

    @Test
    fun theSummaryHasOnlyNumbersAndTheBusiestChatsFirst() {
        val s = CalmRules.summary(listOf(CalmRules.Unread("a", 2), CalmRules.Unread("b", 9), CalmRules.Unread("c", 0)) + (1..10).map { CalmRules.Unread("n$it", 1) }, top = 3)
        assertEquals(2 + 9 + 10, s.total)
        assertEquals(12, s.chats)
        assertEquals(listOf("b", "a"), s.top.take(2).map { it.name })
        assertEquals(3, s.top.size)
        assertEquals(0, CalmRules.summary(emptyList()).total)
        // The next morning is today when the hour is ahead, tomorrow when it is past.
        assertEquals(LocalDateTime.of(2026, 12, 7, 8, 30), CalmRules.nextMorning(LocalDateTime.of(2026, 12, 7, 7, 0), 8 * 60 + 30))
        assertEquals(LocalDateTime.of(2026, 12, 8, 8, 30), CalmRules.nextMorning(LocalDateTime.of(2026, 12, 7, 8, 30), 8 * 60 + 30))
    }

    private val bat = CalmOptions(batteryAuto = true, batteryLow = 20, batteryHigh = 50)

    @Test
    fun theModeFollowsTheBatteryButNeverGoesAboveTheOneChosen() {
        assertEquals(RecvMode.Realtime, CalmRules.batteryMode(80, false, bat, RecvMode.Realtime, null))
        assertEquals(RecvMode.Periodic, CalmRules.batteryMode(30, false, bat, RecvMode.Realtime, null))
        assertEquals(RecvMode.OpenOnly, CalmRules.batteryMode(10, false, bat, RecvMode.Realtime, null))
        assertEquals("never above the choice", RecvMode.Periodic, CalmRules.batteryMode(90, false, bat, RecvMode.Periodic, null))
        assertEquals("a service is never started unless chosen", RecvMode.OpenOnly, CalmRules.batteryMode(90, false, bat, RecvMode.OpenOnly, null))
        assertEquals("on a charger the choice", RecvMode.Realtime, CalmRules.batteryMode(3, true, bat, RecvMode.Realtime, RecvMode.OpenOnly))
        assertEquals("off is the choice", RecvMode.Realtime, CalmRules.effectiveMode(NotifyOptions(mode = RecvMode.Realtime), CalmOptions(), 1, false, null))
        assertEquals(RecvMode.OpenOnly, CalmRules.effectiveMode(NotifyOptions(mode = RecvMode.Realtime), bat, 1, false, null))
    }

    @Test
    fun goingUpNeedsAMarginSoTheModeDoesNotFlip() {
        // It was lowered to only-when-open at 19; at 20 to 24 it stays, at 25 it goes up.
        assertEquals(RecvMode.OpenOnly, CalmRules.batteryMode(20, false, bat, RecvMode.Realtime, RecvMode.OpenOnly))
        assertEquals(RecvMode.OpenOnly, CalmRules.batteryMode(24, false, bat, RecvMode.Realtime, RecvMode.OpenOnly))
        assertEquals(RecvMode.Periodic, CalmRules.batteryMode(25, false, bat, RecvMode.Realtime, RecvMode.OpenOnly))
        // From periodic to real time at 50 needs 55.
        assertEquals(RecvMode.Periodic, CalmRules.batteryMode(54, false, bat, RecvMode.Realtime, RecvMode.Periodic))
        assertEquals(RecvMode.Realtime, CalmRules.batteryMode(55, false, bat, RecvMode.Realtime, RecvMode.Periodic))
        // Down is at once.
        assertEquals(RecvMode.Periodic, CalmRules.batteryMode(49, false, bat, RecvMode.Realtime, RecvMode.Realtime))
    }

    @Test
    fun aMessageIsOnlyOfferedToBeReadWhenEverythingAllowsIt() {
        val on = CalmOptions(voice = true)
        fun ok(c: CalmOptions = on, secret: Boolean = false, d: Detail = Detail.Private, k: NKind = NKind.Private, hushed: Boolean = false, route: Boolean = true) = CalmRules.voiceAllowed(c, secret, d, k, hushed, route)
        assertTrue(ok())
        assertFalse("off by default", ok(CalmOptions()))
        assertFalse("a secret chat is never read", ok(secret = true))
        assertFalse("the words are hidden", ok(d = Detail.Hidden))
        assertFalse("a channel is not read", ok(k = NKind.Channel))
        assertTrue(ok(k = NKind.Group))
        assertFalse("quiet hours", ok(hushed = true))
        assertFalse("no headphones", ok(route = false))
        assertTrue("headphones not asked for", ok(CalmOptions(voice = true, voiceHeadset = false), route = false))
        assertTrue(CalmRules.routeOk(listOf(2, 8), false))
        assertFalse("the speaker of the phone is not a headset", CalmRules.routeOk(listOf(2), false))
        assertTrue(CalmRules.routeOk(emptyList(), true))
    }

    @Test
    fun theChannelOfAPersonChangesWithTheirChoiceAndTheirPatternsAreDistinct() {
        val a = CalmRules.personalChannel(5, "content://tone/1", 2)
        assertEquals(a, CalmRules.personalChannel(5, "content://tone/1", 2))
        assertNotEquals(a, CalmRules.personalChannel(5, "content://tone/2", 2))
        assertNotEquals(a, CalmRules.personalChannel(5, "content://tone/1", 3))
        assertNotEquals(a, CalmRules.personalChannel(6, "content://tone/1", 2))
        assertTrue(a.startsWith(CalmRules.personalPrefix(5)))
        assertEquals(CalmRules.PATTERNS.size, CalmRules.PATTERNS.map { it.toList() }.toSet().size)
        assertTrue(CalmRules.PATTERNS.first().isEmpty())
    }

    @Test
    fun vipsWordsAndPeopleAreKeptInTheSealedDataAndTheLimitsHold() {
        val l = TgLocal()
        l.setVip(7, true); l.setVip(8, true); l.setVip(8, false)
        assertTrue(l.isVip(7)); assertFalse(l.isVip(8))
        assertTrue(l.addKeyword("  Deadline ")); assertFalse("twice", l.addKeyword("deadline")); assertFalse("blank", l.addKeyword(" "))
        (1..CalmRules.MAX_KEYWORDS).forEach { l.addKeyword("w$it") }
        assertEquals(CalmRules.MAX_KEYWORDS, l.data.value.keywords.size)
        l.removeKeyword("deadline")
        assertFalse("deadline" in l.data.value.keywords)
        assertTrue(l.setPersonal(5, TgPersonal("content://t", 2, "Ada")))
        (100 until 100 + CalmRules.MAX_PERSONAL).forEach { l.setPersonal(it.toLong(), TgPersonal("", 1, "p$it")) }
        assertEquals(CalmRules.MAX_PERSONAL, l.data.value.personal.size)
        assertFalse("one more is refused", l.setPersonal(999, TgPersonal("", 1, "no")))
        assertTrue("a known person can change", l.setPersonal(5, TgPersonal("", 4, "Ada")))
        assertTrue("a plain choice takes it away", l.setPersonal(5, TgPersonal()))
        assertFalse(5L in l.data.value.personal)
        val back = TgLocalData.fromJson(l.data.value.toJson())
        assertEquals(l.data.value, back)
        assertEquals(setOf(7L), back.vips)
        // A file from before this batch has none of it and still reads.
        assertEquals(emptyList<String>(), TgLocalData.fromJson("""{"v":1}""").keywords)
    }

    @Test
    fun theNewPageHasARouteThatSurvivesATurnOfTheScreen() {
        assertEquals(TgRoute.Calm, TgRoute.decode(TgRoute.Calm.encode()))
    }
}
