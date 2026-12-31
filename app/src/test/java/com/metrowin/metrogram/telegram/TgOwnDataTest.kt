package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.AtomicEncryptedFile
import com.metrowin.metrogram.security.Crypt
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TgOwnDataTest {
    @get:Rule val tmp = TemporaryFolder()

    private val crypt = object : Crypt {
        override fun encrypt(text: String) = "s:$text"
        override fun decrypt(sealed: String) = sealed.takeIf { it.startsWith("s:") }?.substring(2)
    }

    @Test fun damagedFileGivesTheWriteBeforeAndAWipedOneGivesNothing() {
        val f = File(tmp.root, "a.dat")
        val a = AtomicEncryptedFile(f, crypt, keepPrevious = true)
        a.write("one"); a.write("two")
        f.writeText("garbage")
        assertEquals("one", a.read())
        // The next write does not put the damaged file over the good copy.
        a.write("three")
        f.writeText("garbage")
        assertEquals("one", a.read())
        f.delete()
        assertNull(a.read())
        a.write("four"); a.write("five"); a.delete()
        assertTrue(tmp.root.listFiles()!!.none { it.name.startsWith("a.dat") && !it.name.endsWith(".bad") })
    }

    @Test fun operatorsLeaveTheWords() {
        val q = TgQuery.parse("pizza from:Ada prima:2026-01-31 type:photo after:soon http://x.y")
        assertEquals("pizza after:soon http://x.y", q.words)
        assertEquals("Ada", q.person)
        assertEquals(LocalDate.of(2026, 1, 31), q.before)
        assertNull(q.after)
        assertEquals(TgFind.Photo, q.kind)
    }

    @Test fun strengthAndCsv() {
        assertEquals(0, passStrength("aaaaaaaaaaaaaaaaaaaaaaaa"))
        assertEquals(2, passStrength("correct horse battery"))
        assertEquals("date,received,sent\n1970-01-02,3,1\n", activityCsv(TgActivityData(days = mapOf(1 to intArrayOf(3, 1)))))
    }

    @Test fun databaseIsSetAsideNeverDeletedOrOverwritten() {
        assertFalse(setAsideDatabase(tmp.root))
        repeat(2) { n ->
            File(tmp.root, "db").mkdirs(); File(tmp.root, "db/f").writeText("$n")
            assertTrue(setAsideDatabase(tmp.root))
        }
        assertEquals("0", File(tmp.root, "db.broken-1/f").readText())
        assertEquals("1", File(tmp.root, "db.broken-2/f").readText())
    }
}
