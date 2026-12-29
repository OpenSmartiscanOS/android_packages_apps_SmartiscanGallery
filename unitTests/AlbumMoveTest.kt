package org.smartiscan.gallery

import org.junit.Assert.*
import org.junit.Test

class AlbumMoveTest {
    private val image = Media("content://media/external_primary/images/media/1", "image/png", 0,
        "Pictures/A/", "a.png", 2, false, false, 0)

    @Test fun namesAreSingleVisibleComponents() {
        assertEquals("Pictures/旅行/", newAlbumPath("  旅行 "))
        for (bad in listOf("", "  ", ".hidden", "..", "A/B", "a.", "a:b", "旅行".repeat(43), "Screenshots")) {
            assertNull(bad, newAlbumPath(bad))
        }
    }
    @Test fun originalAndTrashedAreExcluded() {
        assertFalse(image.movableTo("pictures/a/"))
        assertFalse(image.movableTo("Pictures/../"))
        assertFalse(image.movableTo("Pictures/.private/"))
        assertFalse(image.copy(trashed = true).movableTo("Pictures/B/"))
        assertTrue(image.movableTo("DCIM/Camera/"))
    }
    @Test fun destinationsRespectVolumeAndMediaType() {
        val movie = image.copy(mime = "video/mp4", path = "Movies/B/")
        val shared = image.copy(path = "Pictures/X/")
        val library = Library(listOf(movie, shared, image, image.copy(path = "Pictures/Card/",
            uri = "content://media/card/images/media/2")), emptySet())
        assertEquals(listOf(shared.path), library.destinations(listOf(image, movie)))
        assertEquals(listOf(image.path, shared.path), library.destinations(listOf(movie)))
    }
    @Test fun rowHeightsAreMeasuredInPixels() {
        val rows = RowOffsets(listOf(120, 268, 268, 120, 268, 268))
        assertEquals(ScrollThumb(0, 328), rows.thumb(656, 0, 0, 50))
        assertEquals(ScrollThumb(60, 328), rows.thumb(656, 1, 0, 50))
        assertEquals(ScrollThumb(328, 328), rows.thumb(656, 3, 0, 50))
        assertNull(rows.thumb(656, 6, 0, 50))
    }
}
