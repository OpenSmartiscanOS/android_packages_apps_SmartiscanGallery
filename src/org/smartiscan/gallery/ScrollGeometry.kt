package org.smartiscan.gallery

import kotlin.math.max

internal data class ScrollThumb(val top: Int, val height: Int)

internal fun scrollThumb(viewport: Int, range: Int, offset: Int, minimumHeight: Int): ScrollThumb? {
    if (viewport <= 0 || range <= viewport) return null
    val height = max(minimumHeight, viewport * viewport / range).coerceAtMost(viewport)
    val travel = viewport - height
    val maxOffset = range - viewport
    val top = (travel.toLong() * offset.coerceIn(0, maxOffset) / maxOffset).toInt()
    return ScrollThumb(top, height)
}
