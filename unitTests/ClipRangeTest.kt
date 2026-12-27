package org.smartiscan.gallery

import org.junit.Assert.*
import org.junit.Test

class ClipRangeTest {
    private val full = ClipRange(0, 8_000_000)
    private val trim = ClipRange(2_000_000, 6_000_000)

    @Test fun fineBarZoomsIntoCurrentSelection() {
        assertEquals(2_000_000L, full.timeAt(.25f))
        assertEquals(3_000_000L, trim.timeAt(.25f))
        assertEquals(.75f, trim.fraction(5_000_000), .00001f)
        assertEquals(trim, trim.dragStart(0, trim).dragEnd(Long.MAX_VALUE, trim))
        assertEquals(full, trim.dragStart(0, full).dragEnd(Long.MAX_VALUE, full))
    }
    @Test fun enforcesOneSecondAndClampsOutsideTouches() {
        assertEquals(1_000_000L, trim.dragStart(7_000_000, full).length)
        assertEquals(1_000_000L, trim.dragEnd(-100, full).length)
        assertEquals(0L, full.timeAt(-1f))
        assertEquals(full.end, full.timeAt(2f))
    }
    @Test fun closestKeyFrameMustLeaveOneSecond() {
        assertEquals(2_100_000L, trim.snap(1_000_000, 2_100_000).start)
        assertEquals(1_000_000L, trim.snap(1_000_000, -1).start)
        assertEquals(4_000_000L, trim.copy(start = 5_000_000).snap(4_000_000, 5_100_000).start)
        assertEquals(1_000_000L, trim.snap(1_000_000, 3_000_000).start)
    }
    @Test(expected = IllegalStateException::class) fun refusesMissingKeyframes() { trim.snap(-1, -1) }
    @Test(expected = IllegalArgumentException::class) fun refusesReversedIntervals() { ClipRange(6, 2) }
}
