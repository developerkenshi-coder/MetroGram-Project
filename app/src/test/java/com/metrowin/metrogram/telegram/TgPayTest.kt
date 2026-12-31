package com.metrowin.metrogram.telegram

import java.time.YearMonth
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TgPayTest {
    private val now = YearMonth.of(2026, 12)

    @Test fun aCardIsTakenOnlyWhenItCanBeRight() {
        assertNotNull(cardOf("4242 4242 4242 4242", "12/26", "123", today = now))
        assertNull(cardOf("4242 4242 4242 4241", "12/27", "123", today = now))
        assertNull(cardOf("4242424242424242", "11/26", "123", today = now))
        assertNull(cardOf("4242424242424242", "13/27", "123", today = now))
        assertNull(cardOf("4242424242424242", "12/27", "12", today = now))
        assertEquals("TgCard", cardOf("4242424242424242", "12/27", "123", today = now).toString())
    }

    @Test fun aCardGoesOnlyToTheHostOfTheProvider() {
        assertEquals("https://tgb.smart-glocal.com/cds/v1/tokenize/card", smartGlocalUrl("", false))
        assertNotNull(smartGlocalUrl("https://tgb.smart-glocal.com/cds/v1/tokenize/card", false))
        assertNull(smartGlocalUrl("http://tgb.smart-glocal.com/x", false))
        assertNull(smartGlocalUrl("https://smart-glocal.com.evil.example/x", false))
        assertNull(smartGlocalUrl("https://evil-smart-glocal.com/x", false))
        assertNull(smartGlocalUrl("https://a@tgb.smart-glocal.com/x", false))
    }

    @Test fun onlyTheTokenGoesToTelegram() {
        assertEquals("""{"type":"card","id":"tok_1"}""", stripeCredentials("""{"id":"tok_1","type":"card","card":{"last4":"4242"}}"""))
        assertEquals("""{"token":"t","type":"card"}""", smartGlocalCredentials("""{"status":"ok","data":{"token":"t"}}"""))
        assertNull(stripeCredentials("""{"error":{}}"""))
    }

    @Test fun moneyIsReadInItsOwnDecimals() {
        assertEquals("$12.34", payMoney(1234, "USD", Locale.US))
        assertEquals("¥500", payMoney(500, "JPY", Locale.US))
        assertEquals("★ 50", payMoney(50, "XTR"))
    }

    @Test fun anInvoiceLinkIsKnown() {
        assertNotNull(tmeOf("https://t.me/\$AbCd1234"))
        assertNotNull(tmeOf("https://t.me/invoice/AbCd1234"))
    }
}
