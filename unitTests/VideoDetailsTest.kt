package org.smartiscan.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoDetailsTest {
    @Test fun codecNamesIncludeMissingSoundAndUnknownFormats() {
        assertEquals("H.264", codecName("video/avc"))
        assertEquals("H.265", codecName("video/hevc"))
        assertEquals("VP9", codecName("video/x-vnd.on2.vp9"))
        assertEquals("AAC", codecName("audio/mp4a-latm"))
        assertEquals("-", codecName(null))
        assertEquals("test", codecName("video/test"))
    }
    @Test fun slowMotionAndMissingRates() {
        assertEquals("-", videoFrameRate(0, ""))
        assertEquals("29 fps", videoFrameRate(29, "a.mp4"))
        assertEquals("30 fps", videoFrameRate(29, "Slo-Mo_a.mp4"))
        assertEquals("120 fps", videoFrameRate(90, ""))
        assertEquals("120 fps", videoFrameRate(179, ""))
        assertEquals("240 fps", videoFrameRate(180, ""))
    }
}
