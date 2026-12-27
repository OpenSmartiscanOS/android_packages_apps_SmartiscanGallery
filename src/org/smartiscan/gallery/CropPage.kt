package org.smartiscan.gallery

import android.app.WallpaperManager
import android.content.ClipData
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import android.view.*
import android.widget.LinearLayout.LayoutParams as LP
import kotlin.math.*

internal class CropPage(private val a: GalleryActivity, private val uri: Uri,
                        private val target: Int, private val output: Uri?) {
    val root = a.column()
    private val args = if (target != 0) Intent() else a.intent
    private val screen = a.windowManager.maximumWindowMetrics.bounds
    private val wallpaper = target != 0
    private val aspect = when (target) {
        WallpaperManager.FLAG_SYSTEM -> screen.width().toFloat() / screen.height()
        WallpaperManager.FLAG_LOCK -> 360f / 568f
        else -> {
            val x = args.getIntExtra("aspectX", 0)
            val y = args.getIntExtra("aspectY", 0)
            if (x > 0 && y > 0) (x.toFloat() / y).coerceIn(1f / 100, 100f) else 1f
        }
    }
    private val canvas = CropView(a, aspect)
    private val done = a.label("确定", 35) { save() }
    var saving = false
        private set
    init {
        root.addView(a.bar().apply { fill(a.label("裁剪图片", 50).apply { paint.isFakeBoldText = true }) }, -1, a.p(120))
        root.addView(canvas, LP(-1, 0, 1f))
        root.addView(a.bar(true).apply {
            addView(a.label("取消", 35) { a.cancelCrop() }, a.p(476), a.p(120))
            done.setBackgroundColor(0xff335cb9.toInt())
            done.isEnabled = false
            addView(done, a.p(476), a.p(80))
        }, -1, a.p(128))
        a.background {
            val photo = mediaOrNull { a.contentResolver.readPhoto(uri) }
            a.runOnUiThread {
                if (!a.active(this)) return@runOnUiThread
                if (photo == null) {
                    a.message("无法读取图片")
                    a.cancelCrop()
                } else {
                    canvas.setSource(photo)
                    done.isEnabled = true
                }
            }
        }
    }

    private fun save() {
        val (source, rect) = canvas.selection() ?: return
        if (saving) return
        saving = true
        done.isEnabled = false
        a.background {
            val result = mediaOrNull { export(render(source, rect)) }
            a.runOnUiThread {
                if (!a.active(this)) return@runOnUiThread
                saving = false
                done.isEnabled = true
                if (result == null) a.message("无法保存图片") else a.cropComplete(result)
            }
        }
    }

    private fun render(bitmap: Bitmap, rect: Rect): Bitmap {
        val src = Dimensions(rect.width(), rect.height())
        fun size(key: String, fallback: Int) = args.getIntExtra(key, fallback).takeIf { it > 0 } ?: fallback
        val out = if (wallpaper) bounded(screen.width(), (screen.width() / aspect).roundToInt(), OUTPUT_PIXELS)
            else bounded(size("outputX", src.width), size("outputY", src.height), OUTPUT_PIXELS,
                size("maxOutputX", MAX_SIDE), size("maxOutputY", MAX_SIDE))
        val draw = drawSize(src, out, wallpaper || args.getBooleanExtra("scale", true),
            wallpaper || args.getBooleanExtra("scaleUpIfNeeded", false))
        val left = (out.width - draw.width) / 2
        val top = (out.height - draw.height) / 2
        val dst = Rect(left, top, left + draw.width, top + draw.height)
        return Bitmap.createBitmap(out.width, out.height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(bitmap, rect, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private fun export(bitmap: Bitmap): Intent {
        val result = Intent()
        if (wallpaper) {
            // P1.4w imports external changes via its existing system_server notification.
            check(WallpaperManager.getInstance(a).setBitmap(bitmap, null, true, target) != 0)
            return result
        }
        val inline = args.getBooleanExtra("return-data", false)
        val format = args.getStringExtra("outputFormat") ?: output?.let { a.contentResolver.getType(it) }
            ?: a.contentResolver.getType(uri)
        val png = format?.substringAfter('/')?.lowercase() in setOf("png", "gif")
        val mime = if (png) "image/png" else "image/jpeg"
        if (output != null) {
            checkNotNull(a.contentResolver.openOutputStream(output, "wt")).use {
                check(bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it))
            }
            result.setDataAndType(output, mime)
            if (args.getBooleanExtra("scan_file", false) && output.authority == MediaStore.AUTHORITY) {
                result.putExtra("content_uri", output)
            }
        } else if (!inline) {
            val published = GalleryFileProvider.publish(a, bitmap, png)
            result.setDataAndType(published, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            result.clipData = ClipData.newRawUri(null, published)
        }
        if (inline) {
            val size = bounded(bitmap.width, bitmap.height, INLINE_PIXELS)
            result.putExtra("data", Bitmap.createScaledBitmap(bitmap, size.width, size.height, true))
        }
        return result
    }
}

/** Rectangles stay in view coordinates until save, then map back to the oriented bitmap. */
internal class CropView(private val a: GalleryActivity, private var aspect: Float, private val editor: Boolean = false) : View(a) {
    private var source: Bitmap? = null
    private val image = RectF()
    private val box = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var x = 0f
    private var y = 0f
    private var resize = false
    private var edgeX = 0
    private var edgeY = 0
    fun ratio(value: Float) {
        aspect = value
        if (!image.isEmpty && value > 0f) {
            box.set(image)
            resize(image.width())
        }
    }
    private val pinch = ScaleGestureDetector(a, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            resize(box.width() * d.scaleFactor, if (aspect > 0f) aspect else box.width() / box.height())
            return true
        }
    })
    fun setSource(photo: Bitmap) { source = photo; layoutImage() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutImage()
    private fun layoutImage() {
        val bitmap = source ?: return
        if (width <= 0 || height <= 0) return
        val (w, h) = if (editor) fit(max(1f, width - a.p(60).toFloat()), max(1f, height - a.p(60).toFloat()), bitmap.width.toFloat() / bitmap.height)
            else fit(width * .88f, height * .88f, bitmap.width.toFloat() / bitmap.height)
        val left = (width - w) / 2
        val top = (height - h) / 2
        image.set(left, top, left + w, top + h)
        box.set(image)
        if (aspect > 0f) resize(w) else changed()
    }
    private fun resize(w: Float, ratio: Float = aspect) {
        val limit = min(image.width(), image.height() * ratio)
        val half = w.coerceIn(min(limit, a.p(96).toFloat()), limit) / 2
        val cx = box.centerX()
        val cy = box.centerY()
        box.set(cx - half, cy - half / ratio, cx + half, cy + half / ratio)
        clamp()
    }
    private fun clamp() {
        box.offsetTo(box.left.coerceIn(image.left, max(image.left, image.right - box.width())),
            box.top.coerceIn(image.top, max(image.top, image.bottom - box.height())))
        changed()
    }
    private fun changed() {
        // Reserve only the two narrow edge handles on either side of the photo.
        if (editor) {
            val radius = a.p(50)
            systemGestureExclusionRects = listOf(box.left, box.right).flatMap { x ->
                listOf(box.top, box.bottom).map { y ->
                    Rect(x.toInt() - radius, y.toInt() - radius, x.toInt() + radius, y.toInt() + radius)
                }
            }
        }
        invalidate()
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (box.isEmpty) return true
        pinch.onTouchEvent(event)
        val dx = event.x - x
        val dy = event.y - y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fun edge(v: Float, start: Float, end: Float) = when {
                    abs(v - start) < a.p(50) && v <= (start + end) / 2 -> -1
                    abs(v - end) < a.p(50) -> 1
                    else -> 0
                }
                edgeX = edge(event.x, box.left, box.right)
                edgeY = edge(event.y, box.top, box.bottom)
                resize = if (aspect == 0f) edgeX != 0 || edgeY != 0 else edgeX != 0 && edgeY != 0
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1) {
                if (resize && aspect == 0f) {
                    val w = min(a.p(96).toFloat(), box.width())
                    val h = min(a.p(96).toFloat(), box.height())
                    if (edgeX < 0) box.left = (box.left + dx).coerceIn(image.left, max(image.left, box.right - w))
                    if (edgeX > 0) box.right = (box.right + dx).coerceIn(min(image.right, box.left + w), image.right)
                    if (edgeY < 0) box.top = (box.top + dy).coerceIn(image.top, max(image.top, box.bottom - h))
                    if (edgeY > 0) box.bottom = (box.bottom + dy).coerceIn(min(image.bottom, box.top + h), image.bottom)
                    changed()
                } else if (resize) {
                    val dw = dx * sign(x - box.centerX())
                    val dh = dy * sign(y - box.centerY()) * aspect
                    resize(box.width() + dw + dh)
                } else { box.offset(dx, dy); clamp() }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val next = if (event.actionIndex == 0) 1 else 0
                x = event.getX(next); y = event.getY(next); resize = false
                return true
            }
        }
        x = event.x; y = event.y
        return true
    }
    override fun onDraw(c: Canvas) {
        val bitmap = source ?: return
        paint.color = Color.WHITE
        c.drawBitmap(bitmap, null, image, paint)
        c.save()
        c.clipOutRect(box)
        c.drawColor(0xa0000000.toInt())
        c.restore()
        drawGrid(c, box, paint, a, editor)
    }
    fun cut(size: Dimensions): Cut? {
        if (box.isEmpty) return null
        fun sx(u: Float) = ((u - image.left) * size.width / image.width()).roundToInt()
        fun sy(v: Float) = ((v - image.top) * size.height / image.height()).roundToInt()
        if (editor) {
            val width = box.width() * size.width / image.width()
            val height = box.height() * size.height / image.height()
            return editorCut(size, sx(box.centerX()), sy(box.centerY()), width, height)
        }
        val l = sx(box.left).coerceIn(0, size.width - 1)
        val t = sy(box.top).coerceIn(0, size.height - 1)
        val w = sx(box.right).coerceIn(l + 1, size.width) - l
        val h = sy(box.bottom).coerceIn(t + 1, size.height) - t
        return Cut(l, t, Dimensions(w, h))
    }
    fun selection(): Pair<Bitmap, Rect>? {
        val b = source ?: return null
        val (l, t, size) = cut(Dimensions(b.width, b.height)) ?: return null
        return b to Rect(l, t, l + size.width, t + size.height)
    }
}

internal fun drawGrid(c: Canvas, box: RectF, paint: Paint, a: GalleryActivity, fine: Boolean) {
    if (fine) {
        paint.strokeWidth = 1f
        paint.color = 0x40ffffff
        for (i in 1..8) {
            val u = box.left + box.width() * i / 9
            val v = box.top + box.height() * i / 9
            c.drawLine(u, box.top, u, box.bottom, paint)
            c.drawLine(box.left, v, box.right, v, paint)
        }
    }
    paint.color = 0x88ffffff.toInt()
    paint.strokeWidth = 1f
    for (i in 0..3) {
        val u = box.left + box.width() * i / 3
        val v = box.top + box.height() * i / 3
        c.drawLine(u, box.top, u, box.bottom, paint)
        c.drawLine(box.left, v, box.right, v, paint)
    }
    paint.color = Color.WHITE
    paint.strokeWidth = a.p(7).toFloat()
    for (i in listOf(1, -1)) for (j in listOf(1, -1)) {
        val u = if (i == 1) box.left else box.right
        val v = if (j == 1) box.top else box.bottom
        c.drawLine(u, v, u + i * min(a.p(60).toFloat(), box.width() / 3), v, paint)
        c.drawLine(u, v, u, v + j * min(a.p(60).toFloat(), box.height() / 3), paint)
    }
}
