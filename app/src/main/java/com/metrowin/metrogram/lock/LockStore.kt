package com.metrowin.metrogram.lock

import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/** The answer to a try at the code: it opened, it was wrong, or it must wait [seconds] before another try. */
sealed interface LockCheck {
    data object Ok : LockCheck
    data class Wrong(val waitSeconds: Int) : LockCheck
    data class Wait(val seconds: Int) : LockCheck

    /** The lock file cannot be read (the key of the Keystore is gone): only leaving the account opens the app again. */
    data object Broken : LockCheck
}

/**
 * The code of the lock, kept as a slow salted hash (see [LockRules]) inside a file that the Keystore key encrypts: the code is never on disk, not even hashed in the clear,
 * and the count of wrong tries sits in the same file, so that closing the app does not give new tries. Once the tries pass four the app only makes the person wait.
 */
class LockStore(private val file: File, crypt: Crypt, private val random: SecureRandom = SecureRandom(), private val now: () -> Long = System::currentTimeMillis) {
    private class Data(val kind: LockKind, val iterations: Int, val salt: ByteArray, val hash: ByteArray, val fails: Int, val until: Long)

    private val sealed = AtomicEncryptedFile(file, crypt)
    private val b64 = Base64.getEncoder()

    fun exists() = sealed.exists()

    private fun read(): Data? = runCatching {
        val p = sealed.read()!!.split('|')
        check(p[0] == "v1")
        Data(LockKind.valueOf(p[1]), p[2].toInt(), Base64.getDecoder().decode(p[3]), Base64.getDecoder().decode(p[4]), p[5].toInt(), p[6].toLong())
    }.getOrNull()

    private fun write(d: Data) = sealed.write("v1|${d.kind}|${d.iterations}|${b64.encodeToString(d.salt)}|${b64.encodeToString(d.hash)}|${d.fails}|${d.until}")

    /** The kind of code in use, or null when there is none (or it cannot be read). */
    fun kind(): LockKind? = read()?.kind

    /** Puts a new code; false when it is not valid or cannot be kept. */
    fun set(kind: LockKind, secret: String): Boolean {
        if (!LockRules.valid(kind, secret)) return false
        val salt = LockRules.newSalt(random)
        return write(Data(kind, LockRules.ITERATIONS, salt, LockRules.hash(secret, salt), 0, 0))
    }

    fun remove() { file.delete() }

    /** Seconds still to wait before a try is let through (0 when none), without counting a try. */
    fun waitLeft(): Int {
        val d = read() ?: return 0
        val t = now()
        val until = minOf(d.until, t + LockRules.MAX_WAIT_SECONDS * 1000L)
        return if (t < until) ((until - t + 999) / 1000).toInt() else 0
    }

    fun check(secret: String): LockCheck {
        val d = read() ?: return LockCheck.Broken
        val t = now()
        // A clock turned back must not shorten the wait.
        val until = minOf(d.until, t + LockRules.MAX_WAIT_SECONDS * 1000L)
        if (t < until) return LockCheck.Wait(((until - t + 999) / 1000).toInt())
        if (LockRules.same(LockRules.hash(secret, d.salt, d.iterations), d.hash)) {
            if (d.fails != 0) write(Data(d.kind, d.iterations, d.salt, d.hash, 0, 0))
            return LockCheck.Ok
        }
        val fails = d.fails + 1
        val wait = LockRules.waitSeconds(fails)
        write(Data(d.kind, d.iterations, d.salt, d.hash, fails, if (wait == 0) 0 else t + wait * 1000L))
        return LockCheck.Wrong(wait)
    }
}
