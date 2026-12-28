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

    @Test fun listUnitsAreIndependentOfTrackPixels() {
        // Ten rows, four visible, scrolled half way on a 1800 px track.
        assertEquals(ScrollThumb(540, 720), scrollThumb(1800, 1000, 300, 50, 400))
        assertEquals(ScrollThumb(1080, 720), scrollThumb(1800, 1000, 600, 50, 400))
        assertNull(scrollThumb(1800, 1000, 0, 50, 1000))
        assertNull(scrollThumb(1800, 1000, 0, 50, 0))
    }
}
