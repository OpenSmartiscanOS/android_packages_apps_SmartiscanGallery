package org.smartiscan.gallery

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.AccelerateInterpolator
import android.util.AttributeSet
import android.widget.AbsListView
import android.widget.ListView
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design


/** A11 SlotScrollView-style transient position indicator. It intentionally has no date bubble. */
internal class ScrollListView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ListView(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99ffffff.toInt() }
    private val bounds = RectF()
    private val thumbWidth = Design.px(context, 26f)
    private val minThumbHeight = Design.px(context, 50f)
    private val fade = AccelerateInterpolator(4f)
    private var texture: ScrollTexture? = null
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

    private var rows = RowOffsets(emptyList())
    fun setRowHeights(heights: List<Int>) { rows = RowOffsets(heights) }

    private val redraw = Runnable { postInvalidateOnAnimation() }

    fun applyTheme(themes: ThemeManager) {
        val top = themes.getDrawable("app.gallery.scrollbar.top")?.mutate()
        val middle = themes.getDrawable("app.gallery.scrollbar.middle")?.mutate()
        val bottom = themes.getDrawable("app.gallery.scrollbar.bottom")?.mutate()
        texture = if (top != null && middle != null && bottom != null) {
            ScrollTexture(top, middle, bottom)
        } else null
        invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(redraw)
        visibleUntil = -1L
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val now = android.os.SystemClock.uptimeMillis()
        if (now >= visibleUntil || width <= 0) return
        val first = getChildAt(0) ?: return
        val thumb = rows.thumb(height - paddingTop - paddingBottom, firstVisiblePosition,
            first.top - paddingTop, minThumbHeight) ?: return
        val alpha = fade.getInterpolation((1f - (now - dimStart) / 1800f).coerceIn(0f, 1f))
        val top = paddingTop + thumb.top
        if (texture?.draw(canvas, width, top, thumb.height, alpha) != true) {
            paint.alpha = (0x99 * alpha).toInt()
            bounds.set((width - thumbWidth).toFloat(), top.toFloat(), width.toFloat(), (top + thumb.height).toFloat())
            canvas.drawRoundRect(bounds, thumbWidth / 2f, thumbWidth / 2f, paint)
        }
        if (now >= dimStart) postInvalidateOnAnimation()
    }

    private class ScrollTexture(val start: Drawable, val center: Drawable, val end: Drawable) {
        fun draw(canvas: Canvas, right: Int, top: Int, height: Int, opacity: Float): Boolean {
            val width = center.intrinsicWidth
            val first = start.intrinsicHeight
            val last = end.intrinsicHeight
            if (width !in 1..right || first <= 0 || last <= 0 || first + last >= height) return false
            val left = right - width
            val bottom = top + height
            val alpha = (255 * opacity).toInt()
            fun drawPart(part: Drawable, y: Int, limit: Int) {
                part.setBounds(left, y, right, limit)
                part.alpha = alpha
                part.draw(canvas)
            }
            drawPart(start, top, top + first)
            drawPart(center, top + first, bottom - last)
            drawPart(end, bottom - last, bottom)
            return true
        }
    }
}
