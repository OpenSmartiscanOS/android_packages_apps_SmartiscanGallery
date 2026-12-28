package org.smartiscan.gallery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.widget.AbsListView
import android.widget.ListView
import org.smartiscan.ui.Design


/** A11 SlotScrollView-style transient position indicator. It intentionally has no date bubble. */
internal class ScrollListView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ListView(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99ffffff.toInt() }
    private val bounds = RectF()
    private val thumbWidth = Design.px(context, 26f)
    private val minThumbHeight = Design.px(context, 50f)
    private var dimStart = -1L
    private var visibleUntil = -1L

    init {
        isVerticalScrollBarEnabled = false
        setOnScrollListener(object : OnScrollListener {
            private var previousFirst = -1
            private var previousTop = Int.MIN_VALUE

            override fun onScroll(view: AbsListView, first: Int, count: Int, total: Int) {
                val top = getChildAt(0)?.top ?: 0
                if (previousFirst >= 0 && (first != previousFirst || top != previousTop)) {
                    val now = android.os.SystemClock.uptimeMillis()
                    dimStart = now + 800L
                    visibleUntil = now + 1800L
                    postInvalidateOnAnimation()
                    removeCallbacks(redraw)
                    postDelayed(redraw, 800L)
                }
                previousFirst = first
                previousTop = top
            }

            override fun onScrollStateChanged(view: AbsListView, scrollState: Int) = Unit
        })
    }

    private val redraw = object : Runnable {
        override fun run() {
            if (android.os.SystemClock.uptimeMillis() < visibleUntil) {
                postInvalidateOnAnimation()
                postDelayed(this, 16L)
            } else {
                postInvalidateOnAnimation()
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val range = computeVerticalScrollRange()
        val viewport = height - paddingTop - paddingBottom
        if (width <= 0 || viewport <= 0 || range <= viewport) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now >= visibleUntil) return
        val alpha = if (now <= dimStart) 1f else {
            val t = ((now - dimStart).toFloat() / 1800f).coerceIn(0f, 1f)
            (1f - t).coerceIn(0f, 1f).let { it * it * it * it }
        }
        val thumb = scrollThumb(viewport, range, computeVerticalScrollOffset(), minThumbHeight) ?: return
        val top = (paddingTop + thumb.top).toFloat()
        paint.alpha = (0x99 * alpha).toInt().coerceIn(0, 0x99)
        bounds.set(width - thumbWidth.toFloat(), top, width.toFloat(), top + thumb.height)
        canvas.drawRoundRect(bounds, thumbWidth / 2f, thumbWidth / 2f, paint)
        if (now > dimStart) postInvalidateOnAnimation()
    }
}
