package org.smartiscan.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingImageListTest {
    @Test fun preservesOrderAndSelectedIndex() {
        val input = listOf("red", "green", "blue")
        val result = incomingImageList("green", input.size, input::get) { it.uppercase() }
        assertEquals(IncomingImageList(listOf("RED", "GREEN", "BLUE"), 1), result)
    }

    @Test fun rejectsAbsentSelectedBeforeAccessingMedia() {
        val input = listOf("red", "blue")
        assertNull(incomingImageList("green", input.size, input::get) { error("unexpected verification") })
    }

    @Test fun rejectsDuplicatesBeforeAccessingMedia() {
        val input = listOf("red", "green", "red")
        assertNull(incomingImageList("green", input.size, input::get) { error("unexpected verification") })
    }

    @Test fun rejectsAnItemWithoutAUri() {
        val input = listOf("red", "green", null)
        assertNull(incomingImageList("green", input.size, input::get) { it })
    }

    @Test fun rejectsEntireListWhenAnyItemFailsVerification() {
        val input = listOf("red", "green", "blue")
        assertNull(incomingImageList("green", input.size, input::get) { it.takeUnless { uri -> uri == "blue" } })
    }

    @Test fun checksBoundsBeforeReadingPayload() {
        for (size in listOf(0, 1, MAX_INCOMING_IMAGES + 1)) {
            assertNull(incomingImageList("green", size, { error("unexpected payload access") }) { it })
        }
        val input = List(MAX_INCOMING_IMAGES) { it }
        assertEquals(IncomingImageList(input, 127), incomingImageList(127, input.size, input::get) { it })
    }
}
