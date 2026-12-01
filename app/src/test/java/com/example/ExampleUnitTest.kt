package com.example

import com.example.data.model.BufferProfile
import com.example.data.model.ReceiverProtocol
import com.example.data.model.SatelliteCatalog
import com.example.data.network.GmScreenProtocolClient
import com.example.data.network.GmWireFraming
import org.junit.Assert.assertEquals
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
}
