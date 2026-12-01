package com.example.data.network

import com.example.data.model.ChannelItem
import com.example.data.model.CurrentChannelInfo
import com.example.data.model.ReceiverProfile
import com.example.data.model.RemoteKey
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

enum class GmWireFraming(val label: String) {
    START_7_END_ZLIB_JSON("Start7+End-Zlib-JSON"),
    START_7_END_JSON("Start7+End-JSON"),
    START_7_END_ZLIB_XML("Start7+End-Zlib-XML"),
    START_7_END_XML("Start7+End-XML"),
    START_7_END_ZLIB_GCDH_JSON("Start7+End-Zlib-GCDH-JSON"),
    START_7_END_ZLIB_GCDH_XML("Start7+End-Zlib-GCDH-XML"),
    START_7_END_GCDH_JSON("Start7+End-GCDH-JSON"),
    START_7_END_GCDH_XML("Start7+End-GCDH-XML"),
    GCDH_16_LE_ZLIB_JSON("GCDH16-LE-Zlib-JSON"),
    GCDH_16_LE_ZLIB_XML("GCDH16-LE-Zlib-XML"),
    GCDH_16_LE_JSON("GCDH16-LE-JSON"),
    GCDH_16_BE_XML("GCDH16-BE-XML"),
    START_4_XML("Start4-XML"),
    RAW_JSON("Raw-JSON"),
    RAW_XML("Raw-XML")
}

internal data class GmDecodedPacket(
    val msgType: Int = 0,
    val status: Int = 0,
    val text: String = "",
    val rawBytes: ByteArray = ByteArray(0),
    val isXor5BLoginBlock: Boolean = false
)

/**
 * Multi-dialect G-MScreen (mktvsmart.screen) / Guoxin (GX) / ALi / MediaStar / Viark / StarSat client.
 *
 * Handles verified wire protocols:
 * - Login command 998 across XML, Zlib-XML, JSON, Zlib-JSON, and GCDH
 * - 108-byte G_MS_BROADCAST_INFO ("39WwijOog54a") block (reversed XOR-0x5B, forward XOR-0x5B, raw)
 * - Start%07dEnd + JSON/XML, Start%07dEnd + zlib(JSON/XML), Start%07dEnd + GCDH, GCDH16 + zlib/raw, Start%04d
 * - Unsolicited 2000-2999 push notifications (e.g. 2001 current TV channel changed)
 * - Case-insensitive JSON and arbitrary-depth XML (<array>, <Program>, <item>, etc.) channel/signal parsing
 * - Fast timeout-bounded probing so mutex never starves UI/signal meter
 */
class GmScreenProtocolClient(
    private val wifiHelper: WifiNetworkHelper? = null
) : ReceiverClient {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 2200
        private const val PROBE_READ_TIMEOUT_MS = 550
        private const val FALLBACK_READ_TIMEOUT_MS = 850
        private const val READ_TIMEOUT_MS = 2200
        private const val CHANNEL_BATCH_SIZE = 100
        private const val MAX_CHANNELS = 3000
        private const val GM_BROADCAST_MAGIC = "39WwijOog54a"

        private fun zlibCompress(bytes: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            DeflaterOutputStream(out).use { it.write(bytes) }
            return out.toByteArray()
        }

        private fun buildGcdhPacket(payloadBytes: ByteArray, commandHint: Int, bigEndian: Boolean = false): ByteArray {
            val order = if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
            return ByteBuffer.allocate(16 + payloadBytes.size)
                .order(order)
                .put("GCDH".toByteArray(StandardCharsets.US_ASCII))
                .putInt(payloadBytes.size)
                .putInt(commandHint)
                .putInt(0)
                .put(payloadBytes)
                .array()
        }

        internal fun encodeFrame(payload: String, framing: GmWireFraming, commandHint: Int = 0): ByteArray {
            val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8)
            return when (framing) {
                GmWireFraming.START_7_END_ZLIB_JSON, GmWireFraming.START_7_END_ZLIB_XML -> {
                    val compressed = zlibCompress(payloadBytes)
                    val hdr = String.format("Start%07dEnd", compressed.size).toByteArray(StandardCharsets.US_ASCII)
                    hdr + compressed
                }
                GmWireFraming.START_7_END_ZLIB_GCDH_JSON, GmWireFraming.START_7_END_ZLIB_GCDH_XML -> {
                    val gcdh = buildGcdhPacket(payloadBytes, commandHint, bigEndian = false)
                    val compressed = zlibCompress(gcdh)
                    val hdr = String.format("Start%07dEnd", compressed.size).toByteArray(StandardCharsets.US_ASCII)
                    hdr + compressed
                }
                GmWireFraming.START_7_END_GCDH_JSON, GmWireFraming.START_7_END_GCDH_XML -> {
                    val gcdh = buildGcdhPacket(payloadBytes, commandHint, bigEndian = false)
                    val hdr = String.format("Start%07dEnd", gcdh.size).toByteArray(StandardCharsets.US_ASCII)
                    hdr + gcdh
                }
                GmWireFraming.START_7_END_JSON, GmWireFraming.START_7_END_XML -> {
                    val hdr = String.format("Start%07dEnd", payloadBytes.size).toByteArray(StandardCharsets.US_ASCII)
                    hdr + payloadBytes
                }
                GmWireFraming.START_4_XML -> {
                    val hdr = String.format("Start%04d", payloadBytes.size).toByteArray(StandardCharsets.US_ASCII)
                    hdr + payloadBytes
                }
                GmWireFraming.GCDH_16_LE_ZLIB_JSON, GmWireFraming.GCDH_16_LE_ZLIB_XML -> {
                    val compressed = zlibCompress(payloadBytes)
                    buildGcdhPacket(compressed, commandHint, bigEndian = false)
                }
                GmWireFraming.GCDH_16_LE_JSON -> buildGcdhPacket(payloadBytes, commandHint, bigEndian = false)
                GmWireFraming.GCDH_16_BE_XML -> buildGcdhPacket(payloadBytes, commandHint, bigEndian = true)
                GmWireFraming.RAW_JSON, GmWireFraming.RAW_XML -> payloadBytes
            }
        }

        internal fun decodeXor5BReversed(raw: ByteArray): ByteArray {
            val out = ByteArray(raw.size)
            for (i in raw.indices) {
                out[i] = (raw[raw.size - 1 - i].toInt() xor 0x5B).toByte()
            }
            return out
        }

        internal fun decodeXor5BForward(raw: ByteArray): ByteArray {
            val out = ByteArray(raw.size)
            for (i in raw.indices) {
                out[i] = (raw[i].toInt() xor 0x5B).toByte()
            }
            return out
        }

        private data class BroadcastDecodeInfo(
            val hasGmMagic: Boolean,
            val modelName: String
        )

        private fun inspectBroadcastStruct(decodedBytes: ByteArray): BroadcastDecodeInfo {
            val ascii = decodedBytes.map { b ->
                val v = b.toInt() and 0xFF
                if (v in 32..126) v.toChar() else '\u0000'
            }.joinToString("")

            val hasMagic = ascii.contains(GM_BROADCAST_MAGIC, ignoreCase = true)
            val tokens = ascii.split('\u0000')
                .map { it.trim() }
                .filter { tok ->
                    tok.length in 3..36 &&
                        !tok.equals(GM_BROADCAST_MAGIC, ignoreCase = true) &&
                        !tok.startsWith(GM_BROADCAST_MAGIC, ignoreCase = true) &&
                        tok.any { it.isLetterOrDigit() } &&
                        tok.count { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' || it == ' ' } * 100 / tok.length >= 80
                }
                .distinct()

            val model = tokens.firstOrNull { t ->
                !t.all { it.isDigit() } &&
                    !t.startsWith("192.168.") &&
                    !t.startsWith("10.") &&
                    !Regex("""^[0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5}$""").matches(t) &&
                    t.any { it.isLetter() }
            } ?: tokens.firstOrNull().orEmpty()

            return BroadcastDecodeInfo(hasGmMagic = hasMagic, modelName = model)
        }

        internal fun extractModelFromXor5B(decodedBytes: ByteArray): String {
            return inspectBroadcastStruct(decodedBytes).modelName
        }

        internal fun decodeDiscoveryBytes(raw: ByteArray): String {
            if (raw.isEmpty()) return ""
            val plain = decodePayloadBytes(raw)
            if (plain.contains("ProductName", true) || plain.trimStart().startsWith("{") || plain.trimStart().startsWith("<")) {
                return extractModelNameStatic(plain) ?: ""
            }
            if (raw.size in 40..160) {
                val rev = inspectBroadcastStruct(decodeXor5BReversed(raw))
                if (rev.hasGmMagic || rev.modelName.isNotBlank()) {
                    return rev.modelName.ifBlank { if (rev.hasGmMagic) "G-MScreen STB" else "" }
                }
                val fwd = inspectBroadcastStruct(decodeXor5BForward(raw))
                if (fwd.hasGmMagic || fwd.modelName.isNotBlank()) {
                    return fwd.modelName.ifBlank { if (fwd.hasGmMagic) "G-MScreen STB" else "" }
                }
                val direct = inspectBroadcastStruct(raw)
                if (direct.hasGmMagic || direct.modelName.isNotBlank()) {
                    return direct.modelName.ifBlank { if (direct.hasGmMagic) "G-MScreen STB" else "" }
                }
            }
            return ""
        }

        internal fun readFramedResponse(input: BufferedInputStream, depth: Int = 0): String {
            return readFramedPacket(input, depth)?.text.orEmpty()
        }

        internal fun readFramedPacket(input: BufferedInputStream, depth: Int = 0): GmDecodedPacket? {
            if (depth > 4) return null
            // Skip leading ASCII whitespace (\r, \n, space, tab) cleanly without touching binary 0x00 or 0x5B
            for (skip in 0 until 16) {
                input.mark(1)
                val b = runCatching { input.read() }.getOrDefault(-1)
                if (b < 0) return null
                if (b != ' '.code && b != '\r'.code && b != '\n'.code && b != '\t'.code) {
                    input.reset()
                    break
                }
            }
            val first4 = readExactBytesOrLess(input, 4)
            if (first4.isEmpty()) return null
            val magic4 = String(first4, StandardCharsets.US_ASCII)

            if (magic4 == "Star") {
                val tByte = readExactBytesOrLess(input, 1)
                if (tByte.isEmpty()) return null
                if (tByte[0] == 't'.code.toByte()) {
                    val digits4 = readExactBytesOrLess(input, 4)
                    if (digits4.size == 4) {
                        val len4 = String(digits4, StandardCharsets.US_ASCII).toIntOrNull()
                        val next1 = readExactBytesOrLess(input, 1)
                        if (next1.isNotEmpty()) {
                            val b9 = next1[0].toInt() and 0xFF
                            if (b9 in '0'.code..'9'.code) {
                                val tail5 = readExactBytesOrLess(input, 5)
                                val hdr15Bytes = first4 + tByte + digits4 + next1 + tail5
                                val hdr15 = String(hdr15Bytes, StandardCharsets.US_ASCII)
                                if (hdr15Bytes.size == 15 && hdr15.substring(12, 15) == "End") {
                                    val len7 = hdr15.substring(5, 12).toIntOrNull()
                                    if (len7 != null && len7 in 1..4_000_000) {
                                        val body = readExactBytesOrLess(input, len7)
                                        return unwrapPayloadBytes(body)
                                    }
                                    if (len7 == 0) {
                                        if (input.available() > 0) return readFramedPacket(input, depth + 1)
                                        return GmDecodedPacket(0, 0, "")
                                    }
                                }
                            } else if (len4 != null && len4 in 1..4_000_000) {
                                val remaining = (len4 - 1).coerceAtLeast(0)
                                val rest = if (remaining > 0) readExactBytesOrLess(input, remaining) else ByteArray(0)
                                return unwrapPayloadBytes(next1 + rest)
                            }
                        }
                    }
                }
                return unwrapPayloadBytes(first4 + tByte + drainAvailableBytes(input))
            }

            if (magic4 == "GCDH") {
                val rest12 = readExactBytesOrLess(input, 12)
                val hdr16 = first4 + rest12
                if (hdr16.size == 16) {
                    val w1Le = ByteBuffer.wrap(hdr16, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    val w1Be = ByteBuffer.wrap(hdr16, 4, 4).order(ByteOrder.BIG_ENDIAN).int
                    val useBe = w1Le !in 0..4_000_000 && w1Be in 1..4_000_000
                    val order = if (useBe) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
                    val msgType = ByteBuffer.wrap(hdr16, 8, 4).order(order).int
                    val status = ByteBuffer.wrap(hdr16, 12, 4).order(order).int

                    val payloadLen = when {
                        w1Le in 1..4_000_000 -> w1Le
                        w1Be in 1..4_000_000 && w1Le !in 0..4_000_000 -> w1Be
                        else -> 0
                    }

                    if (payloadLen > 0) {
                        val body = readExactBytesOrLess(input, payloadLen)
                        if (input.available() > 0 && looksLikeTruncatedCompression(body)) {
                            val extra = drainAvailableBytes(input)
                            val pkt = unwrapPayloadBytes(body + extra)
                            return pkt.copy(
                                msgType = if (pkt.msgType != 0) pkt.msgType else msgType,
                                status = status
                            )
                        }
                        val pkt = unwrapPayloadBytes(body)
                        return pkt.copy(
                            msgType = if (pkt.msgType != 0) pkt.msgType else msgType,
                            status = status
                        )
                    }

                    // 16-byte GCDH header with 0 payload length (ACK or header-only status)
                    if (input.available() > 0) {
                        val nextPkt = readFramedPacket(input, depth + 1)
                        if (nextPkt != null) return nextPkt
                    }
                    return GmDecodedPacket(msgType = msgType, status = status, text = "", rawBytes = hdr16)
                }
            }

            // Fallback: raw zlib / gzip / unframed JSON / XML / 108-byte XOR-0x5B block
            val buffer = ByteArrayOutputStream()
            buffer.write(first4)

            val restImmediate = drainAvailableBytes(input)
            if (restImmediate.isNotEmpty()) {
                buffer.write(restImmediate)
            }

            val initialBytes = buffer.toByteArray()
            if (initialBytes.size == 108 && looksLikeXor5BBlock(initialBytes)) {
                return unwrapPayloadBytes(initialBytes)
            }

            val startsAsTextOrZlib = startsWithXmlOrJsonOrCompressed(initialBytes)
            if (!startsAsTextOrZlib && initialBytes.size < 108) {
                val more = readExactBytesOrLess(input, 108 - initialBytes.size)
                if (more.isNotEmpty()) buffer.write(more)
                val full = buffer.toByteArray()
                return unwrapPayloadBytes(full)
            }

            if (isCompletePayload(initialBytes)) {
                return unwrapPayloadBytes(initialBytes)
            }

            val chunk = ByteArray(4096)
            while (buffer.size() < 512_000) {
                val n = try {
                    input.read(chunk)
                } catch (_: SocketTimeoutException) {
                    -1
                }
                if (n <= 0) break
                buffer.write(chunk, 0, n)
                val current = buffer.toByteArray()
                if (isCompletePayload(current)) {
                    return unwrapPayloadBytes(current)
                }
            }
            return unwrapPayloadBytes(buffer.toByteArray())
        }

        private fun startsWithXmlOrJsonOrCompressed(bytes: ByteArray): Boolean {
            if (bytes.size < 2) return false
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            return b0 == '<'.code || b0 == '{'.code ||
                (b0 == '['.code && (b1 == '{'.code || b1 == '"'.code || b1 == ' '.code || b1 == ']'.code)) ||
                (b0 == 0x1F && b1 == 0x8B) ||
                (b0 == 0x78 && (b1 == 0x9C || b1 == 0xDA || b1 == 0x01 || b1 == 0x5E))
        }

        private fun isCompletePayload(bytes: ByteArray): Boolean {
            if (bytes.size >= 2 && (
                    (bytes[0] == 0x78.toByte() && (bytes[1] == 0x9C.toByte() || bytes[1] == 0xDA.toByte() || bytes[1] == 0x01.toByte() || bytes[1] == 0x5E.toByte())) ||
                        (bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte())
                    )
            ) {
                return !looksLikeTruncatedCompression(bytes)
            }
            val text = bytes.toString(StandardCharsets.UTF_8).trim()
            return text.contains("</Command>") ||
                text.contains("</Response>") ||
                text.contains("</ProgramList>") ||
                text.contains("</ChannelList>") ||
                text.contains("</Message>") ||
                (text.startsWith("<") && text.endsWith("/>")) ||
                (text.startsWith("{") && text.endsWith("}")) ||
                (text.startsWith("[") && text.endsWith("]"))
        }

        private fun looksLikeXor5BBlock(bytes: ByteArray): Boolean {
            if (bytes.size !in 48..160) return false
            val rev = inspectBroadcastStruct(decodeXor5BReversed(bytes))
            if (rev.hasGmMagic || rev.modelName.isNotBlank()) return true
            val fwd = inspectBroadcastStruct(decodeXor5BForward(bytes))
            if (fwd.hasGmMagic || fwd.modelName.isNotBlank()) return true
            val direct = inspectBroadcastStruct(bytes)
            return direct.hasGmMagic
        }

        internal fun unwrapPayloadBytes(raw: ByteArray): GmDecodedPacket {
            if (raw.isEmpty()) return GmDecodedPacket()

            var bytes = raw
            var msgType = 0
            var status = 0

            // Up to 3 passes to cleanly peel Start7+End / GCDH / zlib / gzip in any order
            for (pass in 0 until 3) {
                val decompressed = decompressIfNeeded(bytes)
                if (decompressed !== bytes) {
                    bytes = decompressed
                    continue
                }
                if (bytes.size >= 16 &&
                    bytes[0] == 'G'.code.toByte() &&
                    bytes[1] == 'C'.code.toByte() &&
                    bytes[2] == 'D'.code.toByte() &&
                    bytes[3] == 'H'.code.toByte()
                ) {
                    val w1Le = ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    val w1Be = ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.BIG_ENDIAN).int
                    val useBe = w1Le !in 0..4_000_000 && w1Be in 1..4_000_000
                    val order = if (useBe) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
                    msgType = ByteBuffer.wrap(bytes, 8, 4).order(order).int
                    status = ByteBuffer.wrap(bytes, 12, 4).order(order).int
                    bytes = bytes.copyOfRange(16, bytes.size)
                    continue
                }
                if (bytes.size >= 15 &&
                    bytes[0] == 'S'.code.toByte() &&
                    bytes[1] == 't'.code.toByte() &&
                    bytes[2] == 'a'.code.toByte() &&
                    bytes[3] == 'r'.code.toByte() &&
                    bytes[4] == 't'.code.toByte() &&
                    bytes[12] == 'E'.code.toByte() &&
                    bytes[13] == 'n'.code.toByte() &&
                    bytes[14] == 'd'.code.toByte()
                ) {
                    bytes = bytes.copyOfRange(15, bytes.size)
                    continue
                }
                break
            }

            if (bytes.isEmpty()) {
                return GmDecodedPacket(msgType = msgType, status = status, text = "", rawBytes = raw)
            }

            // Check 108-byte G_MS_BROADCAST_INFO block (reversed XOR-0x5B, forward XOR-0x5B, or raw magic)
            if (bytes.size in 48..160 && !isCompletePayload(bytes)) {
                val candidates = listOf(
                    inspectBroadcastStruct(decodeXor5BReversed(bytes)),
                    inspectBroadcastStruct(decodeXor5BForward(bytes)),
                    inspectBroadcastStruct(bytes)
                )
                val best = candidates.firstOrNull { it.hasGmMagic && it.modelName.isNotBlank() }
                    ?: candidates.firstOrNull { it.hasGmMagic }
                    ?: candidates.firstOrNull { it.modelName.isNotBlank() }

                if (best != null && (best.hasGmMagic || best.modelName.isNotBlank())) {
                    val safeModel = best.modelName.ifBlank { "G-MScreen STB" }
                    return GmDecodedPacket(
                        msgType = if (msgType != 0) msgType else 998,
                        status = status,
                        text = """{"ProductName":"$safeModel","Login":"OK"}""",
                        rawBytes = raw,
                        isXor5BLoginBlock = true
                    )
                }
            }

            val asText = bytes.toString(StandardCharsets.UTF_8)
            val xmlDeclIdx = asText.indexOf("<?xml")
            val startIdx = if (xmlDeclIdx >= 0) {
                xmlDeclIdx
            } else {
                listOf(
                    asText.indexOf("<"),
                    asText.indexOf("{"),
                    asText.indexOf("[")
                ).filter { it >= 0 }.minOrNull() ?: -1
            }

            val cleanText = if (startIdx > 0) asText.substring(startIdx) else asText
            return GmDecodedPacket(
                msgType = msgType,
                status = status,
                text = cleanText.trimEnd('\u0000', ' ', '\r', '\n'),
                rawBytes = raw
            )
        }

        private fun decompressIfNeeded(raw: ByteArray): ByteArray {
            if (raw.size < 2) return raw
            val scanLimit = (raw.size - 1).coerceAtMost(64)
            for (i in 0 until scanLimit) {
                if (raw[i] == 0x1F.toByte() && raw[i + 1] == 0x8B.toByte()) {
                    runCatching {
                        GZIPInputStream(ByteArrayInputStream(raw, i, raw.size - i)).use { gz ->
                            val out = gz.readBytes()
                            if (out.isNotEmpty()) return out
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
                            val out = inf.readBytes()
                            if (out.isNotEmpty()) return out
                        }
                    }
                    if (i + 2 < raw.size) {
                        runCatching {
                            val inflater = Inflater(true)
                            InflaterInputStream(ByteArrayInputStream(raw, i + 2, raw.size - i - 2), inflater).use { inf ->
                                val out = inf.readBytes()
                                if (out.isNotEmpty()) return out
                            }
                        }
                    }
                }
            }
            return raw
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
            return unwrapPayloadBytes(raw).text
        }

        private val jsonAnyAdapter = Moshi.Builder().build().adapter(Any::class.java)

        @Suppress("UNCHECKED_CAST")
        private fun asJsonMap(value: Any?): Map<String, Any?>? = value as? Map<String, Any?>

        private fun asJsonList(value: Any?): List<Any?>? = value as? List<Any?>

        private fun parseJsonRoot(text: String): Any? = runCatching {
            jsonAnyAdapter.fromJson(text.trim())
        }.getOrNull()

        private fun firstTargetJsonMap(root: Any?): Map<String, Any?>? {
            val rootMap = asJsonMap(root)
            if (rootMap != null) {
                val ci = rootMap.entries.associate { it.key.lowercase() to it.value }
                return asJsonMap(asJsonList(ci["array"])?.firstOrNull())
                    ?: asJsonMap(asJsonList(ci["data"])?.firstOrNull())
                    ?: asJsonMap(ci["tuner"])
                    ?: asJsonMap(ci["data"])
                    ?: rootMap
            }
            return asJsonMap(asJsonList(root)?.firstOrNull())
        }

        internal fun parseSignalPayload(response: String): SignalTelemetry? {
            if (response.isBlank()) return null

            val trimmed = response.trim()
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                val targetObj = firstTargetJsonMap(parseJsonRoot(trimmed))
                if (targetObj != null) {
                    val s = findIntInJson(
                        targetObj,
                        "SignalStrength", "Strength", "Level", "SignalIntensity",
                        "Intensity", "Signal", "AGC", "StrengthValue", "sig_strength",
                        "signal_strength", "sig_level", "strength_percent"
                    )
                    val q = findIntInJson(
                        targetObj,
                        "SignalQuality", "Quality", "SNR", "QualityValue",
                        "sig_quality", "signal_quality", "quality_percent"
                    )
                    if (s != null || q != null) {
                        val str = normalizePercent(s ?: 0)
                        val qual = normalizePercent(q ?: 0)
                        val lockVal = firstJsonString(targetObj, "Lock", "IsLocked", "IsLock", "SignalLock", "LockStatus", "Locked", "locked")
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
                            activeChannelName = firstJsonString(targetObj, "CurProgramName", "ProgramName", "ServiceName", "ChannelName"),
                            timestampMs = System.currentTimeMillis()
                        )
                    }
                }
            }

            val strengthRaw = (extractTagValue(response, "SignalStrength")
                ?: extractTagValue(response, "Strength")
                ?: extractTagValue(response, "Level")
                ?: extractTagValue(response, "SignalIntensity")
                ?: extractTagValue(response, "Intensity")
                ?: extractTagValue(response, "Signal")
                ?: extractTagValue(response, "AGC"))?.replace("%", "")?.trim()?.toIntOrNull()
            val qualityRaw = (extractTagValue(response, "SignalQuality")
                ?: extractTagValue(response, "Quality")
                ?: extractTagValue(response, "SNR"))?.replace("%", "")?.trim()?.toIntOrNull()

            if (strengthRaw == null && qualityRaw == null) return null

            val s = normalizePercent(strengthRaw ?: 0)
            val q = normalizePercent(qualityRaw ?: 0)
            val lockedStr = extractTagValue(response, "Lock")
                ?: extractTagValue(response, "IsLocked")
                ?: extractTagValue(response, "IsLock")
                ?: extractTagValue(response, "SignalLock")
                ?: extractTagValue(response, "LockStatus")
            val isLocked = lockedStr == "1" || lockedStr.equals("true", ignoreCase = true) || q >= 20
            val sat = extractTagValue(response, "SatelliteName") ?: extractTagValue(response, "SatName") ?: ""
            val tp = extractTagValue(response, "Transponder") ?: extractTagValue(response, "TpInfo") ?: ""
            val ch = extractTagValue(response, "CurProgramName")
                ?: extractTagValue(response, "ProgramName")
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

        private fun normalizePercent(raw: Int): Int = when {
            raw <= 0 -> 0
            raw <= 100 -> raw
            raw <= 255 -> (raw * 100) / 255
            else -> raw.coerceIn(0, 100)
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
                val target = firstTargetJsonMap(parseJsonRoot(trimmed))
                if (target != null) {
                    val name = firstJsonString(
                        target,
                        "CurProgramName", "ProgramName", "ProgName", "ServiceName", "ChannelName", "ChName", "PlayingName", "name"
                    )
                    val id = firstJsonString(
                        target,
                        "CurProgramId", "ProgramId", "ProgId", "ServiceID", "ChannelId", "ChId", "id"
                    )
                    val num = findIntInJson(
                        target,
                        "CurProgramIndex", "ProgramIndex", "ProgIndex", "ServiceIndex", "ChannelNumber", "ChannelNum", "Number"
                    ) ?: 0
                    val sat = firstJsonString(target, "SatelliteName", "SatName", "sat")
                    val tp = firstJsonString(target, "Transponder", "TpInfo", "Freq")
                    val url = firstJsonString(target, "StreamUrl", "PlayUrl", "URL", "url")
                        .ifBlank {
                            if (id.isNotBlank()) "http://${profile.ipAddress}:8085/player.$id" else ""
                        }

                    if (name.isNotBlank() || id.isNotBlank() || num > 0) {
                        return CurrentChannelInfo(
                            programId = id,
                            number = num,
                            name = name,
                            satellite = sat,
                            transponder = tp,
                            streamUrl = url
                        )
                    }
                }
            }

            val name = extractTagValue(trimmed, "CurProgramName")
                ?: extractTagValue(trimmed, "ProgramName")
                ?: extractTagValue(trimmed, "ProgName")
                ?: extractTagValue(trimmed, "ServiceName")
                ?: extractTagValue(trimmed, "ChannelName")
                ?: extractTagValue(trimmed, "ChName")
                ?: ""
            val id = extractTagValue(trimmed, "CurProgramId")
                ?: extractTagValue(trimmed, "ProgramId")
                ?: extractTagValue(trimmed, "ProgId")
                ?: extractTagValue(trimmed, "ServiceID")
                ?: extractTagValue(trimmed, "ChannelId")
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
            val root = parseJsonRoot(jsonText) ?: return list
            val array: List<Any?>? = asJsonList(root) ?: asJsonMap(root)?.let { obj ->
                val ci = obj.entries.associate { it.key.lowercase() to it.value }
                asJsonList(ci["array"])
                    ?: asJsonList(ci["programlist"])
                    ?: asJsonList(ci["channellist"])
                    ?: asJsonList(ci["programinfo"])
                    ?: asJsonList(ci["channelinfo"])
                    ?: asJsonList(ci["channels"])
                    ?: asJsonList(ci["programs"])
                    ?: asJsonList(ci["services"])
                    ?: asJsonList(ci["data"])
                    ?: asJsonList(ci["list"])
                    ?: obj.values.firstNotNullOfOrNull { v ->
                        asJsonList(v)?.takeIf { candidate -> candidate.any { asJsonMap(it) != null } }
                    }
            }
            if (array != null) {
                for (i in array.indices) {
                    val item = asJsonMap(array[i]) ?: continue
                    val name = firstJsonString(
                        item,
                        "ProgramName", "ProgName", "ServiceName", "ChannelName", "ChName",
                        "program_name", "service_name", "channel_name", "Channel", "name", "Title"
                    )
                    if (name.isBlank()) continue
                    val id = firstJsonString(
                        item,
                        "ProgramId", "ProgId", "ServiceID", "ChannelId", "ChId", "SID", "id"
                    ).ifBlank { "${i + 1}" }
                    val num = findIntInJson(
                        item,
                        "ProgramIndex", "ProgIndex", "ServiceIndex", "ChannelIndex", "ChannelNumber", "Number", "LCN", "index"
                    ) ?: (i + 1)
                    val url = firstJsonString(item, "StreamUrl", "PlayUrl", "URL", "url")
                        .ifBlank { "http://${profile.ipAddress}:8085/player.$id" }
                    val tvState = firstJsonString(item, "TvState", "TvType", "IsRadio", "ServiceType")
                    val isRadio = tvState == "1" || tvState.equals("radio", true)
                    list.add(
                        ChannelItem(
                            id = id,
                            number = num,
                            name = name,
                            satellite = firstJsonString(item, "SatelliteName", "SatName", "Sat"),
                            transponder = firstJsonString(item, "Transponder", "TpInfo", "Freq", "Frequency"),
                            streamUrl = url,
                            isHd = firstJsonString(item, "IsHD", "HD") == "1" ||
                                firstJsonString(item, "VideoType").contains("HD", true) ||
                                name.contains("HD", true) ||
                                name.contains("4K", true),
                            isScrambled = firstJsonString(item, "Scramble", "IsScramble") == "1",
                            isRadio = isRadio
                        )
                    )
                }
            }
            return list
        }

        /**
         * Pure-Kotlin arbitrary-depth XML channel parser supporting <array>, <Program>, <channel>,
         * <item>, <row>, <ProgramInfo>, <ChannelInfo>, <parm>, etc., via element stack.
         * Tolerates unescaped characters in channel names and runs identically on JVM and Android.
         */
        private fun parseXmlChannelList(xml: String, profile: ReceiverProfile): List<ChannelItem> {
            val items = mutableListOf<ChannelItem>()
            val ignoredRootTags = setOf("command", "response", "programlist", "channellist", "message")
            val stack = mutableListOf<Pair<String, MutableMap<String, String>>>()

            fun unescapeXml(raw: String): String {
                if (!raw.contains('&')) return raw
                return raw
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&apos;", "'")
            }

            fun parseAttributes(attrText: String, target: MutableMap<String, String>) {
                val regex = Regex("""([A-Za-z0-9_:-]+)\s*=\s*(['"])(.*?)\2""")
                regex.findAll(attrText).forEach { m ->
                    val k = m.groupValues[1].lowercase()
                    val v = unescapeXml(m.groupValues[3]).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        target[k] = v
                    }
                }
            }

            fun emitIfRecord(tag: String, fields: Map<String, String>) {
                if (tag in ignoredRootTags) return
                val name = fields["programname"]
                    ?: fields["progname"]
                    ?: fields["servicename"]
                    ?: fields["channelname"]
                    ?: fields["chname"]
                    ?: fields["program_name"]
                    ?: fields["service_name"]
                    ?: fields["title"]
                    ?: fields["name"]
                    ?: ""
                if (name.isBlank()) return
                val num = (fields["programindex"]
                    ?: fields["progindex"]
                    ?: fields["serviceindex"]
                    ?: fields["channelindex"]
                    ?: fields["channelnumber"]
                    ?: fields["number"]
                    ?: fields["lcn"]
                    ?: fields["index"])?.toIntOrNull()
                    ?: (items.size + 1)
                val id = (fields["programid"]
                    ?: fields["progid"]
                    ?: fields["serviceid"]
                    ?: fields["channelid"]
                    ?: fields["chid"]
                    ?: fields["sid"]
                    ?: fields["id"])
                    ?.ifBlank { num.toString() }
                    ?: num.toString()
                val url = (fields["streamurl"]
                    ?: fields["playurl"]
                    ?: fields["url"])
                    ?.ifBlank { "http://${profile.ipAddress}:8085/player.$id" }
                    ?: "http://${profile.ipAddress}:8085/player.$id"
                val sat = fields["satellitename"] ?: fields["satname"] ?: fields["sat"] ?: ""
                val tp = fields["transponder"] ?: fields["tpinfo"] ?: fields["tp"] ?: ""
                val hdFlag = (fields["ishd"] ?: fields["hd"]).let {
                    it == "1" || it.equals("true", true)
                }
                val scramFlag = (fields["scramble"] ?: fields["isscrambled"] ?: fields["crypt"]).let {
                    it == "1" || it.equals("true", true)
                }
                val radioFlag = (fields["tvstate"] ?: fields["tvtype"] ?: fields["isradio"]).let {
                    it == "1" || it.equals("radio", true)
                }
                items.add(
                    ChannelItem(
                        id = id,
                        number = num,
                        name = name,
                        satellite = sat,
                        transponder = tp,
                        streamUrl = url,
                        isHd = hdFlag || name.contains("HD", true) || name.contains("4K", true),
                        isScrambled = scramFlag,
                        isRadio = radioFlag
                    )
                )
            }

            var idx = 0
            val len = xml.length
            while (idx < len) {
                val lt = xml.indexOf('<', idx)
                if (lt < 0) break

                if (lt > idx && stack.isNotEmpty()) {
                    val text = unescapeXml(xml.substring(idx, lt)).trim()
                    if (text.isNotEmpty()) {
                        val topFields = stack.last().second
                        topFields["_text"] = (topFields["_text"].orEmpty() + text).trim()
                    }
                }

                if (xml.startsWith("<!--", lt)) {
                    val endComment = xml.indexOf("-->", lt + 4)
                    idx = if (endComment >= 0) endComment + 3 else len
                    continue
                }
                if (xml.startsWith("<?", lt) || xml.startsWith("<!", lt)) {
                    val endDecl = xml.indexOf('>', lt + 2)
                    idx = if (endDecl >= 0) endDecl + 1 else len
                    continue
                }

                val gt = xml.indexOf('>', lt + 1)
                if (gt < 0) break
                val rawTag = xml.substring(lt + 1, gt).trim()
                idx = gt + 1
                if (rawTag.isEmpty()) continue

                if (rawTag.startsWith("/")) {
                    val popped = if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else null
                    if (popped != null) {
                        val (tag, fields) = popped
                        val ownText = fields["_text"].orEmpty().trim()
                        val hasChildFields = fields.keys.any { it != "_text" }
                        if (ownText.isNotEmpty() && !hasChildFields && stack.isNotEmpty()) {
                            stack.last().second[tag] = ownText
                        } else {
                            emitIfRecord(tag, fields)
                        }
                    }
                } else {
                    val selfClosing = rawTag.endsWith("/")
                    val tagBody = if (selfClosing) rawTag.dropLast(1).trim() else rawTag
                    val spaceIdx = tagBody.indexOfFirst { it.isWhitespace() }
                    val tagName = (if (spaceIdx >= 0) tagBody.substring(0, spaceIdx) else tagBody).lowercase()
                    val attrPart = if (spaceIdx >= 0) tagBody.substring(spaceIdx + 1) else ""
                    val fields = mutableMapOf<String, String>()
                    if (attrPart.isNotBlank()) {
                        parseAttributes(attrPart, fields)
                    }
                    if (selfClosing) {
                        emitIfRecord(tagName, fields)
                    } else {
                        stack.add(tagName to fields)
                    }
                }
            }
            return items
        }

        private fun jsonScalarToString(v: Any?): String {
            return when (v) {
                null -> ""
                is Number -> {
                    val d = v.toDouble()
                    if (d == d.toLong().toDouble()) d.toLong().toString() else v.toString()
                }
                is Boolean -> if (v) "1" else "0"
                else -> v.toString().trim()
            }
        }

        private fun lookupCi(obj: Map<String, Any?>, key: String): Any? {
            obj[key]?.let { return it }
            val lower = key.lowercase()
            return obj.entries.firstOrNull { it.key.lowercase() == lower }?.value
        }

        private fun firstJsonString(obj: Map<String, Any?>, vararg keys: String): String {
            for (k in keys) {
                val raw = jsonScalarToString(lookupCi(obj, k))
                if (raw.isNotBlank() && raw != "null") return raw
            }
            return ""
        }

        private fun findIntInJson(obj: Map<String, Any?>, vararg keys: String): Int? {
            for (k in keys) {
                val v = lookupCi(obj, k) ?: continue
                if (v is Number) return v.toInt()
                val raw = v.toString().trim().replace("%", "")
                raw.toIntOrNull()?.let { return it }
                raw.toDoubleOrNull()?.toInt()?.let { return it }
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
            val obj = firstTargetJsonMap(parseJsonRoot(trimmed)) ?: return null
            for (k in keys) {
                val v = jsonScalarToString(lookupCi(obj, k))
                if (v.isNotBlank() && v != "null") return v
            }
            return null
        }

        private fun extractModelNameStatic(reply: String): String? {
            val fromXml = extractTagValue(reply, "ProductName")
                ?: extractTagValue(reply, "StbModel")
                ?: extractTagValue(reply, "Model")
                ?: extractTagValue(reply, "DeviceName")
            if (!fromXml.isNullOrBlank()) {
                val sw = extractTagValue(reply, "SoftwareVersion") ?: extractTagValue(reply, "SwVersion") ?: ""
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
    }

    private data class PersistentSession(
        val ip: String,
        val port: Int,
        val socket: Socket,
        val input: BufferedInputStream,
        var eofReached: Boolean = false,
        var hadSuccessfulExchange: Boolean = false
    ) {
        val isAlive: Boolean
            get() = !eofReached && !socket.isClosed && socket.isConnected && !socket.isInputShutdown && !socket.isOutputShutdown

        fun closeQuietly() {
            eofReached = true
            runCatching { socket.close() }
        }
    }

    private enum class ChannelQueryDialect(val step: Int, val label: String) {
        JSON_STR_0_99(100, "json_str_0_99"),
        JSON_INT_0_99(100, "json_int_0_99"),
        JSON_STR_1_100(100, "json_str_1_100"),
        JSON_TV0_0_29(30, "json_tv0_0_29"),
        JSON_ARRAY_0_99(100, "json_array_0_99"),
        JSON_BARE_0(100, "json_bare_0"),
        XML_TAGS_0_99(100, "xml_tags_0_99"),
        XML_RAW_TAGS_0_99(100, "xml_raw_tags_0_99"),
        XML_TAGS_1_100(100, "xml_tags_1_100"),
        XML_TV0_0_29(30, "xml_tv0_0_29"),
        XML_ATTR_0_99(100, "xml_attr_0_99"),
        XML_BARE_0(100, "xml_bare_0");

        fun buildPayload(from: Int, to: Int): String {
            val from1 = from + 1
            val to1 = to + 1
            return when (this) {
                JSON_STR_0_99 -> """{"request":"0","FromIndex":"$from","ToIndex":"$to"}"""
                JSON_INT_0_99 -> """{"request":"0","FromIndex":$from,"ToIndex":$to}"""
                JSON_STR_1_100 -> """{"request":"0","FromIndex":"$from1","ToIndex":"$to1"}"""
                JSON_TV0_0_29 -> """{"request":"0","TvState":"0","FromIndex":"$from","ToIndex":"$to"}"""
                JSON_ARRAY_0_99 -> """{"request":"0","array":[{"FromIndex":"$from","ToIndex":"$to"}]}"""
                JSON_BARE_0 -> """{"request":"0"}"""
                XML_TAGS_0_99 -> "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><Command request=\"0\"><FromIndex>$from</FromIndex><ToIndex>$to</ToIndex></Command>"
                XML_RAW_TAGS_0_99 -> """<Command request="0"><FromIndex>$from</FromIndex><ToIndex>$to</ToIndex></Command>"""
                XML_TAGS_1_100 -> "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><Command request=\"0\"><FromIndex>$from1</FromIndex><ToIndex>$to1</ToIndex></Command>"
                XML_TV0_0_29 -> "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><Command request=\"0\"><TvState>0</TvState><FromIndex>$from</FromIndex><ToIndex>$to</ToIndex></Command>"
                XML_ATTR_0_99 -> """<Command request="0" FromIndex="$from" ToIndex="$to" />"""
                XML_BARE_0 -> "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><Command request=\"0\"></Command>"
            }
        }
    }

    private val sessionMutex = Mutex()
    private var activeSession: PersistentSession? = null
    private val detectedFramingByEndpoint = ConcurrentHashMap<String, GmWireFraming>()
    private val confirmedDataFramingEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val loginRequiredEndpoints = ConcurrentHashMap.newKeySet<String>()
    private val detectedLoginFramingByEndpoint = ConcurrentHashMap<String, Pair<GmWireFraming, String>>()
    private val detectedSignalCmdByEndpoint = ConcurrentHashMap<String, Int>()
    private val detectedCurrentChCmdByEndpoint = ConcurrentHashMap<String, Int>()
    private val detectedChannelDialectByEndpoint = ConcurrentHashMap<String, ChannelQueryDialect>()
    private val lastKnownChannelCountByEndpoint = ConcurrentHashMap<String, Int>()
    private val latestPlayingChannelByEndpoint = ConcurrentHashMap<String, CurrentChannelInfo>()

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

    private fun loginParamsFor(profile: ReceiverProfile, dataFraming: GmWireFraming): Pair<GmWireFraming, String> {
        detectedLoginFramingByEndpoint[endpointKey(profile)]?.let { return it }
        return if (isZlibFraming(dataFraming)) {
            GmWireFraming.START_7_END_ZLIB_XML to """<Command request="998" />"""
        } else {
            GmWireFraming.START_7_END_XML to """<Command request="998" />"""
        }
    }

    override suspend fun connectAndProbe(profile: ReceiverProfile): Result<String> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    activeSession?.closeQuietly()
                    activeSession = null
                    val key = endpointKey(profile)
                    confirmedDataFramingEndpoints.remove(key)
                    loginRequiredEndpoints.remove(key)
                    detectedLoginFramingByEndpoint.remove(key)

                    var session = openFreshSessionLocked(
                        ip = profile.ipAddress,
                        port = profile.controlPort,
                        readTimeoutMs = PROBE_READ_TIMEOUT_MS
                    )

                    val passive = readPassiveBannerLocked(session)
                    var loginModel: String? = if (passive.isNotBlank()) {
                        lastDiagnosticNote = "Greeting: ${passive.take(120)}"
                        extractModelNameStatic(passive)
                    } else null

                    var loginUsedZlib = false
                    var loginSucceeded = passive.isNotBlank()

                    // Step 1: Real G-MScreen Login (998) across GX / ALi / Viark variants
                    val loginAttempts = listOf(
                        Triple(GmWireFraming.START_7_END_XML, buildCommandXml(998), false),
                        Triple(GmWireFraming.START_7_END_XML, """<Command request="998" />""", false),
                        Triple(GmWireFraming.START_7_END_ZLIB_XML, buildCommandXml(998), true),
                        Triple(GmWireFraming.START_7_END_ZLIB_XML, """<Command request="998" />""", true),
                        Triple(GmWireFraming.START_7_END_JSON, """{"request":"998","data":"DishPro","uuid":"DishProAndroid"}""", false),
                        Triple(GmWireFraming.START_7_END_ZLIB_JSON, """{"request":"998","data":"DishPro","uuid":"DishProAndroid"}""", true),
                        Triple(GmWireFraming.GCDH_16_LE_ZLIB_XML, """<Command request="998" />""", true),
                        Triple(GmWireFraming.GCDH_16_LE_ZLIB_JSON, """{"request":"998"}""", true),
                        Triple(GmWireFraming.START_4_XML, """<Command request="998" />""", false)
                    )

                    for ((loginFraming, loginPayload, usedZlib) in loginAttempts) {
                        if (!session.isAlive) {
                            session = openFreshSessionLocked(profile.ipAddress, profile.controlPort, PROBE_READ_TIMEOUT_MS)
                        }
                        val pkt = runCatching {
                            sendRawPacketLocked(profile, session, loginPayload, loginFraming, expectReply = true, commandHint = 998)
                        }.getOrNull()

                        if (pkt != null && (pkt.text.isNotBlank() || pkt.isXor5BLoginBlock || (pkt.msgType == 998 && pkt.status == 0))) {
                            loginSucceeded = true
                            loginUsedZlib = usedZlib
                            loginRequiredEndpoints.add(key)
                            detectedLoginFramingByEndpoint[key] = loginFraming to loginPayload
                            if (pkt.text.isNotBlank()) {
                                loginModel = extractModelNameStatic(pkt.text) ?: loginModel
                                lastDiagnosticNote = "Login(${loginFraming.label}): ${pkt.text.take(120)}"
                            } else {
                                lastDiagnosticNote = "Login(${loginFraming.label}): ${toHexPreview(pkt.rawBytes)}"
                            }
                            break
                        } else {
                            session.closeQuietly()
                            activeSession = null
                        }
                    }

                    // Step 2: Negotiate exact data framing on a fresh/clean authenticated session
                    val primaryFramings = if (loginUsedZlib) {
                        listOf(
                            GmWireFraming.START_7_END_ZLIB_JSON,
                            GmWireFraming.START_7_END_JSON,
                            GmWireFraming.START_7_END_ZLIB_XML,
                            GmWireFraming.START_7_END_XML
                        )
                    } else {
                        listOf(
                            GmWireFraming.START_7_END_JSON,
                            GmWireFraming.START_7_END_ZLIB_JSON,
                            GmWireFraming.START_7_END_XML,
                            GmWireFraming.START_7_END_ZLIB_XML
                        )
                    }
                    val secondaryFramings = listOf(
                        GmWireFraming.START_7_END_GCDH_JSON,
                        GmWireFraming.START_7_END_ZLIB_GCDH_JSON,
                        GmWireFraming.GCDH_16_LE_ZLIB_JSON,
                        GmWireFraming.GCDH_16_LE_JSON,
                        GmWireFraming.START_7_END_GCDH_XML,
                        GmWireFraming.START_7_END_ZLIB_GCDH_XML,
                        GmWireFraming.GCDH_16_LE_ZLIB_XML,
                        GmWireFraming.START_4_XML
                    )
                    val candidateDataFramings = primaryFramings + secondaryFramings

                    for (dataFraming in candidateDataFramings) {
                        // Start each data framing test cleanly if previous attempt ended or had no valid structured reply
                        if (!session.isAlive) {
                            session = openSessionAndLoginLocked(profile, dataFraming, PROBE_READ_TIMEOUT_MS)
                        }

                        val infoCmds = if (dataFraming in primaryFramings) {
                            if (isJsonFraming(dataFraming)) {
                                listOf(
                                    14 to """{"request":"14"}""",
                                    0 to """{"request":"0","FromIndex":"0","ToIndex":"9"}"""
                                )
                            } else {
                                listOf(
                                    14 to buildCommandXml(14),
                                    0 to buildCommandXml(0, "<FromIndex>0</FromIndex><ToIndex>9</ToIndex>")
                                )
                            }
                        } else {
                            if (isJsonFraming(dataFraming)) {
                                listOf(14 to """{"request":"14"}""")
                            } else {
                                listOf(14 to buildCommandXml(14))
                            }
                        }

                        var matchedStructured = false
                        for ((cmdId, payload) in infoCmds) {
                            if (!session.isAlive) {
                                session = openSessionAndLoginLocked(profile, dataFraming, PROBE_READ_TIMEOUT_MS)
                            }
                            val pkt = runCatching {
                                sendRawPacketLocked(profile, session, payload, dataFraming, expectReply = true, commandHint = cmdId)
                            }.getOrNull()

                            if (pkt != null && pkt.text.isNotBlank() && isValidStructuredPayload(pkt.text)) {
                                detectedFramingByEndpoint[key] = dataFraming
                                confirmedDataFramingEndpoints.add(key)
                                extractChannelCount(pkt.text)?.let { cnt ->
                                    if (cnt > 0) lastKnownChannelCountByEndpoint[key] = cnt
                                }
                                parseCurrentChannelPayload(pkt.text, profile)?.let { cur ->
                                    latestPlayingChannelByEndpoint[key] = cur
                                }
                                runCatching { session.socket.soTimeout = READ_TIMEOUT_MS }
                                lastDiagnosticNote = "فریم تاییدشده ${dataFraming.label}: ${pkt.text.take(150)}"
                                val model = extractModelNameStatic(pkt.text) ?: loginModel ?: "G-MScreen (${dataFraming.label})"
                                return@runCatching model
                            } else if (pkt != null && pkt.rawBytes.isNotEmpty()) {
                                lastDiagnosticNote = "پاسخ خام (${dataFraming.label}): ${toHexPreview(pkt.rawBytes)}"
                            }
                        }
                        if (!matchedStructured) {
                            // Close failed framing socket so next framing doesn't hit stale pipeline state
                            session.closeQuietly()
                            activeSession = null
                        }
                    }

                    if (loginSucceeded) {
                        // Do NOT add to confirmedDataFramingEndpoints so fetchChannels & fetchSignal keep probing
                        val provisionalFraming = if (loginUsedZlib) {
                            GmWireFraming.START_7_END_ZLIB_JSON
                        } else {
                            GmWireFraming.START_7_END_JSON
                        }
                        detectedFramingByEndpoint[key] = provisionalFraming
                        return@runCatching loginModel ?: "G-MScreen (998 OK)"
                    }

                    lastDiagnosticNote = "پورت ${profile.controlPort} باز شد اما رسیور به دستورات G-MScreen (998/14) پاسخی نداد."
                    error("پورت ${profile.controlPort} باز است ولی پاسخ پروتکل G-MScreen دریافت نشد (اگر برنامه G-MScreen در پس‌زمینه باز است آن را ببندید)")
                }
            }
        }

    suspend fun runDiagnostics(profile: ReceiverProfile): String = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val sb = StringBuilder()
            val portsToCheck = listOf(20000, 8000, 2871, 19620, 8085, 80, 8080, 554)
            val openPorts = mutableListOf<Int>()
            for (p in portsToCheck) {
                val ok = runCatching {
                    (wifiHelper?.createLanSocket(profile.ipAddress, p, 400, 400)
                        ?: Socket().apply { connect(InetSocketAddress(profile.ipAddress, p), 400) }).use { true }
                }.getOrDefault(false)
                if (ok) openPorts.add(p)
            }
            sb.append("پورت‌های باز: ${if (openPorts.isEmpty()) "هیچ‌کدام" else openPorts.joinToString(", ")}\n")

            val targetPort = if (profile.controlPort in openPorts) {
                profile.controlPort
            } else {
                openPorts.firstOrNull { it in listOf(20000, 8000, 2871, 19620) }
            }
            if (targetPort != null) {
                val framingTests = listOf(
                    "XML-Plain" to Pair(GmWireFraming.START_7_END_XML, buildCommandXml(14)),
                    "JSON-Plain" to Pair(GmWireFraming.START_7_END_JSON, """{"request":"14"}"""),
                    "JSON-Zlib" to Pair(GmWireFraming.START_7_END_ZLIB_JSON, """{"request":"14"}"""),
                    "XML-Zlib" to Pair(GmWireFraming.START_7_END_ZLIB_XML, buildCommandXml(14)),
                    "GCDH-JSON" to Pair(GmWireFraming.START_7_END_GCDH_JSON, """{"request":"14"}"""),
                    "GCDH16-ZlibJSON" to Pair(GmWireFraming.GCDH_16_LE_ZLIB_JSON, """{"request":"14"}""")
                )
                for ((label, spec) in framingTests) {
                    val (testFraming, testPayload) = spec
                    runCatching {
                        val sock = wifiHelper?.createLanSocket(profile.ipAddress, targetPort, 1200, 900)
                            ?: Socket().apply {
                                connect(InetSocketAddress(profile.ipAddress, targetPort), 1200)
                                soTimeout = 900
                            }
                        sock.use { s ->
                            val input = BufferedInputStream(s.getInputStream())
                            val passive = readPassiveRawLocked(s, input)
                            if (passive.isNotEmpty() && sb.indexOf("Passive(") < 0) {
                                sb.append("Passive(${passive.size}B): ${toHexPreview(passive)}\n")
                            }
                            val loginPkt = encodeFrame(
                                """<Command request="998" />""",
                                if (isZlibFraming(testFraming)) GmWireFraming.START_7_END_ZLIB_XML else GmWireFraming.START_7_END_XML,
                                998
                            )
                            s.getOutputStream().write(loginPkt)
                            s.getOutputStream().flush()
                            val loginReply = readFramedPacket(input)
                            if (loginReply != null && sb.indexOf("998:") < 0) {
                                sb.append("998: ${loginReply.text.ifBlank { toHexPreview(loginReply.rawBytes) }.take(70)}\n")
                            }

                            s.getOutputStream().write(encodeFrame(testPayload, testFraming, 14))
                            s.getOutputStream().flush()
                            val pkt14 = readFramedPacket(input)
                            if (pkt14 != null && (pkt14.text.isNotBlank() || pkt14.rawBytes.isNotEmpty())) {
                                sb.append("$label -> t=${pkt14.msgType} ${pkt14.text.ifBlank { toHexPreview(pkt14.rawBytes) }.take(95)}\n")
                            } else {
                                sb.append("$label -> بدون پاسخ\n")
                            }
                        }
                    }.onFailure { e ->
                        sb.append("$label -> خطا: ${e.javaClass.simpleName}\n")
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
                    val key = endpointKey(profile)
                    latestPlayingChannelByEndpoint[key]?.let { pushed ->
                        if (pushed.name.isNotBlank() || pushed.programId.isNotBlank()) {
                            return@runCatching pushed
                        }
                    }

                    val framing = framingFor(profile)
                    var session = ensureAuthenticatedSessionLocked(profile, framing, FALLBACK_READ_TIMEOUT_MS)
                    val defaultCmds = listOf(3, 14, 15, 1008, 12, 1016)
                    val cachedCmd = detectedCurrentChCmdByEndpoint[key]
                    val cmdIds = if (cachedCmd != null) {
                        listOf(cachedCmd) + defaultCmds.filter { it != cachedCmd }
                    } else {
                        defaultCmds
                    }

                    for (cmdId in cmdIds) {
                        val payload = if (isJsonFraming(framing)) {
                            """{"request":"$cmdId"}"""
                        } else {
                            buildCommandXml(request = cmdId)
                        }
                        val pkt = runCatching {
                            sendWithReconnectLocked(profile, activeSession ?: session, payload, framing, commandHint = cmdId)
                        }.getOrNull()
                        val reply = pkt?.text.orEmpty()
                        if (reply.isNotBlank()) {
                            extractChannelCount(reply)?.let { cnt ->
                                if (cnt > 0) lastKnownChannelCountByEndpoint[key] = cnt
                            }
                            val info = parseCurrentChannelPayload(reply, profile)
                            if (info != null) {
                                detectedCurrentChCmdByEndpoint[key] = cmdId
                                latestPlayingChannelByEndpoint[key] = info
                                runCatching { (activeSession ?: session).socket.soTimeout = READ_TIMEOUT_MS }
                                return@runCatching info
                            }
                        }
                    }
                    latestPlayingChannelByEndpoint[key]
                }
            }
        }

    override suspend fun fetchChannels(profile: ReceiverProfile): Result<List<ChannelItem>> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val key = endpointKey(profile)
                    val framing = framingFor(profile)
                    var session = ensureAuthenticatedSessionLocked(profile, framing, READ_TIMEOUT_MS)

                    // Only fetch command 14 if channel count isn't already known (never re-send 998 on live session)
                    if (lastKnownChannelCountByEndpoint[key] == null) {
                        val infoReply = runCatching {
                            val infoPayload = if (isJsonFraming(framing)) """{"request":"14"}""" else buildCommandXml(14)
                            sendWithReconnectLocked(profile, activeSession ?: session, infoPayload, framing, commandHint = 14)?.text.orEmpty()
                        }.getOrNull().orEmpty()
                        extractChannelCount(infoReply)?.let { cnt ->
                            if (cnt > 0) lastKnownChannelCountByEndpoint[key] = cnt
                        }
                    }

                    val expectedTotal = (lastKnownChannelCountByEndpoint[key] ?: MAX_CHANNELS).coerceIn(100, MAX_CHANNELS)
                    val allChannels = mutableListOf<ChannelItem>()
                    val seenKeys = HashSet<String>()

                    // 1. Try primary detected framing + dialect first
                    val preferredDialect = detectedChannelDialectByEndpoint[key] ?: if (isJsonFraming(framing)) {
                        ChannelQueryDialect.JSON_STR_0_99
                    } else {
                        ChannelQueryDialect.XML_TAGS_0_99
                    }
                    val primaryOk = paginateChannelsLocked(
                        profile = profile,
                        framing = framing,
                        dialect = preferredDialect,
                        expectedTotal = expectedTotal,
                        outList = allChannels,
                        seenKeys = seenKeys
                    )

                    // 2. If primary returned 0 channels, cleanly sweep wire framings (1 socket per framing) and dialects
                    if (!primaryOk && allChannels.isEmpty()) {
                        val framingMatrix: List<Pair<GmWireFraming, List<ChannelQueryDialect>>> = listOf(
                            GmWireFraming.START_7_END_JSON to listOf(
                                ChannelQueryDialect.JSON_STR_0_99,
                                ChannelQueryDialect.JSON_STR_1_100,
                                ChannelQueryDialect.JSON_INT_0_99,
                                ChannelQueryDialect.JSON_TV0_0_29,
                                ChannelQueryDialect.JSON_ARRAY_0_99,
                                ChannelQueryDialect.JSON_BARE_0
                            ),
                            GmWireFraming.START_7_END_ZLIB_JSON to listOf(
                                ChannelQueryDialect.JSON_STR_0_99,
                                ChannelQueryDialect.JSON_STR_1_100,
                                ChannelQueryDialect.JSON_INT_0_99,
                                ChannelQueryDialect.JSON_TV0_0_29,
                                ChannelQueryDialect.JSON_ARRAY_0_99,
                                ChannelQueryDialect.JSON_BARE_0
                            ),
                            GmWireFraming.START_7_END_XML to listOf(
                                ChannelQueryDialect.XML_TAGS_0_99,
                                ChannelQueryDialect.XML_TAGS_1_100,
                                ChannelQueryDialect.XML_TV0_0_29,
                                ChannelQueryDialect.XML_ATTR_0_99,
                                ChannelQueryDialect.XML_BARE_0
                            ),
                            GmWireFraming.START_7_END_ZLIB_XML to listOf(
                                ChannelQueryDialect.XML_TAGS_0_99,
                                ChannelQueryDialect.XML_TAGS_1_100,
                                ChannelQueryDialect.XML_TV0_0_29,
                                ChannelQueryDialect.XML_BARE_0
                            ),
                            GmWireFraming.START_7_END_GCDH_JSON to listOf(
                                ChannelQueryDialect.JSON_STR_0_99,
                                ChannelQueryDialect.JSON_BARE_0
                            ),
                            GmWireFraming.START_7_END_ZLIB_GCDH_JSON to listOf(
                                ChannelQueryDialect.JSON_STR_0_99,
                                ChannelQueryDialect.JSON_BARE_0
                            ),
                            GmWireFraming.GCDH_16_LE_ZLIB_JSON to listOf(
                                ChannelQueryDialect.JSON_STR_0_99,
                                ChannelQueryDialect.JSON_BARE_0
                            ),
                            GmWireFraming.GCDH_16_LE_JSON to listOf(
                                ChannelQueryDialect.JSON_STR_0_99
                            ),
                            GmWireFraming.START_4_XML to listOf(
                                ChannelQueryDialect.XML_TAGS_0_99,
                                ChannelQueryDialect.XML_TV0_0_29
                            )
                        )

                        outer@ for ((tryFraming, dialects) in framingMatrix) {
                            // Force a clean authenticated socket when switching to a new framing
                            activeSession?.closeQuietly()
                            activeSession = null
                            session = openSessionAndLoginLocked(profile, tryFraming, FALLBACK_READ_TIMEOUT_MS)

                            for (dialect in dialects) {
                                if (tryFraming == framing && dialect == preferredDialect) continue
                                if (!session.isAlive) {
                                    session = openSessionAndLoginLocked(profile, tryFraming, FALLBACK_READ_TIMEOUT_MS)
                                }
                                val payload = dialect.buildPayload(0, dialect.step - 1)
                                val pkt = runCatching {
                                    sendRawPacketLocked(profile, session, payload, tryFraming, expectReply = true, commandHint = 0)
                                }.getOrNull()
                                val reply = pkt?.text.orEmpty()
                                if (reply.isNotBlank()) {
                                    lastDiagnosticNote = "پاسخ شبکه (${tryFraming.label}/${dialect.label}): ${reply.take(140)}"
                                } else if (pkt != null && pkt.rawBytes.isNotEmpty()) {
                                    lastDiagnosticNote = "بایت خام شبکه (${tryFraming.label}): ${toHexPreview(pkt.rawBytes)}"
                                }
                                val parsed = parseAnyChannelPayload(reply, profile)
                                if (parsed.isNotEmpty()) {
                                    detectedFramingByEndpoint[key] = tryFraming
                                    confirmedDataFramingEndpoints.add(key)
                                    detectedChannelDialectByEndpoint[key] = dialect
                                    runCatching { session.socket.soTimeout = READ_TIMEOUT_MS }

                                    var addedAny = false
                                    for (ch in parsed) {
                                        val dedupKey = "${ch.id}_${ch.number}_${ch.name}"
                                        if (seenKeys.add(dedupKey)) {
                                            allChannels.add(ch)
                                            addedAny = true
                                        }
                                    }

                                    if (addedAny &&
                                        dialect != ChannelQueryDialect.JSON_BARE_0 &&
                                        dialect != ChannelQueryDialect.XML_BARE_0 &&
                                        parsed.size >= (dialect.step / 2).coerceAtLeast(5)
                                    ) {
                                        paginateChannelsLocked(
                                            profile = profile,
                                            framing = tryFraming,
                                            dialect = dialect,
                                            expectedTotal = expectedTotal,
                                            outList = allChannels,
                                            seenKeys = seenKeys,
                                            startFrom = dialect.step
                                        )
                                    }
                                    break@outer
                                }
                            }
                        }
                    }

                    allChannels.sortedBy { it.number }
                }
            }
        }

    private fun paginateChannelsLocked(
        profile: ReceiverProfile,
        framing: GmWireFraming,
        dialect: ChannelQueryDialect,
        expectedTotal: Int,
        outList: MutableList<ChannelItem>,
        seenKeys: MutableSet<String>,
        startFrom: Int = 0
    ): Boolean {
        val step = dialect.step
        var from = startFrom
        var anyAdded = false
        while (from < expectedTotal) {
            val to = (from + step - 1).coerceAtMost(expectedTotal - 1)
            val payload = dialect.buildPayload(from, to)
            val session = ensureAuthenticatedSessionLocked(profile, framing, READ_TIMEOUT_MS)
            val pkt = runCatching {
                sendWithReconnectLocked(profile, session, payload, framing, commandHint = 0)
            }.getOrNull()
            val reply = pkt?.text.orEmpty()
            if (from == 0 && reply.isNotBlank()) {
                lastDiagnosticNote = "پاسخ شبکه (${framing.label}): ${reply.take(140)}"
            }
            val batch = parseAnyChannelPayload(reply, profile)
            if (batch.isEmpty()) break

            var pageAddedCount = 0
            for (ch in batch) {
                val dedupKey = "${ch.id}_${ch.number}_${ch.name}"
                if (seenKeys.add(dedupKey)) {
                    outList.add(ch)
                    pageAddedCount++
                    anyAdded = true
                }
            }
            if (pageAddedCount == 0 ||
                dialect == ChannelQueryDialect.JSON_BARE_0 ||
                dialect == ChannelQueryDialect.XML_BARE_0 ||
                batch.size < step / 2
            ) {
                break
            }
            from += step
        }
        return anyAdded
    }

    override suspend fun fetchSignal(profile: ReceiverProfile): Result<SignalTelemetry> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val key = endpointKey(profile)
                    val primaryFraming = framingFor(profile)
                    val cachedCmd = detectedSignalCmdByEndpoint[key]

                    // Never send 1012 (which is STOP STREAMING in G-MScreen)!
                    val discoveryOrder = listOf(1016, 1004, 1018, 1019, 1007, 1020, 20, 21, 14, 15, 3, 18, 19, 25, 26, 1003, 1005)
                    val cmdIds = if (cachedCmd != null) {
                        listOf(cachedCmd) + discoveryOrder.filter { it != cachedCmd }
                    } else {
                        discoveryOrder
                    }

                    val timeoutMs = if (cachedCmd != null && key in confirmedDataFramingEndpoints) {
                        READ_TIMEOUT_MS
                    } else {
                        FALLBACK_READ_TIMEOUT_MS
                    }

                    var lastRawReply = ""
                    var session = ensureAuthenticatedSessionLocked(profile, primaryFraming, timeoutMs)

                    for (cmdId in cmdIds) {
                        val payload = if (isJsonFraming(primaryFraming)) {
                            """{"request":"$cmdId"}"""
                        } else {
                            buildCommandXml(request = cmdId)
                        }
                        val pkt = runCatching {
                            sendWithReconnectLocked(profile, activeSession ?: session, payload, primaryFraming, commandHint = cmdId)
                        }.getOrNull()
                        val reply = pkt?.text.orEmpty()
                        if (reply.isNotBlank()) {
                            lastRawReply = reply
                            val parsed = parseSignalPayload(reply)
                            if (parsed != null) {
                                detectedSignalCmdByEndpoint[key] = cmdId
                                confirmedDataFramingEndpoints.add(key)
                                runCatching { (activeSession ?: session).socket.soTimeout = READ_TIMEOUT_MS }
                                return@runCatching parsed
                            }
                        } else if (pkt != null && pkt.rawBytes.isNotEmpty() && lastRawReply.isBlank()) {
                            lastRawReply = "HEX:${toHexPreview(pkt.rawBytes)}"
                        }
                    }

                    // If primary framing wasn't confirmed yet (or yielded nothing), probe alt wire framings on fresh sockets
                    val altFramings = listOf(
                        GmWireFraming.START_7_END_JSON,
                        GmWireFraming.START_7_END_ZLIB_JSON,
                        GmWireFraming.START_7_END_XML,
                        GmWireFraming.START_7_END_ZLIB_XML,
                        GmWireFraming.START_7_END_GCDH_JSON,
                        GmWireFraming.GCDH_16_LE_ZLIB_JSON
                    ).filter { it != primaryFraming }

                    val fastSignalCmds = listOf(1016, 1004, 14, 3, 1018, 20)
                    for (altFraming in altFramings) {
                        activeSession?.closeQuietly()
                        activeSession = null
                        session = openSessionAndLoginLocked(profile, altFraming, FALLBACK_READ_TIMEOUT_MS)
                        for (cmdId in fastSignalCmds) {
                            if (!session.isAlive) {
                                session = openSessionAndLoginLocked(profile, altFraming, FALLBACK_READ_TIMEOUT_MS)
                            }
                            val payload = if (isJsonFraming(altFraming)) {
                                """{"request":"$cmdId"}"""
                            } else {
                                buildCommandXml(request = cmdId)
                            }
                            val pkt = runCatching {
                                sendRawPacketLocked(profile, session, payload, altFraming, expectReply = true, commandHint = cmdId)
                            }.getOrNull()
                            val reply = pkt?.text.orEmpty()
                            if (reply.isNotBlank()) {
                                lastRawReply = "${altFraming.label}: $reply"
                                val parsed = parseSignalPayload(reply)
                                if (parsed != null) {
                                    detectedFramingByEndpoint[key] = altFraming
                                    confirmedDataFramingEndpoints.add(key)
                                    detectedSignalCmdByEndpoint[key] = cmdId
                                    runCatching { session.socket.soTimeout = READ_TIMEOUT_MS }
                                    return@runCatching parsed
                                }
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
                    val session = ensureAuthenticatedSessionLocked(profile, framing, READ_TIMEOUT_MS)

                    if (key == RemoteKey.POWER) {
                        val powerPayload = if (isJsonFraming(framing)) {
                            """{"request":"1041"}"""
                        } else {
                            buildCommandXml(request = 1041)
                        }
                        sendWithReconnectLocked(profile, session, powerPayload, framing, expectReply = false, commandHint = 1041)
                        return@runCatching Unit
                    }

                    val code = mapRemoteKeyCode(key)
                    val payload = if (isJsonFraming(framing)) {
                        """{"request":"1040","array":[{"KeyValue":"$code"}]}"""
                    } else {
                        buildCommandXml(request = 1040, body = "<KeyValue>$code</KeyValue><KeyCode>$code</KeyCode>")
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
                    val session = ensureAuthenticatedSessionLocked(profile, framing, READ_TIMEOUT_MS)
                    val tvState = if (channel.isRadio) "1" else "0"

                    // 1. Move receiver tuner (request 1000)
                    val tvZapPayload = if (isJsonFraming(framing)) {
                        """{"request":"1000","array":[{"TvState":"$tvState","ProgramId":"${channel.id}"}]}"""
                    } else {
                        buildCommandXml(1000, "<TvState>$tvState</TvState><ProgramId>${channel.id}</ProgramId>")
                    }
                    runCatching {
                        sendWithReconnectLocked(profile, session, tvZapPayload, framing, expectReply = false, commandHint = 1000)
                    }

                    // 2. Request stream URL / trigger HTTP-TS server on 8085 or RTSP on 554 (request 1009)
                    val streamPayloads = if (isJsonFraming(framing)) {
                        listOf(
                            """{"request":"1009","array":[{"TvState":"$tvState","ProgramId":"${channel.id}"}]}""",
                            """{"request":"1009","TvState":"$tvState","ProgramId":"${channel.id}"}"""
                        )
                    } else {
                        listOf(buildCommandXml(1009, "<TvState>$tvState</TvState><ProgramId>${channel.id}</ProgramId>"))
                    }
                    for (streamPayload in streamPayloads) {
                        val reply = runCatching {
                            sendWithReconnectLocked(profile, activeSession ?: session, streamPayload, framing, expectReply = true, commandHint = 1009)?.text.orEmpty()
                        }.getOrNull().orEmpty()
                        val url = extractStreamUrl(reply)
                        if (url != null) {
                            return@runCatching url
                        }
                    }

                    Thread.sleep(200)
                    probeReachableStreamUrl(profile, channel)
                }
            }
        }

    override suspend fun tuneTransponder(profile: ReceiverProfile, tp: TransponderItem): Result<Unit> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                runCatching {
                    val framing = framingFor(profile)
                    val session = ensureAuthenticatedSessionLocked(profile, framing, READ_TIMEOUT_MS)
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
            runCatching {
                resolveStreamCandidates(profile, channel).firstOrNull()
                    ?: "http://${profile.ipAddress}:8085/player.${channel?.id?.ifBlank { "1" } ?: "1"}"
            }
        }

    override suspend fun resolveStreamCandidates(profile: ReceiverProfile, channel: ChannelItem?): List<String> =
        withContext(Dispatchers.IO) {
            sessionMutex.withLock {
                val out = mutableListOf<String>()
                if (profile.streamUrlOverride.isNotBlank()) {
                    out.add(profile.streamUrlOverride.trim())
                }
                val framing = framingFor(profile)
                val session = runCatching {
                    ensureAuthenticatedSessionLocked(profile, framing, FALLBACK_READ_TIMEOUT_MS)
                }.getOrNull()
                val chId = channel?.id?.ifBlank { "1" } ?: "1"
                val tvState = if (channel?.isRadio == true) "1" else "0"

                if (session != null) {
                    val streamPayloads = if (isJsonFraming(framing)) {
                        listOf(
                            """{"request":"1009","array":[{"TvState":"$tvState","ProgramId":"$chId"}]}""",
                            """{"request":"1009","TvState":"$tvState","ProgramId":"$chId"}"""
                        )
                    } else {
                        listOf(buildCommandXml(1009, "<TvState>$tvState</TvState><ProgramId>$chId</ProgramId>"))
                    }
                    for (payload in streamPayloads) {
                        val response = runCatching {
                            sendWithReconnectLocked(profile, activeSession ?: session, payload, framing, commandHint = 1009)?.text.orEmpty()
                        }.getOrNull().orEmpty()
                        extractStreamUrl(response)?.let { out.add(it) }
                    }
                    Thread.sleep(180)
                }

                channel?.streamUrl?.trim()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
                val primary = probeReachableStreamUrl(profile, channel)
                out.add(primary)
                val ip = profile.ipAddress
                out.addAll(
                    listOf(
                        "http://$ip:8085/player.$chId",
                        "http://$ip:8085/$chId.ts",
                        "http://$ip:8085/",
                        "rtsp://$ip:554/stream?alisatid=$chId",
                        "rtsp://$ip:554/stream/$chId",
                        "rtsp://$ip:554/stream"
                    )
                )
                out.distinct()
            }
        }

    private fun probeReachableStreamUrl(profile: ReceiverProfile, channel: ChannelItem?): String {
        if (profile.streamUrlOverride.isNotBlank()) return profile.streamUrlOverride.trim()
        val ip = profile.ipAddress
        val chId = channel?.id?.ifBlank { "1" } ?: "1"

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
            port554Open -> "rtsp://$ip:554/stream?alisatid=$chId"
            portStreamOpen && profile.streamPort == 8085 -> "http://$ip:8085/player.$chId"
            portStreamOpen && profile.streamPort != 554 -> "http://$ip:${profile.streamPort}/$chId"
            else -> "http://$ip:8085/player.$chId"
        }
    }

    private fun isTcpPortOpen(ip: String, port: Int): Boolean {
        return runCatching {
            (wifiHelper?.createLanSocket(ip, port, 400, 400)
                ?: Socket().apply { connect(InetSocketAddress(ip, port), 400) }).use { true }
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

    private fun isValidStructuredPayload(text: String): Boolean {
        val t = text.trim()
        return t.startsWith("{") || t.startsWith("[") || t.startsWith("<")
    }

    private fun isJsonFraming(framing: GmWireFraming): Boolean =
        framing == GmWireFraming.START_7_END_ZLIB_JSON ||
            framing == GmWireFraming.START_7_END_JSON ||
            framing == GmWireFraming.START_7_END_ZLIB_GCDH_JSON ||
            framing == GmWireFraming.START_7_END_GCDH_JSON ||
            framing == GmWireFraming.GCDH_16_LE_ZLIB_JSON ||
            framing == GmWireFraming.GCDH_16_LE_JSON ||
            framing == GmWireFraming.RAW_JSON

    private fun isZlibFraming(framing: GmWireFraming): Boolean =
        framing == GmWireFraming.START_7_END_ZLIB_JSON ||
            framing == GmWireFraming.START_7_END_ZLIB_XML ||
            framing == GmWireFraming.START_7_END_ZLIB_GCDH_JSON ||
            framing == GmWireFraming.START_7_END_ZLIB_GCDH_XML ||
            framing == GmWireFraming.GCDH_16_LE_ZLIB_JSON ||
            framing == GmWireFraming.GCDH_16_LE_ZLIB_XML

    private fun openFreshSessionLocked(
        ip: String,
        port: Int,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): PersistentSession {
        activeSession?.closeQuietly()
        activeSession = null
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

    private fun ensureAuthenticatedSessionLocked(
        profile: ReceiverProfile,
        framing: GmWireFraming,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): PersistentSession {
        val current = activeSession
        if (current != null &&
            current.ip == profile.ipAddress &&
            current.port == profile.controlPort &&
            current.isAlive
        ) {
            runCatching { current.socket.soTimeout = readTimeoutMs }
            return current
        }
        return openSessionAndLoginLocked(profile, framing, readTimeoutMs)
    }

    private fun openSessionAndLoginLocked(
        profile: ReceiverProfile,
        framingHint: GmWireFraming,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): PersistentSession {
        val session = openFreshSessionLocked(profile.ipAddress, profile.controlPort, readTimeoutMs)
        val key = endpointKey(profile)
        // Only send 998 handshake when this STB responded to 998 (prevents breaking ALi/GX boxes that start directly with 14/0)
        if (key in loginRequiredEndpoints) {
            val (loginFraming, loginPayload) = loginParamsFor(profile, framingHint)
            runCatching {
                sendRawPacketLocked(
                    profile = profile,
                    session = session,
                    payload = loginPayload,
                    framing = loginFraming,
                    expectReply = true,
                    commandHint = 998
                )
            }
        }
        return session
    }

    private fun readPassiveBannerLocked(session: PersistentSession): String {
        val raw = readPassiveRawLocked(session.socket, session.input)
        return if (raw.isNotEmpty()) unwrapPayloadBytes(raw).text else ""
    }

    private fun readPassiveRawLocked(socket: Socket, input: BufferedInputStream): ByteArray {
        val prevTimeout = socket.soTimeout
        return try {
            socket.soTimeout = 180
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
    ): GmDecodedPacket? {
        val wasReused = session.hadSuccessfulExchange
        val prevTimeout = runCatching { session.socket.soTimeout }.getOrDefault(READ_TIMEOUT_MS)
        val initialResult = runCatching {
            sendRawPacketLocked(profile, session, payload, framing, expectReply, commandHint)
        }
        val firstPkt = initialResult.getOrNull()
        val shouldRetryFresh = initialResult.isFailure || (expectReply && firstPkt == null && (wasReused || session.eofReached))
        if (!shouldRetryFresh) {
            return firstPkt
        }

        val fresh = openSessionAndLoginLocked(profile, framing, prevTimeout)
        return sendRawPacketLocked(profile, fresh, payload, framing, expectReply, commandHint)
    }

    private fun sendRawPacketLocked(
        profile: ReceiverProfile,
        session: PersistentSession,
        payload: String,
        framing: GmWireFraming,
        expectReply: Boolean,
        commandHint: Int = 0
    ): GmDecodedPacket? {
        val packet = encodeFrame(payload, framing, commandHint)
        val out = session.socket.getOutputStream()
        out.write(packet)
        out.flush()

        if (!expectReply) {
            val prevTimeout = session.socket.soTimeout
            session.socket.soTimeout = 120
            runCatching {
                if (session.input.available() > 0) {
                    val pkt = readFramedPacket(session.input)
                    if (pkt != null) {
                        session.hadSuccessfulExchange = true
                        if (pkt.msgType == 2001) {
                            parseCurrentChannelPayload(pkt.text, profile)?.let { cur ->
                                latestPlayingChannelByEndpoint[endpointKey(profile)] = cur
                            }
                        }
                    }
                }
            }
            runCatching { session.socket.soTimeout = prevTimeout }
            return null
        }

        val key = endpointKey(profile)
        // Skip unsolicited 2000-2999 notifications while capturing 2001 current-channel updates
        for (attempt in 0 until 5) {
            val pkt = readFramedPacket(session.input)
            if (pkt == null) {
                session.eofReached = true
                return null
            }
            session.hadSuccessfulExchange = true
            if (pkt.msgType in 2000..2999 && commandHint !in 2000..2999) {
                if (pkt.msgType == 2001 && pkt.text.isNotBlank()) {
                    parseCurrentChannelPayload(pkt.text, profile)?.let { cur ->
                        latestPlayingChannelByEndpoint[key] = cur
                    }
                }
                continue
            }
            return pkt
        }
        return null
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
            ?: extractTagValue(reply, "MaxNumOfPrograms")?.toIntOrNull()
            ?: extractTagValue(reply, "TotalNum")?.toIntOrNull()
        if (xmlVal != null && xmlVal > 0) return xmlVal
        val jsonVal = extractJsonField(reply, "ChannelNum", "MaxNumOfPrograms", "TotalNum", "ProgramCount")?.toIntOrNull()
        return jsonVal?.takeIf { it > 0 }
    }

    private fun mapRemoteKeyCode(key: RemoteKey): Int = when (key) {
        RemoteKey.POWER -> 1041
        RemoteKey.UP -> 1
        RemoteKey.DOWN -> 2
        RemoteKey.LEFT -> 3
        RemoteKey.RIGHT -> 4
        RemoteKey.TV_RADIO -> 22
        RemoteKey.MUTE -> 23
        RemoteKey.SUBTITLE -> 30
        RemoteKey.OK -> 31
        RemoteKey.MENU -> 32
        RemoteKey.EXIT -> 33
        RemoteKey.VOL_UP -> 35
        RemoteKey.VOL_DOWN -> 36
        RemoteKey.FAV -> 28
        RemoteKey.SAT -> 29
        RemoteKey.AUDIO -> 34
        RemoteKey.RECALL -> 37
        RemoteKey.EPG -> 45
        RemoteKey.INFO -> 57
        RemoteKey.CH_UP -> 69
        RemoteKey.CH_DOWN -> 70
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
