package org.smartiscan.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class PageDragTest {
    @Test fun slowDragNeedsEnoughTravel() {
        assertEquals(0, pageStep(288f, 0f, 0f, 1f))
        assertEquals(-1, pageStep(290f, 5f, 0f, 1f))
        assertEquals(1, pageStep(-500f, 100f, 0f, 1f))
        assertEquals(0, pageStep(-300f, 100f, 0f, 1.11f))
    }
    @Test fun flingAndVerticalGestures() {
        assertEquals(0, pageStep(-40f, 20f, -2000f, 1f))
        assertEquals(1, pageStep(-40f, 20f, -2001f, 1f))
        assertEquals(0, pageStep(-300f, 500f, -2200f, 1f))
    }
}
