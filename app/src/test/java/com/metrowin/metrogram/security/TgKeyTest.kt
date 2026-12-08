package com.metrowin.metrogram.security

import java.io.File
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The key of the database: random, 32 bytes, kept only sealed by the cipher (the Keystore in the app), read back the same. */
class TgKeyTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A cipher that does not read like the text it was given (reversed, marked), and can be made to fail. */
    private class Fake(var broken: Boolean = false, var cannotEncrypt: Boolean = false) : Crypt {
        override fun encrypt(plain: String) = if (cannotEncrypt) "" else "sealed:" + plain.reversed()
        override fun decrypt(text: String): String? = if (broken || !text.startsWith("sealed:")) null else text.removePrefix("sealed:").reversed()
    }

    private fun store(crypt: Crypt, file: File = File(tmp.root, "tdlib.key")) = TgKeyStore(file, crypt)

    @Test
    fun firstStartMakesAKeyOf32BytesAndTheNextStartReadsTheSame() {
        val crypt = Fake()
        val first = store(crypt).load()!!
        assertEquals(32, first.bytes.size)
        assertTrue(first.fresh)
        val second = store(crypt).load()!!
        assertFalse(second.fresh)
        assertArrayEquals(first.bytes, second.bytes)
    }

    @Test
    fun theFileNeverHoldsTheKeyInTheClear() {
        val file = File(tmp.root, "tdlib.key")
        val key = store(Fake(), file).load()!!
        val text = file.readText()
        assertFalse(text.contains(Base64.getEncoder().encodeToString(key.bytes)))
        assertTrue(text.startsWith("sealed:"))
        assertEquals(listOf("tdlib.key"), tmp.root.list()!!.toList())
    }

    @Test
    fun twoStartsOnTwoPhonesGiveTwoKeys() {
        val a = store(Fake(), File(tmp.root, "a")).load()!!.bytes
        val b = store(Fake(), File(tmp.root, "b")).load()!!.bytes
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun aKeyThatCannotBeReadMakesANewOneAndSaysTheDatabaseIsToBeWiped() {
        val crypt = Fake()
        val old = store(crypt).load()!!
        crypt.broken = true
        val next = store(crypt).load()!!
        assertTrue(next.fresh)
        assertFalse(old.bytes.contentEquals(next.bytes))
    }

    @Test
    fun withoutAKeystoreThereIsNoKeyAndNothingIsWritten() {
        val file = File(tmp.root, "tdlib.key")
        assertNull(store(Fake(cannotEncrypt = true), file).load())
        assertFalse(file.exists())
        assertNotNull(store(Fake(), file).load())
    }
}
