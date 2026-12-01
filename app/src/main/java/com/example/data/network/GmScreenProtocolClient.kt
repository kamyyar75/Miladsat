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
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Real TCP socket implementation for G-MScreen / ALi / Sunplus / StarMax / MediaStar receivers
 * (Default port: 20000). Uses standard "Start%04d<XML>" command framing.
 */
class GmScreenProtocolClient : ReceiverClient {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 2800
        private const val READ_TIMEOUT_MS = 3500
    }

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val xml = buildCommandXml(request = 998)
                val response = sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                val model = extractTagValue(response, "ProductName")
                    ?: extractTagValue(response, "StbModel")
                    ?: extractTagValue(response, "Model")
                    ?: "G-MScreen STB"
                val sw = extractTagValue(response, "SoftwareVersion") ?: ""
                if (sw.isNotBlank()) "$model (v$sw)" else model
            }
        }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val xml = buildCommandXml(request = 0, body = "<FromIndex>0</FromIndex><ToIndex>250</ToIndex>")
                val response = sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                parseChannelList(response, profile)
            }
        }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> =
        withContext(Dispatchers.IO) {
            runCatching {
                val xml = buildCommandXml(request = 1016)
                val response = sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                val strength = (extractTagValue(response, "SignalStrength")
                    ?: extractTagValue(response, "Strength")
                    ?: extractTagValue(response, "Level")
                    ?: "0").toIntOrNull()?.coerceIn(0, 100) ?: 0
                val quality = (extractTagValue(response, "SignalQuality")
                    ?: extractTagValue(response, "Quality")
                    ?: extractTagValue(response, "SNR")
                    ?: "0").toIntOrNull()?.coerceIn(0, 100) ?: 0
                val lockedStr = extractTagValue(response, "Lock")
                    ?: extractTagValue(response, "IsLocked")
                    ?: extractTagValue(response, "SignalLock")
                val isLocked = lockedStr == "1" || lockedStr.equals("true", ignoreCase = true) || quality >= 25
                val sat = extractTagValue(response, "SatelliteName") ?: ""
                val tp = extractTagValue(response, "Transponder") ?: ""
                val ch = extractTagValue(response, "ProgramName")
                    ?: extractTagValue(response, "ServiceName")
                    ?: ""

                SignalTelemetry(
                    strengthPercent = strength,
                    qualityPercent = quality,
                    snrDb = (quality * 0.18f),
                    agcDbm = -95 + (strength * 0.55f).toInt(),
                    ber = if (isLocked) 0 else 999,
                    isLocked = isLocked,
                    activeSatellite = sat,
                    activeTransponder = tp,
                    activeChannelName = ch,
                    timestampMs = System.currentTimeMillis()
                )
            }
        }

    override suspend fun sendRemoteKey(profile: ReceiverProfile, key: RemoteKey): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val code = mapRemoteKeyCode(key)
                val xml = buildCommandXml(request = 1040, body = "<KeyCode>$code</KeyCode>")
                sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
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
                sendTcpCommand(profile.ipAddress, profile.controlPort, zapXml)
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
                sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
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
                val response = sendTcpCommand(profile.ipAddress, profile.controlPort, xml)
                extractTagValue(response, "StreamUrl")
                    ?: extractTagValue(response, "URL")
                    ?: "rtsp://${profile.ipAddress}:${profile.streamPort}/stream/$chId"
            }
        }

    private fun buildCommandXml(request: Int, body: String = ""): String {
        return "<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\"?>" +
            "<Command request=\"$request\">$body</Command>"
    }

    private fun sendTcpCommand(ip: String, port: Int, xmlPayload: String): String {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS

            val payloadBytes = xmlPayload.toByteArray(StandardCharsets.UTF_8)
            val header = String.format("Start%04d", payloadBytes.size).toByteArray(StandardCharsets.US_ASCII)

            val out = socket.getOutputStream()
            out.write(header)
            out.write(payloadBytes)
            out.flush()

            val input = BufferedInputStream(socket.getInputStream())
            return readFramedResponse(input)
        }
    }

    private fun readFramedResponse(input: InputStream): String {
        val headerBuf = ByteArray(16)
        val firstRead = input.read(headerBuf, 0, 9)
        if (firstRead <= 0) return ""

        val prefix = String(headerBuf, 0, firstRead, StandardCharsets.US_ASCII)
        if (prefix.startsWith("Start") && firstRead >= 9) {
            val len = prefix.substring(5, 9).trim().toIntOrNull()
            if (len != null && len in 1..2_000_000) {
                val body = ByteArray(len)
                var offset = 0
                while (offset < len) {
                    val count = input.read(body, offset, len - offset)
                    if (count <= 0) break
                    offset += count
                }
                return String(body, 0, offset, StandardCharsets.UTF_8)
            }
        }

        // Fallback: read until stream closes or XML end tag arrives
        val buffer = ByteArrayOutputStream()
        buffer.write(headerBuf, 0, firstRead)
        val chunk = ByteArray(4096)
        while (true) {
            val n = runCatching { input.read(chunk) }.getOrDefault(-1)
            if (n <= 0) break
            buffer.write(chunk, 0, n)
            val current = buffer.toString(StandardCharsets.UTF_8.name())
            if (current.contains("</Command>") || current.contains("</Response>") || buffer.size() > 512_000) {
                break
            }
        }
        return buffer.toString(StandardCharsets.UTF_8.name())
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
