package com.metrowin.metrogram.telegram

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The player says why a file did not play, instead of doing nothing. */
class TgPlayerTest {
    @After fun end() = TgPlayer.stop()

    @Test fun aFileThatIsNotThereIsAnErrorForThatFileAndNotASilentNothing() {
        TgPlayer.toggle(7, File(System.getProperty("java.io.tmpdir"), "metrogram-gone-${System.nanoTime()}.oga").path)
        val s = TgPlayer.state.value
        assertEquals(7, s.fileId)
        assertEquals(TgPlayError.Missing, s.error)
        assertFalse(s.playing)
        TgPlayer.clearError()
        assertNull(TgPlayer.state.value.error)
        assertEquals(0, TgPlayer.state.value.fileId)
    }

    @Test fun anEmptyFileIsMissingToo() {
        val f = File.createTempFile("metrogram", ".oga")
        try {
            TgPlayer.toggle(8, f.path)
            assertEquals(TgPlayError.Missing, TgPlayer.state.value.error)
        } finally { f.delete() }
    }
}
