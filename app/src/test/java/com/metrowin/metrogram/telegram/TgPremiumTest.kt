package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TgPremiumTest {
    @After fun back() = TgPremium.reset()

    private fun flag(on: Boolean) = TgPremium.option(TdApi.UpdateOption("is_premium", TdApi.OptionValueBoolean(on)))

    @Test
    fun onlyTelegramSaysWhoHasPremiumAndTheLimitsGoWithIt() {
        TgPremium.reset()
        assertFalse(TgPremium.on.value)
        flag(true)
        TgPremium.option(TdApi.UpdateOption("message_caption_length_max", TdApi.OptionValueInteger(4096)))
        assertTrue(TgPremium.on.value)
        assertEquals(4000L shl 20, TgOut.MAX_BYTES)
        assertEquals(4096, TgStore.MAX_CAPTION)
        TgPremium.reset()
        assertEquals(2000L shl 20, TgOut.MAX_BYTES)
        assertEquals(1024, TgStore.MAX_CAPTION)
    }

    @Test
    fun refusalsForPremiumAndForLimitsAreToldApart() {
        fun of(m: String) = TgErrors.of(TdApi.Error(400, m))
        assertEquals(TgError.NeedsPremium, of("PREMIUM_ACCOUNT_REQUIRED"))
        assertEquals(TgError.Limit, of("DIALOG_FILTERS_TOO_MUCH"))
        assertEquals(TgError.Limit, of("CHANNELS_TOO_MUCH"))
        assertEquals(TgError.Privacy, of("USER_CHANNELS_TOO_MUCH"))
    }

    @Test
    fun allChatsMovesOnlyWithPremium() {
        assertEquals(listOf(1, 2) to 1, movedFolders(listOf(1, 2), 0, 0, 1, premium = true))
        assertNull(movedFolders(listOf(1, 2), 0, 0, 1, premium = false))
        assertEquals(listOf(2, 1) to 0, movedFolders(listOf(1, 2), 0, 1, 1, premium = false))
    }

    @Test
    fun aCustomEmojiIsWrittenAsAMark() {
        val t = TgMarks.parse("a [🙂](tg://emoji?id=42)")
        assertEquals("a 🙂", t.text)
        assertEquals(42L, (t.entities.single().type as TdApi.TextEntityTypeCustomEmoji).customEmojiId)
    }

    @Test
    fun aMovingPhotoIsSquareAndShort() {
        assertTrue(animatedPhotoOk(640, 640, 8_000))
        assertFalse(animatedPhotoOk(640, 480, 8_000))
        assertFalse(animatedPhotoOk(640, 640, 11_000))
    }
}
