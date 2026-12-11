package com.metrowin.metrogram.security

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A file sealed with a passphrase (exports of chats and backups, ideas 64 and 65). The key is made from the passphrase with PBKDF2-HMAC-SHA256 ([ROUNDS] rounds, a random salt of 16 bytes per file),
 * the data are sealed with AES-256-GCM (random IV of 12 bytes, tag of 128 bits) and the header is authenticated too, so a changed header or a changed byte opens nothing.
 *
 * Layout: `MGPC` (4 bytes) | version (1) | kdf (1: PBKDF2-HMAC-SHA256) | rounds (int, 4) | salt (16) | iv (12) | ciphertext and tag.
 * The number of rounds is in the file, so a later version can raise it and still read the old files; a file that asks for fewer than [MIN_ROUNDS] or more than [MAX_ROUNDS] is refused.
 * scrypt is not in the platform, and a library for it would be one more thing to trust: PBKDF2 with this many rounds is what the platform has.
 */
object PassCrypt {
    const val ROUNDS = 600_000
    const val MIN_ROUNDS = 100_000
    const val MAX_ROUNDS = 5_000_000
    const val MIN_PASSPHRASE = 8
    private const val VERSION = 1
    private const val KDF_PBKDF2_SHA256 = 1
    private const val SALT = 16
    private const val IV = 12
    private const val HEADER = 4 + 1 + 1 + 4 + SALT + IV
    private val MAGIC = byteArrayOf('M'.code.toByte(), 'G'.code.toByte(), 'P'.code.toByte(), 'C'.code.toByte())
    private val random = SecureRandom()

    fun acceptable(passphrase: String) = passphrase.length >= MIN_PASSPHRASE

    /** True when [data] starts like a file of this format (it may still not open). */
    fun isSealed(data: ByteArray) = data.size > HEADER && data.copyOfRange(0, 4).contentEquals(MAGIC)

    private fun key(passphrase: String, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, rounds, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    /** [plain] sealed with [passphrase]; the passphrase must be [acceptable]. */
    fun seal(plain: ByteArray, passphrase: String, rounds: Int = ROUNDS): ByteArray {
        require(acceptable(passphrase)) { "passphrase too short" }
        require(rounds in MIN_ROUNDS..MAX_ROUNDS)
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val head = ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION.toByte()).put(KDF_PBKDF2_SHA256.toByte()).putInt(rounds).put(salt).put(iv).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(passphrase, salt, rounds), GCMParameterSpec(128, iv)); updateAAD(head, 0, HEADER - IV) }
        return head + cipher.doFinal(plain)
    }

    /** What [seal] made of a file, or null: wrong passphrase, a changed file, a file of another kind or of a version this one does not know. */
    fun open(data: ByteArray, passphrase: String): ByteArray? = runCatching {
        if (!isSealed(data) || data[4].toInt() != VERSION || data[5].toInt() != KDF_PBKDF2_SHA256) return null
        val rounds = ByteBuffer.wrap(data, 6, 4).int
        if (rounds !in MIN_ROUNDS..MAX_ROUNDS) return null
        val salt = data.copyOfRange(10, 10 + SALT)
        val iv = data.copyOfRange(10 + SALT, HEADER)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(passphrase, salt, rounds), GCMParameterSpec(128, iv)); updateAAD(data, 0, HEADER - IV) }
        cipher.doFinal(data, HEADER, data.size - HEADER)
    }.getOrNull()
}
