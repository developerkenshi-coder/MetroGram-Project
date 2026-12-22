package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class TgWaveTest {
    @Test fun samplesOfFiveBitsBecomeBars() {
        assertEquals(emptyList<Float>(), waveBars(null, 4))
        // 31, 0, 31, 0 … packed from the lowest bit: eight samples in five bytes.
        val wave = ByteArray(5).also { b -> for (s in 0 until 8 step 2) for (bit in s * 5 until s * 5 + 5) b[bit / 8] = (b[bit / 8].toInt() or (1 shl (bit % 8))).toByte() }
        assertEquals(listOf(1f, 0f, 1f, 0f, 1f, 0f, 1f, 0f), waveBars(wave, 8))
        assertEquals(listOf(1f, 1f, 1f, 1f), waveBars(wave, 4))
    }
}
