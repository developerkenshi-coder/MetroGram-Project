package com.metrowin.metrogram.telegram

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The smart downloads wait for Wi-Fi and the charger, and only a look at the line starts them: nothing else tells the line that the charger was plugged in or that a Wi-Fi came.
 * This calls [wake] at both (and at a change of what the network can do, as "not metered" is known after the network is up), until [closed] ends.
 */
class TgSmartWake(app: Context, scope: CoroutineScope, closed: Job, wake: () -> Unit) {
    init {
        val power = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = wake() }
        ContextCompat.registerReceiver(app, power, IntentFilter(Intent.ACTION_POWER_CONNECTED), ContextCompat.RECEIVER_NOT_EXPORTED)
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val net = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = wake()
        }
        runCatching { cm.registerDefaultNetworkCallback(net) }
        scope.launch {
            closed.join()
            runCatching { app.unregisterReceiver(power) }
            runCatching { cm.unregisterNetworkCallback(net) }
        }
    }
}
