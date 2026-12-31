package com.metrowin.metrogram.telegram

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

/** What Android knows about the network and TDLib does not see by itself. */
object TgNetwork {
    /** The kind of network as TDLib names it. */
    fun typeOf(wifi: Boolean, mobile: Boolean, roaming: Boolean): TdApi.NetworkType = when {
        wifi -> TdApi.NetworkTypeWiFi()
        mobile && roaming -> TdApi.NetworkTypeMobileRoaming()
        mobile -> TdApi.NetworkTypeMobile()
        else -> TdApi.NetworkTypeOther()
    }

    /** Tells TDLib when the network changes, so that it connects again at once instead of waiting for the old link to time out. */
    fun watch(app: Context, scope: CoroutineScope, s: TgSession, logged: Boolean = true) {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        // Undispatched: the calls leave in the order Android gave them ("no network" must never overtake "Wi-Fi").
        val teller = LinkTeller { type ->
            if (logged) ConnLog.add("network: ${type.javaClass.simpleName.removePrefix("NetworkType")}")
            scope.launch(start = CoroutineStart.UNDISPATCHED) { s.store.callTd(TdApi.SetNetworkType(type)) }
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) = teller.changed(
                network,
                typeOf(
                    c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
                    c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR), !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
                ),
            )

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                if (logged) ConnLog.add(if (blocked) "Android blocked the network" else "Android gave the network back")
                if (!blocked) teller.again()
            }

            override fun onLost(network: Network) = teller.lost()
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }.onSuccess { s.closed.invokeOnCompletion { runCatching { cm.unregisterNetworkCallback(callback) } } }
    }

    /** The data saver of Android is on and this link is one it counts. */
    fun dataSaver(app: Context): Boolean = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        cm.isActiveNetworkMetered && cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }.getOrDefault(false)
}

/** What of the news about the network is worth telling TDLib. */
internal class LinkTeller(private val tell: (TdApi.NetworkType) -> Unit) {
    private var link: Any? = null
    private var type: TdApi.NetworkType? = null

    /** Android says this often (signal, speed): only another link or another kind counts. */
    fun changed(network: Any, kind: TdApi.NetworkType) {
        if (network == link && kind.javaClass == type?.javaClass) return
        link = network
        type = kind
        tell(kind)
    }

    fun lost() { link = null; type = null; tell(TdApi.NetworkTypeNone()) }

    /** Android gave the network back (it takes it from an app out of sight): the link is the same, but TDLib must be told or it waits for its own long timer. */
    fun again() { type?.let(tell) }
}
