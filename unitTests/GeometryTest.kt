package org.smartiscan.gallery

import org.junit.Assert.*
import org.junit.Test

class GeometryTest {
    @Test fun extremeDimensionsStayWithinBudget() {
        for (side in listOf(1, 2, 1080, 4096, 8192, Int.MAX_VALUE)) {
            for (other in listOf(1, 1000, Int.MAX_VALUE)) {
                for (cap in listOf(INLINE_PIXELS, OUTPUT_PIXELS, PREVIEW_PIXELS)) {
                    val size = bounded(side, other, cap)
                    assertTrue(size.width in 1..MAX_SIDE && size.height in 1..MAX_SIDE)
                    assertTrue(size.width.toLong() * size.height <= cap)
                }
            }
        }
    }
    @Test(expected = IllegalArgumentException::class) fun emptySourceIsInvalid() {
        bounded(0, 1000, PREVIEW_PIXELS)
    }
    @Test fun maximumAndScaleFlags() {
        assertEquals(Dimensions(320, 240), bounded(1280, 960, OUTPUT_PIXELS, maxY = 240))
        val input = Dimensions(300, 400)
        val output = Dimensions(500, 350)
        assertEquals(input, drawSize(input, output, false, true))
        assertEquals(output, drawSize(input, output, true, true))
        assertEquals(Dimensions(300, 350), drawSize(input, output, true, false))
    }
    @Test fun cropAspectFitsPortraitAndLandscape() {
        assertEquals(400f to 400f, fit(600f, 400f, 1f))
        assertEquals(300f to 600f, fit(300f, 700f, .5f))
        assertEquals(300f to 150f, fit(300f, 700f, 2f))
    }
}
