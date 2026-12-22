package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgGraphTest {
    @Test fun readsTheLinesOfAGraph() {
        val lines = graphLines("""{"columns":[["x",1,2,3],["y0",4,5,6]],"names":{"y0":"Joined"},"colors":{"y0":"GREEN#5FB641"}}""")
        assertEquals(listOf(TgLine("Joined", "5FB641", listOf(4f, 5f, 6f))), lines)
    }

    @Test fun givesNoLineForWhatIsNotAGraph() = assertTrue(graphLines("nope").isEmpty())
}
