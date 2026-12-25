package com.aminechraibi.freellmapicompanion.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Dynamically detects the active local Wi-Fi / LAN IPv4 address without hardcoding.
 * Emits updates on network changes and DHCP renewals.
 */
class NetworkMonitor(private val context: Context) {

    fun getCurrentLocalIp(): String? {
        // Prefer the active ConnectivityManager LinkProperties first (most accurate on Android 10+)
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val active = cm?.activeNetwork
            val caps = active?.let { cm.getNetworkCapabilities(it) }
            val linkProps = active?.let { cm.getLinkProperties(it) }
            if (caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            ) {
                val ipv4 = linkProps?.linkAddresses
                    ?.map { it.address }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                if (ipv4 != null) return ipv4.hostAddress
            }
        }

        // Fallback: inspect wlan/eth/ap interfaces for site-local IPv4
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            interfaces
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .sortedByDescending { iface ->
                    when {
                        iface.name.startsWith("wlan") -> 3
                        iface.name.startsWith("eth") -> 2
                        iface.name.startsWith("ap") || iface.name.startsWith("swlan") -> 1
                        else -> 0
                    }
                }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }

    fun observeLocalIpChanges(): Flow<String?> = callbackFlow {
        trySend(getCurrentLocalIp())

        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            close()
            return@callbackFlow
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(getCurrentLocalIp())
            }

            override fun onLost(network: Network) {
                trySend(getCurrentLocalIp())
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
                trySend(getCurrentLocalIp())
            }
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()

        runCatching { cm.registerNetworkCallback(request, callback) }
        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()
}
