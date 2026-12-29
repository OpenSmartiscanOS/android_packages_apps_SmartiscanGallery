package org.smartiscan.gallery

import kotlin.math.*

internal data class ZoomRange(val minimum: Float, val doubleTap: Float, val maximum: Float) {
    // Small images open fitted to the display but can still return to native resolution.
    fun initial(image: Dimensions, view: Dimensions) =
        if (image.width < view.width && image.height < view.height) doubleTap else minimum
}

// Absolute screen pixels per source pixel, in the current display orientation.
internal fun zoomRange(image: Dimensions, view: Dimensions): ZoomRange {
    val across = view.width.toFloat() / image.width
    val down = view.height.toFloat() / image.height
    val fit = min(across, down)
    val target = when {
        across > 1 && down > 1 -> fit
        image.height.toFloat() / image.width > max(view.width, view.height).toFloat() / min(view.width, view.height)
            && down < 1 -> across
        view.height >= view.width && image.width > image.height -> down
        view.height < view.width && down > across -> down
        else -> fit * 2.2f
    }
    val maximum = if (across >= 1 || down >= 1) target * 2 + 1 else 2f
    return ZoomRange(min(1f, fit), min(target, maximum), maximum)
}

internal data class ExifTransform(val degrees: Int, val mirrorX: Boolean) {
    fun oriented(size: Dimensions) = if (degrees % 180 == 0) size else Dimensions(size.height, size.width)
}

// Mirror in encoded coordinates, before rotating clockwise.
internal fun exifTransform(orientation: Int) = ExifTransform(when (orientation) {
    3, 4 -> 180
    5, 8 -> 270
    6, 7 -> 90
    else -> 0
}, orientation in setOf(2, 4, 5, 7))

internal data class PhotoTile(val x: Int, val y: Int, val right: Int, val bottom: Int, val sample: Int)
private const val TILE_SIDE = 512
private const val VISIBLE_LIMIT = 24

// Coordinates are in the original, unrotated file. Never enumerate an entire zoomed image.
internal fun visibleTiles(size: Dimensions, scale: Float, previewScale: Float,
                          left: Float, top: Float, right: Float, bottom: Float): List<PhotoTile> {
    if (!scale.isFinite() || scale <= previewScale || scale <= 0f) return emptyList()
    val x0 = floor(left).toInt().coerceAtLeast(0)
    val y0 = floor(top).toInt().coerceAtLeast(0)
    val x1 = ceil(right).toInt().coerceAtMost(size.width)
    val y1 = ceil(bottom).toInt().coerceAtMost(size.height)
    if (x1 <= x0 || y1 <= y0) return emptyList()
    var sample = 1
    while (sample < 65536 && sample * 2 * scale <= 1f) sample *= 2
    while (sample <= 65536 && sample * previewScale < 1f) {
        val side = TILE_SIDE * sample
        val columns = (x1 - 1) / side - x0 / side + 1
        val rows = (y1 - 1) / side - y0 / side + 1
        if (columns.toLong() * rows <= VISIBLE_LIMIT) {
            val cx = (x0 + x1) / 2.0
            val cy = (y0 + y1) / 2.0
            return buildList {
                for (y in y0 / side * side until y1 step side) {
                    for (x in x0 / side * side until x1 step side) {
                        add(PhotoTile(x, y, min(size.width, x + side), min(size.height, y + side), sample))
                    }
                }
            }.sortedBy { hypot((it.x + it.right) / 2 - cx, (it.y + it.bottom) / 2 - cy) }
        }
        sample *= 2
    }
    return emptyList()
}
