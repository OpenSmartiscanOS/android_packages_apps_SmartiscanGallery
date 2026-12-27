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

    @Test fun encodesHemisphereSeparatelyFromMagnitude() {
        val point = GeoPoint(-12.345, -122.25)
        assertEquals("S", point.latitudeRef)
        assertEquals("W", point.longitudeRef)
        assertEquals("12/1,20/1,42000000/1000000", GeoPoint.dms(point.latitude))
        assertEquals("122/1,15/1,0/1000000", GeoPoint.dms(point.longitude))
        assertEquals("N", GeoPoint(-0.0, 0.0).latitudeRef)
        assertEquals("E", GeoPoint(0.0, 180.0).longitudeRef)
    }

    @Test fun carriesRoundedSecondsAtMinuteAndDegreeBoundaries() {
        assertEquals("0/1,0/1,0/1000000", GeoPoint.dms(-0.0))
        assertEquals("0/1,1/1,0/1000000", GeoPoint.dms(1.0 / 60 - 1e-12))
        assertEquals("90/1,0/1,0/1000000", GeoPoint.dms(-89.999999999999))
        assertEquals("180/1,0/1,0/1000000", GeoPoint.dms(180.0))
    }
}
