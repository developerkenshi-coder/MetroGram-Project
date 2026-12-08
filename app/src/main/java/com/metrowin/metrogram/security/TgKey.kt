package com.metrowin.metrogram.security

import java.io.File
import java.security.SecureRandom
import java.util.Base64

/** The key of the database of TDLib: [bytes] and whether it is new (then whatever database lies there is of no use and is to be wiped). */
class TgKey(val bytes: ByteArray, val fresh: Boolean)

/**
 * The key of the encrypted database of TDLib: 32 random bytes made on the first start and kept only encrypted by the Keystore, never in
 * the clear on disk. When the file cannot be read (the key of the Keystore is gone) a new key is made: the old database cannot be opened without the old one.
 * Null when the key cannot be kept (the Keystore cannot encrypt): TDLib is not started with a key that would be lost.
 */
class TgKeyStore(file: File, crypt: Crypt = KeystoreCrypt, private val random: SecureRandom = SecureRandom()) {
    private val sealed = AtomicEncryptedFile(file, crypt)

    fun load(): TgKey? {
        if (sealed.exists()) {
            val old = sealed.read()?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
            if (old != null && old.size == SIZE) return TgKey(old, fresh = false)
        }
        val bytes = ByteArray(SIZE).also(random::nextBytes)
        if (!sealed.write(Base64.getEncoder().encodeToString(bytes))) return null
        return TgKey(bytes, fresh = true)
    }

    private companion object { const val SIZE = 32 }
}
