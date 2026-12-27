package org.smartiscan.gallery

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.MediaStore
import android.graphics.Color
import android.graphics.drawable.Animatable
import android.media.ExifInterface
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.*
import android.widget.*
import android.widget.FrameLayout.LayoutParams as Frame
import java.text.DateFormat
import java.util.Date
import kotlin.math.*

internal class Preview(private val a: GalleryActivity, private var items: List<Media>,
                       private var index: Int, private val secure: Boolean) {
    val root = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
    private val stage = FrameLayout(a)
    private val header = a.bar()
    private val footer = a.bar(true)
    private val panel = ScrollView(a).apply { setBackgroundColor(Color.BLACK) }
    private val current get() = items[index]
    @Volatile private var generation = 0
    private var video: VideoView? = null
    private var playVideo = true
    private var videoPosition = 0
    private var videoEnded = false
    private var image: ImageView? = null
    private var closed = false
    private var suspended = false
    private var details = false
    private var bars = true
    private var angle = 0
    private val edge get() = a.p(120)
    init {
        root.addView(stage, -1, -1)
        root.addView(panel, Frame(-1, -1).apply { topMargin = a.p(570); bottomMargin = edge })
        root.addView(header, Frame(-1, edge))
        root.addView(footer, Frame(-1, edge, Gravity.BOTTOM))
        display()
    }
    fun stillAllowed(lib: Library): Boolean {
        val byUri = (if (current.trashed) lib.trash else lib.files).associateBy { it.uri }
        val old = current
        val updated = byUri[old.uri] ?: return false
        items = items.mapNotNull { byUri[it.uri] }
        index = items.indexOf(updated)
        if (suspended || old.generation != updated.generation || old.place != updated.place) {
            val show = details
            suspended = false
            display(restoreVideo = old.generation == updated.generation && old.added == updated.added)
            if (show) showDetails(true)
        } else { controls(); resume() }
        return true
    }
    private fun controls() = with(a) {
        header.removeAllViews()
        footer.removeAllViews()
        header.addView(label("←", 54) { goBack() }, p(145), -1)
        header.fill(label("${index + 1}/${items.size}", 47))
        val item = current
        if (secure || !canModify || item.trashed) header.addView(Space(a), p(145), -1)
        else header.addView(label("删除") { change(listOf(item)) }.apply { setTextColor(0xffff6868.toInt()) }, p(145), -1)
        if (!secure) {
            if (item.trashed) {
                footer.fill(label("恢复") { change(listOf(item)) })
                footer.fill(label("彻底删除") { change(listOf(item), true) })
            } else {
                footer.fill(label("分享") { share(listOf(item)) })
                if (!item.video) footer.fill(label("旋转") {
                    angle = (angle + 90) % 360
                    image?.let { it.rotation = angle.toFloat(); resetZoom(it) }
                })
                if (canModify) footer.fill(label(if (item.favorite) "★" else "☆", 56) { favorite(item) })
                footer.fill(label("编辑") { edit(item, angle) })
                footer.fill(label("更多") { more(item) })
            }
        }
        showBars()
    }
    private fun more(item: Media) {
        val choices = when {
            !item.video -> arrayOf("详细信息", "设为壁纸")
            !secure && !item.trashed -> arrayOf("详细信息", "播放器打开")
            else -> arrayOf("详细信息")
        }
        android.app.AlertDialog.Builder(a).setItems(choices) { _, i ->
            if (closed || current.uri != item.uri || secure || current.trashed) return@setItems
            when {
                i == 0 -> showDetails(true)
                item.video -> openPlayer(item)
                else -> a.setBackgroundImage(item)
            }
        }.show()
    }
    private fun openPlayer(item: Media) {
        val uri = Uri.parse(item.uri)
        if (uri.scheme != "content") return
        val request = Intent(Intent.ACTION_VIEW).apply {
            setPackage("org.smartiscan.video")
            setDataAndType(uri, item.mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            a.startActivity(request)
        } catch (_: ActivityNotFoundException) {
            a.message("播放器不可用")
        } catch (_: SecurityException) {
            a.message("无法在播放器中打开此视频")
        }
    }
    private fun showBars() {
        header.visibility = if (bars) View.VISIBLE else View.GONE
        footer.visibility = if (bars && !secure) View.VISIBLE else View.GONE
    }
    fun back(): Boolean {
        if (!details) return false
        showDetails(false)
        return true
    }
    fun showingDetails(item: Media) = !closed && details && current == item
    fun refreshDetails() { if (details && !suspended) showDetails(true) }
    private fun showDetails(show: Boolean) {
        if (secure || closed) return
        details = show
        panel.visibility = if (show) View.VISIBLE else View.GONE
        stage.translationY = if (show) (a.p(570) - stage.height) / 2f else 0f
        if (!show) return
        bars = true
        showBars()
        panel.removeAllViews()
        val item = current
        val id = generation
        a.background {
            val fields = mediaOrNull { readFields(a, item) } ?: mapOf("名称" to item.name)
            a.runOnUiThread {
                if (id != generation || !details) return@runOnUiThread
                panel.removeAllViews()
                panel.addView(a.column().apply {
                    setPadding(a.p(45), a.p(80), a.p(40), a.p(80))
                    fields.forEach { (key, value) ->
                        addView(LinearLayout(a).apply {
                            if (key == "拍摄地点" && a.canModify && !item.video && !item.trashed) setOnClickListener { a.editLocation(item) }
                            addView(a.label(key, 31).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; setTextColor(Color.GRAY) }, a.p(190), -1)
                            fill(a.label(value.ifBlank { "-" }, 31).apply {
                                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                                setPadding(a.p(38), 0, 0, 0)
                            })
                        }, -1, a.p(83))
                    }
                })
                panel.scrollTo(0, 0)
            }
        }
    }
    private fun clear() {
        generation++
        (image?.drawable as? Animatable)?.stop()
        image?.setImageDrawable(null)
        image = null
        video?.stopPlayback()
        video = null
        stage.removeAllViews()
    }
    fun suspendViews() {
        suspended = true
        panel.removeAllViews()
        clear()
    }
    fun pause() {
        video?.let {
            it.pause()
            if (!videoEnded && it.duration > 0) videoPosition = it.currentPosition
        }
        (image?.drawable as? Animatable)?.stop()
    }
    fun resume() {
        if (!a.foreground || closed) return
        if (playVideo) video?.start()
        (image?.drawable as? Animatable)?.start()
    }
    fun close() { closed = true; clear() }
    private fun display(restoreVideo: Boolean = false) {
        clear()
        details = false
        panel.visibility = View.GONE
        stage.translationY = 0f
        angle = 0
        controls()
        val item = current
        val id = generation
        val uri = Uri.parse(item.uri)
        val surface: View
        if (item.video) {
            val player = VideoView(a)
            video = player
            surface = player
            stage.addView(player, Frame(-1, -1, Gravity.CENTER))
            // VideoView can finish preparing before the launch window receives focus.
            // Queue playback on the view and let pause() cancel pending starts.
            if (!restoreVideo) {
                playVideo = true
                videoEnded = false
                videoPosition = 0
            }
            // A recreated surface has no frame when the preview was paused or finished.
            player.setOnPreparedListener { mp ->
                if (id == generation && (!playVideo || videoPosition > 0)) {
                    mp.seekTo(videoPosition.toLong(), MediaPlayer.SEEK_CLOSEST)
                }
            }
            player.setOnCompletionListener {
                if (id == generation) {
                    playVideo = false
                    videoEnded = true
                    videoPosition = 0
                    a.background {
                        val last = mediaOrNull { a.contentResolver.lastFrameMillis(uri) } ?: return@background
                        a.runOnUiThread { if (id == generation && videoEnded) videoPosition = last }
                    }
                }
            }
            player.setOnErrorListener { _, _, _ -> if (id == generation) a.message("无法播放视频"); true }
            player.setVideoURI(uri)
            resume()
        } else {
            val photo = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            image = photo
            surface = photo
            stage.addView(photo, -1, -1)
            a.background {
                if (id != generation) return@background
                val drawable = mediaOrNull { a.contentResolver.readDrawable(uri) }
                a.runOnUiThread {
                    if (id != generation) return@runOnUiThread
                    if (drawable == null) a.message("无法读取图片") else {
                        photo.setImageDrawable(drawable)
                        resume()
                    }
                }
            }
        }
        stage.setOnTouchListener(Gestures(surface))
    }
    private fun base(v: View) = if (angle % 180 == 0 || v.height == 0) 1f else {
        val d = image?.drawable
        if (d == null || d.intrinsicHeight <= 0) 1f else {
            val ratio = d.intrinsicWidth.toFloat() / d.intrinsicHeight
            min(v.width.toFloat(), v.height / ratio) / min(v.height.toFloat(), v.width / ratio)
        }
    }
    private fun resetZoom(v: View) {
        v.scaleX = base(v); v.scaleY = v.scaleX
        v.translationX = 0f; v.translationY = 0f
    }
    private inner class Gestures(private val v: View) : GestureDetector.SimpleOnGestureListener(), View.OnTouchListener {
        private var multiple = false
        private val gesture = GestureDetector(a, this)
        private val pinch = ScaleGestureDetector(a, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                if (image != null) zoom(v.scaleX * d.scaleFactor, d.focusX, d.focusY)
                return true
            }
        }).apply { isQuickScaleEnabled = false }
        private fun zoom(scale: Float, x: Float, y: Float) {
            val min = base(v)
            val next = scale.coerceIn(min, min * 6)
            if (next == min) return resetZoom(v)
            val factor = next / v.scaleX
            v.scaleX = next; v.scaleY = next
            move((1 - factor) * (x - v.width / 2 - v.translationX), (1 - factor) * (y - v.height / 2 - v.translationY))
        }
        private fun move(dx: Float, dy: Float) {
            val d = image?.drawable ?: return
            val ratio = d.intrinsicWidth.toFloat() / max(1, d.intrinsicHeight)
            val (w, h) = fit(v.width.toFloat(), v.height.toFloat(), max(.00001f, ratio))
            val x = max(0f, ((if (angle % 180 == 0) w else h) * v.scaleX - v.width) / 2)
            val y = max(0f, ((if (angle % 180 == 0) h else w) * v.scaleY - v.height) / 2)
            v.translationX = (v.translationX + dx).coerceIn(-x, x)
            v.translationY = (v.translationY + dy).coerceIn(-y, y)
        }
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) multiple = false
            if (event.pointerCount > 1) multiple = true
            if (!details) pinch.onTouchEvent(event)
            gesture.onTouchEvent(event)
            return true
        }
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (closed || v.parent !== stage) return true
            if (details) { showDetails(false); return true }
            video?.let {
                playVideo = !playVideo
                if (playVideo && videoEnded) {
                    videoEnded = false
                    videoPosition = 0
                    it.seekTo(0)
                }
                if (playVideo) resume() else it.pause()
            }
            bars = !bars
            showBars()
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (image != null && !details) zoom(if (v.scaleX > base(v)) base(v) else base(v) * 2, e.x, e.y)
            return true
        }
        override fun onScroll(e: MotionEvent?, end: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!pinch.isInProgress && !details && v.scaleX > base(v)) move(-dx, -dy)
            return true
        }
        override fun onFling(e: MotionEvent?, end: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e == null || multiple || v.scaleX > base(v)) return false
            val dx = end.x - e.x
            val dy = end.y - e.y
            if (abs(dx) > abs(dy) && !details && abs(dx) > a.p(60)) {
                val next = index + if (dx < 0) 1 else -1
                if (next in items.indices) { index = next; display() }
            } else if (dy > a.p(80)) a.goBack() else if (dy < -a.p(80) && !details) showDetails(true)
            return true
        }
    }
}



private fun readFields(a: GalleryActivity, item: Media): Map<String, String> {
    val resolver = a.contentResolver
    val uri = Uri.parse(item.uri)
    var name = item.name
    var size = ""
    var dimensions = ""
    val local = a.canModify && !item.video && uri.authority == MediaStore.AUTHORITY
    val projection = if (local) arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE,
        MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT)
        else arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    mediaOrNull {
        resolver.query(uri, projection, null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                if (local && it.getInt(2) > 0 && it.getInt(3) > 0) dimensions = "${it.getInt(2)} × ${it.getInt(3)}"
                if (!it.isNull(1)) size = Formatter.formatFileSize(a, it.getLong(1))
            }
        }
    }
    val location = local && a.checkSelfPermission(ACCESS_MEDIA_LOCATION) == PERMISSION_GRANTED
    if (item.video) return resolver.videoDetails(item, name, size)
    val original = if (location) MediaStore.setRequireOriginal(uri) else uri
    fun readExif(input: Uri) = mediaOrNull { resolver.openInputStream(input)?.use { ExifInterface(it) } }
    val exif = readExif(original) ?: if (location) readExif(uri) else null
    val coordinates = FloatArray(2)
    val place = when {
        local && item.place.isNotBlank() -> item.place
        local && !location -> "点击添加地点"
        exif?.getLatLong(coordinates) == true -> "%.6f, %.6f".format(coordinates[0], coordinates[1])
        else -> "没有位置信息"
    }
    fun attr(tag: String) = exif?.getAttribute(tag).orEmpty().take(1024)
    val w = attr(ExifInterface.TAG_IMAGE_WIDTH)
    val h = attr(ExifInterface.TAG_IMAGE_LENGTH)
    val date = if (item.time > 0) DateFormat.getDateTimeInstance().format(Date(item.time)) else attr(ExifInterface.TAG_DATETIME_ORIGINAL)
    return linkedMapOf("名称" to name, "路径" to item.path, "创建时间" to date,
        "ISO" to attr(ExifInterface.TAG_ISO_SPEED_RATINGS), "光圈" to attr(ExifInterface.TAG_F_NUMBER),
        "快门速度" to attr(ExifInterface.TAG_EXPOSURE_TIME), "测光模式" to attr(ExifInterface.TAG_METERING_MODE),
        "尺寸" to if ((w.toIntOrNull() ?: 0) > 0 && (h.toIntOrNull() ?: 0) > 0) "$w × $h" else dimensions, "大小" to size,
        "机型" to attr(ExifInterface.TAG_MODEL), "拍摄地点" to place, "描述" to attr(ExifInterface.TAG_IMAGE_DESCRIPTION))
}
