package com.metrowin.metrogram.security

import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real Android Keystore: what is kept at rest comes back only through [SecureStore], and a text that was changed or is not its own comes back as nothing. */
@RunWith(AndroidJUnit4::class)
class SecureStoreTest {
    @Test fun aTextComesBackAsItWas() {
        for (plain in listOf("hello", "", "perché ✓ 日本語 🎉", "x".repeat(10_000))) {
            val sealed = SecureStore.encrypt(plain)
            assertTrue("the Keystore gave nothing for a text of ${plain.length}", sealed.isNotEmpty())
            assertEquals(plain, SecureStore.decrypt(sealed))
        }
    }

    @Test fun theTextOnDiskIsNotThePlainTextAndEveryTimeIsDifferent() {
        val a = SecureStore.encrypt("secret words")
        val b = SecureStore.encrypt("secret words")
        assertTrue(!a.contains("secret"))
        assertNotEquals(a, b)
    }

    @Test fun aChangedTextOrOneThatIsNotItsOwnGivesNothing() {
        val bytes = Base64.decode(SecureStore.encrypt("keep this"), Base64.NO_WRAP)
        bytes[bytes.size - 1] = (bytes.last().toInt() xor 1).toByte()
        assertNull(SecureStore.decrypt(Base64.encodeToString(bytes, Base64.NO_WRAP)))
        assertNull(SecureStore.decrypt("not base 64 at all !!"))
        assertNull(SecureStore.decrypt(""))
        assertNull(SecureStore.decrypt(Base64.encodeToString(ByteArray(5), Base64.NO_WRAP)))
    }

    @Test fun theKeystoreVersionOfCryptIsTheSameStore() {
        assertEquals("one two", KeystoreCrypt.decrypt(KeystoreCrypt.encrypt("one two")))
    }
}
