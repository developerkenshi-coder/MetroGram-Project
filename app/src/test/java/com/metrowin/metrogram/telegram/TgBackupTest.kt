package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.PassCrypt
import com.metrowin.metrogram.ui.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The backup of the choices: what goes in, what never does, and that a file put back gives the same state (the restore is proved here, not only the writing). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgBackupTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val pass = "correct horse battery"

    private fun filled(): TgLocal = TgLocal().also { l ->
        l.setNote(7, "private note")
        l.addLabel("Work", 4)
        l.toggleLabel(7, 1)
        l.setVip(9, true)
        l.addKeyword("invoice")
        l.readLater(7, 0, 100, "Ada")
    }

    @Test
    fun aBackupPutBackGivesTheSameStateOnAnEmptyPhone() {
        prefs("look").edit().putInt("accent", 5).putInt("theme", 2).apply()
        prefs("tgnotify").edit().putBoolean("x", true).putString("s", "v").putLong("l", 9L).putFloat("f", 1.5f).putStringSet("z", setOf("a", "b")).apply()
        val a = filled()
        val file = TgBackup.seal(context, a, pass, 1_000)
        // A phone with nothing, and a different value where the backup has one.
        PREFS_ALL.forEach { prefs(it).edit().clear().apply() }
        prefs("look").edit().putInt("accent", 1).apply()
        val b = TgLocal().also { it.readLater(1, 0, 5, "Other") }
        assertEquals(TgRestore.Restored, TgBackup.restore(context, b, file, pass))
        assertEquals("private note", b.note(7))
        assertEquals(listOf("Work"), b.data.value.labels.map { it.name })
        assertEquals(setOf(1), b.data.value.chatLabels[7])
        assertEquals(setOf(9L), b.data.value.vips)
        assertEquals(listOf("invoice"), b.data.value.keywords)
        assertEquals(5, prefs("look").getInt("accent", -1))
        assertEquals(2, prefs("look").getInt("theme", -1))
        assertEquals(5, Look.accent)
        assertTrue(prefs("tgnotify").getBoolean("x", false))
        assertEquals("v", prefs("tgnotify").getString("s", ""))
        assertEquals(9L, prefs("tgnotify").getLong("l", 0))
        assertEquals(1.5f, prefs("tgnotify").getFloat("f", 0f), 0f)
        assertEquals(setOf("a", "b"), prefs("tgnotify").getStringSet("z", null))
        // The things put aside for later are the ones of this phone, not the ones of the file.
        assertEquals(listOf("Other"), b.data.value.later.map { it.title })
    }

    @Test
    fun theLockTheSafetyChoicesAndTheProxiesNeverTravel() {
        prefs("tgsecurity").edit().putBoolean("biometric", true).apply()
        prefs("tgsafe").edit().putBoolean("panic", true).apply()
        prefs("tgproxy").edit().putBoolean("rotate", true).apply()
        val plain = String(TgBackup.write(context, filled(), 1))
        assertFalse(plain.contains("biometric")); assertFalse(plain.contains("panic")); assertFalse(plain.contains("rotate"))
        prefs("tgsecurity").edit().clear().apply()
        TgBackup.restore(context, TgLocal(), TgBackup.seal(context, filled(), pass, 1), pass)
        assertFalse(prefs("tgsecurity").contains("biometric"))
    }

    @Test
    fun theFileIsSealedAndTheNotesAreNotInItInTheClear() {
        val file = TgBackup.seal(context, filled(), pass, 1)
        assertTrue(PassCrypt.isSealed(file))
        assertFalse(String(file, Charsets.ISO_8859_1).contains("private note"))
    }

    @Test
    fun aWrongPassphraseOrAFileOfAnotherKindChangesNothing() {
        val file = TgBackup.seal(context, filled(), pass, 1)
        val b = TgLocal().also { it.setNote(1, "keep") }
        prefs("look").edit().putInt("accent", 3).apply()
        assertEquals(TgRestore.WrongPassphrase, TgBackup.restore(context, b, file, "another passphrase"))
        assertEquals(TgRestore.NotABackup, TgBackup.restore(context, b, "{}".toByteArray(), pass))
        // Sealed with the right passphrase but not a backup of this app.
        assertEquals(TgRestore.NotABackup, TgBackup.restore(context, b, PassCrypt.seal("{\"v\":1}".toByteArray(), pass), pass))
        assertEquals("keep", b.note(1))
        assertEquals(3, prefs("look").getInt("accent", -1))
    }

    private companion object { val PREFS_ALL = TgBackup.PREFS }
}
