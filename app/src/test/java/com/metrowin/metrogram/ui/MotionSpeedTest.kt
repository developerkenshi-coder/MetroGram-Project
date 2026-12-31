package com.metrowin.metrogram.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MotionSpeedTest {
    @Test
    fun onlyFastShortensTheDurations() {
        assertEquals(280, Motion.ms(280, Look.FULL))
        assertEquals(168, Motion.ms(280, Look.FAST))
        assertEquals(280, Motion.ms(280, Look.MINIMAL))
    }
}
