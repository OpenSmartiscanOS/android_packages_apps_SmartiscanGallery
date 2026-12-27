package org.smartiscan.gallery

import kotlin.math.*

internal enum class Adjustment(val title: String, val minimum: Int = -100) {
    EXPOSURE("曝光"), HIGHLIGHTS("高光"), SHADOWS("阴影", 0), CONTRAST("对比度"),
    SATURATION("饱和度"), WARMTH("色温"), TINT("色调"), SHARPNESS("清晰度", 0)
}

internal enum class Look(val title: String) { ORIGINAL("原图"), MONO("黑白"), SEPIA("怀旧"), VIVID("鲜艳"), COOL("冷色"), WARM("暖色") }
internal enum class Ink(val title: String) {
    PEN("画笔"), TEXT("文字"), LINE("线条"), ARROW("箭头"), MOSAIC("中马赛克"),
    BOX("矩形"), OVAL("圆形"), TAG("标签")
}
internal data class Tone(val levels: Map<Adjustment, Int> = emptyMap(), val look: Look = Look.ORIGINAL) {
    operator fun get(key: Adjustment) = levels[key] ?: 0
    fun with(key: Adjustment, value: Int): Tone {
        require(value in key.minimum..100)
        return copy(levels = if (value == 0) levels - key else levels + (key to value))
    }
}

/** Per-render lookup table, evaluated in sRGB. Alpha never participates in tone mapping. */
internal class ToneCurve(tone: Tone) {
    private val exposure = 2.0.pow(tone[Adjustment.EXPOSURE] / 100.0)
    private val contrast = 1 + tone[Adjustment.CONTRAST] / 100.0
    private val saturation = (1 + tone[Adjustment.SATURATION] / 100f) * when (tone.look) {
        Look.MONO, Look.SEPIA -> 0f
        Look.VIVID -> 1.4f
        else -> 1f
    }
    private val warmth = tone[Adjustment.WARMTH] * .48f + when (tone.look) {
        Look.WARM -> 24f
        Look.COOL -> -24f
        Look.SEPIA -> 22f
        else -> 0f
    }
    private val tint = tone[Adjustment.TINT] * .36f
    private val green = if (tone.look == Look.SEPIA) 5f else 0f
    private val table = FloatArray(256) { i ->
        val x = i / 255.0
        val shadow = tone[Adjustment.SHADOWS] * (1 - x) * (1 - x)
        val highlight = tone[Adjustment.HIGHLIGHTS] * x * x
        (((i * exposure + shadow + highlight - 127.5) * contrast) + 127.5).toFloat()
    }
    val sharpness = tone[Adjustment.SHARPNESS] / 100f
    fun pixel(argb: Int, detail: Float = 0f): Int {
        val r = table[argb ushr 16 and 255]
        val g = table[argb ushr 8 and 255]
        val b = table[argb and 255]
        val base = (.2126f * r + .7152f * g + .0722f * b) * (1 - saturation) + detail * sharpness
        val red = (base + r * saturation + warmth + tint / 2).roundToInt().coerceIn(0, 255)
        val mid = (base + g * saturation + green - tint).roundToInt().coerceIn(0, 255)
        val blue = (base + b * saturation - warmth + tint / 2).roundToInt().coerceIn(0, 255)
        return (argb and -0x1000000) or (red shl 16) or (mid shl 8) or blue
    }
}

internal sealed interface EditLayer
internal data class Mark(val tool: Ink, val points: List<Pair<Float, Float>>, val color: Int,
                         val stroke: Float, val text: String = "") : EditLayer
internal data class Cut(val left: Int, val top: Int, val size: Dimensions) : EditLayer
// Round the extent once. Rounding opposite edges independently can add a pixel.
internal fun editorCut(size: Dimensions, cx: Int, cy: Int, width: Float, height: Float): Cut {
    val w = width.roundToInt().coerceIn(1, size.width)
    val h = height.roundToInt().coerceIn(1, size.height)
    return Cut((cx - w / 2).coerceIn(0, size.width - w), (cy - h / 2).coerceIn(0, size.height - h), Dimensions(w, h))
}

internal data class Level(val turns: Int = 0, val flip: Boolean = false, val degrees: Int = 0) : EditLayer {
    init { require(turns in 0..3 && degrees in -45..45) }
    fun rotate() = copy(turns = (turns + 1) % 4)
    fun mirror() = copy(turns = (4 - turns) % 4, flip = !flip, degrees = -degrees)
    fun size(input: Dimensions) = if (turns % 2 == 0) input else Dimensions(input.height, input.width)
    // The inverse-rotated viewport must fit inside the photograph on both axes.
    fun zoom(input: Dimensions): Float {
        val angle = Math.toRadians(abs(degrees).toDouble())
        val aspect = input.width.toDouble() / input.height
        return (cos(angle) + max(aspect, 1 / aspect) * sin(angle)).toFloat()
    }
}

internal data class PhotoEdits(val size: Dimensions, val layers: List<EditLayer> = emptyList(), val tone: Tone = Tone()) {
    fun add(layer: EditLayer): PhotoEdits {
        val next = when (layer) {
            is Cut -> {
                require(layer.left >= 0 && layer.top >= 0 && layer.size.width in 1..size.width - layer.left &&
                    layer.size.height in 1..size.height - layer.top)
                if (layer.size == size) return this
                layer.size
            }
            is Level -> if (layer == Level()) return this else layer.size(size)
            is Mark -> size
        }
        return copy(size = next, layers = layers + layer)
    }
}

/** Store only instructions, never bitmap snapshots. A single drag produces one undo step. */
internal class EditHistory(val original: PhotoEdits) {
    private val before = ArrayDeque<PhotoEdits>()
    private val after = ArrayDeque<PhotoEdits>()
    var current = original
        private set
    val canUndo get() = before.isNotEmpty()
    val canRedo get() = after.isNotEmpty()
    fun commit(next: PhotoEdits) {
        if (next == current) return
        if (before.size == 64) before.removeFirst()
        before.addLast(current)
        after.clear()
        current = next
    }
    fun undo() {
        if (!canUndo) return
        after.addLast(current)
        current = before.removeLast()
    }
    fun redo() {
        if (!canRedo) return
        before.addLast(current)
        current = after.removeLast()
    }
}
