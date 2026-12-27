package org.smartiscan.gallery

import kotlin.math.abs

/** Half-open source interval in microseconds, shared by the two trim bars. */
internal data class ClipRange(val start: Long, val end: Long) {
    init { require(start >= 0 && start < end) }
    val length get() = end - start

    fun dragStart(time: Long, limit: ClipRange) = copy(start = time.coerceIn(limit.start, end - MIN_CLIP))
    fun dragEnd(time: Long, limit: ClipRange) = copy(end = time.coerceIn(start + MIN_CLIP, limit.end))

    fun snap(previous: Long, next: Long): ClipRange {
        val sync = listOf(previous, next).filter { it in 0..end - MIN_CLIP }
            .minByOrNull { abs(it - start) } ?: error("No usable sync frame")
        return copy(start = sync)
    }

    fun timeAt(fraction: Float) = start + (length * fraction.coerceIn(0f, 1f).toDouble()).toLong()
    fun fraction(time: Long) = (time.coerceIn(start, end) - start).toFloat() / length

    companion object { const val MIN_CLIP = 1_000_000L }
}
