package com.metrowin.metrogram

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Android (ICU) reads "[:" with a later ":]" as a POSIX class and throws; the JVM of the tests does not, so the sources are looked at. */
class RegexIcuTest {
    @Test
    fun noAccidentalPosixClass() {
        val bad = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().filter { "Regex(" in it && Regex("\\[:(?![a-zA-Z^]+:]).*:]").containsMatchIn(it) }.map { "${f.name}: $it" }
        }.toList()
        assertEquals(emptyList<String>(), bad)
    }
}
