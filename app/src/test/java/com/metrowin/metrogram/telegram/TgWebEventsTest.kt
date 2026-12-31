package com.metrowin.metrogram.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TgWebEventsTest {
    private fun read(type: String, data: Map<String, String> = emptyMap(), pay: Boolean = false, game: Boolean = false, keyboard: Boolean = false) = TgWebEvents.read(type, { data[it].orEmpty() }, pay, game, keyboard)

    @Test
    fun aPageSaysOnlyWhatItsKindMay() {
        assertEquals("link" to "https://t.me/durov", read("web_app_open_tg_link", mapOf("path_full" to "/durov")))
        assertNull(read("web_app_open_tg_link", mapOf("path_full" to "@evil.example")))
        assertNull(read("web_app_open_link", mapOf("url" to "intent://x")))
        assertNull(read("web_app_data_send", mapOf("data" to "a")))
        assertEquals("data" to "a", read("web_app_data_send", mapOf("data" to "a"), keyboard = true))
        assertNull(read("share_score"))
        assertEquals("share" to "share_score", read("share_score", game = true))
        assertNull(read("web_app_open_invoice", mapOf("slug" to "abc"), pay = true))
    }

    @Test
    fun linksOfMiniAppsAndGamesAreRead() {
        listOf("https://t.me/gamee/tower", "https://t.me/gamee?startapp=1", "https://t.me/gamee?startapp", "https://t.me/gamebot?game=karate", "tg://resolve?domain=gamee&appname=tower").forEach {
            assertEquals(TgTme.Internal(it), tmeOf(it))
        }
        assertNull(tmeOf("https://t.me/durov/123"))
    }
}
