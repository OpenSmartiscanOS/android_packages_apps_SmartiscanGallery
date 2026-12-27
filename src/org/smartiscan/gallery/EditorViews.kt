package org.smartiscan.gallery

import android.graphics.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import kotlin.math.*

internal val gold = 0xffffc400.toInt()

internal class EditRuler(private val a: GalleryActivity, private val min: Int, private val max: Int,
                         private var value: Int, private val change: (Int, Boolean) -> Unit) : View(a) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spacing = a.p(18).coerceAtLeast(1)
    private val step = if (min == -100) 2 else 1
    private var initial = value
    private var start = 0f
    init { isFocusable = true; isClickable = true }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
            min.toFloat(), max.toFloat(), value.toFloat())
        if (value < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (value > min) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }
    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> update(value + step, true)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> update(value - step, true)
            else -> return super.performAccessibilityAction(action, args)
        }
        return true
    }
    private fun update(to: Int, final: Boolean) {
        val next = to.coerceIn(min, max)
        if (next != value || final) {
            value = next
            change(value, final)
            invalidate()
        }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { start = e.x; initial = value }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> update(initial + ((start - e.x) / spacing * step).roundToInt(),
                e.actionMasked == MotionEvent.ACTION_UP)
            MotionEvent.ACTION_CANCEL -> update(initial, true)
        }
        return true
    }
    override fun onDraw(c: Canvas) {
        val center = width / 2f
        val y = height - a.p(if (max == 45) 32 else 17).toFloat()
        pen.textAlign = Paint.Align.CENTER
        pen.textSize = a.p(31).toFloat()
        pen.isFakeBoldText = true
        pen.color = Color.WHITE
        c.drawText(value.toString(), center, y - a.p(54), pen)
        pen.strokeWidth = a.p(2).toFloat()
        for (i in min..max step step) {
            val x = center + (i - value) * spacing.toFloat() / step
            val opacity = 1f - abs(x - center) / min(center, a.p(405).toFloat())
            if (opacity <= 0f) continue
            pen.alpha = (opacity * 255).toInt()
            c.drawLine(x, y, x, y - a.p(if (i % (step * 5) == 0) 20 else 13), pen)
        }
        pen.color = gold
        pen.strokeWidth = a.p(5).toFloat()
        c.drawLine(center, y, center, y - a.p(40), pen)
    }
}

internal class EditSurface(private val a: GalleryActivity, private val apply: (Mark) -> Unit) : View(a) {
    var image: Bitmap? = null
        set(value) { field = value; invalidate() }
    var straighten: Level? = null
        set(value) { field = value; invalidate() }
    var tool: Ink? = null
    var color = Color.RED
    var weight = 10
    var sourceWidth = 1
    private val box = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var draft: Mark? = null
    private val points = ArrayList<Pair<Float, Float>>()

    override fun onDraw(c: Canvas) {
        val bitmap = image ?: return
        val size = Dimensions(bitmap.width, bitmap.height)
        val level = straighten
        val dst = level?.size(size) ?: size
        val margin = if (level != null || tool != null) a.p(60) else 0
        val (w, h) = fit(max(1, width - margin).toFloat(), max(1, height - margin).toFloat(), dst.width.toFloat() / dst.height)
        box.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        if (level != null) {
            drawLevel(c, bitmap, box, level)
            drawGrid(c, box, paint, a, true)
            return
        }
        paint.color = Color.WHITE
        c.drawBitmap(bitmap, null, box, paint)
        draft?.let { mark ->
            c.save()
            c.clipRect(box)
            c.translate(box.left, box.top)
            c.scale(w / bitmap.width, h / bitmap.height)
            // Live mosaic shows the brush footprint. Pixelation is applied on the worker.
            val live = if (mark.tool == Ink.MOSAIC) mark.copy(tool = Ink.PEN, color = 0x80ffffff.toInt()) else mark
            drawMark(c, bitmap, live, bitmap.width.toFloat() / sourceWidth)
            c.restore()
        }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val shape = tool ?: return false
        if (box.isEmpty || image == null) return false
        val position = ((e.x - box.left) / box.width()).coerceIn(0f, 1f) to
            ((e.y - box.top) / box.height()).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!box.contains(e.x, e.y)) return false
                points.clear()
                points.add(position)
                val thickness = if (shape == Ink.MOSAIC) 80 else weight
                draft = Mark(shape, points, color, a.p(thickness) * sourceWidth.toFloat() / box.width())
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (shape != Ink.PEN && shape != Ink.MOSAIC && points.size > 1) points.removeAt(1)
                if (points.size < 2048 && points.lastOrNull() != position) points.add(position)
                if (e.actionMasked == MotionEvent.ACTION_UP) {
                    draft?.let { apply(it.copy(points = points.toList())) }
                    draft = null
                }
            }
            MotionEvent.ACTION_CANCEL -> draft = null
        }
        invalidate()
        return true
    }
}
