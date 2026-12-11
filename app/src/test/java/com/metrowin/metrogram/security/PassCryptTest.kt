package com.metrowin.metrogram.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassCryptTest {
    private val plain = "ciao, è tutto qui".toByteArray()
    private val fast = PassCrypt.MIN_ROUNDS

    @Test fun roundTripWithTheRightPassphrase() {
        val s = PassCrypt.seal(plain, "correct horse", fast)
        assertTrue(PassCrypt.isSealed(s))
        assertArrayEquals(plain, PassCrypt.open(s, "correct horse"))
    }

    @Test fun theDefaultRoundsWork() {
        assertArrayEquals(plain, PassCrypt.open(PassCrypt.seal(plain, "correct horse"), "correct horse"))
    }

    @Test fun aWrongPassphraseOpensNothing() {
        assertNull(PassCrypt.open(PassCrypt.seal(plain, "correct horse", fast), "correct hors3"))
    }

    @Test fun everyFileHasItsOwnSaltAndIv() {
        val a = PassCrypt.seal(plain, "correct horse", fast)
        val b = PassCrypt.seal(plain, "correct horse", fast)
        assertNotEquals(a.toList(), b.toList())
    }

    @Test fun aChangedByteAnywhereOpensNothing() {
        val s = PassCrypt.seal(plain, "correct horse", fast)
        for (i in listOf(0, 4, 5, 6, 12, 30, 40, s.size - 1)) {
            val t = s.copyOf().also { it[i] = (it[i] + 1).toByte() }
            assertNull("byte $i", PassCrypt.open(t, "correct horse"))
        }
        assertNull(PassCrypt.open(s.copyOf(s.size - 1), "correct horse"))
    }

    @Test fun theNumberOfRoundsIsReadFromTheFileAndBounded() {
        val s = PassCrypt.seal(plain, "correct horse", fast)
        assertEquals(fast, java.nio.ByteBuffer.wrap(s, 6, 4).int)
        // A file that asks for an absurd number of rounds is refused before any work is done.
        val greedy = s.copyOf().also { java.nio.ByteBuffer.wrap(it, 6, 4).putInt(Int.MAX_VALUE) }
        assertNull(PassCrypt.open(greedy, "correct horse"))
    }

    @Test fun aShortPassphraseIsNotAccepted() {
        assertFalse(PassCrypt.acceptable("short"))
        assertTrue(runCatching { PassCrypt.seal(plain, "short", fast) }.isFailure)
    }

    @Test fun textThatIsNotOurFormatIsNotSealed() {
        assertFalse(PassCrypt.isSealed("{\"a\":1}".toByteArray()))
        assertNull(PassCrypt.open("{\"a\":1}".toByteArray(), "correct horse"))
    }
}
