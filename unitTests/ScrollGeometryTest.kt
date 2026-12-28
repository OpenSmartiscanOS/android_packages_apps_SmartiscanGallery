package org.smartiscan.gallery

import org.junit.Assert.*
import org.junit.Test

class ScrollGeometryTest {
    @Test fun doesNotShowForShortContent() {
        assertNull(scrollThumb(1000, 1000, 0, 50))
        assertNull(scrollThumb(1000, 800, 0, 50))
    }

    @Test fun thumbFollowsViewportRatioAndMinimum() {
        assertEquals(ScrollThumb(0, 50), scrollThumb(1000, 20000, 0, 50))
        assertEquals(ScrollThumb(0, 200), scrollThumb(1000, 5000, 0, 50))
    }

    @Test fun positionIsBoundedAtBothEnds() {
        assertEquals(ScrollThumb(0, 200), scrollThumb(1000, 5000, -99, 50))
        assertEquals(ScrollThumb(800, 200), scrollThumb(1000, 5000, 99999, 50))
    }
}
