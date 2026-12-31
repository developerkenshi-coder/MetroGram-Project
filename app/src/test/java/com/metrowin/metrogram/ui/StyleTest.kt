package com.metrowin.metrogram.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleTest {
    @Test
    fun textReadsInEveryLookWithEveryAccent() {
        ThemeStyle.entries.forEach { style ->
            listOf(true, false).forEach { dark ->
                MetroAccents.forEach { accent ->
                    val c = styleColors(style, dark, accent)
                    listOf(c.background, c.surface).forEach { page ->
                        assertTrue("$style $dark $accent ink", contrast(c.foreground, page) >= 4.5f)
                        assertTrue("$style $dark $accent subtle", contrast(c.subtle, page) >= 4.5f)
                    }
                    if (style != ThemeStyle.Classic) assertTrue("$style $accent on accent", contrast(inkOnAccent(style, accent), accent) >= 2.8f)
                }
            }
        }
    }

    @Test
    fun classicIsUntouched() {
        assertEquals(DarkColors, styleColors(ThemeStyle.Classic, true, Color.Red))
        assertEquals(LightColors, styleColors(ThemeStyle.Classic, false, Color.Red))
        assertEquals(FontWeight.Light, ThemeStyle.Classic.weight(FontWeight.Light))
        assertEquals(Color.White, inkOnAccent(ThemeStyle.Classic, Color.Yellow))
    }
}
