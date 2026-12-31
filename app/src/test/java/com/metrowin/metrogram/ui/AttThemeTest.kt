package com.metrowin.metrogram.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttThemeTest {
    private fun parse(text: String) = parseAttheme(text.toByteArray())

    @Test fun valuesInEveryFormAndTheWallpaper() {
        val t = parse("windowBackgroundWhite=-16777216\r\nchat_inBubble=#102030\nchat_outBubble=#80102030\nWPS\nJPEGBYTES\nWPE\n")!!
        assertEquals(-16777216, t.colors["windowBackgroundWhite"])
        assertEquals(0xFF102030.toInt(), t.colors["chat_inBubble"])
        assertEquals(0x80102030.toInt(), t.colors["chat_outBubble"])
        assertEquals("JPEGBYTES\n", String(t.wallpaper!!))
        assertEquals(t.colors, parse(t.encodeColors())!!.colors)
    }

    @Test fun aHostileFileIsCutDownOrRefused() {
        val t = parse("junk\n=5\nchat_inBubble=zzz\nchat_outBubble=99999999999999\n../x=1\nchat_a=" + "1".repeat(1000) + "\nchat_ok=1\nWPS\n")!!
        assertEquals(mapOf("chat_ok" to 1), t.colors)
        assertNull(t.wallpaper)
        assertNull(parse("hello=1\n"))
        assertNull(parse(""))
        assertNull(parseAttheme(ByteArray(ATT_MAX_BYTES + 1)))
        assertNull(parse("chat_a=1\n".repeat(40_000)))
    }

    private fun assertReads(p: AttPalette) {
        assertTrue(contrast(p.foreground, p.background) >= 4.5f)
        assertTrue(contrast(p.foreground, p.surface) >= 4.5f)
        assertTrue(contrast(p.subtle, p.background) >= 4.5f)
        assertTrue(contrast(p.subtle, p.surface) >= 3f)
        assertTrue(contrast(p.accent, p.background) >= 3f)
        assertTrue(contrast(p.onAccent, p.accent) >= 3f)
        assertTrue(contrast(p.inText, p.inBubble) >= 4.5f)
        assertTrue(contrast(p.inTime, p.inBubble) >= 3f)
        assertTrue(contrast(p.outText, p.outBubble) >= 4.5f)
        assertTrue(contrast(p.outTime, p.outBubble) >= 3f)
        listOfNotNull(p.wallTop, p.wallBottom).forEach { assertTrue(contrast(p.foreground, it) >= 4.5f) }
    }

    @Test fun whateverTheThemeSaysEveryWordReads() {
        // Everything of one colour: white, black, the middle grey, and nothing but transparency.
        for (v in listOf("#ffffff", "#000000", "#808080", "#777777", "#00ff0000", "#ffff00")) {
            val keys = listOf(
                "windowBackgroundWhite", "windowBackgroundWhiteBlackText", "windowBackgroundWhiteGrayText", "windowBackgroundGray", "featuredStickers_addButton", "featuredStickers_buttonText",
                "chat_inBubble", "chat_outBubble", "chat_messageTextIn", "chat_messageTextOut", "chat_inTimeText", "chat_outTimeText", "chat_wallpaper", "chat_wallpaper_gradient_to",
            )
            assertReads(attPalette(parse(keys.joinToString("\n") { "$it=$v" })!!))
        }
    }

    @Test fun theBaseIsDecidedByThePageAndMissingColoursAreTheApps() {
        val dark = attPalette(parse("windowBackgroundWhite=#101418\nchat_outBubble=#2b5278")!!)
        assertTrue(dark.dark)
        assertEquals(Color(0xFF2B5278), dark.outBubble)
        assertEquals(DarkColors.foreground, dark.foreground)
        assertTrue(!attPalette(parse("chat_outBubble=#2b5278")!!).dark)
        assertReads(dark)
    }
}
