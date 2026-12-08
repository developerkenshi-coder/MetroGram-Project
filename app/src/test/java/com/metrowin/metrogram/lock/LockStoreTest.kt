package com.metrowin.metrogram.lock

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The code kept as a slow hash in a sealed file: right, wrong, the waits, no wipe, nothing of the code on disk. */
class LockStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val clock = Clock()
    private fun store(crypt: FakeCrypt = FakeCrypt()) = lockStore(tmp.root, clock, crypt)

    @Test
    fun theRightCodeOpensAndTheWrongOneDoesNot() {
        val s = store()
        assertTrue(s.set(LockKind.Pin, "4711"))
        assertEquals(LockKind.Pin, s.kind())
        assertEquals(LockCheck.Ok, s.check("4711"))
        assertEquals(LockCheck.Wrong(0), s.check("0000"))
    }

    @Test
    fun aCodeThatIsNotValidIsNotKept() {
        val s = store()
        assertFalse(s.set(LockKind.Pin, "12"))
        assertFalse(s.exists())
    }

    @Test
    fun theFileNeverHoldsTheCodeNorItsHashInTheClear() {
        store().set(LockKind.Password, "correct horse")
        val text = File(tmp.root, "applock.key").readText()
        assertFalse(text.contains("correct horse"))
        assertTrue(text.startsWith("sealed:"))
        assertFalse(text.contains("Password|"))
    }

    @Test
    fun fiveWrongTriesMakeTheNextOnesWaitAndTheWaitSurvivesARestart() {
        val s = store()
        s.set(LockKind.Pin, "4711")
        repeat(4) { assertEquals(LockCheck.Wrong(0), s.check("0000")) }
        assertEquals(LockCheck.Wrong(30), s.check("0000"))
        // The right code does not skip the wait.
        assertEquals(LockCheck.Wait(30), s.check("4711"))
        clock.now += 10_000
        assertEquals(LockCheck.Wait(20), store().check("4711"))
        assertEquals(20, store().waitLeft())
        clock.now += 20_000
        assertEquals(LockCheck.Ok, store().check("4711"))
        assertEquals(0, store().waitLeft())
    }

    @Test
    fun theCountIsKeptAcrossInstancesAndClearedByTheRightCode() {
        store().apply { set(LockKind.Pin, "4711"); repeat(3) { check("0000") } }
        assertEquals(LockCheck.Wrong(0), store().check("0000"))
        assertEquals(LockCheck.Wrong(30), store().check("0000"))
        clock.now += 31_000
        assertEquals(LockCheck.Ok, store().check("4711"))
        // Counted again from zero.
        repeat(4) { assertEquals(LockCheck.Wrong(0), store().check("0000")) }
    }

    @Test
    fun manyWrongTriesOnlyMakeAWaitOfAnHourAndNeverEraseAnything() {
        val s = store()
        s.set(LockKind.Pin, "4711")
        repeat(30) { clock.now += 3_700_000; s.check("0000") }
        assertTrue(s.exists())
        assertEquals(LockCheck.Wait(3600), s.check("4711"))
        clock.now += 3_601_000
        assertEquals(LockCheck.Ok, s.check("4711"))
    }

    @Test
    fun aClockTurnedBackDoesNotLengthenOrShortenTheWaitPastAnHour() {
        val s = store()
        s.set(LockKind.Pin, "4711")
        repeat(9) { clock.now += 3_700_000; s.check("0000") }
        clock.now -= 10_000_000
        assertEquals(3600, s.waitLeft())
    }

    @Test
    fun aLockFileThatCannotBeReadIsSaidToBeBrokenAndOpensNothing() {
        val crypt = FakeCrypt()
        val s = store(crypt)
        s.set(LockKind.Pin, "4711")
        crypt.broken = true
        assertEquals(LockCheck.Broken, s.check("4711"))
        assertNull(s.kind())
        assertTrue(s.exists())
    }

    @Test
    fun removingTheLockLeavesNoFile() {
        val s = store()
        s.set(LockKind.Pin, "4711")
        s.remove()
        assertFalse(s.exists())
    }
}
