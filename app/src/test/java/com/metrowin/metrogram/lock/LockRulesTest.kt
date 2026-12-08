package com.metrowin.metrogram.lock

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the lock without a phone: what a code may be, the slow hash, the waits and the time away. */
class LockRulesTest {
    @Test
    fun aPinIsFourToSixteenDigitsAndAPasswordSixToSixtyFourCharacters() {
        assertTrue(LockRules.valid(LockKind.Pin, "1234"))
        assertTrue(LockRules.valid(LockKind.Pin, "1".repeat(16)))
        assertFalse(LockRules.valid(LockKind.Pin, "123"))
        assertFalse(LockRules.valid(LockKind.Pin, "1".repeat(17)))
        assertFalse(LockRules.valid(LockKind.Pin, "12a4"))
        assertFalse(LockRules.valid(LockKind.Pin, "12 4"))
        assertTrue(LockRules.valid(LockKind.Password, "abc def"))
        assertFalse(LockRules.valid(LockKind.Password, "short"))
        assertFalse(LockRules.valid(LockKind.Password, "x".repeat(65)))
    }

    @Test
    fun theHashDependsOnTheCodeAndOnTheSaltAndIsTheSameEveryTime() {
        val salt = ByteArray(16) { it.toByte() }
        val a = LockRules.hash("1234", salt, 1000)
        assertEquals(32, a.size)
        assertArrayEquals(a, LockRules.hash("1234", salt, 1000))
        assertFalse(LockRules.same(a, LockRules.hash("1235", salt, 1000)))
        assertFalse(LockRules.same(a, LockRules.hash("1234", ByteArray(16) { 9 }, 1000)))
        assertTrue(LockRules.same(a, LockRules.hash("1234", salt, 1000)))
    }

    @Test
    fun theSaltIsNewEachTime() {
        assertNotEquals(LockRules.newSalt().toList(), LockRules.newSalt().toList())
    }

    @Test
    fun theWaitGrowsAfterTheFourthWrongTryAndStopsAtAnHour() {
        assertEquals(listOf(0, 0, 0, 0), (1..4).map(LockRules::waitSeconds))
        assertEquals(listOf(30, 60, 300, 900, 3600), (5..9).map(LockRules::waitSeconds))
        assertEquals(3600, LockRules.waitSeconds(500))
    }

    @Test
    fun theAppLocksOnReturnOnlyAfterTheChosenTime() {
        assertTrue(LockRules.lockOnReturn(AutoLock.Now, 0))
        assertFalse(LockRules.lockOnReturn(AutoLock.Minute, 59_999))
        assertTrue(LockRules.lockOnReturn(AutoLock.Minute, 60_000))
        assertFalse(LockRules.lockOnReturn(AutoLock.Five, 4 * 60_000L))
        assertTrue(LockRules.lockOnReturn(AutoLock.Hour, 3_600_000L))
    }
}
