package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.ui.featherOut
import com.metrowin.metrogram.ui.stepped
import org.junit.Assert.assertEquals
import org.junit.Test

class TgWpTest {
    @Test fun tilesFillTheGridWithoutOverlap() {
        // Small, medium, small, wide: the second small one goes in the hole under the first.
        assertEquals(listOf(0 to 0, 1 to 0, 3 to 0, 0 to 2), packTiles(listOf(1 to 1, 2 to 2, 1 to 1, 4 to 2)))
    }

    @Test fun aTileMovedTakesThePlaceAndTheGroupOfTheOther() {
        val moved = TgTileLayout(groups = mapOf(3L to "work")).moved(listOf(1, 2, 3), 1, 3)
        assertEquals(listOf(2L, 3L, 1L), moved.sorted(listOf(1, 2, 3)))
        assertEquals("work", moved.groups[1])
        assertEquals(TgTileSize.Wide, moved.resized(1).size(1))
    }

    @Test fun stepsAndFeather() {
        assertEquals(200, stepped(101, 100, 500))
        assertEquals(500, stepped(480, 300, 500))
        assertEquals(0f, featherOut(0.4f, 1f), 0f)
        assertEquals(0.8f, featherOut(0.4f, 0f), 0.001f)
        assertEquals(1f, featherOut(1f, 1f), 0f)
    }
}
