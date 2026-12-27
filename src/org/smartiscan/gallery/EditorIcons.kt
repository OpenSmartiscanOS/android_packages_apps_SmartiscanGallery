package org.smartiscan.gallery

import android.graphics.*
import android.view.View

internal enum class EditorAction(val title: String) {
    CANCEL("取消"), SHARE("分享"), DONE("完成"), APPLY("确定"), ROTATE("旋转90度"), FLIP("翻转"),
    UNDO("撤消"), REDO("取消撤消")
}

/** Design coordinates are relative to the centre of a 54 px icon. */
internal class EditorIcon(private val a: GalleryActivity, private val icon: Enum<*>, private val tint: Int) : View(a) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val outline = Path()
    override fun onDraw(c: Canvas) {
        c.save()
        c.translate((width + paddingLeft - paddingRight) / 2f, height / 2f)
        val scale = a.p(54) / 54f
        c.scale(scale, scale)
        p.style = Paint.Style.STROKE
        p.strokeWidth = if (icon is Adjustment) 2.7f else 4f
        p.color = tint
        fun line(x: Int, y: Int, u: Int, v: Int) = c.drawLine(x.toFloat(), y.toFloat(), u.toFloat(), v.toFloat(), p)
        fun circle(x: Int, y: Int, radius: Int, fill: Boolean = false) {
            p.style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
            c.drawCircle(x.toFloat(), y.toFloat(), radius.toFloat(), p)
            p.style = Paint.Style.STROKE
        }
        fun brush() {
            p.strokeWidth = 6f
            line(-4, 4, 17, -17)
            p.strokeWidth = 3f
            outline.reset()
            outline.moveTo(-19f, 19f)
            outline.cubicTo(-17f, 0f, 1f, 9f, -10f, 16f)
            outline.close()
            c.drawPath(outline, p)
        }
        when (icon) {
            EditorAction.CANCEL -> { p.strokeWidth = 6f; line(-12, -12, 12, 12); line(-12, 12, 12, -12) }
            EditorAction.APPLY, EditorAction.DONE -> {
                p.strokeWidth = 6f
                line(-15, 0, -5, 10); line(-5, 10, 16, -11)
            }
            EditorAction.SHARE -> {
                line(-19, -14, -1, -14); line(-19, -14, -19, 15); line(-19, 15, 16, 15); line(16, 15, 16, 2)
                outline.reset()
                outline.moveTo(-7f, 2f); outline.quadTo(-3f, -13f, 8f, -15f)
                outline.lineTo(8f, -22f); outline.lineTo(23f, -10f); outline.lineTo(8f, 2f)
                outline.lineTo(8f, -5f); outline.quadTo(-1f, -4f, -7f, 2f)
                p.style = Paint.Style.FILL
                c.drawPath(outline, p)
            }
            EditorAction.FLIP, EditorAction.ROTATE -> {
                p.strokeWidth = 1.7f
                p.color = Color.DKGRAY
                circle(0, 0, 36)
                p.color = tint
                if (icon == EditorAction.ROTATE) {
                    c.drawArc(-18f, -16f, 3f, 5f, 180f, 90f, false, p)
                    line(-10, -19, -6, -16); line(-10, -13, -6, -16)
                    p.style = Paint.Style.FILL
                    c.drawRect(-11f, -9f, 15f, 13f, p)
                } else {
                    line(-10, -16, 10, -16)
                    for (i in listOf(-1, 1)) {
                        line(i * 10, -16, i * 7, -19); line(i * 10, -16, i * 7, -13)
                        outline.reset(); outline.moveTo(i * 1f, -9f); outline.lineTo(i * 1f, 13f)
                        outline.lineTo(i * 17f, 13f); outline.close()
                        p.style = Paint.Style.FILL
                        c.drawPath(outline, p)
                    }
                }
            }
            EditorAction.UNDO, EditorAction.REDO -> {
                if (icon == EditorAction.REDO) c.scale(-1f, 1f)
                outline.reset(); outline.moveTo(-25f, 0f); outline.lineTo(0f, -20f); outline.lineTo(0f, -9f)
                outline.quadTo(22f, -5f, 25f, 17f); outline.quadTo(11f, 6f, 0f, 8f)
                outline.lineTo(0f, 19f); outline.close()
                p.style = Paint.Style.FILL
                c.drawPath(outline, p)
            }
            Adjustment.EXPOSURE -> {
                circle(0, 0, 10, true)
                repeat(8) { line(0, -18, 0, -24); c.rotate(45f) }
            }
            Adjustment.HIGHLIGHTS, Adjustment.SHADOWS, Adjustment.CONTRAST -> {
                circle(0, 0, 21)
                p.style = Paint.Style.FILL
                val angle = if (icon == Adjustment.CONTRAST) -90f else 0f
                c.drawArc(-21f, -21f, 21f, 21f, angle, 180f, true, p)
                if (icon != Adjustment.CONTRAST) {
                    p.textSize = 14f
                    p.textAlign = Paint.Align.CENTER
                    p.isFakeBoldText = true
                    if (icon == Adjustment.HIGHLIGHTS) c.drawText("H", 0f, -4f, p) else { p.color = Color.BLACK; c.drawText("S", 0f, 15f, p) }
                }
            }
            Adjustment.SATURATION -> {
                circle(0, 0, 21)
                p.shader = LinearGradient(-17f, 0f, 17f, 0f, Color.BLACK, tint, Shader.TileMode.CLAMP)
                circle(0, 0, 17, true)
                p.shader = null
            }
            Adjustment.WARMTH -> {
                outline.reset()
                outline.moveTo(-6f, -2f)
                outline.lineTo(-6f, -16f)
                outline.cubicTo(-6f, -25f, 6f, -25f, 6f, -16f)
                outline.lineTo(6f, -2f)
                outline.arcTo(-12f, -4f, 12f, 21f, -60f, 300f, false)
                c.drawPath(outline, p)
                circle(0, 9, 7, true)
                line(0, -9, 0, 4)
            }
            Adjustment.TINT -> {
                outline.reset()
                outline.moveTo(0f, -22f)
                outline.cubicTo(-54f, 36f, 54f, 36f, 0f, -22f)
                c.drawPath(outline, p)
                p.style = Paint.Style.FILL
                c.drawArc(-15f, -9f, 15f, 20f, 0f, 180f, true, p)
            }
            Adjustment.SHARPNESS -> { line(-21, -17, 21, -17); line(-21, -17, 0, 20); line(21, -17, 0, 20); line(0, -17, 0, 20) }
            Tool.BASE -> {
                c.rotate(-45f)
                c.drawRect(-3f, -5f, 3f, 25f, p)
                line(0, 2, 0, 24)
                p.strokeWidth = 3f
                c.translate(0f, -11f)
                repeat(5) { c.rotate(45f); line(0, 9, 0, 15) }
            }
            Tool.FILTER -> { circle(0, -10, 11); circle(-10, 9, 11); circle(10, 9, 11) }
            Tool.LEVEL -> {
                c.save(); c.rotate(15f); c.drawRect(-15f, -15f, 15f, 15f, p); c.restore()
                p.color = Color.BLACK; p.strokeWidth = 8f; line(-17, 0, 17, 0)
                p.color = tint; p.strokeWidth = 4f; line(-22, 0, 22, 0)
            }
            Tool.CROP -> { line(-13, -22, -13, 13); line(-13, 13, 21, 13); line(-21, -13, 13, -13); line(13, -13, 13, 22) }
            Tool.DRAW -> { c.drawRect(-21f, -11f, 15f, 17f, p); c.translate(5f, -5f); brush() }
            Ink.PEN -> brush()
            Ink.TEXT -> { line(-14, 16, 0, -17); line(14, 16, 0, -17); line(-8, 5, 8, 5) }
            Ink.LINE -> line(-18, 18, 18, -18)
            Ink.ARROW -> { line(-18, 18, 18, -18); line(18, -18, 5, -14); line(18, -18, 14, -5) }
            Ink.MOSAIC -> {
                p.style = Paint.Style.FILL
                for (x in -2..2) for (y in -2..2) if ((x + y) % 2 == 0)
                    c.drawRect(x * 8f - 4, y * 8f - 4, x * 8f + 4, y * 8f + 4, p)
            }
            Ink.BOX -> c.drawRect(-20f, -14f, 20f, 14f, p)
            Ink.OVAL -> circle(0, 0, 20)
            Ink.TAG -> {
                c.rotate(45f)
                outline.reset()
                outline.moveTo(0f, -23f); outline.lineTo(14f, -9f); outline.lineTo(14f, 19f)
                outline.lineTo(-14f, 19f); outline.lineTo(-14f, -9f); outline.close()
                c.drawPath(outline, p)
                circle(0, -8, 3)
            }
        }
        c.restore()
    }
}
