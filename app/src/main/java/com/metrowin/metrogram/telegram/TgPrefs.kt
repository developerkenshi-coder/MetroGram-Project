package com.metrowin.metrogram.telegram

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.metrowin.metrogram.BuildConfig

/** What the user chose about the media, kept in preferences (one number, nothing private). The default is [TgAuto.Tap]: nothing big comes down by itself. */
object TgPrefs {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("tgmedia", Context.MODE_PRIVATE)

    fun auto(context: Context): TgAuto = TgAuto.entries.getOrNull(prefs(context).getInt("auto", 0)) ?: TgAuto.Tap

    fun chooseAuto(context: Context, auto: TgAuto) { prefs(context).edit().putInt("auto", auto.ordinal).apply() }

    /** The proxy changes by itself when the one in use is blocked (off until the person turns it on, in the page of the proxies). */
    fun rotateProxy(context: Context): Boolean = context.applicationContext.getSharedPreferences("tgproxy", Context.MODE_PRIVATE).getBoolean("rotate", false)

    fun chooseRotateProxy(context: Context, on: Boolean) { context.applicationContext.getSharedPreferences("tgproxy", Context.MODE_PRIVATE).edit().putBoolean("rotate", on).apply() }

    /** Telegram API keys: from BuildConfig (local.properties) if present, or from SharedPreferences ("tgkeys") if user saved them in-app. */
    fun apiId(context: Context): Int {
        if (BuildConfig.TELEGRAM_API_ID > 0) return BuildConfig.TELEGRAM_API_ID
        return context.applicationContext.getSharedPreferences("tgkeys", Context.MODE_PRIVATE).getInt("api_id", 0)
    }

    fun apiHash(context: Context): String {
        if (BuildConfig.TELEGRAM_API_HASH.isNotBlank()) return BuildConfig.TELEGRAM_API_HASH
        return context.applicationContext.getSharedPreferences("tgkeys", Context.MODE_PRIVATE).getString("api_hash", "").orEmpty()
    }

    fun saveApiKeys(context: Context, apiId: Int, apiHash: String) {
        context.applicationContext.getSharedPreferences("tgkeys", Context.MODE_PRIVATE).edit()
            .putInt("api_id", apiId)
            .putString("api_hash", apiHash.trim())
            .apply()
    }

    fun clearApiKeys(context: Context) {
        context.applicationContext.getSharedPreferences("tgkeys", Context.MODE_PRIVATE).edit()
            .remove("api_id")
            .remove("api_hash")
            .apply()
    }

    /** True when the phone is on Wi-Fi (or a wired link) and the link is not marked as metered. Needs only the permission to look at the network state, which asks nothing. */
    fun onWifi(context: Context): Boolean = runCatching {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)

    /** The kind of network now: Wi-Fi, mobile, or mobile abroad (roaming). Needs only the permission to look at the network state. */
    fun net(context: Context): TgNet {
        if (onWifi(context)) return TgNet.Wifi
        return runCatching {
            val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)) TgNet.Roaming else TgNet.Mobile
        }.getOrDefault(TgNet.Mobile)
    }

    /** True while the phone is on a charger (a sticky broadcast: no permission, no receiver). */
    fun charging(context: Context): Boolean = runCatching {
        val i = context.applicationContext.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        (i?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }.getOrDefault(false)
}
