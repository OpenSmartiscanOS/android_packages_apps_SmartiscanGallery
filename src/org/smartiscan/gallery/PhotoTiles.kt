package org.smartiscan.gallery

import android.content.ContentResolver
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.Executor
import kotlin.math.*

// One session per visible photo. Decoder creation, region reads and recycling share a serial worker.
internal class PhotoTiles(private val worker: Executor, private val resolver: ContentResolver,
                          private val uri: Uri, private val expected: Dimensions, private val mayRead: (() -> Boolean)?,
                          private val redraw: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<PhotoTile, Bitmap>(26 * 1024 * 1024) {
        override fun sizeOf(key: PhotoTile, value: Bitmap) = value.allocationByteCount
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val transform = Matrix()
    private var decoder: BitmapRegionDecoder? = null // worker only
    private var source: Dimensions? = null
    private var visible = emptyList<PhotoTile>()
    private var busy = false
    @Volatile private var closed = false

    fun close() {
        if (closed) return
        closed = true
        visible = emptyList()
        cache.evictAll()
        worker.execute { decoder?.recycle(); decoder = null }
    }

    private fun open() {
        busy = true
        worker.execute {
            if (closed) return@execute
            val info = mediaOrNull {
                if (mayRead?.invoke() == false) return@mediaOrNull null
                resolver.openFileDescriptor(uri, "r")?.use { fd ->
                    require(fd.statSize in 1L..64L * 1024 * 1024)
                    val region = BitmapRegionDecoder.newInstance(fd)
                    decoder = region
                    val size = Dimensions(region.width, region.height)
                    val orientation = ExifInterface(fd.fileDescriptor).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
                    val direction = exifTransform(orientation)
                    require(direction.oriented(size) == expected)
                    if (mayRead?.invoke() == false) null else size to direction
                }
            }
            main.post {
                if (closed) return@post
                busy = false
                if (info == null) return@post close()
                val (size, direction) = info
                source = size
                transform.setTranslate(-size.width / 2f, -size.height / 2f)
                if (direction.mirrorX) transform.postScale(-1f, 1f)
                transform.postRotate(direction.degrees.toFloat())
                transform.postTranslate(expected.width / 2f, expected.height / 2f)
                redraw()
            }
        }
    }

    // Include one sampled pixel around interior edges for bilinear filtering.
    private fun bounds(tile: PhotoTile, size: Dimensions) = with(tile) {
        Rect(max(0, x - sample), max(0, y - sample), min(size.width, right + sample), min(size.height, bottom + sample))
    }

    private fun decode(tile: PhotoTile, size: Dimensions) {
        busy = true
        worker.execute {
            if (closed) return@execute
            val bitmap = mediaOrNull {
                if (mayRead?.invoke() == false) return@mediaOrNull null
                decoder?.decodeRegion(bounds(tile, size), BitmapFactory.Options().apply {
                    inSampleSize = tile.sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                })?.let { if (mayRead?.invoke() == false) { it.recycle(); null } else it }
            }
            main.post {
                if (closed) return@post
                busy = false
                if (bitmap == null) {
                    close()
                } else if (tile in visible) {
                    cache.put(tile, bitmap)
                }
                redraw()
            }
        }
    }

    // The preview is drawn only in gaps, so transparent tiles never composite over a second copy.
    fun draw(canvas: Canvas, imageToView: Matrix, width: Int, height: Int, scale: Float,
             previewScale: Float, preview: () -> Unit) {
        visible = emptyList()
        if (closed || scale <= previewScale) return preview()
        val size = source
        if (size == null) {
            if (!busy) open()
            return preview()
        }
        val rawToView = Matrix().apply { setConcat(imageToView, transform) }
        val inverse = Matrix()
        if (!rawToView.invert(inverse)) return preview()
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        inverse.mapRect(rect)
        visible = visibleTiles(size, scale, previewScale, rect.left, rect.top, rect.right, rect.bottom)
        val ready = visible.mapNotNull { tile -> cache.get(tile)?.let { tile to it } }
        if (!busy) visible.firstOrNull { cache.get(it) == null }?.let { decode(it, size) }
        if (ready.isEmpty()) return preview()
        canvas.save()
        for ((tile, _) in ready) {
            rect.set(tile.x.toFloat(), tile.y.toFloat(), tile.right.toFloat(), tile.bottom.toFloat())
            rawToView.mapRect(rect)
            canvas.clipOutRect(rect)
        }
        preview()
        canvas.restore()
        canvas.save()
        canvas.concat(rawToView)
        for ((tile, bitmap) in ready) {
            canvas.save()
            canvas.clipRect(tile.x, tile.y, tile.right, tile.bottom)
            canvas.drawBitmap(bitmap, null, bounds(tile, size), paint)
            canvas.restore()
        }
        canvas.restore()
    }
}
