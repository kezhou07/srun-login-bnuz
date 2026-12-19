package com.kezhou07.srunlogin.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

object NetworkUtils {
    /**
     * Returns the Wi-Fi network currently in use. When mobile data is the
     * system default, the Wi-Fi network is still found through allNetworks.
     * A VPN can hide the underlying Wi-Fi transport from activeNetwork, so the
     * active network is checked first and then the full list.
     */
    fun wifiNetwork(context: Context): Network? {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager ?: return null
            val active = cm.activeNetwork
            if (active != null &&
                cm.getNetworkCapabilities(active)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            ) {
                return active
            }
            cm.allNetworks.firstOrNull { network ->
                cm.getNetworkCapabilities(network)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Binds this process to the current Wi-Fi network so every socket created
     * by the app (portal API, local IP probe, WebView, public IP lookup) goes
     * through Wi-Fi even when mobile data is enabled and is the default route.
     * Returns null and clears the binding when no Wi-Fi network is available.
     */
    fun bindProcessToWifi(context: Context): Network? {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager ?: return null
            val network = wifiNetwork(context)
            cm.bindProcessToNetwork(network)
            network
        } catch (e: Exception) {
            null
        }
    }

    /**
     * "Connected to Wi-Fi" is intentionally only the transport check.
     * Requiring NET_CAPABILITY_VALIDATED would disable login on a campus Wi-Fi
     * before the captive portal has authenticated it.
     */
    fun isWifiConnected(context: Context): Boolean {
        return wifiNetwork(context) != null
    }
}
