package org.smartiscan.gallery

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

internal enum class PhotoAction(val title: String) {
    BACK("返回"), DELETE("删除"), SHARE("分享"), ROTATE("旋转"), STAR("收藏"), EDIT("编辑"), MORE("更多")
}

/** PhotoPage controls, drawn in design pixels with a full-height touch target. */
internal class PreviewButton(private val a: GalleryActivity, private val action: PhotoAction,
                             active: Boolean = false, click: () -> Unit) : View(a) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val outline = Path()
    private val red = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0xffd2564e.toInt(), 0xffb73129.toInt())).apply {
        cornerRadius = a.p(14).toFloat()
        setStroke(a.p(2), 0xff100c0c.toInt())
    }
    init {
        contentDescription = if (active) "取消收藏" else action.title
        isSelected = active
        setOnClickListener { click() }
    }
    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        val scale = a.p(108) / 108f
        canvas.scale(scale, scale)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = if (isPressed) Color.WHITE else 0xffbababa.toInt()
        outline.reset()
        fun line(x: Int, y: Int, x1: Int, y1: Int) = canvas.drawLine(x.toFloat(), y.toFloat(), x1.toFloat(), y1.toFloat(), paint)
        when (action) {
            PhotoAction.BACK -> {
                paint.strokeWidth = 6f
                paint.strokeCap = Paint.Cap.SQUARE
                line(-13, 0, 13, 0); line(-14, 0, -1, -13); line(-14, 0, -1, 13)
            }
            PhotoAction.DELETE -> {
                red.setBounds(-45, -37, 45, 37)
                red.draw(canvas)
                paint.color = Color.WHITE
                line(-18, -14, 18, -14)
                canvas.drawRoundRect(-14f, -14f, 14f, 20f, 3f, 3f, paint)
                canvas.drawRoundRect(-6f, -20f, 6f, -14f, 2f, 2f, paint)
                line(-5, -6, -5, 11); line(5, -6, 5, 11)
            }
            PhotoAction.SHARE -> {
                line(-2, -14, -20, -14); line(-20, -14, -20, 15); line(-20, 15, 16, 15); line(16, 15, 16, 0)
                outline.moveTo(-7f, 1f); outline.quadTo(-2f, -12f, 8f, -14f)
                outline.lineTo(8f, -22f); outline.lineTo(23f, -10f); outline.lineTo(8f, 2f)
                outline.lineTo(8f, -5f); outline.quadTo(-1f, -4f, -7f, 1f)
                paint.style = Paint.Style.FILL
                canvas.drawPath(outline, paint)
            }
            PhotoAction.ROTATE -> {
                canvas.drawArc(-20f, -20f, 20f, 20f, 46f, 269f, false, paint)
                line(15, -20, 15, -13); line(15, -13, 7, -13)
                canvas.rotate(45f)
                paint.style = Paint.Style.FILL
                canvas.drawRect(-6f, -6f, 6f, 6f, paint)
            }
            PhotoAction.STAR -> {
                for (i in 0..9) {
                    val r = if (i % 2 == 0) 23f else 11f
                    val angle = Math.PI * i / 5
                    val x = r * sin(angle).toFloat()
                    val y = -r * cos(angle).toFloat()
                    if (i == 0) outline.moveTo(x, y) else outline.lineTo(x, y)
                }
                outline.close()
                if (isSelected) { paint.style = Paint.Style.FILL; paint.color = 0xffffc24a.toInt() }
                canvas.drawPath(outline, paint)
            }
            PhotoAction.EDIT -> {
                for (i in -1..1) {
                    val y = i * 13
                    val x = when (i) { -1 -> -12; 0 -> 10; else -> -2 }
                    paint.style = Paint.Style.STROKE
                    line(-20, y, x - 8, y); line(x + 8, y, 20, y)
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(x.toFloat(), y.toFloat(), 4.5f, paint)
                }
            }
            PhotoAction.MORE -> {
                paint.style = Paint.Style.FILL
                for (i in -1..1) canvas.drawCircle(i * 15f, 0f, 4f, paint)
            }
        }
        canvas.restore()
    }
}
