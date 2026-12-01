package com.example.data.network

import android.content.Context
import android.net.wifi.WifiManager
import com.example.data.model.DiscoveredDevice
import com.example.data.model.ReceiverProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

class LanScanner(
    private val context: Context,
    private val wifiHelper: WifiNetworkHelper = WifiNetworkHelper(context)
) {

    fun getLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.orEmpty().lowercase()
                // Skip VPN tun/ppp interfaces so we discover the real Wi-Fi LAN subnet
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("wg")) continue
                for (addr in intf.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
            null
        }.getOrNull()
    }

    /**
     * Scans the local /24 subnet concurrently on G-MScreen (20000, 8000), OpenWebif (80, 8080),
     * and RTSP (554) ports, using Wi-Fi-bound sockets to avoid VPN capture when possible.
     */
    fun scanLan(): Flow<ScanProgress> = flow {
        val localIp = getLocalIpv4Address()
        val vpnOn = wifiHelper.isVpnActive()
        if (localIp == null) {
            emit(
                ScanProgress(
                    isScanning = false,
                    progress = 1f,
                    localIp = null,
                    isVpnActive = vpnOn,
                    devices = emptyList()
                )
            )
            return@flow
        }

        val prefix = localIp.substringBeforeLast(".")
        val discovered = mutableListOf<DiscoveredDevice>()
        emit(
            ScanProgress(
                isScanning = true,
                progress = 0.05f,
                localIp = localIp,
                isVpnActive = vpnOn,
                devices = emptyList()
            )
        )

        sendUdpDiscoveryBroadcast(prefix)

        val probePorts = listOf(
            20000 to ReceiverProtocol.GMSCREEN_TCP,
            8000 to ReceiverProtocol.GMSCREEN_TCP,
            80 to ReceiverProtocol.ENIGMA2_OPENWEBIF,
            8080 to ReceiverProtocol.ENIGMA2_OPENWEBIF,
            554 to ReceiverProtocol.DIRECT_STREAM
        )
        val semaphore = Semaphore(36)
        val hosts = (1..254).map { "$prefix.$it" }.filter { it != localIp }

        val batchSize = 32
        val chunks = hosts.chunked(batchSize)
        chunks.forEachIndexed { chunkIndex, batch ->
            val batchHits = coroutineScope {
                batch.map { targetIp ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            probeHost(targetIp, probePorts)
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            discovered.addAll(batchHits)
            val progress = ((chunkIndex + 1).toFloat() / chunks.size.toFloat()).coerceIn(0.1f, 0.99f)
            emit(
                ScanProgress(
                    isScanning = true,
                    progress = progress,
                    localIp = localIp,
                    isVpnActive = vpnOn,
                    devices = discovered.distinctBy { "${it.ipAddress}:${it.openPort}" }
                )
            )
        }

        emit(
            ScanProgress(
                isScanning = false,
                progress = 1f,
                localIp = localIp,
                isVpnActive = vpnOn,
                devices = discovered.distinctBy { "${it.ipAddress}:${it.openPort}" }
            )
        )
    }.flowOn(Dispatchers.IO)

    private fun probeHost(
        ip: String,
        ports: List<Pair<Int, ReceiverProtocol>>
    ): DiscoveredDevice? {
        for ((port, proto) in ports) {
            val start = System.currentTimeMillis()
            val open = runCatching {
                wifiHelper.createLanSocket(ip, port, connectTimeoutMs = 200, readTimeoutMs = 200).use { true }
            }.getOrDefault(false)
            if (open) {
                val rtt = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val label = when (port) {
                    20000, 8000 -> "رسیور G-MScreen ($ip)"
                    554 -> "سرور استریم RTSP ($ip)"
                    else -> "رسیور تحت شبکه ($ip)"
                }
                return DiscoveredDevice(
                    ipAddress = ip,
                    openPort = port,
                    guessedProtocol = proto,
                    latencyMs = rtt,
                    hostLabel = label
                )
            }
        }
        return null
    }

    private fun sendUdpDiscoveryBroadcast(prefix: String) {
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("satlink_lan_scan")
        runCatching {
            multicastLock?.setReferenceCounted(false)
            multicastLock?.acquire()
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.soTimeout = 250
                val probeBytes = "G-MScreen_Discovery".toByteArray()
                val targets = listOf("255.255.255.255", "$prefix.255")
                targets.forEach { target ->
                    runCatching {
                        val addr = InetAddress.getByName(target)
                        sock.send(DatagramPacket(probeBytes, probeBytes.size, addr, 20000))
                    }
                }
            }
        }
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock.release()
        }
    }
}

data class ScanProgress(
    val isScanning: Boolean = false,
    val progress: Float = 0f,
    val localIp: String? = null,
    val isVpnActive: Boolean = false,
    val devices: List<DiscoveredDevice> = emptyList()
)
