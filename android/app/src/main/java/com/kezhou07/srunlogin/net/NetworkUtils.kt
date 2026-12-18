package com.kezhou07.srunlogin.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

object NetworkUtils {
    /**
     * "Connected to Wi-Fi" is intentionally only the transport check.
     * Requiring NET_CAPABILITY_VALIDATED would disable login on a campus Wi-Fi
     * before the captive portal has authenticated it.
     */
    fun isWifiConnected(context: Context): Boolean {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager ?: return false
            val active = cm.activeNetwork
            val activeCaps = active?.let { cm.getNetworkCapabilities(it) }
            if (activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                return true
            }
            // A VPN can hide the underlying Wi-Fi transport from the active
            // network. Fall back to inspecting all current networks.
            cm.allNetworks.any { network ->
                cm.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        } catch (e: Exception) {
            false
        }
    }
}
