package cz.pavel.gpshud

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class AltitudeSource {
    NONE,
    NMEA_MSL,
    ANDROID_MSL,
    WGS84_ESTIMATED
}

data class ResolvedAltitude(
    val meters: Int,
    val source: AltitudeSource
)

object GpsCalculations {
    private const val EARTH_RADIUS_M = 6_371_000.0
    private const val MIN_DISPLAY_SPEED_KMH = 1.5

    /**
     * Parses orthometric altitude (above mean sea level, meters) from an NMEA GGA sentence
     * ($GPGGA, $GNGGA, etc.). Returns null if the sentence is not a valid GGA fix.
     */
    fun parseGgaMsl(sentence: String): Double? {
        val body = sentence.trim().substringBefore('*')
        val fields = body.split(',')
        if (fields.size < 11) return null
        val header = fields[0]
        if (!header.startsWith("$") || !header.endsWith("GGA")) return null
        val fixQuality = fields[6].toIntOrNull() ?: return null
        if (fixQuality == 0) return null
        val unit = fields[10]
        if (unit.isNotEmpty() && unit != "M") return null
        return fields[9].toDoubleOrNull()
    }

    /**
     * Computes great-circle distance in meters between two WGS84 coordinates.
     */
    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1.0 - a))
        return EARTH_RADIUS_M * c
    }

    /**
     * Computes vehicle speed in km/h. Prefers GPS chipset Doppler speed when available,
     * falls back to distance / elapsed time between consecutive fixes.
     */
    fun computeSpeedKmh(
        locationSpeedMs: Float?,
        prevLat: Double?,
        prevLon: Double?,
        prevTimeMs: Long?,
        curLat: Double,
        curLon: Double,
        curTimeMs: Long
    ): Int {
        val speedKmh = if (locationSpeedMs != null && locationSpeedMs >= 0f) {
            locationSpeedMs.toDouble() * 3.6
        } else if (prevLat != null && prevLon != null && prevTimeMs != null) {
            val dtSeconds = (curTimeMs - prevTimeMs) / 1000.0
            if (dtSeconds in 0.2..15.0) {
                val meters = haversineMeters(prevLat, prevLon, curLat, curLon)
                (meters / dtSeconds) * 3.6
            } else {
                0.0
            }
        } else {
            0.0
        }
        return if (speedKmh < MIN_DISPLAY_SPEED_KMH) 0 else speedKmh.roundToInt()
    }

    /**
     * Approximates EGM96/EGM2008 geoid undulation N (meters) so MSL = WGS84 - N.
     * Tuned for Central Europe (~43–48 m in Czechia/Slovakia/Austria/Germany).
     */
    fun estimateGeoidUndulationMeters(lat: Double, lon: Double): Double {
        if (lat in 45.0..55.0 && lon in 5.0..25.0) {
            // Smooth planar approximation around Prague (50.08N, 14.43E -> ~44.6 m)
            return 44.6 - 0.35 * (lat - 50.0) - 0.20 * (lon - 14.4)
        }
        return 0.0
    }

    /**
     * Resolves altitude above mean sea level in whole meters using the best available source.
     */
    fun resolveAltitudeMsl(
        nmeaMsl: Double?,
        apiMsl: Double?,
        wgs84Altitude: Double?,
        lat: Double,
        lon: Double,
        manualOffsetMeters: Int = 0
    ): ResolvedAltitude? {
        val (base, source) = when {
            nmeaMsl != null -> nmeaMsl to AltitudeSource.NMEA_MSL
            apiMsl != null -> apiMsl to AltitudeSource.ANDROID_MSL
            wgs84Altitude != null -> {
                (wgs84Altitude - estimateGeoidUndulationMeters(lat, lon)) to AltitudeSource.WGS84_ESTIMATED
            }
            else -> return null
        }
        return ResolvedAltitude(
            meters = (base + manualOffsetMeters).roundToInt(),
            source = source
        )
    }
}
