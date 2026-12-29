package org.smartiscan.gallery

import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** The fine bar keeps its own scale until the user releases a handle. */
internal class TrimBar(private val a: GalleryActivity, private val fine: Boolean,
                      private val move: (ClipRange, Long, Boolean) -> Unit) : View(a) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val inset = a.p(55).toFloat()
    private val top = if (fine) a.p(65).toFloat() else 0f
    lateinit var range: ClipRange
    lateinit var clip: ClipRange
    var frames = emptyList<Bitmap?>()
    var position = 0L
    private enum class Drag { START, END, SCRUB }
    private var drag = Drag.SCRUB
    private var offset = 0f
    private var original: ClipRange? = null
    private fun x(time: Long) = inset + range.fraction(time) * (width - 2 * inset)

    init { contentDescription = if (fine) "精细剪辑" else "粗略剪辑" }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Keep the two edge handles draggable under gesture navigation.
        val edge = inset.toInt()
        systemGestureExclusionRects = listOf(Rect(0, top.toInt(), edge, h), Rect(w - edge, top.toInt(), w, h))
    }

    override fun onDraw(canvas: Canvas) {
        if (!::range.isInitialized) return
        canvas.drawColor(0xff171717.toInt())
        val bottom = height.toFloat()
        val step = (width - 2 * inset) / frames.size.coerceAtLeast(1)
        frames.forEachIndexed { index, image ->
            if (image == null) return@forEachIndexed
            val left = inset + index * step
            val scale = maxOf(step / image.width, (bottom - top) / image.height)
            val halfW = image.width * scale / 2
            val halfH = image.height * scale / 2
            val cx = left + step / 2
            val cy = (top + bottom) / 2
            canvas.save()
            canvas.clipRect(left, top, left + step, bottom)
            canvas.drawBitmap(image, null, RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH), paint)
            canvas.restore()
        }
        val l = x(clip.start)
        val r = x(clip.end)
        paint.color = 0xb0000000.toInt()
        canvas.drawRect(0f, top, l, bottom, paint)
        canvas.drawRect(r, top, width.toFloat(), bottom, paint)
        paint.color = 0xffffc24a.toInt()
        val stroke = a.p(5).toFloat()
        canvas.drawRect(l, top, r, top + stroke, paint)
        canvas.drawRect(l, bottom - stroke, r, bottom, paint)
        canvas.drawRect(l - inset, top, l, bottom, paint)
        canvas.drawRect(r, top, r + inset, bottom, paint)
        paint.strokeWidth = stroke
        paint.color = Color.DKGRAY
        for (edge in listOf(l - inset / 2, r + inset / 2)) {
            canvas.drawLine(edge, top + inset, edge, bottom - inset, paint)
        }
        paint.color = Color.WHITE
        val cursor = x(position)
        canvas.drawLine(cursor, top, cursor, bottom, paint)
        if (fine) {
            paint.textSize = a.p(30).toFloat()
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(clipTime(clip.start), inset, top * 0.70f, paint)
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(clipTime(clip.end), width - inset, top * 0.70f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || !::range.isInitialized) return false
        val px = event.x
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            original = clip
            val left = abs(px - (x(clip.start) - inset / 2))
            val right = abs(px - (x(clip.end) + inset / 2))
            drag = when {
                left <= inset && left <= right -> Drag.START
                right <= inset -> Drag.END
                else -> Drag.SCRUB
            }
            offset = when (drag) {
                Drag.START -> px - x(clip.start)
                Drag.END -> px - x(clip.end)
                Drag.SCRUB -> 0f
            }
            parent.requestDisallowInterceptTouchEvent(true)
        }
        val before = original ?: return false
        val finish = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        val time = range.timeAt((px - offset - inset) / (width - 2 * inset))
        val next = when {
            event.actionMasked == MotionEvent.ACTION_CANCEL -> before
            drag == Drag.START -> before.dragStart(time, range)
            drag == Drag.END -> before.dragEnd(time, range)
            else -> before
        }
        val target = when (drag) {
            Drag.START -> next.start
            Drag.END -> next.end
            Drag.SCRUB -> time.coerceIn(next.start, next.end)
        }
        if (finish) original = null
        move(next, target, finish)
        return true
    }
}

internal fun clipTime(us: Long): String = java.lang.String.format(java.util.Locale.ROOT,
    "%02d:%02d.%03d", us / 60_000_000, us / 1_000_000 % 60, us / 1000 % 1000)
