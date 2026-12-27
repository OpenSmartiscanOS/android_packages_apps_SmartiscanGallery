package org.smartiscan.gallery

import kotlin.math.abs
import kotlin.math.roundToLong

internal data class GeoPoint(val latitude: Double, val longitude: Double) {
    val latitudeRef get() = if (latitude < 0) "S" else "N"
    val longitudeRef get() = if (longitude < 0) "W" else "E"

    companion object {
        fun parse(latitude: String, longitude: String): GeoPoint? {
            val lat = latitude.trim().toDoubleOrNull() ?: return null
            val lon = longitude.trim().toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            return GeoPoint(lat, lon)
        }

        // Round before splitting, so a carry never produces 60 seconds or minutes.
        fun dms(value: Double): String {
            val ticks = (abs(value) * 3_600_000_000L).roundToLong()
            return "${ticks / 3_600_000_000L}/1,${ticks / 60_000_000L % 60}/1,${ticks % 60_000_000L}/1000000"
        }
    }
}
