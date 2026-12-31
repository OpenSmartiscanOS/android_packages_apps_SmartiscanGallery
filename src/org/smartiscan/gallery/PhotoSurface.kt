package org.smartiscan.gallery

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.drawable.Animatable
import android.net.Uri
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import java.util.concurrent.Executor
import kotlin.math.*

internal class PhotoSurface(a: GalleryActivity, private val uri: Uri, private val worker: Executor,
                            private val mayRead: (() -> Boolean)? = null) : ImageView(a) {
    private var picture: PreviewImage? = null
    private var tiles: PhotoTiles? = null
    private var motion: ValueAnimator? = null
    private var active = false
    private val imageToView = Matrix()
    private var angle = 0
    private var range = ZoomRange(1f, 1f, 1f)
    private var scale = 1f
    private var dx = 0f
    private var dy = 0f
    val displayHeight get() = if (picture == null) height.toFloat() else oriented.height * scale
    private var initial = 1f
    val zoomed get() = scale > initial
    private val size: Dimensions get() = checkNotNull(picture).original
    private val oriented get() = if (angle % 180 == 0) size else Dimensions(size.height, size.width)

    init { scaleType = ScaleType.MATRIX }

    fun show(photo: PreviewImage) {
        picture = photo
        setImageDrawable(photo.drawable)
        reset(angle)
    }

    fun resume() {
        if (picture == null) return
        active = true
        (drawable as? Animatable)?.start()
        invalidate()
    }

    fun pause() {
        active = false
        interrupt()
        (drawable as? Animatable)?.stop()
        tiles?.close()
        tiles = null
        invalidate()
    }

    fun clear() {
        pause()
        picture = null
        setImageDrawable(null)
    }

    override fun onDetachedFromWindow() {
        pause()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        reset(angle)
    }

    fun reset(rotation: Int) {
        interrupt()
        angle = rotation
        if (picture == null || width == 0 || height == 0) return
        range = zoomRange(oriented, Dimensions(width, height))
        initial = range.initial(oriented, Dimensions(width, height))
        position(initial, 0f, 0f)
    }

    private fun position(next: Float, x: Float, y: Float) {
        scale = next.coerceIn(range.minimum, range.maximum)
        val bounds = oriented
        val maxX = max(0f, (bounds.width * scale - width) / 2)
        val maxY = max(0f, (bounds.height * scale - height) / 2)
        dx = x.coerceIn(-maxX, maxX)
        dy = y.coerceIn(-maxY, maxY)
        imageToView.setTranslate(-size.width / 2f, -size.height / 2f)
        imageToView.postRotate(angle.toFloat())
        imageToView.postScale(scale, scale)
        imageToView.postTranslate(width / 2f + dx, height / 2f + dy)
        imageMatrix = Matrix(imageToView).apply {
            preScale(size.width.toFloat() / drawable.intrinsicWidth, size.height.toFloat() / drawable.intrinsicHeight)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val photo = picture
        if (!active || photo?.tiled != true) return super.onDraw(canvas)
        val previewScale = max(drawable.intrinsicWidth.toFloat() / size.width, drawable.intrinsicHeight.toFloat() / size.height)
        if (tiles == null && scale > previewScale) {
            tiles = PhotoTiles(worker, context.contentResolver, uri, size, mayRead) { invalidate() }
        }
        val session = tiles ?: return super.onDraw(canvas)
        session.draw(canvas, imageToView, width, height, scale, previewScale) { super.onDraw(canvas) }
    }

    fun interrupt() { motion?.cancel(); motion = null }

    private fun animateTo(next: Float, x: Float, y: Float, millis: Long, power: Float) {
        interrupt()
        val from = scale
        val startX = dx
        val startY = dy
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = millis
            interpolator = DecelerateInterpolator(power / 2)
            addUpdateListener {
                val f = it.animatedFraction
                if (f == 1f) position(next, x, y)
                else position(from + (next - from) * f, startX + (x - startX) * f, startY + (y - startY) * f)
            }
            start()
        }
    }

    fun doubleTap(x: Float, y: Float) {
        if (picture == null) return
        if (zoomed) return animateTo(initial, 0f, 0f, 300, 5f)
        if (scale == initial && initial > range.minimum) return animateTo(range.minimum, 0f, 0f, 300, 5f)
        val next = range.doubleTap
        val factor = 1 - next / scale
        animateTo(next, (x - width / 2f) * factor, (y - height / 2f) * factor, 300, 5f)
    }

    fun pinch(factor: Float, x: Float, y: Float) {
        if (picture == null || !factor.isFinite()) return
        interrupt()
        val next = (scale * factor).coerceIn(range.minimum, range.maximum)
        val shift = 1 - next / scale
        position(next, dx + (x - width / 2f - dx) * shift, dy + (y - height / 2f - dy) * shift)
    }

    fun pan(x: Float, y: Float) = position(scale, dx + x, dy + y)

    fun fling(vx: Float, vy: Float) {
        val limitX = max(0f, (oriented.width * scale - width) / 2)
        val limitY = max(0f, (oriented.height * scale - height) / 2)
        val x = if (dx * sign(vx) >= limitX) 0f else vx
        val y = if (dy * sign(vy) >= limitY) 0f else vy
        val duration = (50 * cbrt(hypot(x, y))).roundToLong()
        if (duration > 0) animateTo(scale, dx + x * duration / 4000, dy + y * duration / 4000, duration, 4f)
    }
}
