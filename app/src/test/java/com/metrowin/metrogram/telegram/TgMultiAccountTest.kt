package com.metrowin.metrogram.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.metrowin.metrogram.security.Crypt
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** More than one account: a new one never costs the first, its sign in can always be given up, and each keeps its own data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgMultiAccountTest {
    private val plain = object : Crypt { override fun encrypt(plain: String) = "x" + plain; override fun decrypt(text: String) = text.removePrefix("x") }
    private val dir = Files.createTempDirectory("multi").toFile()

    @After fun end() {
        TgAccountBook.reset { TgAccountBook(File(it.noBackupFilesDir, TgAccountBook.FILE), com.metrowin.metrogram.security.KeystoreCrypt) }
        dir.deleteRecursively()
    }

    private fun book(f: File = File(dir, "accounts.dat")) = TgAccountBook(f, plain)

    @Test
    fun theWayBackFromANewAccountStaysAfterARestart() {
        book().apply { setName(0, "Ada"); setSignedIn(0, true); add() }
        val again = book()
        assertEquals(1, again.active())
        assertEquals(0, again.data.value.returnSlot())
        again.setSignedIn(1, true)
        assertNull(again.data.value.returnSlot())
    }

    @Test
    fun theWayBackGoesToTheAccountOneCameFrom() {
        val b = TgAccountBook()
        b.setSignedIn(0, true)
        b.add(); b.setSignedIn(1, true)
        b.add()
        assertEquals(1, b.data.value.returnSlot())
        b.remove(2)
        assertEquals(1, b.active())
    }

    @Test
    fun leavingAnAccountOpensASignedInOne() {
        val b = TgAccountBook()
        b.add(); b.add() // 0 and 2 wait, 1 is signed in
        b.setSignedIn(1, true)
        b.activate(2)
        b.remove(2)
        assertEquals(1, b.active())
    }

    @Test
    fun aListWrittenBeforeTheSignInWasKeptStillLeadsBack() {
        val f = File(dir, "accounts.dat")
        // The list of the version that trapped the person: a second account opened, never signed in.
        f.writeText("""x{"v":1,"active":1,"slots":[{"s":0,"n":""},{"s":1,"n":""}]}""")
        assertEquals(0, book(f).data.value.returnSlot())
    }

    @Test
    fun aListThatCannotBeReadIsSaidSo() {
        val f = File(dir, "accounts.dat")
        assertFalse(book(f).unreadable)
        f.writeText("garbage")
        assertTrue(book(f).unreadable)
    }

    @Test
    fun eachAccountKeepsItsOwnDataAndLosesOnlyItsOwn() {
        val names = listOf("local.dat", "local.dat.prev", "media.dat", "local-1.dat", "local-1.dat.prev", "rich-1.dat", "activity-2.dat", "templates.dat")
        names.forEach { File(dir, it).writeText("d") }
        assertEquals("local.dat", TgAccountBook.dataName("local.dat", 0))
        assertEquals("local-1.dat", TgAccountBook.dataName("local.dat", 1))
        TgAccountBook.erase(dir, 1)
        assertEquals(listOf("activity-2.dat", "local.dat", "local.dat.prev", "media.dat", "templates.dat"), dir.list()!!.sorted())
        TgAccountBook.sweep(dir, listOf(TgSlot(0, "")))
        assertEquals(listOf("local.dat", "local.dat.prev", "media.dat", "templates.dat"), dir.list()!!.sorted())
    }

    @Test
    fun addingAnAccountAndGivingUpLeavesTheFirstAsItWas() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = context.noBackupFilesDir
        TgAccountBook.reset { TgAccountBook(File(dir, "accounts.dat"), plain) }
        TgAccountBook.of(context).apply { setName(0, "Ada"); setSignedIn(0, true) }
        val db = File(TgAccountBook.dir(root, 0), "db").apply { mkdirs() }
        val first = listOf(File(db, "td.binlog"), TgAccountBook.keyFile(root, 0), File(root, "local.dat"))
        first.forEach { it.writeText("first") }

        assertTrue(Telegram.addAccount(context))
        assertEquals(1, TgAccountBook.of(context).active())
        assertEquals(File(root, "local-1.dat"), TgAccountBook.dataFile(context, "local.dat"))
        File(root, "local-1.dat").writeText("second")

        assertTrue(Telegram.cancelSignIn(context))
        assertEquals(TgAccountsData(0, listOf(TgSlot(0, "Ada", true)), 0), TgAccountBook.of(context).data.value)
        first.forEach { assertEquals("first", it.readText()) }
        assertFalse(File(root, "local-1.dat").exists())
        assertFalse(Telegram.cancelSignIn(context))
        first.forEach { it.delete() }
    }

    @Test
    fun switchingBetweenSignedInAccountsDropsNeither() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        TgAccountBook.reset { TgAccountBook(File(dir, "accounts.dat"), plain) }
        TgAccountBook.of(context).apply { setSignedIn(0, true); add(); setSignedIn(1, true) }
        assertTrue(Telegram.switchTo(context, 0))
        assertTrue(Telegram.switchTo(context, 1))
        assertEquals(listOf(0, 1), TgAccountBook.of(context).slots().map { it.slot })
    }
}
