package org.smartiscan.gallery

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as Columns
import kotlin.math.*

private fun luminance(c: Int) = (54 * Color.red(c) + 183 * Color.green(c) + 19 * Color.blue(c)) / 256f

// Use a three-row window, keeping the source immutable even when sharpening.
private fun toneMap(src: Bitmap, out: Bitmap, tone: Tone, stale: () -> Boolean) {
    val curve = ToneCurve(tone)
    val w = src.width
    val h = src.height
    val rows = Array(3) { IntArray(w) }
    val result = IntArray(w)
    fun read(y: Int) = src.getPixels(rows[y % 3], 0, w, 0, y, w, 1)
    read(0)
    for (y in 0 until h) {
        if (stale()) throw InterruptedException()
        if (y < h - 1) read(y + 1)
        val row = rows[y % 3]
        val above = rows[max(0, y - 1) % 3]
        val below = rows[min(y + 1, h - 1) % 3]
        for (x in row.indices) {
            val detail = if (curve.sharpness == 0f) 0f else luminance(row[x]) -
                (luminance(above[x]) + luminance(below[x]) + luminance(row[max(0, x - 1)]) +
                    luminance(row[min(w - 1, x + 1)])) / 4
            result[x] = curve.pixel(row[x], detail)
        }
        out.setPixels(result, 0, w, 0, y, w, 1)
    }
}

internal fun drawMark(c: Canvas, src: Bitmap, mark: Mark, scale: Float) {
    if (mark.points.isEmpty()) return
    val w = src.width.toFloat()
    val h = src.height.toFloat()
    val x = w * mark.points.first().first
    val y = h * mark.points.first().second
    val u = w * mark.points.last().first
    val v = h * mark.points.last().second
    val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = mark.color
        strokeWidth = max(1f, mark.stroke * scale)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    when (mark.tool) {
        Ink.PEN, Ink.MOSAIC -> {
            val path = Path().apply {
                moveTo(x, y)
                mark.points.forEach { lineTo(w * it.first, h * it.second) }
            }
            if (mark.tool == Ink.PEN) {
                if (mark.points.size == 1) c.drawPoint(x, y, pen) else c.drawPath(path, pen)
            } else {
                val mask = Path()
                pen.getFillPath(path, mask)
                mask.addCircle(x, y, pen.strokeWidth / 2, Path.Direction.CW)
                val block = max(2f, pen.strokeWidth / 4)
                val small = Bitmap.createScaledBitmap(src, max(1, (w / block).toInt()), max(1, (h / block).toInt()), true)
                c.save()
                c.clipPath(mask)
                c.drawBitmap(small, null, RectF(0f, 0f, w, h), Paint().apply { isFilterBitmap = false })
                c.restore()
                if (small !== src) small.recycle()
            }
        }
        Ink.LINE, Ink.ARROW -> {
            c.drawLine(x, y, u, v, pen)
            if (mark.tool == Ink.ARROW) {
                val angle = atan2(v - y, u - x)
                val len = min(hypot(u - x, v - y) * .5f, pen.strokeWidth * 5)
                for (side in listOf(-.52f, .52f)) c.drawLine(u, v, u - len * cos(angle + side), v - len * sin(angle + side), pen)
            }
        }
        Ink.BOX, Ink.OVAL -> {
            val bounds = RectF(x, y, u, v).apply { sort() }
            if (mark.tool == Ink.BOX) c.drawRect(bounds, pen) else c.drawOval(bounds, pen)
        }
        Ink.TEXT, Ink.TAG -> {
            pen.style = Paint.Style.FILL
            pen.textSize = pen.strokeWidth * 5
            val pad = pen.strokeWidth
            val left = min(x, max(pad, w - pen.measureText(mark.text) - pad))
            val baseline = min(max(y, pad - pen.ascent()), h - pen.descent() - pad)
            if (mark.tool == Ink.TAG) {
                c.drawRoundRect(left - pad, baseline + pen.ascent() - pad, left + pen.measureText(mark.text) + pad,
                    baseline + pen.descent() + pad, pad, pad, pen)
                pen.color = if (luminance(mark.color) > 150) Color.BLACK else Color.WHITE
            }
            c.drawText(mark.text, left, baseline, pen)
        }
    }
}

internal fun drawLevel(c: Canvas, src: Bitmap, target: RectF, level: Level) {
    val size = Dimensions(src.width, src.height)
    val dst = level.size(size)
    val zoom = level.zoom(size)
    c.save()
    c.clipRect(target)
    c.translate(target.centerX(), target.centerY())
    c.scale(target.width() / dst.width * zoom, target.height() / dst.height * zoom)
    c.rotate(level.degrees - level.turns * 90f)
    if (level.flip) c.scale(-1f, 1f)
    c.drawBitmap(src, -src.width / 2f, -src.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
    c.restore()
}

/** The same operations run at preview and output resolutions. Only recycle private intermediates. */
internal fun renderEdits(source: Bitmap, original: Dimensions, edits: PhotoEdits, stale: () -> Boolean): Bitmap {
    var size = original
    val scale = min(source.width.toFloat() / size.width, source.height.toFloat() / size.height)
    var bitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    if (edits.tone == Tone()) Canvas(bitmap).drawBitmap(source, 0f, 0f, null)
    else toneMap(source, bitmap, edits.tone, stale)
    for (step in edits.layers) {
        if (stale()) throw InterruptedException()
        if (step is Mark) {
            drawMark(Canvas(bitmap), bitmap, step, scale)
            continue
        }
        val next = if (step is Cut) step.size else (step as Level).size(size)
        val w = max(1, (next.width * scale).roundToInt())
        val h = max(1, (next.height * scale).roundToInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        when (step) {
            is Level -> drawLevel(canvas, bitmap, RectF(0f, 0f, w.toFloat(), h.toFloat()), step)
            is Cut -> {
                val l = (step.left * scale).roundToInt().coerceIn(0, bitmap.width - w)
                val t = (step.top * scale).roundToInt().coerceIn(0, bitmap.height - h)
                canvas.drawBitmap(bitmap, -l.toFloat(), -t.toFloat(), null)
            }
            is Mark -> error("handled above")
        }
        bitmap.recycle()
        bitmap = out
        size = next
    }
    return bitmap
}

internal fun ContentResolver.publishEdit(bitmap: Bitmap, png: Boolean): Uri {
    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val values = ContentValues().apply {
        put(Columns.MIME_TYPE, if (png) "image/png" else "image/jpeg")
        put(Columns.DISPLAY_NAME, "IMG_" + System.currentTimeMillis() + if (png) ".png" else ".jpg")
        put(Columns.RELATIVE_PATH, "Pictures/Edited/")
        put(Columns.IS_PENDING, 1)
    }
    val saved = checkNotNull(insert(collection, values))
    var complete = false
    try {
        checkNotNull(openOutputStream(saved)).use {
            check(bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it))
        }
        values.clear()
        values.put(Columns.IS_PENDING, 0)
        check(update(saved, values, null, null) == 1)
        complete = true
        return saved
    } finally {
        if (!complete) delete(saved, null, null)
    }
}
