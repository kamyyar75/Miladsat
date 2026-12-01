package com.example.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory

class WifiNetworkHelper(private val context: Context) {

    fun isVpnActive(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return runCatching {
            cm.allNetworks.any { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            }
        }.getOrDefault(false)
    }

    fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return runCatching {
            cm.allNetworks.any { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrDefault(false)
    }

    fun findWifiNetwork(): Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return runCatching {
            cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            } ?: cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrNull()
    }

    fun getWifiSocketFactory(): SocketFactory? {
        return findWifiNetwork()?.socketFactory
    }

    fun bindDatagramSocket(socket: java.net.DatagramSocket) {
        runCatching { findWifiNetwork()?.bindSocket(socket) }
    }

    fun createLanSocket(ip: String, port: Int, connectTimeoutMs: Int, readTimeoutMs: Int): Socket {
        val isPrivateLan = ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")
        val wifiFactory = if (isPrivateLan) getWifiSocketFactory() else null
        val socket = runCatching { wifiFactory?.createSocket() }.getOrNull() ?: Socket()
        return try {
            socket.connect(InetSocketAddress(ip, port), connectTimeoutMs)
            socket.soTimeout = readTimeoutMs
            socket
        } catch (e: Throwable) {
            runCatching { socket.close() }
            // Fallback to default socket if Wi-Fi-bound socket failed due to policy
            if (wifiFactory != null) {
                val fallback = Socket()
                try {
                    fallback.connect(InetSocketAddress(ip, port), connectTimeoutMs)
                    fallback.soTimeout = readTimeoutMs
                    fallback
                } catch (e2: Throwable) {
                    runCatching { fallback.close() }
                    throw e2
                }
            } else {
                throw e
            }
        }
    }
}
