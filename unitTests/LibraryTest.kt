package org.smartiscan.gallery

import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private fun photo(id: Int, path: String = "Pictures/Photos/", volume: String = "external_primary") =
        Media("content://media/$volume/images/media/$id", "image/png", 1000, path, "$id.png", 1, false, false, 0)

    @Test fun datesSurviveTrashAndRestoreUpdates() {
        assertEquals(1234L, mediaTime(1234, 2, 3))
        assertEquals(2000L, mediaTime(0, 2, 3))
        assertEquals(3000L, mediaTime(0, 0, 3))
        assertEquals(3000L, mediaTime(-1, Long.MAX_VALUE, 3))
        assertEquals(0L, mediaTime(0, 0, 0))
    }
    @Test fun sortingUsesNumericIdsAndLocalTime() {
        val data = Library(listOf(photo(9), photo(10), photo(5).copy(time = 2000)), emptySet())
        assertEquals(listOf("5.png", "10.png", "9.png"), data.files.map { it.name })
        assertEquals("1969-12-31", data.files.first().day(ZoneId.of("America/New_York")).toString())
    }
    @Test fun archiveOnlyAffectsOneVolumeAndKeepsFiles() {
        val a = photo(1)
        val b = photo(2, volume = "external_sd")
        val data = Library(listOf(a, b), setOf(a.bucket))
        assertEquals(listOf(a), data.collected.single().items)
        assertEquals(listOf(b), data.apps.single().items)
        assertEquals(listOf(a), data.byKey.getValue(ARCHIVE).items)
        assertEquals(2, data.files.size)
    }
    @Test fun cameraAndSmartAlbumsCannotBeCollected() {
        val a = photo(1, "DCIM/CAMERA/").copy(favorite = true)
        val data = Library(listOf(a), setOf(a.bucket, FAVORITES))
        assertTrue(data.collected.isEmpty())
        assertEquals(listOf("相机胶卷", "收藏"), data.systems.map { it.title })
        assertTrue(data.systems.all { it.system })
    }
    @Test fun trashNeverAppearsInFilesOrFavorites() {
        val deleted = photo(1).copy(trashed = true, favorite = true)
        val data = Library(listOf(deleted), emptySet())
        assertTrue(data.files.isEmpty() && data.systems.isEmpty() && data.apps.isEmpty())
        assertEquals(listOf(deleted), data.byKey.getValue(TRASH).items)
    }
    @Test fun explicitSelfiesExcludeVideosAndSubstrings() {
        assertTrue(photo(2, "Pictures/自拍/").matches(Filter.SELFIE))
        assertTrue(photo(1).copy(name = "IMG_FRONT_123.jpg").matches(Filter.SELFIE))
        assertFalse(photo(1).copy(name = "waterfront.jpg").matches(Filter.SELFIE))
        val video = photo(1, "Pictures/Selfie/").copy(mime = "video/mp4")
        assertTrue(video.matches(Filter.VIDEO))
        assertFalse(video.matches(Filter.SELFIE))
    }
    @Test fun requestAndExtraMimeTypesIntersect() {
        assertTrue(accepts("image/png", "image/*", listOf("image/png", "video/mp4")))
        assertFalse(accepts("image/jpeg", "image/*", listOf("image/png")))
        assertFalse(accepts("video/mp4", "image/*", listOf("*/*")))
        assertEquals(listOf("video"), mediaTypes("*/*", listOf("video/mp4", "audio/*")))
        assertEquals(listOf("image"), mediaTypes("image/png", emptyList()))
        assertTrue(mediaTypes("image/*", listOf("video/mp4")).isEmpty())
    }
    @Test fun shareLimitsAndMixedTypes() {
        assertEquals("image/*", shareType(List(100) { photo(it) }))
        assertNull(shareType(List(101) { photo(it) }))
        assertNull(shareType(emptyList()))
        assertNull(shareType(listOf(photo(1).copy(trashed = true))))
        val video = photo(2).copy(mime = "video/mp4")
        assertEquals("video/*", shareType(listOf(video)))
        assertEquals("*/*", shareType(listOf(video, photo(1))))
    }
    @Test fun placeNamesAreScopedToAccessibleNonTrashedRows() {
        val first = photo(1).copy(place = "Lake View", added = 7)
        val lib = Library(listOf(first, photo(2).copy(place = first.place),
            photo(3).copy(place = "Removed", trashed = true), photo(4)), emptySet())
        assertEquals(listOf("Lake View"), lib.places)
        assertEquals(2, lib.files.count { it.matches("lake", ZoneId.of("UTC")) })
        assertFalse(first.matches("Removed", ZoneId.of("UTC")))
    }

    @Test fun locationKeySurvivesEditsButNotRowReuseOrVolumeChange() {
        val first = photo(1).copy(added = 7)
        assertEquals(first.placeKey, first.copy(generation = 9, name = "rename.png").placeKey)
        assertNotEquals(first.placeKey, first.copy(added = 8).placeKey)
        assertNotEquals(first.placeKey, photo(1, volume = "external_sd").copy(added = 7).placeKey)
    }
}
