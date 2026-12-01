package com.example.data.network

import android.util.Xml
import com.example.data.model.ChannelItem
import com.example.data.model.ReceiverProfile
import com.example.data.model.RemoteKey
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/**
 * Real TCP socket implementation for G-MScreen / ALi / Sunplus / StarMax / MediaStar receivers
 * (Default port: 20000). Supports "Start%04d" and "GCDH" binary framing, plus GZIP/ZLIB XML payloads.
 */
class GmScreenProtocolClient(
    private val wifiHelper: WifiNetworkHelper? = null
) : ReceiverClient {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 2800
        private const val READ_TIMEOUT_MS = 3200
    }

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                // Step 1: Verify raw TCP socket connectivity first
                val probeSocket = openSocket(profile.ipAddress, profile.controlPort)
                probeSocket.close()

                // Step 2: Try standard G-MScreen handshake/info request codes (15, 998, 100)
                val probeRequests = listOf(15, 998, 100)
                for (reqId in probeRequests) {
                    val reply = runCatching {
                        val xml = buildCommandXml(request = reqId)
                        sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                    }.getOrNull().orEmpty()

                    if (reply.isNotBlank()) {
                        val model = extractTagValue(reply, "ProductName")
                            ?: extractTagValue(reply, "StbModel")
                            ?: extractTagValue(reply, "Model")
                            ?: extractTagValue(reply, "DeviceName")
                            ?: "G-MScreen STB"
                        val sw = extractTagValue(reply, "SoftwareVersion") ?: ""
                        return@runCatching if (sw.isNotBlank()) "$model (v$sw)" else model
                    }
                }

                // TCP port IS open and accepted connection, even if STB didn't reply to info probe
                "رسیور متصل (TCP:${profile.controlPort})"
            }
        }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val attempts = listOf(
                    buildCommandXml(request = 0, body = "<FromIndex>0</FromIndex><ToIndex>250</ToIndex>"),
                    buildCommandXml(request = 0),
                    buildCommandXml(request = 1, body = "<FromIndex>0</FromIndex><ToIndex>250</ToIndex>")
                )
                for (xml in attempts) {
                    val response = runCatching {
                        sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                    }.getOrNull().orEmpty()
                    val parsed = parseChannelList(response, profile)
                    if (parsed.isNotEmpty()) return@runCatching parsed
                }
                emptyList()
            }
        }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val requestIds = listOf(1016, 1012, 1004)
                var lastError: Throwable? = null
                for (reqId in requestIds) {
                    val result = runCatching {
                        val xml = buildCommandXml(request = reqId)
                        val response = sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                        parseSignalXml(response)
                    }
                    result.getOrNull()?.let { return@runCatching it }
                    lastError = result.exceptionOrNull()
                }
                throw (lastError ?: IllegalStateException("پاسخی از تیونر رسیور دریافت نشد"))
            }
        }

    private fun parseSignalXml(response: String): SignalTelemetry? {
        if (response.isBlank()) return null
        val strength = (extractTagValue(response, "SignalStrength")
            ?: extractTagValue(response, "Strength")
            ?: extractTagValue(response, "Level")
            ?: extractTagValue(response, "SignalIntensity"))?.toIntOrNull()?.coerceIn(0, 100)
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
        val sat = extractTagValue(response, "SatelliteName") ?: ""
        val tp = extractTagValue(response, "Transponder") ?: ""
        val ch = extractTagValue(response, "ProgramName")
            ?: extractTagValue(response, "ServiceName")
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

    override suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val code = mapRemoteKeyCode(key)
                val xml = buildCommandXml(request = 1040, body = "<KeyCode>$code</KeyCode>")
                sendTcpCommand(profile.ipAddress, profile.controlPort, xml, expectReply = false)
                Unit
            }
        }

    override suspend fun zapChannel(profile: ReceiverProfile, channel: ChannelItem): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val zapXml = buildCommandXml(
                    request = 1000,
                    body = "<ProgramId>${channel.id}</ProgramId><ProgramIndex>${channel.number}</ProgramIndex>"
                )
                runCatching { sendTcpCommand(profile.ipAddress, profile.controlPort, zapXml, expectReply = false) }
                resolveStreamUrl(profile, channel).getOrThrow()
            }
        }

    override suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val polCode = if (tp.polarization.equals("H", ignoreCase = true)) 0 else 1
                val body = "<Frequency>${tp.frequencyMhz}</Frequency>" +
                    "<SymbolRate>${tp.symbolRateKbps}</SymbolRate>" +
                    "<Polarization>$polCode</Polarization>"
                val xml = buildCommandXml(request = 1015, body = body)
                sendTcpCommand(profile.ipAddress, profile.controlPort, xml, expectReply = false)
                Unit
            }
        }

    override suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (profile.streamUrlOverride.isNotBlank()) {
                    return@runCatching profile.streamUrlOverride.trim()
                }
                if (channel != null && channel.streamUrl.isNotBlank()) {
                    return@runCatching channel.streamUrl.trim()
                }
                val chId = channel?.id ?: "0"
                val xml = buildCommandXml(request = 1001, body = "<ProgramId>$chId</ProgramId>")
                val response = runCatching {
                    sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                }.getOrNull().orEmpty()
                extractTagValue(response, "StreamUrl")
                    ?: extractTagValue(response, "URL")
                    ?: "rtsp://${profile.ipAddress}:${profile.streamPort}/stream/$chId"
            }
        }

    private fun openSocket(ip: String, port: Int): Socket {
        return wifiHelper?.createLanSocket(ip, port, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS)
            ?: Socket().apply {
                connect(java.net.InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
                soTimeout = READ_TIMEOUT_MS
            }
    }

    private fun buildCommandXml(request: Int, body: String = ""): String {
        return "<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\"?>" +
            "<Command request=\"$request\">$body</Command>"
    }

    private fun sendTcpCommand(
        ip: String,
        port: Int,
        xmlPayload: String,
        expectReply: Boolean = true
    ): String {
        openSocket(ip, port).use { socket ->
            val payloadBytes = xmlPayload.toByteArray(StandardCharsets.UTF_8)
            val header = String.format("Start%04d", payloadBytes.size).toByteArray(StandardCharsets.US_ASCII)

            val out = socket.getOutputStream()
            out.write(header)
            out.write(payloadBytes)
            out.flush()

            if (!expectReply) {
                socket.soTimeout = 350
                runCatching {
                    val buf = ByteArray(256)
                    socket.getInputStream().read(buf)
                }
                return ""
            }

            val input = BufferedInputStream(socket.getInputStream())
            return readFramedResponse(input)
        }
    }

    private fun readFramedResponse(input: InputStream): String {
        val headerBuf = ByteArray(16)
        val firstRead = try {
            input.read(headerBuf, 0, 9)
        } catch (_: SocketTimeoutException) {
            return ""
        }
        if (firstRead <= 0) return ""

        val prefix = String(headerBuf, 0, firstRead, StandardCharsets.US_ASCII)

        // Frame 1: "Start%04d" + payload
        if (prefix.startsWith("Start") && firstRead >= 9) {
            val len = prefix.substring(5, 9).trim().toIntOrNull()
            if (len != null && len in 1..2_000_000) {
                val body = readExactBytes(input, len)
                return decodePayloadBytes(body)
            }
        }

        // Frame 2: "GCDH" + 4-byte length + optional 4-byte header + payload
        if (prefix.startsWith("GCDH") && firstRead >= 8) {
            val lenBig = ByteBuffer.wrap(headerBuf, 4, 4).order(ByteOrder.BIG_ENDIAN).int
            val lenLittle = ByteBuffer.wrap(headerBuf, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val len = when {
                lenBig in 1..2_000_000 -> lenBig
                lenLittle in 1..2_000_000 -> lenLittle
                else -> -1
            }
            if (len > 0) {
                val body = ByteArrayOutputStream()
                if (firstRead > 8) {
                    body.write(headerBuf, 8, firstRead - 8)
                }
                val remaining = (len - body.size()).coerceAtLeast(0)
                if (remaining > 0) {
                    body.write(readExactBytes(input, remaining))
                }
                return decodePayloadBytes(body.toByteArray())
            }
        }

        // Fallback: read raw available XML until timeout or end tag
        val buffer = ByteArrayOutputStream()
        buffer.write(headerBuf, 0, firstRead)
        val chunk = ByteArray(4096)
        while (true) {
            val n = runCatching { input.read(chunk) }.getOrDefault(-1)
            if (n <= 0) break
            buffer.write(chunk, 0, n)
            val text = decodePayloadBytes(buffer.toByteArray())
            if (text.contains("</Command>") || text.contains("</Response>") || buffer.size() > 512_000) {
                return text
            }
        }
        return decodePayloadBytes(buffer.toByteArray())
    }

    private fun readExactBytes(input: InputStream, len: Int): ByteArray {
        val body = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val count = runCatching { input.read(body, offset, len - offset) }.getOrDefault(-1)
            if (count <= 0) break
            offset += count
        }
        return if (offset == len) body else body.copyOf(offset)
    }

    private fun decodePayloadBytes(raw: ByteArray): String {
        if (raw.isEmpty()) return ""
        // Check GZIP magic (1F 8B)
        if (raw.size >= 2 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()) {
            runCatching {
                GZIPInputStream(ByteArrayInputStream(raw)).use { gz ->
                    return gz.readBytes().toString(StandardCharsets.UTF_8)
                }
            }
        }
        // Check ZLIB magic (78 9C / 78 DA / 78 01)
        if (raw.size >= 2 && raw[0] == 0x78.toByte()) {
            runCatching {
                InflaterInputStream(ByteArrayInputStream(raw)).use { inf ->
                    return inf.readBytes().toString(StandardCharsets.UTF_8)
                }
            }
        }
        // Strip leading binary sub-header before "<?xml" or "<Command" if present
        val asText = raw.toString(StandardCharsets.UTF_8)
        val xmlStart = asText.indexOf("<?xml").takeIf { it >= 0 } ?: asText.indexOf("<")
        return if (xmlStart > 0) asText.substring(xmlStart) else asText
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

    private fun parseChannelList(xml: String, profile: ReceiverProfile): List<ChannelItem> {
        if (xml.isBlank()) return emptyList()
        val items = mutableListOf<ChannelItem>()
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

            while (event != XmlPullParser.END_DOCUMENT) {
                val tag = parser.name
                when (event) {
                    XmlPullParser.START_TAG -> {
                        if (tag.equals("Program", true) || tag.equals("Channel", true)) {
                            inItem = true
                            currentId = ""
                            currentName = ""
                            currentSat = ""
                            currentTp = ""
                            currentUrl = ""
                            currentNum = items.size + 1
                            isHd = false
                            isScrambled = false
                            isRadio = false
                        } else if (inItem) {
                            when (tag.lowercase()) {
                                "programid", "serviceid", "id" -> currentId = parser.nextText().trim()
                                "programname", "servicename", "name" -> currentName = parser.nextText().trim()
                                "programindex", "number", "lcn" -> currentNum = parser.nextText().trim().toIntOrNull() ?: currentNum
                                "satellitename", "sat" -> currentSat = parser.nextText().trim()
                                "transponder", "tp" -> currentTp = parser.nextText().trim()
                                "streamurl", "url" -> currentUrl = parser.nextText().trim()
                                "ishd", "hd" -> isHd = parser.nextText().trim().let { it == "1" || it.equals("true", true) }
                                "scramble", "isscrambled" -> isScrambled = parser.nextText().trim().let { it == "1" || it.equals("true", true) }
                                "tvtype", "isradio" -> isRadio = parser.nextText().trim().let { it == "1" || it.equals("radio", true) }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        if ((tag.equals("Program", true) || tag.equals("Channel", true)) && inItem) {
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
