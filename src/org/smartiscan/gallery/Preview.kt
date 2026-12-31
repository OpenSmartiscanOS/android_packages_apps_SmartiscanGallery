package org.smartiscan.gallery

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.provider.MediaStore
import android.graphics.Color
import android.graphics.Typeface
import android.media.ExifInterface
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.*
import android.view.animation.DecelerateInterpolator
import org.smartiscan.sdk.theme.ThemeManager
import android.widget.*
import android.widget.FrameLayout.LayoutParams as Frame
import java.util.concurrent.Executors
import kotlin.math.*

internal class Preview(private val a: GalleryActivity, private var items: List<Media>,
                       private var index: Int, private val secure: Boolean,
                       private val readOnly: FileManagerImageAccess? = null) {
    val root = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
    private val stage = FrameLayout(a).apply { clipChildren = false }
    private val header = a.bar()
    private val footer = a.bar(true)
    private val panel = ScrollView(a).apply { setBackgroundColor(Color.BLACK) }
    private val current get() = items[index]
    @Volatile private var generation = 0
    private var video: VideoView? = null
    private var playVideo = true
    private var videoPosition = 0
    private var videoEnded = false
    private val tiles = Executors.newSingleThreadExecutor()
    private var image: PhotoSurface? = null
    private var closed = false
    private var suspended = false
    private val readChecks = Handler(Looper.getMainLooper())
    private val verifyVisible = Runnable { checkVisibleAccess() }
    private var details = false
    private var bars = true
    private var angle = 0
    private val themes = ThemeManager.from(a)
    private val themeListener = ThemeManager.ThemeListener {
        header.background = a.bar().background
        footer.background = a.bar(true).background
    }
    private val edge get() = a.p(120)
    init {
        themes.addListener(a.mainExecutor, themeListener)
        // The image is centred on the physical display. Controls stay inside the system bars.
        root.setOnApplyWindowInsetsListener { _, insets ->
            val safe = insets.getInsets(WindowInsets.Type.systemBars())
            val params = stage.layoutParams as Frame
            if (params.topMargin != -safe.top || params.bottomMargin != -safe.bottom) {
                params.topMargin = -safe.top
                params.bottomMargin = -safe.bottom
                stage.layoutParams = params
            }
            insets
        }
        root.addView(stage, Frame(-1, -1))
        root.addView(panel, Frame(-1, -1).apply { topMargin = a.p(689); bottomMargin = edge })
        // The translucent strip sits over a black backing, including when details shift the image up.
        root.addView(FrameLayout(a).apply {
            setBackgroundColor(Color.BLACK)
            addView(header, -1, -1)
        }, Frame(-1, edge))
        root.addView(footer, Frame(-1, edge, Gravity.BOTTOM))
        if (readOnly == null) display() else panel.visibility = View.GONE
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
        header.addView(PreviewButton(a, PhotoAction.BACK) { goBack() }, p(120), -1)
        header.fill(label("${index + 1}/${items.size}", 47).apply { paint.isFakeBoldText = true })
        val item = current
        if (secure || !canModify || item.trashed) header.addView(Space(a), p(120), -1)
        else header.addView(PreviewButton(a, PhotoAction.DELETE) { change(listOf(item)) }, p(120), -1)
        if (readOnly != null) {
            footer.fill(PreviewButton(a, PhotoAction.ROTATE) {
                angle = (angle + 90) % 360
                image?.reset(angle)
            })
            footer.fill(PreviewButton(a, PhotoAction.MORE) { showDetails(true) })
        } else if (!secure) {
            if (item.trashed) {
                footer.fill(label("恢复") { change(listOf(item)) })
                footer.fill(label("彻底删除") { change(listOf(item), true) })
            } else {
                footer.fill(PreviewButton(a, PhotoAction.SHARE) { share(listOf(item)) })
                if (!item.video) footer.fill(PreviewButton(a, PhotoAction.ROTATE) {
                    angle = (angle + 90) % 360
                    image?.reset(angle)
                })
                if (canModify) footer.fill(PreviewButton(a, PhotoAction.STAR, item.favorite) { favorite(item) })
                footer.fill(PreviewButton(a, PhotoAction.EDIT) { edit(item, angle) })
                footer.fill(PreviewButton(a, PhotoAction.MORE) { more(item) })
            }
        }
        showBars()
    }
    private fun more(item: Media) {
        val actions = linkedMapOf<String, () -> Unit>()
        if (!item.video) actions["打印此图片"] = { a.printPhoto(item) }
        if (a.canModify) actions[if (item.video) "移动此视频" else "移动此图片"] = { a.chooseAlbum(item) }
        actions["详细信息"] = { showDetails(true) }
        if (item.video) actions["播放器打开"] = { openPlayer(item) }
        else actions["设为壁纸"] = { a.setBackgroundImage(item) }
        android.app.AlertDialog.Builder(a).setItems(actions.keys.toTypedArray()) { _, i ->
            if (!closed && current == item && !secure && !item.trashed) actions.values.elementAt(i)()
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
        (header.parent as View).visibility = if (bars) View.VISIBLE else View.GONE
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
        stage.translationY = if (show) a.p(689) - stage.top - stage.height / 2f -
            (image?.displayHeight ?: stage.height.toFloat()) / 2f else 0f
        if (!show) return
        bars = true
        showBars()
        panel.removeAllViews()
        val item = current
        val id = generation
        a.background {
            val fields = readItem(id, Uri.parse(item.uri)) { readFields(a, item) } ?: mapOf("名称" to item.name)
            a.runOnUiThread {
                if (id != generation || !details) return@runOnUiThread
                panel.removeAllViews()
                panel.addView(a.column().apply {
                    setPadding(a.p(108), a.p(106), a.p(108), a.p(108))
                    fields.entries.forEachIndexed { row, (key, value) ->
                        val text = a.label(value.ifBlank { "-" }, 30).apply {
                            setSingleLine(false)
                            maxLines = 2
                            includeFontPadding = false
                            gravity = Gravity.START or Gravity.TOP
                            typeface = Typeface.DEFAULT_BOLD
                            setTextColor(0xffcccccc.toInt())
                        }
                        addView(LinearLayout(a).apply {
                            minimumHeight = a.p(44)
                            gravity = Gravity.TOP
                            if (key == "拍摄地点" && a.canModify && !item.video && !item.trashed) {
                                setOnClickListener { a.editLocation(item) }
                            }
                            addView(a.label(key, 30).apply {
                                includeFontPadding = false
                                gravity = Gravity.END or Gravity.TOP
                                typeface = Typeface.DEFAULT_BOLD
                                setTextColor(0xff666666.toInt())
                            }, a.p(120), -2)
                            addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = a.p(36) })
                        }, LinearLayout.LayoutParams(-1, -2).apply {
                            if (row < fields.size - 1) bottomMargin = a.p(39)
                        })
                    }
                })
                panel.scrollTo(0, 0)
            }
        }
    }
    private fun clear() {
        for (child in 0 until stage.childCount) stage.getChildAt(child).animate().cancel()
        generation++
        stage.setOnTouchListener(null)
        image?.clear()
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
        image?.pause()
    }
    fun resume() {
        if (!a.foreground || closed) return
        if (playVideo) video?.start()
        image?.resume()
    }
    fun pauseExternal() {
        if (readOnly == null) pause() else {
            readChecks.removeCallbacks(verifyVisible)
            panel.visibility = View.GONE
            suspendViews()
        }
    }

    fun resumeExternal() {
        if (readOnly == null) return resume()
        if (!a.foreground || closed) return
        suspended = false
        display()
    }

    private fun checkVisibleAccess() {
        val access = readOnly ?: return
        if (!a.foreground || closed || suspended) return
        val item = current
        val uri = Uri.parse(item.uri)
        val id = generation
        a.background {
            if (id != generation) return@background
            val allowed = access.mayRead(uri) && mediaOrNull { a.contentResolver.getType(uri) } == item.mime
            a.runOnUiThread {
                if (id != generation || !a.foreground || closed) return@runOnUiThread
                if (!allowed) a.closeExternalPreview(this) else scheduleAccessCheck()
            }
        }
    }

    private fun scheduleAccessCheck() {
        if (readOnly == null) return
        readChecks.removeCallbacks(verifyVisible)
        readChecks.postDelayed(verifyVisible, 2_000)
    }

    private inline fun <T> readItem(id: Int, uri: Uri, read: () -> T): T? {
        if (id != generation) return null
        if (readOnly?.mayRead(uri) == false) { denyRead(id); return null }
        val value = mediaOrNull(read)
        if (readOnly?.mayRead(uri) == false) { denyRead(id); return null }
        return value.takeIf { id == generation }
    }

    private fun denyRead(id: Int) = a.runOnUiThread {
        if (id == generation) a.closeExternalPreview(this)
    }

    fun close() {
        if (closed) return
        closed = true
        readChecks.removeCallbacks(verifyVisible)
        themes.removeListener(themeListener)
        clear()
        tiles.shutdown()
    }
    private fun display(restoreVideo: Boolean = false, prepared: PreviewImage? = null) {
        clear()
        scheduleAccessCheck()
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
            val photo = PhotoSurface(a, uri, tiles, readOnly?.let { access ->
                { access.mayRead(uri).also { if (!it) denyRead(id) } }
            })
            image = photo
            surface = photo
            stage.addView(photo, -1, -1)
            if (prepared != null && readOnly == null) {
                photo.show(prepared)
                resume()
            } else a.background {
                if (id != generation) return@background
                val picture = readItem(id, uri) { a.contentResolver.readPreview(uri) }
                a.runOnUiThread {
                    if (id != generation) return@runOnUiThread
                    if (picture == null) {
                        if (readOnly != null) a.closeExternalPreview(this) else a.message("无法读取图片")
                    } else {
                        photo.show(picture)
                        if (details) showDetails(true)
                        resume()
                    }
                }
            }
        }
        stage.setOnTouchListener(Gestures(surface))
    }
    private inner class Gestures(private val v: View) : GestureDetector.SimpleOnGestureListener(), View.OnTouchListener {
        private var multiple = false
        private var horizontal: Boolean? = null
        private var velocity = 0f
        private var firstX = 0f
        private var firstY = 0f
        private var neighbor: ImageView? = null
        private var neighborItem: Media? = null
        private var prepared: PreviewImage? = null
        private val span get() = stage.width + a.p(113)

        private fun showNeighbor(step: Int) {
            val item = items.getOrNull(index + step)?.takeUnless { it.video }
            if (item == neighborItem) return
            neighbor?.let { stage.removeView(it) }
            neighborItem = item
            prepared = null
            neighbor = null
            if (item == null) return
            val cover = ImageView(a).apply {
                translationX = (step * span).toFloat()
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            neighbor = cover
            stage.addView(cover, -1, -1)
            val id = generation
            a.background {
                if (generation != id) return@background
                val uri = Uri.parse(item.uri)
                val next = readItem(id, uri) { a.contentResolver.readPreview(uri) }
                a.runOnUiThread {
                    if (id == generation && cover === neighbor && next != null) {
                        prepared = next
                        cover.setImageDrawable(next.drawable)
                    }
                }
            }
        }

        private fun release(event: MotionEvent) {
            val axis = horizontal ?: return
            horizontal = null
            val dx = event.x - firstX
            val dy = event.y - firstY
            val commit = !multiple && event.actionMasked == MotionEvent.ACTION_UP
            val step = if (axis && commit) pageStep(dx, dy, velocity, a.p(1080) / 1080f) else 0
            val target = items.getOrNull(index + step)?.takeIf { step != 0 }
            if (commit && !axis && dy > a.p(80)) { a.goBack(); return }
            if (commit && !axis && dy < -a.p(80) && !secure) {
                v.translationY = 0f
                v.scaleX = 1f
                v.scaleY = 1f
                v.alpha = 1f
                showDetails(true)
                return
            }
            val duration = if (target != null) 400L else 600L
            val interpolator = DecelerateInterpolator(2.5f)
            val dest = if (target != null) -step * span.toFloat() else 0f
            val side = if ((neighbor?.translationX ?: 0f) < 0f) -1 else 1
            neighbor?.animate()?.translationX(side * span + dest)?.setDuration(duration)
                ?.setInterpolator(interpolator)?.start()
            v.animate().translationX(dest).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(duration).setInterpolator(interpolator).withEndAction {
                    val next = prepared.takeIf { neighborItem == target }
                    clearNeighbor()
                    if (target != null && items.getOrNull(index + step) == target && v.parent === stage) {
                        index += step
                        display(prepared = next)
                    } else v.translationX = 0f
                }.start()
        }
        private fun clearNeighbor() {
            neighbor?.let { it.animate().cancel(); it.setImageDrawable(null); stage.removeView(it) }
            neighbor = null
            neighborItem = null
            prepared = null
        }
        private val gesture = GestureDetector(a, this)
        private val pinch = ScaleGestureDetector(a, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                image?.pinch(d.scaleFactor, d.focusX, d.focusY)
                return true
            }
        }).apply { isQuickScaleEnabled = false }
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                v.animate().cancel()
                clearNeighbor()
                v.translationX = 0f
                v.translationY = 0f
                v.scaleX = 1f
                v.scaleY = 1f
                v.alpha = 1f
                firstX = event.x
                firstY = event.y
                velocity = 0f
                multiple = false
                image?.interrupt()
            }
            if (event.pointerCount > 1) multiple = true
            if (!details) pinch.onTouchEvent(event)
            gesture.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                release(event)
            }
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
            if (image != null && !details) {
                image?.doubleTap(e.x, e.y)
                bars = false
                showBars()
            }
            return true
        }
        override fun onScroll(e: MotionEvent?, end: MotionEvent, dx: Float, dy: Float): Boolean {
            if (details || pinch.isInProgress || multiple) return true
            if (image?.zoomed == true) {
                image?.pan(-dx, -dy)
                return true
            }
            val x = end.x - firstX
            val y = end.y - firstY
            if (horizontal == null) horizontal = abs(x) > abs(y)
            if (horizontal == true) {
                val step = if (x < 0) 1 else -1
                showNeighbor(step)
                v.translationX = if (index + step in items.indices) x else x / 3
                neighbor?.translationX = step * span + x
            } else if (y >= 0) {
                val fraction = (2f * y / stage.height).coerceIn(0f, 1f)
                v.translationY = y
                v.scaleX = 1f - .25f * fraction
                v.scaleY = v.scaleX
                v.alpha = 1f - fraction
            }
            return true
        }
        override fun onFling(e: MotionEvent?, end: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e == null || multiple) return false
            if (image?.zoomed == true && !details) image?.fling(vx, vy)
            else if (details && end.y - e.y > a.p(80)) a.goBack()
            else velocity = vx
            return true
        }
    }
}



private fun readFields(a: GalleryActivity, item: Media): Map<String, String> {
    val resolver = a.contentResolver
    val uri = Uri.parse(item.uri)
    var name = item.name
    var size = ""
    var width = 0
    var height = 0
    val indexed = !item.video && uri.authority == MediaStore.AUTHORITY &&
        uri.pathSegments.getOrNull(1) in setOf("images", "file")
    val local = a.canModify && indexed
    var created = item.time
    var modified = 0L
    var path = item.path
    val projection = if (indexed) arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE,
        MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.DATE_TAKEN,
        MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.RELATIVE_PATH)
        else arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    mediaOrNull {
        resolver.query(uri, projection, null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                if (indexed) {
                    width = it.getInt(2)
                    height = it.getInt(3)
                    if (created <= 0) created = mediaTime(it.getLong(4), it.getLong(5), it.getLong(6))
                    modified = mediaTime(0, it.getLong(5), 0)
                    path = it.getString(7) ?: path
                }
                if (!it.isNull(1)) size = Formatter.formatFileSize(a, it.getLong(1)).uppercase(java.util.Locale.ROOT)
            }
        }
    }
    val location = local && a.checkSelfPermission(ACCESS_MEDIA_LOCATION) == PERMISSION_GRANTED
    if (item.video) return resolver.videoDetails(a, item, name, size)
    val original = if (location) MediaStore.setRequireOriginal(uri) else uri
    fun readExif(input: Uri) = mediaOrNull { resolver.openInputStream(input)?.use { ExifInterface(it) } }
    val exif = readExif(original) ?: if (location) readExif(uri) else null
    val coordinates = FloatArray(2)
    val place = when {
        local && item.place.isNotBlank() -> item.place
        local && !location -> "没有位置信息"
        exif?.getLatLong(coordinates) == true -> "%.6f, %.6f".format(coordinates[0], coordinates[1])
        else -> "没有位置信息"
    }
    fun attr(tag: String) = exif?.getAttribute(tag).orEmpty().take(1024)
    val w = attr(ExifInterface.TAG_IMAGE_WIDTH).toIntOrNull() ?: 0
    val h = attr(ExifInterface.TAG_IMAGE_LENGTH).toIntOrNull() ?: 0
    val pixels = if (w > 0 && h > 0) detailPixels(w, h) else detailPixels(width, height)
    val date = if (created > 0) detailDate(a, created) else attr(ExifInterface.TAG_DATETIME_ORIGINAL)
    return linkedMapOf("名称" to name, "路径" to detailPath(uri.pathSegments.firstOrNull(), path), "创建时间" to date,
        "修改时间" to detailDate(a, modified),
        "ISO" to attr(ExifInterface.TAG_ISO_SPEED_RATINGS), "光圈" to attr(ExifInterface.TAG_F_NUMBER),
        "快门速度" to attr(ExifInterface.TAG_EXPOSURE_TIME), "测光模式" to attr(ExifInterface.TAG_METERING_MODE),
        "尺寸" to pixels, "大小" to size,
        "机型" to attr(ExifInterface.TAG_MODEL), "拍摄地点" to place, "描述" to attr(ExifInterface.TAG_IMAGE_DESCRIPTION))
}
