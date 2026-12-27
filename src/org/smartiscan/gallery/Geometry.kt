package org.smartiscan.gallery

import kotlin.math.*

internal const val OUTPUT_PIXELS = 5_000_000
internal const val INLINE_PIXELS = 180_000 // ARGB_8888, leave room for extras in the Binder transaction.
internal const val PREVIEW_PIXELS = 8_000_000
internal const val MAX_SIDE = 4096
internal data class Dimensions(val width: Int, val height: Int)

internal fun bounded(width: Int, height: Int, pixels: Int, maxX: Int = MAX_SIDE, maxY: Int = MAX_SIDE): Dimensions {
    require(width > 0 && height > 0 && pixels > 0)
    val ratio = minOf(1.0, maxX.coerceIn(1, MAX_SIDE).toDouble() / width,
        maxY.coerceIn(1, MAX_SIDE).toDouble() / height, sqrt(pixels.toDouble() / width / height))
    val w = (width * ratio).toInt().coerceIn(1, pixels)
    return Dimensions(w, (height * ratio).toInt().coerceIn(1, pixels / w))
}

internal fun fit(width: Float, height: Float, aspect: Float): Pair<Float, Float> {
    require(aspect > 0f && aspect.isFinite())
    return min(width, height * aspect) to min(height, width / aspect)
}

internal fun drawSize(source: Dimensions, output: Dimensions, scale: Boolean, upscale: Boolean) = when {
    !scale -> source
    upscale -> output
    else -> Dimensions(min(source.width, output.width), min(source.height, output.height))
}
