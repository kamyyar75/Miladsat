package com.example.data.network

import android.util.Xml
import com.example.data.model.ChannelItem
import com.example.data.model.ReceiverProfile
import com.example.data.model.RemoteKey
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

enum class GmWireFraming(val label: String) {
    START_7_END_JSON("Start7+End-JSON"),
    START_7_END_XML("Start7+End-XML"),
    START_4_XML("Start4-XML"),
    GCDH_16_LE_JSON("GCDH16-LE-JSON"),
    GCDH_16_BE_XML("GCDH16-BE-XML")
}

/**
 * Real G-MScreen / ALi / MediaStar (MS-V600, etc.) / StarMax / Viark / CryptoBox TCP socket client (port 20000).
 * Implements the exact 15-byte "Start%07dEnd" framing (JSON & XML), 16-byte "GCDH" responses,
 * ZLIB/GZIP decompression, persistent session management, and 30-channel batched pagination.
 */
class GmScreenProtocolClient(
    private val wifiHelper: WifiNetworkHelper? = null
) : ReceiverClient {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 3000
        private const val READ_TIMEOUT_MS = 2800
        private const val CHANNEL_BATCH_SIZE = 30
        private const val MAX_CHANNELS = 600
    }

    private data class PersistentSession(
        val ip: String,
        val port: Int,
        val socket: Socket,
        val input: BufferedInputStream
    ) {
        val isAlive: Boolean
            get() = !socket.isClosed && socket.isConnected && !socket.isInputShutdown && !socket.isOutputShutdown

        fun closeQuietly() {
            runCatching { socket.close() }
        }
    }

    private val sessionMutex = Mutex()
    private var activeSession: PersistentSession? = null
    private val detectedFramingByEndpoint = ConcurrentHashMap<String, GmWireFraming>()

    @Volatile
    var lastDiagnosticNote: String = ""
        private set

    override suspend fun disconnect() {
        sessionMutex.withLock {
            activeSession?.closeQuietly()
            activeSession = null
        }
    }

    private fun framingFor(profile: ReceiverProfile): GmWireFraming =
        detectedFramingByEndpoint["${profile.ipAddress}:${profile.controlPort}"]
            ?: GmWireFraming.START_7_END_JSON

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    activeSession?.closeQuietly()
                    activeSession = null

                    var session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)

                    // Drain any passive greeting packet if STB sends one on connect
                    val passiveGreeting = readPassiveBannerLocked(session)
                    if (passiveGreeting.isNotBlank()) {
                        lastDiagnosticNote = "Greeting: ${passiveGreeting.take(120)}"
                    }

                    // Negotiate framing: try Start%07dEnd JSON first (MediaStar/ALi standard), then XML & fallbacks
                    for (framing in GmWireFraming.entries) {
                        val probes = buildHandshakePayloads(framing)
                        for (payload in probes) {
                            val reply = runCatching {
                                sendRawPayloadLocked(session, payload, framing, expectReply = true)
                            }.getOrNull().orEmpty()

                            if (reply.isNotBlank()) {
                                detectedFramingByEndpoint["${profile.ipAddress}:${profile.controlPort}"] = framing
                                lastDiagnosticNote = "فریم ${framing.label}: ${reply.take(160)}"
                                val model = extractModelName(reply) ?: "G-MScreen (${framing.label})"
                                return@runCatching model
                            }
                        }
                        // Reset socket cleanly before testing next framing
                        activeSession?.closeQuietly()
                        activeSession = null
                        session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    }

                    lastDiagnosticNote = "پورت ${profile.controlPort} باز شد اما هندشیک پاسخی نداد."
                    if (session.isAlive) "رسیور متصل (TCP:${profile.controlPort})" else error("اتصال قطع شد")
                }
            }
        }

    suspend fun runDiagnostics(profile: ReceiverProfile): String = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val sb = StringBuilder()
            val portsToCheck = listOf(20000, 8000, 80, 8080, 554, 49152, 8085)
            val openPorts = mutableListOf<Int>()
            for (p in portsToCheck) {
                val ok = runCatching {
                    (wifiHelper?.createLanSocket(profile.ipAddress, p, 450, 450)
                        ?: Socket().apply { connect(InetSocketAddress(profile.ipAddress, p), 450) }).use { true }
                }.getOrDefault(false)
                if (ok) openPorts.add(p)
            }
            sb.append("پورت‌های باز: ${if (openPorts.isEmpty()) "هیچ‌کدام" else openPorts.joinToString(", ")}\n")

            val targetPort = if (profile.controlPort in openPorts) profile.controlPort else openPorts.firstOrNull { it == 20000 || it == 8000 }
            if (targetPort != null) {
                for (framing in GmWireFraming.entries) {
                    runCatching {
                        val sock = wifiHelper?.createLanSocket(profile.ipAddress, targetPort, 1500, 1500)
                            ?: Socket().apply {
                                connect(InetSocketAddress(profile.ipAddress, targetPort), 1500)
                                soTimeout = 1500
                            }
                        sock.use { s ->
                            val input = BufferedInputStream(s.getInputStream())
                            val passive = readPassiveRawLocked(s, input)
                            if (passive.isNotEmpty()) {
                                sb.append("Passive(${passive.size}B): ${toHexPreview(passive)}\n")
                            }
                            val payload = buildHandshakePayloads(framing).first()
                            val packet = encodeFrame(payload, framing)
                            s.getOutputStream().write(packet)
                            s.getOutputStream().flush()
                            val decoded = readFramedResponse(input)
                            if (decoded.isNotBlank()) {
                                sb.append("${framing.label} -> ${decoded.take(110)}\n")
                            } else {
                                sb.append("${framing.label} -> بدون پاسخ\n")
                            }
                        }
                    }.onFailure { e ->
                        sb.append("${framing.label} -> خطا: ${e.javaClass.simpleName}\n")
                    }
                }
            }
            val report = sb.toString().trim()
            lastDiagnosticNote = report
            report
        }
    }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    var session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    val allChannels = mutableListOf<ChannelItem>()

                    // Ensure login handshake on this session first
                    runCatching {
                        sendRawPayloadLocked(session, buildHandshakePayloads(framing).first(), framing, expectReply = true)
                    }

                    // Strategy 1: Batched fetch with detected framing (0..29, 30..59, ...)
                    var from = 0
                    while (from < MAX_CHANNELS) {
                        val to = from + CHANNEL_BATCH_SIZE - 1
                        val payload = buildChannelBatchPayload(framing, from, to)
                        val reply = sendWithReconnectLocked(profile, activeSession ?: session, payload, framing)
                        if (from == 0 && reply.isNotBlank()) {
                            lastDiagnosticNote = "پاسخ شبکه (${framing.label}): ${reply.take(150)}"
                        }
                        val batch = parseAnyChannelPayload(reply, profile)
                        if (batch.isEmpty()) break
                        allChannels.addAll(batch)
                        if (batch.size < CHANNEL_BATCH_SIZE / 2) break
                        from += CHANNEL_BATCH_SIZE
                    }

                    // Strategy 2: If Strategy 1 returned 0 channels, try both JSON & XML Start7+End variants
                    if (allChannels.isEmpty()) {
                        val candidateAttempts = listOf(
                            GmWireFraming.START_7_END_JSON to """{"request":"0","FromIndex":"0","ToIndex":"29"}""",
                            GmWireFraming.START_7_END_JSON to """{"request":0,"FromIndex":0,"ToIndex":29}""",
                            GmWireFraming.START_7_END_JSON to """{"request":"0"}""",
                            GmWireFraming.START_7_END_XML to buildCommandXml(0, "<FromIndex>0</FromIndex><ToIndex>29</ToIndex>"),
                            GmWireFraming.START_7_END_XML to buildCommandXml(0, "<TvState>0</TvState><FromIndex>0</FromIndex><ToIndex>29</ToIndex>"),
                            GmWireFraming.START_4_XML to buildCommandXml(0, "<FromIndex>0</FromIndex><ToIndex>29</ToIndex>")
                        )
                        for ((tryFraming, reqPayload) in candidateAttempts) {
                            session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                            runCatching {
                                sendRawPayloadLocked(session, buildHandshakePayloads(tryFraming).first(), tryFraming, expectReply = true)
                            }
                            val reply = runCatching {
                                sendWithReconnectLocked(profile, activeSession ?: session, reqPayload, tryFraming)
                            }.getOrNull().orEmpty()
                            if (reply.isNotBlank()) {
                                lastDiagnosticNote = "پاسخ (${tryFraming.label}): ${reply.take(150)}"
                            }
                            val parsed = parseAnyChannelPayload(reply, profile)
                            if (parsed.isNotEmpty()) {
                                detectedFramingByEndpoint["${profile.ipAddress}:${profile.controlPort}"] = tryFraming
                                allChannels.addAll(parsed)
                                // Continue paging if full batch arrived
                                if (parsed.size >= CHANNEL_BATCH_SIZE / 2) {
                                    var nextFrom = parsed.size
                                    while (nextFrom < MAX_CHANNELS) {
                                        val nextTo = nextFrom + CHANNEL_BATCH_SIZE - 1
                                        val nextPayload = buildChannelBatchPayload(tryFraming, nextFrom, nextTo)
                                        val nextReply = runCatching {
                                            sendWithReconnectLocked(profile, activeSession ?: session, nextPayload, tryFraming)
                                        }.getOrNull().orEmpty()
                                        val nextBatch = parseAnyChannelPayload(nextReply, profile)
                                        if (nextBatch.isEmpty()) break
                                        allChannels.addAll(nextBatch)
                                        if (nextBatch.size < CHANNEL_BATCH_SIZE / 2) break
                                        nextFrom += CHANNEL_BATCH_SIZE
                                    }
                                }
                                break
                            }
                        }
                    }

                    allChannels.distinctBy { "${it.number}_${it.id}_${it.name}" }
                }
            }
        }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)

                    // Probe known G-MScreen / ALi / MediaStar signal & status request IDs
                    val payloads = buildSignalProbePayloads(framing)
                    var lastRawReply = ""
                    for (payload in payloads) {
                        val reply = runCatching {
                            sendWithReconnectLocked(profile, activeSession ?: session, payload, framing)
                        }.getOrNull().orEmpty()
                        if (reply.isNotBlank()) {
                            lastRawReply = reply
                            val parsed = parseSignalPayload(reply)
                            if (parsed != null) return@runCatching parsed
                        }
                    }

                    if (lastRawReply.isNotBlank()) {
                        lastDiagnosticNote = "پاسخ سیگنال نامشخص: ${lastRawReply.take(140)}"
                    }
                    throw IllegalStateException("پاسخی از تیونر رسیور دریافت نشد")
                }
            }
        }

    override suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    val code = mapRemoteKeyCode(key)
                    val payload = if (isJsonFraming(framing)) {
                        """{"request":"1040","array":[{"KeyValue":"$code"}]}"""
                    } else {
                        buildCommandXml(request = 1040, body = "<KeyCode>$code</KeyCode><KeyValue>$code</KeyValue>")
                    }
                    sendWithReconnectLocked(profile, session, payload, framing, expectReply = false)
                    Unit
                }
            }
        }

    override suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem): Result<String> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    val zapPayload = if (isJsonFraming(framing)) {
                        """{"request":"1009","TvState":"0","ProgramId":"${channel.id}"}"""
                    } else {
                        buildCommandXml(
                            request = 1000,
                            body = "<ProgramId>${channel.id}</ProgramId><ProgramIndex>${channel.number}</ProgramIndex>"
                        )
                    }
                    val reply = runCatching {
                        sendWithReconnectLocked(profile, session, zapPayload, framing, expectReply = true)
                    }.getOrNull().orEmpty()

                    extractStreamUrl(reply)
                        ?: resolveStreamUrlLocked(profile, activeSession ?: session, channel, framing)
                }
            }
        }

    override suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    val polCode = if (tp.polarization.equals("H", ignoreCase = true)) 0 else 1
                    val payload = if (isJsonFraming(framing)) {
                        """{"request":"1015","Frequency":"${tp.frequencyMhz}","SymbolRate":"${tp.symbolRateKbps}","Polarization":"$polCode"}"""
                    } else {
                        buildCommandXml(
                            request = 1015,
                            body = "<Frequency>${tp.frequencyMhz}</Frequency><SymbolRate>${tp.symbolRateKbps}</SymbolRate><Polarization>$polCode</Polarization>"
                        )
                    }
                    sendWithReconnectLocked(profile, session, payload, framing, expectReply = false)
                    Unit
                }
            }
        }

    override suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    resolveStreamUrlLocked(profile, session, channel, framing)
                }
            }
        }

    private fun resolveStreamUrlLocked(
        profile: ReceiverProfile,
        session: PersistentSession,
        channel: ChannelItem?,
        framing: GmWireFraming
    ): String {
        if (profile.streamUrlOverride.isNotBlank()) return profile.streamUrlOverride.trim()
        if (channel != null && channel.streamUrl.isNotBlank()) return channel.streamUrl.trim()

        val chId = channel?.id ?: "0"
        val payload = if (isJsonFraming(framing)) {
            """{"request":"1009","TvState":"0","ProgramId":"$chId"}"""
        } else {
            buildCommandXml(request = 1001, body = "<ProgramId>$chId</ProgramId>")
        }
        val response = runCatching {
            sendWithReconnectLocked(profile, session, payload, framing)
        }.getOrNull().orEmpty()

        return extractStreamUrl(response)
            ?: "rtsp://${profile.ipAddress}:${profile.streamPort}/stream/$chId"
    }

    private fun extractStreamUrl(response: String): String? {
        if (response.isBlank()) return null
        return extractTagValue(response, "StreamUrl")
            ?: extractTagValue(response, "URL")
            ?: extractJsonField(response, "StreamUrl", "url", "URL", "rtsp", "PlayUrl")
    }

    private fun isJsonFraming(framing: GmWireFraming): Boolean =
        framing == GmWireFraming.START_7_END_JSON || framing == GmWireFraming.GCDH_16_LE_JSON

    private fun buildHandshakePayloads(framing: GmWireFraming): List<String> {
        return if (isJsonFraming(framing)) {
            listOf(
                """{"request":"998","data":"SatLink","uuid":"SatLinkAndroid"}""",
                """{"request":"998"}""",
                """{"request":"15"}"""
            )
        } else {
            listOf(
                buildCommandXml(request = 998, body = "<data>SatLink</data><uuid>SatLinkAndroid</uuid>"),
                buildCommandXml(request = 998),
                buildCommandXml(request = 15)
            )
        }
    }

    private fun buildChannelBatchPayload(framing: GmWireFraming, from: Int, to: Int): String {
        return if (isJsonFraming(framing)) {
            """{"request":"0","FromIndex":"$from","ToIndex":"$to"}"""
        } else {
            buildCommandXml(request = 0, body = "<FromIndex>$from</FromIndex><ToIndex>$to</ToIndex>")
        }
    }

    private fun buildSignalProbePayloads(framing: GmWireFraming): List<String> {
        val ids = listOf(1016, 14, 1012, 1004, 1018, 1019, 1007, 15)
        return if (isJsonFraming(framing)) {
            ids.map { """{"request":"$it"}""" }
        } else {
            ids.map { buildCommandXml(request = it) }
        }
    }

    private fun openOrReuseSessionLocked(ip: String, port: Int): PersistentSession {
        val current = activeSession
        if (current != null && current.ip == ip && current.port == port && current.isAlive) {
            return current
        }
        current?.closeQuietly()
        val socket = wifiHelper?.createLanSocket(ip, port, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS)
            ?: Socket().apply {
                connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
                soTimeout = READ_TIMEOUT_MS
            }
        runCatching { socket.keepAlive = true; socket.tcpNoDelay = true }
        val session = PersistentSession(
            ip = ip,
            port = port,
            socket = socket,
            input = BufferedInputStream(socket.getInputStream())
        )
        activeSession = session
        return session
    }

    private fun readPassiveBannerLocked(session: PersistentSession): String {
        val raw = readPassiveRawLocked(session.socket, session.input)
        return if (raw.isNotEmpty()) decodePayloadBytes(raw) else ""
    }

    private fun readPassiveRawLocked(socket: Socket, input: BufferedInputStream): ByteArray {
        val prevTimeout = socket.soTimeout
        return try {
            socket.soTimeout = 300
            val buf = ByteArray(2048)
            val n = runCatching { input.read(buf) }.getOrDefault(-1)
            if (n > 0) buf.copyOf(n) else ByteArray(0)
        } finally {
            runCatching { socket.soTimeout = prevTimeout }
        }
    }

    private fun sendWithReconnectLocked(
        profile: ReceiverProfile,
        session: PersistentSession,
        payload: String,
        framing: GmWireFraming,
        expectReply: Boolean = true
    ): String {
        return try {
            sendRawPayloadLocked(session, payload, framing, expectReply)
        } catch (_: Throwable) {
            session.closeQuietly()
            activeSession = null
            val fresh = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
            sendRawPayloadLocked(fresh, payload, framing, expectReply)
        }
    }

    private fun encodeFrame(payload: String, framing: GmWireFraming): ByteArray {
        val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8)
        return when (framing) {
            GmWireFraming.START_7_END_JSON, GmWireFraming.START_7_END_XML -> {
                val hdr = String.format("Start%07dEnd", payloadBytes.size).toByteArray(StandardCharsets.US_ASCII)
                hdr + payloadBytes
            }
            GmWireFraming.START_4_XML -> {
                val hdr = String.format("Start%04d", payloadBytes.size).toByteArray(StandardCharsets.US_ASCII)
                hdr + payloadBytes
            }
            GmWireFraming.GCDH_16_LE_JSON -> {
                ByteBuffer.allocate(16 + payloadBytes.size)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .put("GCDH".toByteArray(StandardCharsets.US_ASCII))
                    .putInt(payloadBytes.size)
                    .putInt(0)
                    .putInt(0)
                    .put(payloadBytes)
                    .array()
            }
            GmWireFraming.GCDH_16_BE_XML -> {
                ByteBuffer.allocate(16 + payloadBytes.size)
                    .order(ByteOrder.BIG_ENDIAN)
                    .put("GCDH".toByteArray(StandardCharsets.US_ASCII))
                    .putInt(payloadBytes.size)
                    .putInt(0)
                    .putInt(0)
                    .put(payloadBytes)
                    .array()
            }
        }
    }

    private fun sendRawPayloadLocked(
        session: PersistentSession,
        payload: String,
        framing: GmWireFraming,
        expectReply: Boolean
    ): String {
        val packet = encodeFrame(payload, framing)
        val out = session.socket.getOutputStream()
        out.write(packet)
        out.flush()

        if (!expectReply) {
            session.socket.soTimeout = 200
            runCatching {
                if (session.input.available() > 0) {
                    val trash = ByteArray(512)
                    session.input.read(trash)
                }
            }
            session.socket.soTimeout = READ_TIMEOUT_MS
            return ""
        }

        return readFramedResponse(session.input)
    }

    private fun buildCommandXml(request: Int, body: String = ""): String {
        return "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>" +
            "<Command request=\"$request\">$body</Command>"
    }

    /**
     * Reads STB response cleanly supporting:
     * 1) "Start" + 7 digits + "End" (15-byte header)
     * 2) "Start" + 4 digits (9-byte header)
     * 3) "GCDH" + 12-byte metadata (16-byte header)
     */
    private fun readFramedResponse(input: InputStream): String {
        val first5 = readExactBytesOrLess(input, 5)
        if (first5.isEmpty()) return ""
        val magic = String(first5, StandardCharsets.US_ASCII)

        if (magic == "Start") {
            val digits4 = readExactBytesOrLess(input, 4)
            if (digits4.size == 4) {
                val len4 = String(digits4, StandardCharsets.US_ASCII).toIntOrNull()
                val next1 = readExactBytesOrLess(input, 1)
                if (next1.isNotEmpty()) {
                    val b9 = next1[0].toInt() and 0xFF
                    if (b9 in '0'.code..'9'.code) {
                        // 7-digit + "End" header: already read 5 ("Start") + 4 + 1 = 10 bytes; read remaining 5 bytes
                        val tail5 = readExactBytesOrLess(input, 5)
                        val hdr15Bytes = first5 + digits4 + next1 + tail5
                        val hdr15 = String(hdr15Bytes, StandardCharsets.US_ASCII)
                        if (hdr15Bytes.size == 15 && hdr15.substring(12, 15) == "End") {
                            val len7 = hdr15.substring(5, 12).toIntOrNull()
                            if (len7 != null && len7 in 1..4_000_000) {
                                val body = readExactBytesOrLess(input, len7)
                                return decodePayloadBytes(body)
                            }
                        }
                    } else if (len4 != null && len4 in 1..4_000_000) {
                        // 9-byte "Start%04d" header; next1[0] is already the first byte of the payload
                        val remaining = (len4 - 1).coerceAtLeast(0)
                        val rest = if (remaining > 0) readExactBytesOrLess(input, remaining) else ByteArray(0)
                        return decodePayloadBytes(next1 + rest)
                    }
                }
            }
        }

        if (magic.startsWith("GCDH")) {
            val rest11 = readExactBytesOrLess(input, 11)
            val hdr16 = first5 + rest11
            if (hdr16.size >= 8) {
                val lenLe = ByteBuffer.wrap(hdr16, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                val lenBe = ByteBuffer.wrap(hdr16, 4, 4).order(ByteOrder.BIG_ENDIAN).int
                val len = when {
                    lenLe in 1..4_000_000 -> lenLe
                    lenBe in 1..4_000_000 -> lenBe
                    else -> -1
                }
                if (len > 0) {
                    val body = readExactBytesOrLess(input, len)
                    return decodePayloadBytes(body)
                }
            }
        }

        // Fallback: drain available stream
        val buffer = ByteArrayOutputStream()
        buffer.write(first5)
        val chunk = ByteArray(4096)
        while (true) {
            val n = try {
                input.read(chunk)
            } catch (_: SocketTimeoutException) {
                -1
            }
            if (n <= 0) break
            buffer.write(chunk, 0, n)
            val text = decodePayloadBytes(buffer.toByteArray())
            if (text.contains("</Command>") ||
                text.contains("</Response>") ||
                text.endsWith("}") ||
                text.endsWith("]") ||
                buffer.size() > 512_000
            ) {
                return text
            }
        }
        return decodePayloadBytes(buffer.toByteArray())
    }

    private fun readExactBytesOrLess(input: InputStream, len: Int): ByteArray {
        val body = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val count = try {
                input.read(body, offset, len - offset)
            } catch (_: SocketTimeoutException) {
                -1
            }
            if (count <= 0) break
            offset += count
        }
        return if (offset == len) body else body.copyOf(offset)
    }

    private fun decodePayloadBytes(raw: ByteArray): String {
        if (raw.isEmpty()) return ""
        val scanLimit = (raw.size - 1).coerceAtMost(32)
        for (i in 0 until scanLimit) {
            if (raw[i] == 0x1F.toByte() && raw[i + 1] == 0x8B.toByte()) {
                runCatching {
                    GZIPInputStream(ByteArrayInputStream(raw, i, raw.size - i)).use { gz ->
                        return gz.readBytes().toString(StandardCharsets.UTF_8)
                    }
                }
            }
            if (raw[i] == 0x78.toByte() && (raw[i + 1] == 0x9C.toByte() || raw[i + 1] == 0xDA.toByte() || raw[i + 1] == 0x01.toByte())) {
                runCatching {
                    InflaterInputStream(ByteArrayInputStream(raw, i, raw.size - i)).use { inf ->
                        return inf.readBytes().toString(StandardCharsets.UTF_8)
                    }
                }
            }
        }
        val asText = raw.toString(StandardCharsets.UTF_8)
        val xmlStart = asText.indexOf("<?xml").takeIf { it >= 0 }
            ?: asText.indexOf("<").takeIf { it >= 0 }
            ?: asText.indexOf("{").takeIf { it >= 0 }
            ?: asText.indexOf("[")
        return if (xmlStart > 0) asText.substring(xmlStart) else asText
    }

    private fun toHexPreview(bytes: ByteArray): String {
        return bytes.take(16).joinToString(" ") { b -> String.format("%02X", b) }
    }

    private fun extractModelName(reply: String): String? {
        val fromXml = extractTagValue(reply, "ProductName")
            ?: extractTagValue(reply, "StbModel")
            ?: extractTagValue(reply, "Model")
            ?: extractTagValue(reply, "DeviceName")
        if (!fromXml.isNullOrBlank()) {
            val sw = extractTagValue(reply, "SoftwareVersion") ?: ""
            return if (sw.isNotBlank()) "$fromXml (v$sw)" else fromXml
        }
        return extractJsonField(reply, "ProductName", "StbModel", "Model", "DeviceName", "model", "name")
    }

    private fun parseSignalPayload(response: String): SignalTelemetry? {
        if (response.isBlank()) return null

        val trimmed = response.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            runCatching {
                val rootObj = if (trimmed.startsWith("{")) JSONObject(trimmed) else null
                val targetObj = rootObj?.optJSONArray("array")?.optJSONObject(0)
                    ?: rootObj?.optJSONArray("data")?.optJSONObject(0)
                    ?: rootObj
                    ?: JSONArray(trimmed).optJSONObject(0)

                if (targetObj != null) {
                    val s = findIntInJson(targetObj, "SignalStrength", "Strength", "Level", "SignalIntensity", "Signal", "agc", "strength")
                    val q = findIntInJson(targetObj, "SignalQuality", "Quality", "SNR", "snr", "quality")
                    if (s != null || q != null) {
                        val str = (s ?: 0).coerceIn(0, 100)
                        val qual = (q ?: 0).coerceIn(0, 100)
                        val lockVal = targetObj.optString("Lock", targetObj.optString("IsLocked", targetObj.optString("SignalLock")))
                        val isLocked = lockVal == "1" || lockVal.equals("true", true) || qual >= 25
                        return SignalTelemetry(
                            strengthPercent = str,
                            qualityPercent = qual,
                            snrDb = qual * 0.18f,
                            agcDbm = -95 + (str * 0.55f).toInt(),
                            ber = if (isLocked) 0 else 999,
                            isLocked = isLocked,
                            activeSatellite = targetObj.optString("SatelliteName", targetObj.optString("SatName")),
                            activeTransponder = targetObj.optString("Transponder", targetObj.optString("TpInfo")),
                            activeChannelName = targetObj.optString("ProgramName", targetObj.optString("ServiceName")),
                            timestampMs = System.currentTimeMillis()
                        )
                    }
                }
            }
        }

        val strength = (extractTagValue(response, "SignalStrength")
            ?: extractTagValue(response, "Strength")
            ?: extractTagValue(response, "Level")
            ?: extractTagValue(response, "SignalIntensity")
            ?: extractTagValue(response, "Signal"))?.toIntOrNull()?.coerceIn(0, 100)
        val quality = (extractTagValue(response, "SignalQuality")
            ?: extractTagValue(response, "Quality")
            ?: extractTagValue(response, "SNR"))?.toIntOrNull()?.coerceIn(0, 100)

        if (strength == null && quality == null) return null

        val s = strength ?: 0
        val q = quality ?: 0
        val lockedStr = extractTagValue(response, "Lock")
            ?: extractTagValue(response, "IsLocked")
            ?: extractTagValue(response, "SignalLock")
        val isLocked = lockedStr == "1" || lockedStr.equals("true", ignoreCase = true) || q >= 25
        val sat = extractTagValue(response, "SatelliteName") ?: extractTagValue(response, "SatName") ?: ""
        val tp = extractTagValue(response, "Transponder") ?: ""
        val ch = extractTagValue(response, "ProgramName")
            ?: extractTagValue(response, "ServiceName")
            ?: extractTagValue(response, "ChannelName")
            ?: ""

        return SignalTelemetry(
            strengthPercent = s,
            qualityPercent = q,
            snrDb = (q * 0.18f),
            agcDbm = -95 + (s * 0.55f).toInt(),
            ber = if (isLocked) 0 else 999,
            isLocked = isLocked,
            activeSatellite = sat,
            activeTransponder = tp,
            activeChannelName = ch,
            timestampMs = System.currentTimeMillis()
        )
    }

    private fun findIntInJson(obj: JSONObject, vararg keys: String): Int? {
        for (k in keys) {
            if (obj.has(k)) {
                val raw = obj.opt(k)?.toString()?.trim()?.replace("%", "") ?: continue
                raw.toIntOrNull()?.let { return it }
                raw.toDoubleOrNull()?.toInt()?.let { return it }
            }
        }
        return null
    }

    private fun parseAnyChannelPayload(payload: String, profile: ReceiverProfile): List<ChannelItem> {
        val trimmed = payload.trim()
        if (trimmed.isBlank()) return emptyList()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val jsonItems = parseJsonChannelList(trimmed, profile)
            if (jsonItems.isNotEmpty()) return jsonItems
        }
        return parseXmlChannelList(trimmed, profile)
    }

    private fun parseJsonChannelList(jsonText: String, profile: ReceiverProfile): List<ChannelItem> {
        val list = mutableListOf<ChannelItem>()
        runCatching {
            val array: JSONArray? = when {
                jsonText.startsWith("[") -> JSONArray(jsonText)
                else -> {
                    val obj = JSONObject(jsonText)
                    obj.optJSONArray("array")
                        ?: obj.optJSONArray("ProgramList")
                        ?: obj.optJSONArray("ChannelList")
                        ?: obj.optJSONArray("channels")
                        ?: obj.optJSONArray("programs")
                        ?: obj.optJSONArray("services")
                        ?: obj.optJSONArray("data")
                        ?: obj.optJSONArray("list")
                }
            }
            if (array != null) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val name = item.optString("ProgramName")
                        .ifBlank { item.optString("ServiceName") }
                        .ifBlank { item.optString("ChannelName") }
                        .ifBlank { item.optString("name") }
                        .ifBlank { item.optString("Title") }
                        .trim()
                    if (name.isBlank()) continue
                    val id = item.optString("ProgramId")
                        .ifBlank { item.optString("ServiceID") }
                        .ifBlank { item.optString("ChannelId") }
                        .ifBlank { item.optString("id") }
                        .ifBlank { "${i + 1}" }
                    val num = item.optString("ProgramIndex")
                        .ifBlank { item.optString("ServiceIndex") }
                        .ifBlank { item.optString("Number") }
                        .toIntOrNull() ?: (i + 1)
                    val url = item.optString("StreamUrl")
                        .ifBlank { item.optString("url") }
                        .ifBlank { "rtsp://${profile.ipAddress}:${profile.streamPort}/stream/$id" }
                    list.add(
                        ChannelItem(
                            id = id,
                            number = num,
                            name = name,
                            satellite = item.optString("SatelliteName", item.optString("SatName")),
                            transponder = item.optString("Transponder", item.optString("Freq")),
                            streamUrl = url,
                            isHd = item.optString("IsHD") == "1" || item.optString("VideoType").contains("HD", true) || name.contains("HD", true),
                            isScrambled = item.optString("Scramble") == "1" || item.optString("IsScramble") == "1"
                        )
                    )
                }
            }
        }
        return list
    }

    private fun parseXmlChannelList(xml: String, profile: ReceiverProfile): List<ChannelItem> {
        val items = mutableListOf<ChannelItem>()
        val itemTags = setOf("program", "channel", "service", "item", "parm")
        runCatching {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            var currentId = ""
            var currentName = ""
            var currentSat = ""
            var currentTp = ""
            var currentUrl = ""
            var currentNum = 0
            var isHd = false
            var isScrambled = false
            var isRadio = false
            var inItem = false
            var activeItemTag = ""

            while (event != XmlPullParser.END_DOCUMENT) {
                val tag = parser.name.orEmpty()
                val lowerTag = tag.lowercase()
                when (event) {
                    XmlPullParser.START_TAG -> {
                        if (!inItem && lowerTag in itemTags) {
                            inItem = true
                            activeItemTag = lowerTag
                            currentId = parser.getAttributeValue(null, "id")
                                ?: parser.getAttributeValue(null, "ProgramId")
                                ?: parser.getAttributeValue(null, "ServiceID")
                                ?: ""
                            currentName = parser.getAttributeValue(null, "name")
                                ?: parser.getAttributeValue(null, "ProgramName")
                                ?: parser.getAttributeValue(null, "ServiceName")
                                ?: parser.getAttributeValue(null, "ChannelName")
                                ?: ""
                            currentSat = parser.getAttributeValue(null, "sat")
                                ?: parser.getAttributeValue(null, "SatelliteName")
                                ?: ""
                            currentTp = parser.getAttributeValue(null, "tp") ?: ""
                            currentUrl = parser.getAttributeValue(null, "url")
                                ?: parser.getAttributeValue(null, "StreamUrl")
                                ?: ""
                            currentNum = (parser.getAttributeValue(null, "index")
                                ?: parser.getAttributeValue(null, "number"))?.toIntOrNull()
                                ?: (items.size + 1)
                            isHd = false
                            isScrambled = false
                            isRadio = false
                        } else if (inItem) {
                            when (lowerTag) {
                                "programid", "serviceid", "channelid", "id" ->
                                    currentId = safeNextText(parser)
                                "programname", "servicename", "channelname", "title", "name" ->
                                    currentName = safeNextText(parser)
                                "programindex", "serviceindex", "channelindex", "number", "lcn", "index" ->
                                    currentNum = safeNextText(parser).toIntOrNull() ?: currentNum
                                "satellitename", "satname", "sat" ->
                                    currentSat = safeNextText(parser)
                                "transponder", "tp", "tpinfo" ->
                                    currentTp = safeNextText(parser)
                                "streamurl", "url" ->
                                    currentUrl = safeNextText(parser)
                                "ishd", "hd" ->
                                    isHd = safeNextText(parser).let { it == "1" || it.equals("true", true) }
                                "scramble", "isscrambled", "crypt" ->
                                    isScrambled = safeNextText(parser).let { it == "1" || it.equals("true", true) }
                                "tvtype", "isradio" ->
                                    isRadio = safeNextText(parser).let { it == "1" || it.equals("radio", true) }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        if (inItem && lowerTag == activeItemTag) {
                            inItem = false
                            if (currentName.isNotBlank()) {
                                val resolvedId = currentId.ifBlank { currentNum.toString() }
                                val resolvedUrl = currentUrl.ifBlank {
                                    "rtsp://${profile.ipAddress}:${profile.streamPort}/stream/$resolvedId"
                                }
                                items.add(
                                    ChannelItem(
                                        id = resolvedId,
                                        number = currentNum,
                                        name = currentName,
                                        satellite = currentSat,
                                        transponder = currentTp,
                                        streamUrl = resolvedUrl,
                                        isHd = isHd || currentName.contains("HD", ignoreCase = true),
                                        isScrambled = isScrambled,
                                        isRadio = isRadio
                                    )
                                )
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        return items
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return runCatching { parser.nextText().trim() }.getOrDefault("")
    }

    private fun extractTagValue(xml: String, tagName: String): String? {
        if (xml.isBlank()) return null
        return runCatching {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(xml))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.equals(tagName, ignoreCase = true)) {
                    return parser.nextText().trim()
                }
                event = parser.next()
            }
            null
        }.getOrNull()
    }

    private fun extractJsonField(text: String, vararg keys: String): String? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching {
            val obj = JSONObject(trimmed)
            val arrObj = obj.optJSONArray("array")?.optJSONObject(0)
            keys.firstNotNullOfOrNull { k ->
                obj.optString(k).takeIf { it.isNotBlank() }
                    ?: arrObj?.optString(k)?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun mapRemoteKeyCode(key: RemoteKey): Int = when (key) {
        RemoteKey.POWER -> 1
        RemoteKey.MUTE -> 2
        RemoteKey.UP -> 38
        RemoteKey.DOWN -> 40
        RemoteKey.LEFT -> 37
        RemoteKey.RIGHT -> 39
        RemoteKey.OK -> 13
        RemoteKey.MENU -> 36
        RemoteKey.EXIT -> 27
        RemoteKey.INFO -> 73
        RemoteKey.EPG -> 69
        RemoteKey.FAV -> 70
        RemoteKey.SAT -> 83
        RemoteKey.AUDIO -> 65
        RemoteKey.SUBTITLE -> 85
        RemoteKey.RECALL -> 8
        RemoteKey.TV_RADIO -> 82
        RemoteKey.VOL_UP -> 43
        RemoteKey.VOL_DOWN -> 45
        RemoteKey.CH_UP -> 33
        RemoteKey.CH_DOWN -> 34
        RemoteKey.PLAY_PAUSE -> 179
        RemoteKey.STOP -> 178
        RemoteKey.REWIND -> 177
        RemoteKey.FAST_FORWARD -> 176
        RemoteKey.RECORD -> 180
        RemoteKey.RED -> 112
        RemoteKey.GREEN -> 113
        RemoteKey.YELLOW -> 114
        RemoteKey.BLUE -> 115
        RemoteKey.NUM_0 -> 48
        RemoteKey.NUM_1 -> 49
        RemoteKey.NUM_2 -> 50
        RemoteKey.NUM_3 -> 51
        RemoteKey.NUM_4 -> 52
        RemoteKey.NUM_5 -> 53
        RemoteKey.NUM_6 -> 54
        RemoteKey.NUM_7 -> 55
        RemoteKey.NUM_8 -> 56
        RemoteKey.NUM_9 -> 57
    }
}
