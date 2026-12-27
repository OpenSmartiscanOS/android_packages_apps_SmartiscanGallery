package org.smartiscan.gallery

import org.junit.Assert.*
import org.junit.Test

class GeoPointTest {
    @Test fun acceptsValidSignedCoordinateBounds() {
        assertEquals(GeoPoint(-90.0, 180.0), GeoPoint.parse("-90", "180"))
        assertEquals(GeoPoint(0.0, 0.0), GeoPoint.parse("0", "0"))
        assertEquals(GeoPoint(37.5, -122.25), GeoPoint.parse(" 37.5 ", "-122.25"))
    }

    @Test fun rejectsMalformedNonFiniteAndOutOfRangeValues() {
        for ((lat, lon) in listOf("", "NaN", "Infinity", "90.0001", "-90.01", "north").map { it to "0" } +
            listOf("181", "-180.001", "NaN", "east").map { "0" to it }) {
            assertNull("$lat, $lon", GeoPoint.parse(lat, lon))
        }
    }
}
