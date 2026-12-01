package com.example.data.network

import android.util.Xml
import com.example.data.model.ChannelItem
import com.example.data.model.CurrentChannelInfo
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
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

enum class GmWireFraming(val label: String) {
    START_7_END_JSON("Start7+End-JSON"),
    START_7_END_XML("Start7+End-XML"),
    GCDH_16_LE_JSON("GCDH16-LE-JSON"),
    GCDH_16_BE_XML("GCDH16-BE-XML"),
    START_4_XML("Start4-XML"),
    RAW_JSON("Raw-JSON"),
    RAW_XML("Raw-XML")
}

/**
 * Full-featured G-MScreen / ALi / Guoxin (GX) / Sunplus / MediaStar (MS-V600, etc.) / Viark
 * TCP & HTTP-TS companion client.
 *
 * Implements:
 * - 15-byte "Start%07dEnd" JSON & XML framing (standard G-MScreen / mktvsmart)
 * - 16-byte "GCDH" binary framing (incoming & outgoing) with multi-slot length detection
 * - Legacy 9-byte "Start%04d" & raw JSON/XML fallback
 * - ZLIB (0x78 0x9C/0xDA/0x01/0x5E), GZIP (0x1F 0x8B), and raw Inflate decompression
 * - Persistent Mutex-guarded socket session + command caching for ultra-fast signal polling
 * - Current TV channel sync + HTTP-TS (port 8085) & RTSP (port 554) live stream probing
 */
class GmScreenProtocolClient(
    private val wifiHelper: WifiNetworkHelper? = null
) : ReceiverClient {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 2500
        private const val PROBE_READ_TIMEOUT_MS = 1150
        private const val READ_TIMEOUT_MS = 2400
        private const val CHANNEL_BATCH_SIZE = 30
        private const val MAX_CHANNELS = 1500

        internal fun encodeFrame(payload: String, framing: GmWireFraming, commandHint: Int = 0): ByteArray {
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
                        .putInt(commandHint)
                        .putInt(0)
                        .put(payloadBytes)
                        .array()
                }
                GmWireFraming.GCDH_16_BE_XML -> {
                    ByteBuffer.allocate(16 + payloadBytes.size)
                        .order(ByteOrder.BIG_ENDIAN)
                        .put("GCDH".toByteArray(StandardCharsets.US_ASCII))
                        .putInt(payloadBytes.size)
                        .putInt(commandHint)
                        .putInt(0)
                        .put(payloadBytes)
                        .array()
                }
                GmWireFraming.RAW_JSON, GmWireFraming.RAW_XML -> payloadBytes
            }
        }

        internal fun readFramedResponse(input: BufferedInputStream, depth: Int = 0): String {
            if (depth > 3) return ""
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
                            val tail5 = readExactBytesOrLess(input, 5)
                            val hdr15Bytes = first5 + digits4 + next1 + tail5
                            val hdr15 = String(hdr15Bytes, StandardCharsets.US_ASCII)
                            if (hdr15Bytes.size == 15 && hdr15.substring(12, 15) == "End") {
                                val len7 = hdr15.substring(5, 12).toIntOrNull()
                                if (len7 != null && len7 in 1..4_000_000) {
                                    val body = readExactBytesOrLess(input, len7)
                                    return decodePayloadBytes(body)
                                }
                                // 0-length heartbeat/ack packet: continue reading if next packet exists
                                if (len7 == 0 && input.available() > 0) {
                                    return readFramedResponse(input, depth + 1)
                                }
                            }
                        } else if (len4 != null && len4 in 1..4_000_000) {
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
                if (hdr16.size == 16) {
                    val w1Le = ByteBuffer.wrap(hdr16, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    val w2Le = ByteBuffer.wrap(hdr16, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    val w3Le = ByteBuffer.wrap(hdr16, 12, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    val w1Be = ByteBuffer.wrap(hdr16, 4, 4).order(ByteOrder.BIG_ENDIAN).int

                    val candidateLen = listOf(w1Le, w2Le, w3Le, w1Be).firstOrNull { it in 1..4_000_000 } ?: 0
                    if (candidateLen > 0) {
                        val body = readExactBytesOrLess(input, candidateLen)
                        // If w1Le was actually a small command ID while more compressed bytes are still waiting:
                        if (input.available() > 0 && looksLikeTruncatedCompression(body)) {
                            val extra = drainAvailableBytes(input)
                            return decodePayloadBytes(body + extra)
                        }
                        val decoded = decodePayloadBytes(body)
                        if (decoded.isNotBlank()) return decoded
                    }
                    // 16-byte ACK header with 0 payload length -> read immediately following payload frame
                    if (input.available() > 0) {
                        return readFramedResponse(input, depth + 1)
                    }
                    // Wait briefly for the paired payload chunk that follows a 16-byte GCDH ACK
                    val paired = readFramedResponse(input, depth + 1)
                    if (paired.isNotBlank()) return paired
                }
            }

            // Fallback for unframed XML / JSON / raw zlib chunks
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
                val text = decodePayloadBytes(buffer.toByteArray()).trim()
                if (text.contains("</Command>") ||
                    text.contains("</Response>") ||
                    text.contains("</ProgramList>") ||
                    text.contains("</ChannelList>") ||
                    text.contains("</Message>") ||
                    (text.startsWith("<") && text.endsWith("/>")) ||
                    (text.startsWith("{") && text.endsWith("}")) ||
                    (text.startsWith("[") && text.endsWith("]")) ||
                    buffer.size() > 512_000
                ) {
                    return text
                }
            }
            return decodePayloadBytes(buffer.toByteArray())
        }

        private fun looksLikeTruncatedCompression(bytes: ByteArray): Boolean {
            if (bytes.size < 2) return false
            val isZlib = bytes[0] == 0x78.toByte() &&
                (bytes[1] == 0x9C.toByte() || bytes[1] == 0xDA.toByte() || bytes[1] == 0x01.toByte() || bytes[1] == 0x5E.toByte())
            val isGzip = bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()
            if (!isZlib && !isGzip) return false
            return runCatching {
                if (isGzip) {
                    GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                } else {
                    InflaterInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                }
            }.isFailure
        }

        private fun drainAvailableBytes(input: BufferedInputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (input.available() > 0) {
                val n = input.read(buf, 0, minOf(buf.size, input.available().coerceAtLeast(1)))
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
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

        internal fun decodePayloadBytes(raw: ByteArray): String {
            if (raw.isEmpty()) return ""
            val scanLimit = (raw.size - 1).coerceAtMost(64)
            for (i in 0 until scanLimit) {
                if (raw[i] == 0x1F.toByte() && raw[i + 1] == 0x8B.toByte()) {
                    runCatching {
                        GZIPInputStream(ByteArrayInputStream(raw, i, raw.size - i)).use { gz ->
                            val text = gz.readBytes().toString(StandardCharsets.UTF_8)
                            if (text.isNotBlank()) return text
                        }
                    }
                }
                if (raw[i] == 0x78.toByte() && (
                        raw[i + 1] == 0x9C.toByte() ||
                            raw[i + 1] == 0xDA.toByte() ||
                            raw[i + 1] == 0x01.toByte() ||
                            raw[i + 1] == 0x5E.toByte()
                        )
                ) {
                    runCatching {
                        InflaterInputStream(ByteArrayInputStream(raw, i, raw.size - i)).use { inf ->
                            val text = inf.readBytes().toString(StandardCharsets.UTF_8)
                            if (text.isNotBlank()) return text
                        }
                    }
                    // Fallback: raw deflate (nowrap = true) skipping 2-byte zlib header
                    if (i + 2 < raw.size) {
                        runCatching {
                            val inflater = Inflater(true)
                            InflaterInputStream(ByteArrayInputStream(raw, i + 2, raw.size - i - 2), inflater).use { inf ->
                                val text = inf.readBytes().toString(StandardCharsets.UTF_8)
                                if (text.isNotBlank()) return text
                            }
                        }
                    }
                }
            }
            val asText = raw.toString(StandardCharsets.UTF_8)
            val startIdx = listOf(
                asText.indexOf("<?xml"),
                asText.indexOf("<"),
                asText.indexOf("{"),
                asText.indexOf("[")
            ).filter { it >= 0 }.minOrNull() ?: -1
            return if (startIdx > 0) asText.substring(startIdx) else asText
        }

        internal fun parseSignalPayload(response: String): SignalTelemetry? {
            if (response.isBlank()) return null

            val trimmed = response.trim()
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                runCatching {
                    val rootObj = if (trimmed.startsWith("{")) JSONObject(trimmed) else null
                    val targetObj = rootObj?.optJSONArray("array")?.optJSONObject(0)
                        ?: rootObj?.optJSONArray("data")?.optJSONObject(0)
                        ?: rootObj?.optJSONObject("tuner")
                        ?: rootObj
                        ?: JSONArray(trimmed).optJSONObject(0)

                    if (targetObj != null) {
                        val s = findIntInJson(
                            targetObj,
                            "SignalStrength", "Strength", "Level", "SignalIntensity",
                            "Intensity", "Signal", "AGC", "agc", "StrengthValue", "strength"
                        )
                        val q = findIntInJson(
                            targetObj,
                            "SignalQuality", "Quality", "SNR", "snr", "QualityValue", "quality"
                        )
                        if (s != null || q != null) {
                            val str = (s ?: 0).coerceIn(0, 100)
                            val qual = (q ?: 0).coerceIn(0, 100)
                            val lockVal = firstJsonString(targetObj, "Lock", "IsLocked", "SignalLock", "LockStatus", "Locked")
                            val isLocked = lockVal == "1" || lockVal.equals("true", true) || qual >= 20
                            return SignalTelemetry(
                                strengthPercent = str,
                                qualityPercent = qual,
                                snrDb = qual * 0.18f,
                                agcDbm = -95 + (str * 0.55f).toInt(),
                                ber = if (isLocked) 0 else 999,
                                isLocked = isLocked,
                                activeSatellite = firstJsonString(targetObj, "SatelliteName", "SatName", "sat"),
                                activeTransponder = firstJsonString(targetObj, "Transponder", "TpInfo", "Freq", "frequency"),
                                activeChannelName = firstJsonString(targetObj, "ProgramName", "ServiceName", "ChannelName", "CurProgramName"),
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
                ?: extractTagValue(response, "Intensity")
                ?: extractTagValue(response, "Signal")
                ?: extractTagValue(response, "AGC"))?.replace("%", "")?.trim()?.toIntOrNull()?.coerceIn(0, 100)
            val quality = (extractTagValue(response, "SignalQuality")
                ?: extractTagValue(response, "Quality")
                ?: extractTagValue(response, "SNR"))?.replace("%", "")?.trim()?.toIntOrNull()?.coerceIn(0, 100)

            if (strength == null && quality == null) return null

            val s = strength ?: 0
            val q = quality ?: 0
            val lockedStr = extractTagValue(response, "Lock")
                ?: extractTagValue(response, "IsLocked")
                ?: extractTagValue(response, "SignalLock")
                ?: extractTagValue(response, "LockStatus")
            val isLocked = lockedStr == "1" || lockedStr.equals("true", ignoreCase = true) || q >= 20
            val sat = extractTagValue(response, "SatelliteName") ?: extractTagValue(response, "SatName") ?: ""
            val tp = extractTagValue(response, "Transponder") ?: extractTagValue(response, "TpInfo") ?: ""
            val ch = extractTagValue(response, "ProgramName")
                ?: extractTagValue(response, "ServiceName")
                ?: extractTagValue(response, "ChannelName")
                ?: ""

            return SignalTelemetry(
                strengthPercent = s,
                qualityPercent = q,
                snrDb = q * 0.18f,
                agcDbm = -95 + (s * 0.55f).toInt(),
                ber = if (isLocked) 0 else 999,
                isLocked = isLocked,
                activeSatellite = sat,
                activeTransponder = tp,
                activeChannelName = ch,
                timestampMs = System.currentTimeMillis()
            )
        }

        internal fun parseAnyChannelPayload(payload: String, profile: ReceiverProfile): List<ChannelItem> {
            val trimmed = payload.trim()
            if (trimmed.isBlank()) return emptyList()
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                val jsonItems = parseJsonChannelList(trimmed, profile)
                if (jsonItems.isNotEmpty()) return jsonItems
            }
            if (trimmed.startsWith("<")) {
                return parseXmlChannelList(trimmed, profile)
            }
            return emptyList()
        }

        internal fun parseCurrentChannelPayload(payload: String, profile: ReceiverProfile): CurrentChannelInfo? {
            val trimmed = payload.trim()
            if (trimmed.isBlank()) return null

            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                val parsed = runCatching {
                    val rootObj = if (trimmed.startsWith("{")) JSONObject(trimmed) else null
                    val target = rootObj?.optJSONArray("array")?.optJSONObject(0)
                        ?: rootObj?.optJSONArray("data")?.optJSONObject(0)
                        ?: rootObj
                        ?: JSONArray(trimmed).optJSONObject(0)
                        ?: return@runCatching null

                    val name = firstJsonString(
                        target,
                        "CurProgramName", "ProgramName", "ServiceName", "ChannelName", "PlayingName", "name"
                    )
                    val id = firstJsonString(
                        target,
                        "CurProgramId", "ProgramId", "ServiceID", "ChannelId", "id"
                    )
                    val num = findIntInJson(
                        target,
                        "CurProgramIndex", "ProgramIndex", "ServiceIndex", "ChannelNumber", "ChannelNum", "Number"
                    ) ?: 0
                    val sat = firstJsonString(target, "SatelliteName", "SatName")
                    val tp = firstJsonString(target, "Transponder", "TpInfo", "Freq")
                    val url = firstJsonString(target, "StreamUrl", "PlayUrl", "URL", "url")
                        .ifBlank {
                            if (id.isNotBlank()) "http://${profile.ipAddress}:8085/player.$id" else ""
                        }

                    if (name.isBlank() && id.isBlank() && num <= 0) null
                    else CurrentChannelInfo(
                        programId = id,
                        number = num,
                        name = name,
                        satellite = sat,
                        transponder = tp,
                        streamUrl = url
                    )
                }.getOrNull()
                if (parsed != null) return parsed
            }

            val name = extractTagValue(trimmed, "CurProgramName")
                ?: extractTagValue(trimmed, "ProgramName")
                ?: extractTagValue(trimmed, "ServiceName")
                ?: extractTagValue(trimmed, "ChannelName")
                ?: ""
            val id = extractTagValue(trimmed, "CurProgramId")
                ?: extractTagValue(trimmed, "ProgramId")
                ?: extractTagValue(trimmed, "ServiceID")
                ?: ""
            val num = (extractTagValue(trimmed, "CurProgramIndex")
                ?: extractTagValue(trimmed, "ProgramIndex")
                ?: extractTagValue(trimmed, "ChannelNum")
                ?: extractTagValue(trimmed, "Number"))?.toIntOrNull() ?: 0
            val sat = extractTagValue(trimmed, "SatelliteName") ?: extractTagValue(trimmed, "SatName") ?: ""
            val tp = extractTagValue(trimmed, "Transponder") ?: ""

            if (name.isBlank() && id.isBlank() && num <= 0) return null
            return CurrentChannelInfo(
                programId = id,
                number = num,
                name = name,
                satellite = sat,
                transponder = tp,
                streamUrl = if (id.isNotBlank()) "http://${profile.ipAddress}:8085/player.$id" else ""
            )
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
                        val name = firstJsonString(
                            item,
                            "ProgramName", "ServiceName", "ChannelName", "name", "Title"
                        )
                        if (name.isBlank()) continue
                        val id = firstJsonString(
                            item,
                            "ProgramId", "ServiceID", "ChannelId", "id"
                        ).ifBlank { "${i + 1}" }
                        val num = findIntInJson(
                            item,
                            "ProgramIndex", "ServiceIndex", "ChannelIndex", "Number", "LCN", "index"
                        ) ?: (i + 1)
                        val url = firstJsonString(item, "StreamUrl", "PlayUrl", "URL", "url")
                            .ifBlank { "http://${profile.ipAddress}:8085/player.$id" }
                        val tvType = firstJsonString(item, "TvType", "IsRadio", "ServiceType")
                        val isRadio = tvType == "1" || tvType.equals("radio", true)
                        list.add(
                            ChannelItem(
                                id = id,
                                number = num,
                                name = name,
                                satellite = firstJsonString(item, "SatelliteName", "SatName"),
                                transponder = firstJsonString(item, "Transponder", "TpInfo", "Freq"),
                                streamUrl = url,
                                isHd = firstJsonString(item, "IsHD") == "1" ||
                                    firstJsonString(item, "VideoType").contains("HD", true) ||
                                    name.contains("HD", true) ||
                                    name.contains("4K", true),
                                isScrambled = firstJsonString(item, "Scramble", "IsScramble") == "1",
                                isRadio = isRadio
                            )
                        )
                    }
                }
            }
            return list
        }

        private fun parseXmlChannelList(xml: String, profile: ReceiverProfile): List<ChannelItem> {
            val items = mutableListOf<ChannelItem>()
            val itemTags = setOf("program", "channel", "service", "item", "parm", "row")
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
                                    "streamurl", "playurl", "url" ->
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
                                        "http://${profile.ipAddress}:8085/player.$resolvedId"
                                    }
                                    items.add(
                                        ChannelItem(
                                            id = resolvedId,
                                            number = currentNum,
                                            name = currentName,
                                            satellite = currentSat,
                                            transponder = currentTp,
                                            streamUrl = resolvedUrl,
                                            isHd = isHd || currentName.contains("HD", true) || currentName.contains("4K", true),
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
            return runCatching {
                if (parser.next() == XmlPullParser.TEXT) {
                    val t = parser.text.orEmpty().trim()
                    parser.nextTag()
                    t
                } else ""
            }.getOrDefault("")
        }

        private fun firstJsonString(obj: JSONObject, vararg keys: String): String {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.opt(k)?.toString()?.trim().orEmpty()
                    if (v.isNotBlank() && v != "null") return v
                }
            }
            return ""
        }

        private fun findIntInJson(obj: JSONObject, vararg keys: String): Int? {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val raw = obj.opt(k)?.toString()?.trim()?.replace("%", "") ?: continue
                    raw.toIntOrNull()?.let { return it }
                    raw.toDoubleOrNull()?.toInt()?.let { return it }
                }
            }
            return null
        }

        private fun extractTagValue(xml: String, tagName: String): String? {
            val pattern = Regex("<$tagName>([^<]+)</$tagName>", RegexOption.IGNORE_CASE)
            val tagMatch = pattern.find(xml)?.groupValues?.getOrNull(1)?.trim()
            if (!tagMatch.isNullOrBlank()) return tagMatch

            val attrPattern = Regex("""$tagName\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            return attrPattern.find(xml)?.groupValues?.getOrNull(1)?.trim()
        }

        private fun extractJsonField(jsonText: String, vararg keys: String): String? {
            val trimmed = jsonText.trim()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return null
            return runCatching {
                val obj = if (trimmed.startsWith("{")) {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("array")?.optJSONObject(0)
                        ?: root.optJSONArray("data")?.optJSONObject(0)
                        ?: root
                } else {
                    JSONArray(trimmed).optJSONObject(0)
                } ?: return@runCatching null

                for (k in keys) {
                    val v = obj.optString(k).trim()
                    if (v.isNotBlank() && v != "null") return@runCatching v
                }
                null
            }.getOrNull()
        }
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
    private val detectedSignalCmdByEndpoint = ConcurrentHashMap<String, Int>()
    private val detectedCurrentChCmdByEndpoint = ConcurrentHashMap<String, Int>()
    private val lastKnownChannelCountByEndpoint = ConcurrentHashMap<String, Int>()

    @Volatile
    var lastDiagnosticNote: String = ""
        private set

    override suspend fun disconnect() {
        sessionMutex.withLock {
            activeSession?.closeQuietly()
            activeSession = null
        }
    }

    private fun endpointKey(profile: ReceiverProfile): String = "${profile.ipAddress}:${profile.controlPort}"

    private fun framingFor(profile: ReceiverProfile): GmWireFraming =
        detectedFramingByEndpoint[endpointKey(profile)] ?: GmWireFraming.START_7_END_JSON

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    activeSession?.closeQuietly()
                    activeSession = null

                    var session = openOrReuseSessionLocked(
                        ip = profile.ipAddress,
                        port = profile.controlPort,
                        readTimeoutMs = PROBE_READ_TIMEOUT_MS
                    )

                    val passiveGreeting = readPassiveBannerLocked(session)
                    if (passiveGreeting.isNotBlank()) {
                        lastDiagnosticNote = "Greeting: ${passiveGreeting.take(120)}"
                    }

                    for (framing in GmWireFraming.entries) {
                        val probes = buildHandshakePayloads(framing)
                        for ((cmdId, payload) in probes) {
                            val reply = runCatching {
                                sendRawPayloadLocked(session, payload, framing, expectReply = true, commandHint = cmdId)
                            }.getOrNull().orEmpty()

                            if (reply.isNotBlank()) {
                                detectedFramingByEndpoint[endpointKey(profile)] = framing
                                // Ensure login command 998 is sent if initial reply came from cmd 14 or 0
                                if (cmdId != 998) {
                                    runCatching {
                                        val loginPayload = buildHandshakePayloads(framing)
                                            .firstOrNull { it.first == 998 }?.second
                                        if (loginPayload != null) {
                                            sendRawPayloadLocked(session, loginPayload, framing, expectReply = true, commandHint = 998)
                                        }
                                    }
                                }
                                extractChannelCount(reply)?.let { cnt ->
                                    if (cnt > 0) lastKnownChannelCountByEndpoint[endpointKey(profile)] = cnt
                                }
                                runCatching { session.socket.soTimeout = READ_TIMEOUT_MS }
                                lastDiagnosticNote = "فریم ${framing.label}: ${reply.take(150)}"
                                val model = extractModelName(reply) ?: "G-MScreen (${framing.label})"
                                return@runCatching model
                            }
                        }
                        activeSession?.closeQuietly()
                        activeSession = null
                        session = openOrReuseSessionLocked(
                            ip = profile.ipAddress,
                            port = profile.controlPort,
                            readTimeoutMs = PROBE_READ_TIMEOUT_MS
                        )
                    }

                    lastDiagnosticNote = "پورت ${profile.controlPort} باز شد اما رسیور به دستورات G-MScreen پاسخی نداد."
                    error("پورت ${profile.controlPort} باز است ولی پاسخ پروتکل G-MScreen دریافت نشد")
                }
            }
        }

    suspend fun runDiagnostics(profile: ReceiverProfile): String = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val sb = StringBuilder()
            val portsToCheck = listOf(20000, 8000, 8085, 80, 8080, 554, 49152, 19999)
            val openPorts = mutableListOf<Int>()
            for (p in portsToCheck) {
                val ok = runCatching {
                    (wifiHelper?.createLanSocket(profile.ipAddress, p, 450, 450)
                        ?: Socket().apply { connect(InetSocketAddress(profile.ipAddress, p), 450) }).use { true }
                }.getOrDefault(false)
                if (ok) openPorts.add(p)
            }
            sb.append("پورت‌های باز: ${if (openPorts.isEmpty()) "هیچ‌کدام" else openPorts.joinToString(", ")}\n")

            val targetPort = if (profile.controlPort in openPorts) {
                profile.controlPort
            } else {
                openPorts.firstOrNull { it == 20000 || it == 8000 }
            }
            if (targetPort != null) {
                for (framing in listOf(
                    GmWireFraming.START_7_END_JSON,
                    GmWireFraming.START_7_END_XML,
                    GmWireFraming.GCDH_16_LE_JSON,
                    GmWireFraming.START_4_XML
                )) {
                    runCatching {
                        val sock = wifiHelper?.createLanSocket(profile.ipAddress, targetPort, 1500, 1300)
                            ?: Socket().apply {
                                connect(InetSocketAddress(profile.ipAddress, targetPort), 1500)
                                soTimeout = 1300
                            }
                        sock.use { s ->
                            val input = BufferedInputStream(s.getInputStream())
                            val passive = readPassiveRawLocked(s, input)
                            if (passive.isNotEmpty()) {
                                sb.append("Passive(${passive.size}B): ${toHexPreview(passive)}\n")
                            }
                            val (cmdId, payload) = buildHandshakePayloads(framing).first()
                            val packet = encodeFrame(payload, framing, cmdId)
                            s.getOutputStream().write(packet)
                            s.getOutputStream().flush()
                            val decoded = readFramedResponse(input)
                            if (decoded.isNotBlank()) {
                                sb.append("${framing.label} -> ${decoded.take(120)}\n")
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

    override suspend fun fetchCurrentChannel(profile: ReceiverProfile): Result<CurrentChannelInfo?> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    val key = endpointKey(profile)
                    val cachedCmd = detectedCurrentChCmdByEndpoint[key]
                    val cmdIds = if (cachedCmd != null) {
                        listOf(cachedCmd) + listOf(14, 1008, 3, 12, 1016).filter { it != cachedCmd }
                    } else {
                        listOf(14, 1008, 3, 12, 1016)
                    }

                    for (cmdId in cmdIds) {
                        val payload = if (isJsonFraming(framing)) {
                            """{"request":"$cmdId"}"""
                        } else {
                            buildCommandXml(request = cmdId)
                        }
                        val reply = runCatching {
                            sendWithReconnectLocked(profile, activeSession ?: session, payload, framing, commandHint = cmdId)
                        }.getOrNull().orEmpty()
                        if (reply.isNotBlank()) {
                            extractChannelCount(reply)?.let { cnt ->
                                if (cnt > 0) lastKnownChannelCountByEndpoint[key] = cnt
                            }
                            val info = parseCurrentChannelPayload(reply, profile)
                            if (info != null) {
                                detectedCurrentChCmdByEndpoint[key] = cmdId
                                return@runCatching info
                            }
                        }
                    }
                    null
                }
            }
        }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val key = endpointKey(profile)
                    var session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)

                    // Ensure login & STB info (ChannelNum) before paging channels
                    val infoReply = runCatching {
                        sendRawPayloadLocked(
                            session,
                            buildHandshakePayloads(framing).first { it.first == 14 }.second,
                            framing,
                            expectReply = true,
                            commandHint = 14
                        )
                    }.getOrNull().orEmpty()
                    extractChannelCount(infoReply)?.let { cnt ->
                        if (cnt > 0) lastKnownChannelCountByEndpoint[key] = cnt
                    }

                    runCatching {
                        val loginPayload = buildHandshakePayloads(framing).first { it.first == 998 }.second
                        sendRawPayloadLocked(session, loginPayload, framing, expectReply = true, commandHint = 998)
                    }

                    val expectedTotal = (lastKnownChannelCountByEndpoint[key] ?: MAX_CHANNELS).coerceIn(30, MAX_CHANNELS)
                    val allChannels = mutableListOf<ChannelItem>()

                    var from = 0
                    while (from < expectedTotal) {
                        val to = (from + CHANNEL_BATCH_SIZE - 1).coerceAtMost(expectedTotal - 1)
                        val payload = buildChannelBatchPayload(framing, from, to)
                        val reply = sendWithReconnectLocked(profile, activeSession ?: session, payload, framing, commandHint = 0)
                        if (from == 0 && reply.isNotBlank()) {
                            lastDiagnosticNote = "پاسخ شبکه (${framing.label}): ${reply.take(150)}"
                        }
                        val batch = parseAnyChannelPayload(reply, profile)
                        if (batch.isEmpty()) break
                        allChannels.addAll(batch)
                        if (batch.size < CHANNEL_BATCH_SIZE / 2) break
                        from += CHANNEL_BATCH_SIZE
                    }

                    // Fallback matrix across all payload & framing dialects if primary yielded 0 channels
                    if (allChannels.isEmpty()) {
                        val candidateAttempts = listOf(
                            GmWireFraming.START_7_END_JSON to """{"request":"0","FromIndex":"0","ToIndex":"99"}""",
                            GmWireFraming.START_7_END_JSON to """{"request":"0","FromIndex":0,"ToIndex":29}""",
                            GmWireFraming.START_7_END_JSON to """{"request":0,"FromIndex":0,"ToIndex":29}""",
                            GmWireFraming.START_7_END_JSON to """{"request":"0","TvState":"0","FromIndex":"0","ToIndex":"29"}""",
                            GmWireFraming.START_7_END_JSON to """{"request":"0"}""",
                            GmWireFraming.START_7_END_JSON to """{"request":"100","FromIndex":"0","ToIndex":"29"}""",
                            GmWireFraming.START_7_END_XML to buildCommandXml(0, "<FromIndex>0</FromIndex><ToIndex>29</ToIndex>"),
                            GmWireFraming.START_7_END_XML to buildCommandXml(0, "<TvState>0</TvState><FromIndex>0</FromIndex><ToIndex>29</ToIndex>"),
                            GmWireFraming.START_7_END_XML to buildCommandXml(0),
                            GmWireFraming.GCDH_16_LE_JSON to """{"request":"0","FromIndex":"0","ToIndex":"29"}""",
                            GmWireFraming.START_4_XML to buildCommandXml(0, "<FromIndex>0</FromIndex><ToIndex>29</ToIndex>")
                        )
                        for ((tryFraming, reqPayload) in candidateAttempts) {
                            session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                            runCatching {
                                val login = buildHandshakePayloads(tryFraming).first { it.first == 998 }.second
                                sendRawPayloadLocked(session, login, tryFraming, expectReply = true, commandHint = 998)
                            }
                            val reply = runCatching {
                                sendWithReconnectLocked(profile, activeSession ?: session, reqPayload, tryFraming, commandHint = 0)
                            }.getOrNull().orEmpty()
                            if (reply.isNotBlank()) {
                                lastDiagnosticNote = "پاسخ (${tryFraming.label}): ${reply.take(150)}"
                            }
                            val parsed = parseAnyChannelPayload(reply, profile)
                            if (parsed.isNotEmpty()) {
                                detectedFramingByEndpoint[key] = tryFraming
                                allChannels.addAll(parsed)
                                val batchStep = if (reqPayload.contains("99")) 100 else CHANNEL_BATCH_SIZE
                                if (parsed.size >= batchStep / 2) {
                                    var nextFrom = parsed.size
                                    while (nextFrom < expectedTotal) {
                                        val nextTo = (nextFrom + batchStep - 1).coerceAtMost(expectedTotal - 1)
                                        val nextPayload = buildChannelBatchPayload(tryFraming, nextFrom, nextTo)
                                        val nextReply = runCatching {
                                            sendWithReconnectLocked(profile, activeSession ?: session, nextPayload, tryFraming, commandHint = 0)
                                        }.getOrNull().orEmpty()
                                        val nextBatch = parseAnyChannelPayload(nextReply, profile)
                                        if (nextBatch.isEmpty()) break
                                        allChannels.addAll(nextBatch)
                                        if (nextBatch.size < batchStep / 2) break
                                        nextFrom += batchStep
                                    }
                                }
                                break
                            }
                        }
                    }

                    allChannels
                        .distinctBy { "${it.number}_${it.id}_${it.name}" }
                        .sortedBy { it.number }
                }
            }
        }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val key = endpointKey(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)

                    val defaultOrder = listOf(1016, 1012, 1004, 14, 1018, 1019, 1007, 15, 1020, 20, 21, 3, 1008)
                    val cachedCmd = detectedSignalCmdByEndpoint[key]
                    val cmdIds = if (cachedCmd != null) {
                        listOf(cachedCmd) + defaultOrder.filter { it != cachedCmd }
                    } else {
                        defaultOrder
                    }

                    var lastRawReply = ""
                    for (cmdId in cmdIds) {
                        val payload = if (isJsonFraming(framing)) {
                            """{"request":"$cmdId"}"""
                        } else {
                            buildCommandXml(request = cmdId)
                        }
                        val reply = runCatching {
                            sendWithReconnectLocked(profile, activeSession ?: session, payload, framing, commandHint = cmdId)
                        }.getOrNull().orEmpty()
                        if (reply.isNotBlank()) {
                            lastRawReply = reply
                            val parsed = parseSignalPayload(reply)
                            if (parsed != null) {
                                detectedSignalCmdByEndpoint[key] = cmdId
                                return@runCatching parsed
                            }
                        }
                    }

                    if (lastRawReply.isNotBlank()) {
                        lastDiagnosticNote = "پاسخ سیگنال نامشخص: ${lastRawReply.take(140)}"
                    }
                    error("پاسخی از تیونر رسیور دریافت نشد")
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
                    sendWithReconnectLocked(profile, session, payload, framing, expectReply = false, commandHint = 1040)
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

                    // Switch channel on TV (1000) & trigger stream handshake (1009)
                    val tvZapPayload = if (isJsonFraming(framing)) {
                        """{"request":"1000","TvState":"0","ProgramId":"${channel.id}"}"""
                    } else {
                        buildCommandXml(1000, "<ProgramId>${channel.id}</ProgramId><ProgramIndex>${channel.number}</ProgramIndex>")
                    }
                    runCatching {
                        sendWithReconnectLocked(profile, session, tvZapPayload, framing, expectReply = false, commandHint = 1000)
                    }

                    val streamPayload = if (isJsonFraming(framing)) {
                        """{"request":"1009","TvState":"0","ProgramId":"${channel.id}"}"""
                    } else {
                        buildCommandXml(1009, "<TvState>0</TvState><ProgramId>${channel.id}</ProgramId>")
                    }
                    val reply = runCatching {
                        sendWithReconnectLocked(profile, activeSession ?: session, streamPayload, framing, expectReply = true, commandHint = 1009)
                    }.getOrNull().orEmpty()

                    extractStreamUrl(reply)
                        ?: probeReachableStreamUrl(profile, channel)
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
                    sendWithReconnectLocked(profile, session, payload, framing, expectReply = false, commandHint = 1015)
                    Unit
                }
            }
        }

    override suspend fun resolveStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): Result<String> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    if (profile.streamUrlOverride.isNotBlank()) return@runCatching profile.streamUrlOverride.trim()
                    val framing = framingFor(profile)
                    val session = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
                    val chId = channel?.id ?: "0"
                    val payload = if (isJsonFraming(framing)) {
                        """{"request":"1009","TvState":"0","ProgramId":"$chId"}"""
                    } else {
                        buildCommandXml(1009, "<TvState>0</TvState><ProgramId>$chId</ProgramId>")
                    }
                    val response = runCatching {
                        sendWithReconnectLocked(profile, session, payload, framing, commandHint = 1009)
                    }.getOrNull().orEmpty()

                    extractStreamUrl(response)
                        ?: probeReachableStreamUrl(profile, channel)
                }
            }
        }

    private fun probeReachableStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): String {
        if (profile.streamUrlOverride.isNotBlank()) return profile.streamUrlOverride.trim()
        val ip = profile.ipAddress
        val chId = channel?.id?.ifBlank { "1" } ?: "1"

        // G-MScreen / MediaStar standard ports: HTTP-TS on 8085 (/player.<id>), RTSP on 554, HTTP on 8000/8080
        val port8085Open = isTcpPortOpen(ip, 8085)
        val port554Open = isTcpPortOpen(ip, 554)
        val portStreamOpen = isTcpPortOpen(ip, profile.streamPort)

        if (channel != null && channel.streamUrl.isNotBlank()) {
            val existing = channel.streamUrl.trim()
            if (existing.contains(":8085") && port8085Open) return existing
            if (existing.contains(":554") && port554Open) return existing
        }

        return when {
            port8085Open -> "http://$ip:8085/player.$chId"
            port554Open -> "rtsp://$ip:554/stream/$chId"
            portStreamOpen && profile.streamPort == 8085 -> "http://$ip:8085/player.$chId"
            portStreamOpen && profile.streamPort != 554 -> "http://$ip:${profile.streamPort}/$chId"
            else -> "http://$ip:8085/player.$chId"
        }
    }

    private fun isTcpPortOpen(ip: String, port: Int): Boolean {
        return runCatching {
            (wifiHelper?.createLanSocket(ip, port, 450, 450)
                ?: Socket().apply { connect(InetSocketAddress(ip, port), 450) }).use { true }
        }.getOrDefault(false)
    }

    private fun extractStreamUrl(response: String): String? {
        if (response.isBlank()) return null
        val direct = extractTagValue(response, "StreamUrl")
            ?: extractTagValue(response, "PlayUrl")
            ?: extractTagValue(response, "URL")
            ?: extractJsonField(response, "StreamUrl", "PlayUrl", "url", "URL", "rtsp")
        if (!direct.isNullOrBlank()) return direct
        val urlRegex = Regex("""(?:rtsp|http|rtp|udp)://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
        return urlRegex.find(response)?.value
    }

    private fun isJsonFraming(framing: GmWireFraming): Boolean =
        framing == GmWireFraming.START_7_END_JSON ||
            framing == GmWireFraming.GCDH_16_LE_JSON ||
            framing == GmWireFraming.RAW_JSON

    private fun buildHandshakePayloads(framing: GmWireFraming): List<Pair<Int, String>> {
        return if (isJsonFraming(framing)) {
            listOf(
                14 to """{"request":"14"}""",
                998 to """{"request":"998","data":"SatLink","uuid":"SatLinkAndroid"}""",
                998 to """{"request":"998"}""",
                15 to """{"request":"15"}""",
                0 to """{"request":"0","FromIndex":"0","ToIndex":"9"}"""
            )
        } else {
            listOf(
                14 to buildCommandXml(request = 14),
                998 to buildCommandXml(request = 998, body = "<data>SatLink</data><uuid>SatLinkAndroid</uuid>"),
                998 to buildCommandXml(request = 998),
                15 to buildCommandXml(request = 15),
                0 to buildCommandXml(request = 0, body = "<FromIndex>0</FromIndex><ToIndex>9</ToIndex>")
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

    private fun openOrReuseSessionLocked(
        ip: String,
        port: Int,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): PersistentSession {
        val current = activeSession
        if (current != null && current.ip == ip && current.port == port && current.isAlive) {
            runCatching { current.socket.soTimeout = readTimeoutMs }
            return current
        }
        current?.closeQuietly()
        val socket = wifiHelper?.createLanSocket(ip, port, CONNECT_TIMEOUT_MS, readTimeoutMs)
            ?: Socket().apply {
                connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
                soTimeout = readTimeoutMs
            }
        runCatching {
            socket.keepAlive = true
            socket.tcpNoDelay = true
        }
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
            socket.soTimeout = 250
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
        expectReply: Boolean = true,
        commandHint: Int = 0
    ): String {
        return try {
            sendRawPayloadLocked(session, payload, framing, expectReply, commandHint)
        } catch (_: Throwable) {
            session.closeQuietly()
            activeSession = null
            val fresh = openOrReuseSessionLocked(profile.ipAddress, profile.controlPort)
            sendRawPayloadLocked(fresh, payload, framing, expectReply, commandHint)
        }
    }

    private fun sendRawPayloadLocked(
        session: PersistentSession,
        payload: String,
        framing: GmWireFraming,
        expectReply: Boolean,
        commandHint: Int = 0
    ): String {
        val packet = encodeFrame(payload, framing, commandHint)
        val out = session.socket.getOutputStream()
        out.write(packet)
        out.flush()

        if (!expectReply) {
            val prevTimeout = session.socket.soTimeout
            session.socket.soTimeout = 150
            runCatching {
                if (session.input.available() > 0) {
                    val trash = ByteArray(1024)
                    session.input.read(trash)
                }
            }
            runCatching { session.socket.soTimeout = prevTimeout }
            return ""
        }

        return readFramedResponse(session.input)
    }

    private fun buildCommandXml(request: Int, body: String = ""): String {
        return "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>" +
            "<Command request=\"$request\">$body</Command>"
    }

    private fun toHexPreview(bytes: ByteArray): String {
        return bytes.take(16).joinToString(" ") { b -> String.format("%02X", b) }
    }

    private fun extractChannelCount(reply: String): Int? {
        val xmlVal = extractTagValue(reply, "ChannelNum")?.toIntOrNull()
        if (xmlVal != null && xmlVal > 0) return xmlVal
        val jsonVal = extractJsonField(reply, "ChannelNum", "TotalNum", "ProgramCount")?.toIntOrNull()
        return jsonVal?.takeIf { it > 0 }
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
        val model = extractJsonField(reply, "ProductName", "StbModel", "Model", "DeviceName", "model", "name")
        val sw = extractJsonField(reply, "SoftwareVersion", "SwVersion")
        return when {
            !model.isNullOrBlank() && !sw.isNullOrBlank() -> "$model (v$sw)"
            !model.isNullOrBlank() -> model
            else -> null
        }
    }

    private fun mapRemoteKeyCode(key: RemoteKey): Int = when (key) {
        RemoteKey.POWER -> 1
        RemoteKey.MUTE -> 2
        RemoteKey.UP -> 19
        RemoteKey.DOWN -> 20
        RemoteKey.LEFT -> 21
        RemoteKey.RIGHT -> 22
        RemoteKey.OK -> 23
        RemoteKey.MENU -> 24
        RemoteKey.EXIT -> 25
        RemoteKey.INFO -> 26
        RemoteKey.EPG -> 27
        RemoteKey.FAV -> 28
        RemoteKey.SAT -> 29
        RemoteKey.AUDIO -> 30
        RemoteKey.SUBTITLE -> 31
        RemoteKey.RECALL -> 32
        RemoteKey.TV_RADIO -> 33
        RemoteKey.VOL_UP -> 34
        RemoteKey.VOL_DOWN -> 35
        RemoteKey.CH_UP -> 36
        RemoteKey.CH_DOWN -> 37
        RemoteKey.PLAY_PAUSE -> 40
        RemoteKey.STOP -> 41
        RemoteKey.REWIND -> 42
        RemoteKey.FAST_FORWARD -> 43
        RemoteKey.RECORD -> 44
        RemoteKey.RED -> 50
        RemoteKey.GREEN -> 51
        RemoteKey.YELLOW -> 52
        RemoteKey.BLUE -> 53
        RemoteKey.NUM_0 -> 10
        RemoteKey.NUM_1 -> 11
        RemoteKey.NUM_2 -> 12
        RemoteKey.NUM_3 -> 13
        RemoteKey.NUM_4 -> 14
        RemoteKey.NUM_5 -> 15
        RemoteKey.NUM_6 -> 16
        RemoteKey.NUM_7 -> 17
        RemoteKey.NUM_8 -> 18
        RemoteKey.NUM_9 -> 19
    }
}
