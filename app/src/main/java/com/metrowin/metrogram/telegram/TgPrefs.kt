package com.metrowin.metrogram.telegram

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** What the user chose about the media, kept in preferences (one number, nothing private). The default is [TgAuto.Tap]: nothing big comes down by itself. */
object TgPrefs {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("tgmedia", Context.MODE_PRIVATE)

    fun auto(context: Context): TgAuto = TgAuto.entries.getOrNull(prefs(context).getInt("auto", 0)) ?: TgAuto.Tap

    fun chooseAuto(context: Context, auto: TgAuto) { prefs(context).edit().putInt("auto", auto.ordinal).apply() }

    /** True when the phone is on Wi-Fi (or a wired link) and the link is not marked as metered. Needs only the permission to look at the network state, which asks nothing. */
    fun onWifi(context: Context): Boolean = runCatching {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)
}
