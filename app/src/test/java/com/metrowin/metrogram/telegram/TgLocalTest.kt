package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.lock.FakeCrypt
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the app keeps on the phone for the organization of chats: notes, labels, things to read later, exceptions, the file that seals them and its wipe. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TgLocalTest {
    private fun file() = File.createTempFile("local", ".dat").also { it.delete() }

    @Test
    fun whatGhostModeSawIsWrittenAndReadBack() {
        val data = TgLocalData(ghostSeen = mapOf(5L to setOf(11L, 12L), 7L to setOf(3L)))
        assertEquals(data.ghostSeen, TgLocalData.fromJson(data.toJson()).ghostSeen)
    }

    @Test
    fun noteIsKeptTrimmedAndBlankTakesItAway() {
        val l = TgLocal()
        assertTrue(l.setNote(5, "  call back  "))
        assertEquals("call back", l.note(5))
        l.setNote(5, "   ")
        assertEquals("", l.note(5))
        assertTrue(l.data.value.notes.isEmpty())
    }

    @Test
    fun labelsAreUniqueByNameAndGoWithTheirChats() {
        val l = TgLocal()
        val work = l.addLabel("Work", 3)!!
        assertNull(l.addLabel("work", 4))
        assertNull(l.addLabel("  ", 4))
        val home = l.addLabel("Home", 99)!!
        assertEquals(20, home.color)
        l.toggleLabel(7, work.id); l.toggleLabel(7, home.id)
        assertEquals(listOf("Work", "Home"), l.labelsOf(7).map { it.name })
        l.toggleLabel(7, home.id)
        assertEquals(listOf("Work"), l.labelsOf(7).map { it.name })
        l.removeLabel(work.id)
        assertTrue(l.labelsOf(7).isEmpty())
        assertTrue(l.data.value.chatLabels.isEmpty())
    }

    @Test
    fun noMoreThanTwentyLabels() {
        val l = TgLocal()
        repeat(25) { l.addLabel("l$it", 0) }
        assertEquals(TgLocal.MAX_LABELS, l.data.value.labels.size)
    }

    @Test
    fun readLaterReplacesTheSamePlaceAndKeepsTheSoonestFirst() {
        val l = TgLocal()
        l.readLater(1, 10, 3000, "Ada")
        val second = l.readLater(2, 0, 1000, "Bob")
        val again = l.readLater(1, 10, 2000, "Ada")
        assertEquals(listOf(second.id, again.id), l.data.value.later.map { it.id })
        assertEquals(2, l.data.value.later.size)
        l.doneLater(second.id)
        assertEquals(listOf(1L), l.data.value.later.map { it.chatId })
    }

    @Test
    fun anExceptionThatIsPlainIsNotKept() {
        val l = TgLocal()
        l.setPref(4, TgChatPref(sound = 2))
        assertEquals(2, l.pref(4).sound)
        l.setPref(4, TgChatPref())
        assertTrue(l.data.value.prefs.isEmpty())
    }

    @Test
    fun everythingSurvivesTheSealedFileAndTheTextOfTheFileIsNotPlain() {
        val f = file()
        val a = TgLocal(f, FakeCrypt())
        a.setNote(9, "secret plan")
        val lab = a.addLabel("Family", 5)!!
        a.toggleLabel(9, lab.id)
        a.readLater(9, 77, 5000, "Mum")
        a.setPref(9, TgChatPref(1, 2, 0))
        a.exempt(9, true)
        a.autoTranslate(9, true)
        a.setPinOrder(9, listOf(3, 1, 2))
        a.setArchiveRule(true)
        a.setSwipe(TgSwipe.Archive, TgSwipe.Pin)
        assertFalse("the words must not be readable in the file", f.readText().contains("secret plan"))
        val b = TgLocal(f, FakeCrypt())
        assertEquals(a.data.value, b.data.value)
        assertEquals("secret plan", b.note(9))
        assertTrue(9L in b.data.value.autoTranslate)
        assertEquals(TgSwipe.Archive, b.data.value.swipeLeft)
    }

    @Test
    fun aFileThatCannotBeReadIsAsEmptyAndTheNextChangeStartsANewOne() {
        val f = file()
        TgLocal(f, FakeCrypt()).setNote(1, "x")
        val broken = TgLocal(f, FakeCrypt(broken = true))
        assertTrue(broken.data.value.notes.isEmpty())
        val ok = TgLocal(f, FakeCrypt())
        ok.setNote(2, "y")
        assertEquals("y", TgLocal(f, FakeCrypt()).note(2))
    }

    @Test
    fun wipeTakesTheFileAndTheDataAway() {
        val f = file()
        val l = TgLocal(f, FakeCrypt())
        l.setNote(1, "x")
        assertTrue(f.exists())
        l.wipe()
        assertFalse(f.exists())
        assertEquals(TgLocalData(), l.data.value)
        assertNotNull(l.data.value)
    }

    @Test
    fun aFailedWriteIsReportedButTheChangeStillCounts() {
        val l = TgLocal(File("/nonexistent-dir/x.dat"), FakeCrypt())
        assertFalse(l.setNote(1, "x"))
        assertEquals("x", l.note(1))
    }
}
