package org.smartiscan.gallery

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MediaDetailFormatTest {
    @Test fun formatsPixelCountAndHandlesMissingOrLargeDimensions() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("1200 x 800 = 960.0KP", detailPixels(1200, 800))
            assertEquals("1000 x 1000 = 1.0MP", detailPixels(1000, 1000))
            assertEquals("100000 x 100000 = 10000.0MP", detailPixels(100000, 100000))
            assertEquals("", detailPixels(0, 800))
        } finally {
            Locale.setDefault(old)
        }
    }

    @Test fun showsSharedStorageLabelWithoutInventingAnExternalPath() {
        assertEquals("/Phone Storage/Pictures/P44Self", detailPath("external_primary", "Pictures/P44Self/"))
        assertEquals("DCIM/Camera", detailPath("8000-1234", "DCIM/Camera/"))
        assertEquals("", detailPath(null, ""))
    }
}
