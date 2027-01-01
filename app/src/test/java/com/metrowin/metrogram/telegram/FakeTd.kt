package com.metrowin.metrogram.telegram

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import org.drinkless.tdlib.TdApi

/** A made-up TDLib: [push] says an update, [answer] decides the result of each function (Ok when it returns null). */
class FakeTd(var answer: (TdApi.Function<*>) -> TdApi.Object? = { null }) : TdGateway {
    private val queue = Channel<TdApi.Object>(Channel.UNLIMITED)
    override val updates: Flow<TdApi.Object> = queue.receiveAsFlow()
    val sent = mutableListOf<TdApi.Function<*>>()
    var closedAsked = false

    fun push(o: TdApi.Object) { queue.trySend(o) }
    fun auth(s: TdApi.AuthorizationState) = push(TdApi.UpdateAuthorizationState(s))

    override suspend fun send(function: TdApi.Function<*>): TdApi.Object {
        sent += function
        return answer(function) ?: if (function is TdApi.GetMe) TdApi.User().apply { firstName = "Ada"; lastName = "Lovelace" } else TdApi.Ok()
    }

    override fun close() { closedAsked = true; auth(TdApi.AuthorizationStateClosed()) }

    inline fun <reified T : TdApi.Function<*>> last(): T? = sent.filterIsInstance<T>().lastOrNull()
}

fun codeState(type: TdApi.AuthenticationCodeType = TdApi.AuthenticationCodeTypeSms(5), next: TdApi.AuthenticationCodeType? = TdApi.AuthenticationCodeTypeCall(5), timeout: Int = 60) =
    TdApi.AuthorizationStateWaitCode(TdApi.AuthenticationCodeInfo("+393331234567", type, next, timeout))

fun passwordState(hint: String = "pet") = TdApi.AuthorizationStateWaitPassword(hint, false, false, "")
fun err(code: Int, message: String) = TdApi.Error(code, message)

/** The provider keeps its folders in a static map, shared by all the tests of a process; each test has a cache folder of its own. To call before a test that hands out a file. */
fun forgetProviders() {
    (androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear()
}
