package org.smartiscan.gallery

import org.junit.Assert.*
import org.junit.Test

class PhotoGeometryTest {
    private val view = Dimensions(1080, 2160)
    private val wide = Dimensions(6000, 2400)

    @Test fun doubleTapFillsLandscapeHeightOrLongPhotoWidth() {
        assertEquals(ZoomRange(.18f, .9f, 2f), zoomRange(wide, view))
        assertEquals(ZoomRange(.36f, .45f, 2f), zoomRange(Dimensions(2400, 6000), view))
        assertEquals(.54f * 2.2f, zoomRange(Dimensions(2000, 3000), view).doubleTap, .0001f)
    }

    @Test fun smallPhotoAllowsNativeSizeAndWidePanoramasHaveAHigherLimit() {
        assertEquals(ZoomRange(1f, 2f, 5f), zoomRange(Dimensions(540, 720), view))
        assertEquals(ZoomRange(.18f, 3f, 7f), zoomRange(Dimensions(6000, 720), view))
    }

    @Test fun smallPhotoOpensFittedAndExactWidthStaysAtOneToOne() {
        val display = Dimensions(1080, 2280)
        for (width in listOf(600, 1080, 1200)) {
            val photo = Dimensions(width, 400)
            assertEquals(1080f / width, zoomRange(photo, display).initial(photo, display), .0001f)
        }
    }

    @Test fun mirroredExifIsAppliedBeforeRotation() {
        val rotations = listOf(0, 0, 180, 180, 270, 90, 90, 270)
        for (i in 1..8) {
            val direction = exifTransform(i)
            assertEquals(ExifTransform(rotations[i - 1], i in listOf(2, 4, 5, 7)), direction)
            assertEquals(if (i <= 4) wide else Dimensions(2400, 6000), direction.oriented(wide))
        }
        assertEquals(exifTransform(1), exifTransform(0))
    }

    @Test fun noWorkOutsideImageOrAtPreviewResolution() {
        assertTrue(visibleTiles(wide, .5f, .5f, 0f, 0f, 500f, 300f).isEmpty())
        assertTrue(visibleTiles(wide, 1f, .5f, -800f, 0f, -1f, 400f).isEmpty())
        assertTrue(visibleTiles(wide, 1f, .5f, 0f, 2400f, 6000f, 2410f).isEmpty())
    }

    @Test fun clipsLastColumnAndRowWithoutReadingPastEdges() {
        assertEquals(listOf(PhotoTile(5632, 2048, 6000, 2400, 1)),
            visibleTiles(wide, 1f, .4f, 5632f, 2048f, 6200f, 2800f))
        assertEquals(listOf(PhotoTile(0, 0, 512, 512, 1)),
            visibleTiles(wide, 1f, .4f, -465f, -1f, 512f, 512f))
    }

    @Test fun sampleLevelsAndCenterPriority() {
        val tiles = visibleTiles(wide, .45f, .25f, 0f, 0f, 3072f, 1024f)
        assertEquals(3, tiles.size)
        assertEquals(PhotoTile(1024, 0, 2048, 1024, 2), tiles.first())
        assertEquals(4, visibleTiles(wide, .25f, .125f, 0f, 0f, 1900f, 2000f).single().sample)
    }

    @Test fun largeViewportReducesDetailToBoundWorkingSet() {
        val tiles = visibleTiles(Dimensions(8192, 8192), 1f, .125f, 0f, 0f, 8192f, 8192f)
        assertEquals(16, tiles.size)
        assertTrue(tiles.all { it.sample == 4 })
    }
}
