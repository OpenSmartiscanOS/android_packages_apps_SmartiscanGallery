package org.smartiscan.gallery

internal data class GeoPoint(val latitude: Double, val longitude: Double) {
    companion object {
        fun parse(latitude: String, longitude: String): GeoPoint? {
            val lat = latitude.trim().toDoubleOrNull() ?: return null
            val lon = longitude.trim().toDoubleOrNull() ?: return null
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            return GeoPoint(lat, lon)
        }
    }
}
