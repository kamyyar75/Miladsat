package com.example

import com.example.data.model.BufferProfile
import com.example.data.model.ReceiverProtocol
import com.example.data.model.SatelliteCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
