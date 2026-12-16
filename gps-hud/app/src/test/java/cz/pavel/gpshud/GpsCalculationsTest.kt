package cz.pavel.gpshud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsCalculationsTest {

    @Test
    fun parseGgaMsl_validGpgga() {
        val gga = "\$GPGGA,123519,5004.530,N,01425.246,E,1,08,0.9,245.4,M,44.6,M,,*47"
        assertEquals(245.4, GpsCalculations.parseGgaMsl(gga)!!, 0.01)
    }

    @Test
    fun parseGgaMsl_validGngga() {
        val gga = "\$GNGGA,092750.000,4911.716,N,01636.473,E,1,12,0.8,312.8,M,45.2,M,,*71"
        assertEquals(312.8, GpsCalculations.parseGgaMsl(gga)!!, 0.01)
    }

    @Test
    fun parseGgaMsl_noFixReturnsNull() {
        val gga = "\$GPGGA,123519,,,,,0,00,,,M,,M,,*47"
        assertNull(GpsCalculations.parseGgaMsl(gga))
    }

    @Test
    fun parseGgaMsl_nonGgaReturnsNull() {
        assertNull(GpsCalculations.parseGgaMsl("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A"))
    }

    @Test
    fun computeSpeedKmh_usesLocationSpeedWhenPresent() {
        val kmh = GpsCalculations.computeSpeedKmh(
            locationSpeedMs = 25.0f, // 90 km/h
            prevLat = null,
            prevLon = null,
            prevTimeMs = null,
            curLat = 50.08,
            curLon = 14.43,
            curTimeMs = 10_000L
        )
        assertEquals(90, kmh)
    }

    @Test
    fun computeSpeedKmh_clampsTinyJitterToZero() {
        val kmh = GpsCalculations.computeSpeedKmh(
            locationSpeedMs = 0.3f, // 1.08 km/h
            prevLat = null,
            prevLon = null,
            prevTimeMs = null,
            curLat = 50.08,
            curLon = 14.43,
            curTimeMs = 10_000L
        )
        assertEquals(0, kmh)
    }

    @Test
    fun computeSpeedKmh_fallsBackToDistanceOverTime() {
        // ~111.195 m north in 4 seconds -> ~100 km/h
        val kmh = GpsCalculations.computeSpeedKmh(
            locationSpeedMs = null,
            prevLat = 50.0000,
            prevLon = 14.4300,
            prevTimeMs = 1_000L,
            curLat = 50.0010,
            curLon = 14.4300,
            curTimeMs = 5_000L
        )
        assertTrue("Expected ~100 km/h, got $kmh", kmh in 98..102)
    }

    @Test
    fun resolveAltitudeMsl_prefersNmeaOverApiAndWgs84() {
        val resolved = GpsCalculations.resolveAltitudeMsl(
            nmeaMsl = 320.2,
            apiMsl = 315.0,
            wgs84Altitude = 365.0,
            lat = 50.08,
            lon = 14.43,
            manualOffsetMeters = 5
        )
        assertEquals(325, resolved?.meters)
        assertEquals(AltitudeSource.NMEA_MSL, resolved?.source)
    }

    @Test
    fun resolveAltitudeMsl_estimatesCzechGeoidFromWgs84() {
        val resolved = GpsCalculations.resolveAltitudeMsl(
            nmeaMsl = null,
            apiMsl = null,
            wgs84Altitude = 345.0, // ~300 m MSL in Prague
            lat = 50.08,
            lon = 14.43,
            manualOffsetMeters = 0
        )
        assertEquals(AltitudeSource.WGS84_ESTIMATED, resolved?.source)
        assertTrue("Expected ~300 m MSL, got ${resolved?.meters}", resolved!!.meters in 298..303)
    }
}
