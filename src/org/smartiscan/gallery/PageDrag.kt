package org.smartiscan.gallery

import kotlin.math.abs

/** PhotoView compares drag distance at minimum zoom and horizontal release velocity separately. */
internal fun pageStep(x: Float, y: Float, velocity: Float, scale: Float): Int {
    if (abs(x) <= abs(y)) return 0
    val direction = when {
        abs(velocity) > 2000f * scale -> velocity
        abs(x) > 288f * scale -> x
        else -> return 0
    }
    return if (direction < 0) 1 else -1
}
