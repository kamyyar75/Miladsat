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
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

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
     * Combines active UDP discovery (G-MScreen ports 20000/25600/19999) with a fast
     * concurrent /24 TCP port sweep using Wi-Fi-bound sockets.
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

        val udpHits = discoverViaUdpBroadcast(prefix, localIp)
        if (udpHits.isNotEmpty()) {
            discovered.addAll(udpHits)
            emit(
                ScanProgress(
                    isScanning = true,
                    progress = 0.14f,
                    localIp = localIp,
                    isVpnActive = vpnOn,
                    devices = discovered.distinctBy { "${it.ipAddress}:${it.openPort}" }
                )
            )
        }

        val probePorts = listOf(
            20000 to ReceiverProtocol.GMSCREEN_TCP,
            8000 to ReceiverProtocol.GMSCREEN_TCP,
            2871 to ReceiverProtocol.GMSCREEN_TCP,
            19620 to ReceiverProtocol.GMSCREEN_TCP,
            80 to ReceiverProtocol.ENIGMA2_OPENWEBIF,
            8080 to ReceiverProtocol.ENIGMA2_OPENWEBIF,
            8085 to ReceiverProtocol.GMSCREEN_TCP,
            554 to ReceiverProtocol.DIRECT_STREAM
        )
        val semaphore = Semaphore(40)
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
            val progress = ((chunkIndex + 1).toFloat() / chunks.size.toFloat()).coerceIn(0.15f, 0.99f)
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
                    20000, 8000, 2871, 19620, 8085 -> "رسیور G-MScreen ($ip)"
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

    private fun discoverViaUdpBroadcast(prefix: String, localIp: String): List<DiscoveredDevice> {
        val hits = mutableListOf<DiscoveredDevice>()
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("satlink_lan_scan")
        runCatching {
            multicastLock?.setReferenceCounted(false)
            multicastLock?.acquire()

            // 1. Listen briefly on G-MScreen's native UDP broadcast port 25860 (108-byte XOR-0x5B beacons)
            runCatching {
                DatagramSocket(25860).use { beaconSock ->
                    beaconSock.reuseAddress = true
                    beaconSock.broadcast = true
                    wifiHelper.bindDatagramSocket(beaconSock)
                    beaconSock.soTimeout = 700
                    val buf = ByteArray(512)
                    val deadline = System.currentTimeMillis() + 900L
                    while (System.currentTimeMillis() < deadline) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try {
                            beaconSock.receive(pkt)
                            val senderIp = pkt.address?.hostAddress ?: continue
                            if (senderIp == localIp) continue
                            val raw = pkt.data.copyOf(pkt.length)
                            val decoded = GmScreenProtocolClient.decodeDiscoveryBytes(raw)
                            val label = if (decoded.isNotBlank()) {
                                "$decoded ($senderIp)"
                            } else {
                                "رسیور G-MScreen ($senderIp)"
                            }
                            hits.add(
                                DiscoveredDevice(
                                    ipAddress = senderIp,
                                    openPort = 20000,
                                    guessedProtocol = ReceiverProtocol.GMSCREEN_TCP,
                                    latencyMs = 5L,
                                    hostLabel = label
                                )
                            )
                        } catch (_: SocketTimeoutException) {
                            break
                        }
                    }
                }
            }

            // 2. Active UDP broadcast probe on 25860 / 20000 / 25600 / 19999
            DatagramSocket().use { sock ->
                sock.broadcast = true
                wifiHelper.bindDatagramSocket(sock)
                sock.soTimeout = 450
                val probes = listOf(
                    "G-MScreen_Discovery".toByteArray(StandardCharsets.UTF_8),
                    """Start0000023End<Command request="998" />""".toByteArray(StandardCharsets.UTF_8),
                    """Start0000016End{"request":"14"}""".toByteArray(StandardCharsets.UTF_8),
                    """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><Command request="14" />""".toByteArray(StandardCharsets.UTF_8)
                )
                val targets = listOf("255.255.255.255", "$prefix.255")
                val udpPorts = listOf(25860, 20000, 25600, 19999)
                targets.forEach { target ->
                    val addr = InetAddress.getByName(target)
                    udpPorts.forEach { port ->
                        probes.forEach { payload ->
                            runCatching { sock.send(DatagramPacket(payload, payload.size, addr, port)) }
                        }
                    }
                }

                val deadline = System.currentTimeMillis() + 650L
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                        val senderIp = pkt.address?.hostAddress ?: continue
                        if (senderIp == localIp) continue
                        val raw = pkt.data.copyOf(pkt.length)
                        val decoded = GmScreenProtocolClient.decodeDiscoveryBytes(raw)
                            .ifBlank { GmScreenProtocolClient.decodePayloadBytes(raw) }
                        val label = if (decoded.contains("ProductName", true)) {
                            "رسیور G-MScreen ($senderIp)"
                        } else if (decoded.isNotBlank() && decoded.length < 40) {
                            "$decoded ($senderIp)"
                        } else {
                            "رسیور شناسایی‌شده ($senderIp)"
                        }
                        hits.add(
                            DiscoveredDevice(
                                ipAddress = senderIp,
                                openPort = 20000,
                                guessedProtocol = ReceiverProtocol.GMSCREEN_TCP,
                                latencyMs = 10L,
                                hostLabel = label
                            )
                        )
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                }
            }
        }
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock.release()
        }
        return hits.distinctBy { it.ipAddress }
    }
}

data class ScanProgress(
    val isScanning: Boolean = false,
    val progress: Float = 0f,
    val localIp: String? = null,
    val isVpnActive: Boolean = false,
    val devices: List<DiscoveredDevice> = emptyList()
)
