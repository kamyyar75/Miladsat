package com.example

import com.example.data.model.BufferProfile
import com.example.data.model.ReceiverProfile
import com.example.data.model.ReceiverProtocol
import com.example.data.model.SatelliteCatalog
import com.example.data.network.GmScreenProtocolClient
import com.example.data.network.GmWireFraming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

class ExampleUnitTest {
    private val testProfile = ReceiverProfile(
        id = 1L,
        name = "MediaStar V600",
        ipAddress = "192.168.1.50",
        controlPort = 20000,
        streamPort = 8085,
        protocol = ReceiverProtocol.GMSCREEN_TCP
    )

    @Test
    fun tehran_yahsat_alignment_angles_are_valid() {
        val angles = SatelliteCatalog.calculateAlignment(
            userLatDeg = 35.6892,
            userLonDeg = 51.3890,
            satLonDeg = 52.5
        )
        assertTrue(angles.azimuthTrueDeg in 170.0..185.0)
        assertTrue(angles.elevationDeg in 44.0..52.0)
    }

    @Test
    fun protocol_defaults_match_stb_standards() {
        assertEquals(20000, ReceiverProtocol.GMSCREEN_TCP.defaultPort)
        assertEquals(80, ReceiverProtocol.ENIGMA2_OPENWEBIF.defaultPort)
        assertEquals(8001, ReceiverProtocol.ENIGMA2_OPENWEBIF.defaultStreamPort)
        assertTrue(BufferProfile.ANTI_FREEZE.minBufferMs > BufferProfile.LOW_LATENCY.minBufferMs)
    }

    @Test
    fun gmscreen_start7end_frame_roundtrip_decodes_cleanly() {
        val json = """{"request":"14","ProductName":"MS-V600","ChannelNum":412,"CurProgramName":"IRIB TV3 HD"}"""
        val packet = GmScreenProtocolClient.encodeFrame(json, GmWireFraming.START_7_END_JSON)
        assertEquals("Start${String.format("%07d", json.toByteArray().size)}End$json", String(packet, StandardCharsets.UTF_8))

        val decoded = GmScreenProtocolClient.readFramedResponse(BufferedInputStream(ByteArrayInputStream(packet)))
        assertEquals(json, decoded)
    }

    @Test
    fun gmscreen_start7end_zlib_json_roundtrip_decodes_cleanly() {
        val json = """{"request":"0","FromIndex":"0","ToIndex":"99"}"""
        val packet = GmScreenProtocolClient.encodeFrame(json, GmWireFraming.START_7_END_ZLIB_JSON, commandHint = 0)
        val decoded = GmScreenProtocolClient.readFramedPacket(BufferedInputStream(ByteArrayInputStream(packet)))
        assertNotNull(decoded)
        assertEquals(json, decoded?.text)
    }

    @Test
    fun gmscreen_nested_gcdh_with_0x7b_length_strips_header_before_json_parse() {
        // Length = 123 (0x7B = '{' in ASCII!) — naive indexOf('{') used to slice inside GCDH header!
        val jsonBuilder = StringBuilder("""{"array":[{"ProgramId":"77","ProgramIndex":12,"ProgramName":"Gem TV""")
        while (jsonBuilder.toString().toByteArray(StandardCharsets.UTF_8).size < 121) {
            jsonBuilder.append(' ')
        }
        val json = jsonBuilder.append(""""}]}""").toString()
        val rawPayload = json.toByteArray(StandardCharsets.UTF_8)
        // Ensure test hits an exact length containing 0x7B byte ('{') in little endian header
        val paddedBytes = if (rawPayload.size == 123) rawPayload else rawPayload.copyOf(123).also {
            it[it.size - 3] = '"'.code.toByte()
            it[it.size - 2] = '}'.code.toByte()
            it[it.size - 1] = ']'.code.toByte()
        }
        val adjustedJsonBytes = run {
            val base = """{"array":[{"ProgramId":"77","ProgramIndex":12,"ProgramName":"Gem TV HD","Note":""".toByteArray(StandardCharsets.UTF_8) +
                "\"".toByteArray(StandardCharsets.UTF_8)
            val suffix = """"}]}""".toByteArray(StandardCharsets.UTF_8)
            val padLen = 123 - base.size - suffix.size
            val pad = "x".repeat(padLen).toByteArray(StandardCharsets.UTF_8)
            base + pad + suffix
        }
        assertEquals(123, adjustedJsonBytes.size)

        val packet = GmScreenProtocolClient.encodeFrame(
            payload = String(adjustedJsonBytes, StandardCharsets.UTF_8),
            framing = GmWireFraming.START_7_END_ZLIB_GCDH_JSON,
            commandHint = 2001
        )
        val decoded = GmScreenProtocolClient.readFramedPacket(BufferedInputStream(ByteArrayInputStream(packet)))
        assertNotNull(decoded)
        assertEquals(2001, decoded?.msgType)
        assertEquals(String(adjustedJsonBytes, StandardCharsets.UTF_8), decoded?.text)
        val cur = GmScreenProtocolClient.parseCurrentChannelPayload(decoded!!.text, testProfile)
        assertNotNull(cur)
        assertEquals("77", cur?.programId)
        assertEquals("Gem TV HD", cur?.name)
    }

    @Test
    fun gmscreen_xor5b_reversed_108_byte_login_and_discovery_decode_cleanly() {
        val plain = ByteArray(108)
        val modelBytes = "MS-V600-GX".toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(modelBytes, 0, plain, 12, modelBytes.size)

        val encoded = ByteArray(108)
        for (i in plain.indices) {
            encoded[107 - i] = (plain[i].toInt() xor 0x5B).toByte()
        }

        val discoveryModel = GmScreenProtocolClient.decodeDiscoveryBytes(encoded)
        assertEquals("MS-V600-GX", discoveryModel)

        val pkt = GmScreenProtocolClient.readFramedPacket(BufferedInputStream(ByteArrayInputStream(encoded)))
        assertNotNull(pkt)
        assertTrue(pkt!!.isXor5BLoginBlock)
        assertTrue(pkt.text.contains("MS-V600-GX"))
    }

    @Test
    fun gmscreen_start4_xml_frame_roundtrip_decodes_cleanly() {
        val xml = """<Command request="1016"><SignalStrength>82</SignalStrength><SignalQuality>74</SignalQuality></Command>"""
        val packet = GmScreenProtocolClient.encodeFrame(xml, GmWireFraming.START_4_XML)
        val decoded = GmScreenProtocolClient.readFramedResponse(BufferedInputStream(ByteArrayInputStream(packet)))
        assertEquals(xml, decoded)
    }

    @Test
    fun gmscreen_gcdh_zlib_and_ack_followed_by_frame_decode_cleanly() {
        val payloadJson = """{"array":[{"ProgramId":"101","ProgramIndex":1,"ProgramName":"IRIB 1 HD","SignalStrength":88,"SignalQuality":79}]}"""
        val compressed = ByteArrayOutputStream().apply {
            DeflaterOutputStream(this).use { it.write(payloadJson.toByteArray(StandardCharsets.UTF_8)) }
        }.toByteArray()

        // Frame 1: 16-byte GCDH ACK with 0 payload length
        val ackHeader = ByteBuffer.allocate(16)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("GCDH".toByteArray(StandardCharsets.US_ASCII))
            .putInt(0)
            .putInt(0)
            .putInt(0)
            .array()

        // Frame 2: 16-byte GCDH header with compressed length + zlib body
        val dataFrame = ByteBuffer.allocate(16 + compressed.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .put("GCDH".toByteArray(StandardCharsets.US_ASCII))
            .putInt(compressed.size)
            .putInt(0)
            .putInt(0)
            .put(compressed)
            .array()

        val wireBytes = ackHeader + dataFrame
        val decoded = GmScreenProtocolClient.readFramedResponse(BufferedInputStream(ByteArrayInputStream(wireBytes)))
        assertEquals(payloadJson, decoded)
    }

    @Test
    fun gmscreen_gzip_and_prefix_noise_decode_cleanly() {
        val payload = """{"SignalStrength":91,"SignalQuality":85,"Lock":1}"""
        val gzipped = ByteArrayOutputStream().apply {
            GZIPOutputStream(this).use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
        }.toByteArray()
        val prefixed = byteArrayOf(0x00, 0x01, 0x02, 0x03) + gzipped
        assertEquals(payload, GmScreenProtocolClient.decodePayloadBytes(prefixed))
    }

    @Test
    fun gmscreen_signal_and_channel_parsers_handle_gx_and_ali_payloads() {
        val jsonSignal = """{"request":"1016","array":[{"SignalStrength":"204","SignalQuality":"76","Lock":"1","CurProgramName":"Varzesh HD"}]}"""
        val sig = GmScreenProtocolClient.parseSignalPayload(jsonSignal)
        assertNotNull(sig)
        assertEquals(80, sig!!.strengthPercent)
        assertEquals(76, sig.qualityPercent)
        assertTrue(sig.isLocked)
        assertEquals("Varzesh HD", sig.activeChannelName)

        val jsonChannels = """{"array":[{"ProgramId":"501","ProgramIndex":5,"ProgramName":"Nasim HD","SatelliteName":"Badr 26E","IsHD":"1"}]}"""
        val channels = GmScreenProtocolClient.parseAnyChannelPayload(jsonChannels, testProfile)
        assertEquals(1, channels.size)
        assertEquals("501", channels[0].id)
        assertEquals(5, channels[0].number)
        assertEquals("Nasim HD", channels[0].name)
        assertTrue(channels[0].isHd)

        val ciChannels = """{"data":[{"progid":702,"channelnumber":14,"progname":"gem_sports","sat":"Yahsat 52.5E","hd":true}]}"""
        val parsedCi = GmScreenProtocolClient.parseAnyChannelPayload(ciChannels, testProfile)
        assertEquals(1, parsedCi.size)
        assertEquals("702", parsedCi[0].id)
        assertEquals(14, parsedCi[0].number)
        assertEquals("gem_sports", parsedCi[0].name)
        assertTrue(parsedCi[0].isHd)
    }

    @Test
    fun gmscreen_xml_array_channels_and_39WwijOog54a_magic_and_new_framings_work() {
        val xmlChannels = """
            <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
            <Command request="0">
              <array>
                <ProgramId>11</ProgramId>
                <ProgramIndex>1</ProgramIndex>
                <ProgramName>IRIB TV1 HD</ProgramName>
                <SatelliteName>Badr 26E</SatelliteName>
              </array>
              <array>
                <ProgramId>12</ProgramId>
                <ProgramIndex>2</ProgramIndex>
                <ProgramName>IRIB TV3</ProgramName>
                <SatelliteName>Badr 26E</SatelliteName>
              </array>
            </Command>
        """.trimIndent()
        val parsedXml = GmScreenProtocolClient.parseAnyChannelPayload(xmlChannels, testProfile)
        assertEquals(2, parsedXml.size)
        assertEquals("11", parsedXml[0].id)
        assertEquals("IRIB TV1 HD", parsedXml[0].name)
        assertTrue(parsedXml[0].isHd)
        assertEquals("IRIB TV3", parsedXml[1].name)

        // 108-byte G_MS_BROADCAST_INFO with magic "39WwijOog54a" + real model "MS-V600-Forever"
        val plain = ByteArray(108)
        System.arraycopy("39WwijOog54a".toByteArray(StandardCharsets.US_ASCII), 0, plain, 0, 12)
        System.arraycopy("MS-V600-Forever".toByteArray(StandardCharsets.US_ASCII), 0, plain, 20, 15)
        val fwdXor = ByteArray(108) { i -> (plain[i].toInt() xor 0x5B).toByte() }
        val discoveredModel = GmScreenProtocolClient.decodeDiscoveryBytes(fwdXor)
        assertEquals("MS-V600-Forever", discoveredModel)

        // New outbound framings roundtrip cleanly
        val testJson = """{"request":"14","ProductName":"ALi-Box"}"""
        for (f in listOf(GmWireFraming.START_7_END_GCDH_JSON, GmWireFraming.GCDH_16_LE_ZLIB_JSON)) {
            val frame = GmScreenProtocolClient.encodeFrame(testJson, f, commandHint = 14)
            val decoded = GmScreenProtocolClient.readFramedPacket(BufferedInputStream(ByteArrayInputStream(frame)))
            assertNotNull(decoded)
            assertEquals(14, decoded?.msgType)
            assertEquals(testJson, decoded?.text)
        }
    }

    @Test
    fun gmscreen_leading_whitespace_before_start_frame_and_radio_flag_decode_cleanly() {
        val radioJson = """{"array":[{"ProgramId":"901","ProgramIndex":12,"ProgramName":"Radio Payam","TvState":"1"}]}"""
        val packet = GmScreenProtocolClient.encodeFrame(radioJson, GmWireFraming.START_7_END_JSON)
        val prefixedWithWhitespace = "\r\n   ".toByteArray(StandardCharsets.US_ASCII) + packet

        val decoded = GmScreenProtocolClient.readFramedResponse(BufferedInputStream(ByteArrayInputStream(prefixedWithWhitespace)))
        assertEquals(radioJson, decoded)

        val channels = GmScreenProtocolClient.parseAnyChannelPayload(decoded, testProfile)
        assertEquals(1, channels.size)
        assertTrue(channels[0].isRadio)
        assertEquals("Radio Payam", channels[0].name)
    }
}

