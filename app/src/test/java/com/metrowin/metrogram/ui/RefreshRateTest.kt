package com.metrowin.metrogram.ui

import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager.ModeBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RefreshRateTest {
    private fun mode(id: Int, w: Int, fps: Float): Display.Mode = ModeBuilder.modeBuilder(id).setWidth(w).setHeight(2400).setRefreshRate(fps).build()

    @Test
    fun theFastestModeOfTheSameSize() {
        val now = mode(1, 1080, 60f)
        assertEquals(3, fastestMode(now, arrayOf(now, mode(2, 1080, 90f), mode(3, 1080, 120f), mode(4, 720, 144f))))
    }
}
