package com.metrowin.metrogram.telegram

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test

class TgLinkTellerTest {
    @Test fun aNetworkGivenBackIsToldAgain() {
        val told = mutableListOf<TdApi.NetworkType>()
        val t = LinkTeller { told += it }
        t.again()
        t.changed("a", TdApi.NetworkTypeWiFi())
        t.changed("a", TdApi.NetworkTypeWiFi())
        assertEquals(1, told.size)
        t.again()
        assertEquals(2, told.size)
        t.lost()
        t.again()
        assertEquals(3, told.size)
    }
}
