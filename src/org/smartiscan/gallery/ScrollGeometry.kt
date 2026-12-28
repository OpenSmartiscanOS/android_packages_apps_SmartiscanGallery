package org.smartiscan.gallery

import kotlin.math.max

internal data class ScrollThumb(val top: Int, val height: Int)

internal fun scrollThumb(viewport: Int, range: Int, offset: Int, minimumHeight: Int,
                         extent: Int = viewport): ScrollThumb? {
    // ListView reports range, offset and extent in hundredths of rows. Only the track is in pixels.
    if (viewport <= 0 || extent <= 0 || range <= extent) return null
    val height = max(minimumHeight, (viewport.toLong() * extent / range).toInt()).coerceAtMost(viewport)
    val travel = viewport - height
    val maxOffset = range - extent
    val top = (travel.toLong() * offset.coerceIn(0, maxOffset) / maxOffset).toInt()
    return ScrollThumb(top, height)
}
