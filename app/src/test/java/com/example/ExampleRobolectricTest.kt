package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.SatelliteCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("SatLink", appName)
    }

    @Test
    fun `tehran yahsat alignment angles are physically valid`() {
        val angles = SatelliteCatalog.calculateAlignment(
            userLatDeg = 35.6892,
            userLonDeg = 51.3890,
            satLonDeg = 52.5
        )
        // Yahsat 52.5E from Tehran (51.39E) should be nearly due south (~178 deg) and ~48 deg elevation
        assertTrue(angles.azimuthTrueDeg in 170.0..185.0)
        assertTrue(angles.elevationDeg in 44.0..52.0)
    }
}
