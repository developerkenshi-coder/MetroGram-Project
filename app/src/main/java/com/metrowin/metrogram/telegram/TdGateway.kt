package com.metrowin.metrogram.telegram

import kotlin.coroutines.resume
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/** What the launcher needs of TDLib, so that the screens are tried with a made-up one. One collector of [updates]: the session. */
interface TdGateway {
    /** Everything TDLib says on its own (authorization, connection, later chats and messages), in order, from the moment the client exists. */
    val updates: Flow<TdApi.Object>

    /** The answer to [function]: its result, or a [TdApi.Error]. */
    suspend fun send(function: TdApi.Function<*>): TdApi.Object

    /** Asks TDLib to close; [TdApi.AuthorizationStateClosed] comes as an update when it is done. */
    fun close()
}

/** The real TDLib (`libtdjni.so`). Its log is switched off before the client exists: nothing of TDLib is written to a file or to the system log. */
class RealTdGateway : TdGateway {
    private val queue = Channel<TdApi.Object>(Channel.UNLIMITED)
    override val updates: Flow<TdApi.Object> = queue.receiveAsFlow()
    private val client: Client

    init {
        runCatching {
            Client.execute(TdApi.SetLogVerbosityLevel(0))
            Client.execute(TdApi.SetLogStream(TdApi.LogStreamEmpty()))
        }
        client = Client.create({ queue.trySend(it) }, null, null)
    }

    override suspend fun send(function: TdApi.Function<*>): TdApi.Object = suspendCancellableCoroutine { cont ->
        client.send(function) { if (cont.isActive) cont.resume(it) }
    }

    override fun close() {
        client.send(TdApi.Close(), null)
    }
}
