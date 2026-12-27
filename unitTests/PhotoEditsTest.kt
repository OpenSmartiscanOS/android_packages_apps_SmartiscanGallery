package org.smartiscan.gallery

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class PhotoEditsTest {
    private val input = Dimensions(1200, 800)
    @Test fun mirrorAndQuarterTurnsComposeInScreenCoordinates() {
        val level = Level(degrees = 19)
        assertEquals(input, level.size(input))
        assertEquals(Dimensions(800, 1200), level.rotate().size(input))
        assertEquals(level, level.rotate().rotate().rotate().rotate())
        assertEquals(level, level.mirror().mirror())
        assertEquals(level.mirror(), level.rotate().mirror().rotate())
        assertEquals(-19, level.mirror().degrees)
    }
    @Test fun straighteningCoversAllFourCorners() {
        for (d in -45..45) for (src in listOf(input, Dimensions(900, 1800), Dimensions(2000, 25))) {
            val zoom = Level(degrees = d).zoom(src)
            val angle = Math.toRadians(d.toDouble())
            for (x in listOf(-src.width, src.width)) for (y in listOf(-src.height, src.height)) {
                assertTrue(abs(x * cos(angle) + y * sin(angle)) / zoom <= src.width + .001)
                assertTrue(abs(y * cos(angle) - x * sin(angle)) / zoom <= src.height + .001)
            }
        }
    }
    @Test fun resetAndNeutralPreserveAlphaAndRgb() {
        for (key in Adjustment.entries) assertEquals(Tone(), Tone().with(key, 70).with(key, 0))
        val curve = ToneCurve(Tone())
        for (value in listOf(0, -1, 0x3f80ccab, 0xffabca34.toInt())) assertEquals(value, curve.pixel(value))
        for (key in Adjustment.entries) {
            val adjusted = ToneCurve(Tone().with(key, 60)).pixel(0x7f705031, 34f)
            assertNotEquals(0x7f705031, adjusted)
            assertEquals(127, adjusted ushr 24)
        }
    }
    @Test fun monoAndNegativeSaturationProduceGray() {
        for (tone in listOf(Tone(look = Look.MONO), Tone().with(Adjustment.SATURATION, -100))) {
            val value = ToneCurve(tone).pixel(0xffa71033.toInt())
            assertEquals(value and 255, value shr 8 and 255)
            assertEquals(value and 255, value shr 16 and 255)
        }
    }
    @Test fun historyRestoresSizeAndClearsAbandonedFuture() {
        val h = EditHistory(PhotoEdits(input))
        h.commit(h.current.add(Level()))
        h.commit(h.current.add(Cut(0, 0, input)))
        assertFalse(h.canUndo)
        h.commit(h.current.add(Level(1)))
        val crop = Dimensions(800, 1000)
        h.commit(h.current.add(Cut(0, 100, crop)))
        h.undo()
        assertEquals(Dimensions(800, 1200), h.current.size)
        h.redo()
        assertEquals(crop, h.current.size)
        h.undo()
        h.commit(h.current.copy(tone = Tone(look = Look.COOL)))
        assertFalse(h.canRedo)
        h.undo(); h.undo()
        assertEquals(h.original, h.current)
    }
    @Test(expected = IllegalArgumentException::class) fun outsideCropRejected() {
        PhotoEdits(input).add(Cut(1, 0, input))
    }
    @Test fun fractionalExtentRoundsOnceAndStaysInsideImage() {
        val portrait = Dimensions(800, 1200)
        assertEquals(Cut(0, 334, Dimensions(800, 533)), editorCut(portrait, 400, 600, 800f, 800f / 1.5f))
        assertEquals(Cut(799, 1199, Dimensions(1, 1)), editorCut(portrait, 800, 1200, .1f, .1f))
    }
    @Test fun boundedHistory() {
        val h = EditHistory(PhotoEdits(input))
        for (i in 1..100) h.commit(h.current.copy(tone = Tone().with(Adjustment.EXPOSURE, i)))
        repeat(100) { h.undo() }
        assertFalse(h.canUndo)
        assertEquals(36, h.current.tone[Adjustment.EXPOSURE])
    }
}
