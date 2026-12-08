package com.metrowin.metrogram.lock

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** What the code of the lock is made of: digits only, or any characters. */
enum class LockKind { Pin, Password }

/** How long the app may stay out of sight before it asks for the code again. [Now] locks as soon as the screen is left. */
enum class AutoLock(val millis: Long) { Now(0), Minute(60_000), Five(300_000), Hour(3_600_000) }

/** The rules of the lock, pure so that they are tried on a computer without a phone. The lock keeps the screens closed; it does not encrypt anything by itself. */
object LockRules {
    /** Slow on purpose: a guess costs the same on every phone. */
    const val ITERATIONS = 120_000
    private const val SALT_BYTES = 16
    private const val HASH_BITS = 256

    /** The longest wait between two tries: an hour, never a wipe. */
    const val MAX_WAIT_SECONDS = 3600

    fun valid(kind: LockKind, secret: String): Boolean = when (kind) {
        LockKind.Pin -> secret.length in 4..16 && secret.all { it in '0'..'9' }
        LockKind.Password -> secret.length in 6..64
    }

    fun newSalt(random: SecureRandom = SecureRandom()) = ByteArray(SALT_BYTES).also(random::nextBytes)

    /** PBKDF2 with HMAC-SHA-256 of [secret] and [salt]. */
    fun hash(secret: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, HASH_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** Same time for every wrong guess (no early exit on the first byte). */
    fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    /** Seconds to wait before the next try after [fails] wrong ones in a row: none for the first four, then 30 s, 1, 5, 15 minutes, and an hour from then on. The data are never erased. */
    fun waitSeconds(fails: Int): Int = when {
        fails < 5 -> 0
        fails == 5 -> 30
        fails == 6 -> 60
        fails == 7 -> 300
        fails == 8 -> 900
        else -> MAX_WAIT_SECONDS
    }

    /** Whether the app locks when it comes back after [awayMillis] out of sight. */
    fun lockOnReturn(timeout: AutoLock, awayMillis: Long) = awayMillis >= timeout.millis
}
