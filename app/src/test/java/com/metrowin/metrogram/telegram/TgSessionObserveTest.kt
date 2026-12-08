package com.metrowin.metrogram.telegram

import com.metrowin.metrogram.security.TgKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Test

/** Whoever listens to the updates (notifications, tile, shortcuts) must not miss the first ones: it registers before the client starts. */
class TgSessionObserveTest {
    @Test
    fun anObserverRegisteredInAttachSeesTheUpdatesThatWereWaitingFromTheStart() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val td = FakeTd()
        // Ready is already there when the session is made, as with a client that starts very fast.
        td.auth(TdApi.AuthorizationStateReady())
        val seen = mutableListOf<TdApi.Object>()
        TgSession(scope, TgParams(1, "hash", "/db", "/files", "en", "P", "1", "1"), TgKey(ByteArray(32), fresh = false), {}, { td }, attach = { it.observe { u -> seen += u } })
        assertEquals(listOf(TdApi.AuthorizationStateReady::class.java), seen.filterIsInstance<TdApi.UpdateAuthorizationState>().map { it.authorizationState.javaClass })
        scope.cancel()
    }
}
