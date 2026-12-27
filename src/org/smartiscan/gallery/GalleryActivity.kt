package org.smartiscan.gallery

import android.Manifest.permission.*
import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.*
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.database.ContentObserver
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import java.util.concurrent.Executors

internal const val CROP = "com.android.camera.action.CROP"
private const val CAMERA_REVIEW = "com.android.camera.action.REVIEW"
private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
private const val WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

class GalleryActivity : Activity() {
    private val secure get() = intent.action == MediaStore.ACTION_REVIEW_SECURE
    private val wallpaper get() = intent.action == Intent.ACTION_SET_WALLPAPER || intent.action == Intent.ACTION_ATTACH_DATA
    private val picker get() = intent.action == Intent.ACTION_PICK || intent.action == Intent.ACTION_GET_CONTENT
    private val cropPick by lazy {
        @Suppress("DEPRECATION")
        val option = intent.extras?.get("crop")
        picker && (option == true || (option as? String)?.lowercase() in setOf("true", "circle") ||
            intent.getBooleanExtra("return-data", false))
    }
    private val browse get() = picker || intent.action == Intent.ACTION_MAIN ||
        (intent.data == null && (intent.action == Intent.ACTION_SET_WALLPAPER || intent.action == Intent.ACTION_VIEW))
    private val requested by lazy {
        when {
            wallpaper -> "image/*"
            cropPick && (intent.type == null || intent.type == "*/*") -> "image/*"
            intent.type == MediaStore.Images.Media.CONTENT_TYPE || intent.data == images -> "image/*"
            intent.type == MediaStore.Video.Media.CONTENT_TYPE || intent.data == videos -> "video/*"
            else -> intent.type ?: "*/*"
        }
    }
    private val types by lazy {
        intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.take(128)?.filterNotNull().orEmpty()
    }
    private val permissions by lazy {
        mediaTypes(requested, types).map { if (it == "image") READ_MEDIA_IMAGES else READ_MEDIA_VIDEO }
    }
    internal val selectionKind get() = when (permissions.singleOrNull()) {
        READ_MEDIA_IMAGES -> "图片"
        READ_MEDIA_VIDEO -> "视频"
        else -> "照片和视频"
    }
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val refresh = Runnable { reload() }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(refresh)
            if (observing) handler.postDelayed(refresh, 250)
        }
    }
    private val off = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { finish() }
    }
    internal var foreground = false
        private set
    private var observing = false
    private var signal: CancellationSignal? = null
    private var browser: Browser? = null
    private var preview: Preview? = null
    private var cropPage: CropPage? = null
    private var cropping = false
    private var editor: EditorPage? = null
    private var pendingLocation: Media? = null
    internal val canModify get() = browser != null && !secure && !picker && !wallpaper
    internal fun background(task: () -> Unit) { worker.execute(task) }
    internal fun active(page: CropPage) = cropPage === page && !isFinishing && !isDestroyed
    private var asked = false
    private val prefs by lazy { getSharedPreferences("albums", MODE_PRIVATE) }
    private fun archived() = prefs.getStringSet(ARCHIVE, emptySet()).orEmpty()
    private fun granted(permission: String) = checkSelfPermission(permission) == PERMISSION_GRANTED

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.decorView.setBackgroundColor(Color.BLACK)
        window.decorView.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { goBack() }
        if (secure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setShowWhenLocked(true)
            setRecentsScreenshotEnabled(false)
            registerReceiver(off, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        }
        if (browse) {
            if (permissions.isEmpty() || (cropPick && READ_MEDIA_IMAGES !in permissions)) return finish()
            asked = state?.getBoolean("asked") == true
            browser = Browser(this, picker || wallpaper, picker && !cropPick &&
                intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false), prefs, state)
            setContentView(browser!!.root)
        } else {
            if (intent.action !in listOf(CROP, CAMERA_REVIEW, MediaStore.ACTION_REVIEW,
                    MediaStore.ACTION_REVIEW_SECURE, Intent.ACTION_VIEW, Intent.ACTION_ATTACH_DATA)) return finish()
            openIncoming()
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("asked", asked)
        browser?.save(out)
    }

    // Never use the gallery's own library access as authority for a caller-provided URI.
    private fun allowed(uri: Uri, mode: Int): Boolean {
        if (uri.scheme != "content" || uri.authority.isNullOrBlank()) return false
        // The launch snapshot is taken under the WM lock and cannot consult
        // providers such as MediaStore that check individual rows.
        return try {
            val uid = initialCaller.uid
            if (uid >= 0) checkContentUriPermissionFull(uri, -1, uid, mode) == PERMISSION_GRANTED &&
                checkContentUriPermissionFull(uri, android.os.Process.myPid(), android.os.Process.myUid(), mode) == PERMISSION_GRANTED
            else initialCaller.checkContentUriPermission(uri, mode) == PERMISSION_GRANTED
        }
        catch (_: Exception) { false }
    }

    private fun openIncoming() {
        val first = intent.data ?: return finish()
        val uris = linkedSetOf(first)
        if (secure) {
            if (intent.flags and READ == 0) return finish()
            intent.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris.add(it) }
            }
        }
        worker.execute {
            val items = uris.mapNotNull { uri ->
                if (Thread.interrupted()) return@execute
                if (!allowed(uri, READ)) return@mapNotNull null
                val mime = try { contentResolver.getType(uri) ?: intent.type } catch (_: Exception) { null }
                if (mime == null || !(mime.startsWith("image/") || mime.startsWith("video/"))) null
                else Media(uri.toString(), mime, 0, "", "", 0, false, false, 0)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    items.firstOrNull()?.uri != first.toString() -> finish()
                    wallpaper || intent.action == CROP -> if (items.first().video) finish() else crop(first)
                    else -> showPreview(items, 0)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        if (browser == null && !cropping) preview?.resume()
        if (browser == null || isFinishing) return
        if (!asked && permissions.none(::granted) && !granted(READ_MEDIA_VISUAL_USER_SELECTED)) {
            requestMedia()
        } else if (!cropping) reload()
    }
    internal fun requestMedia() {
        asked = true
        requestPermissions((permissions + READ_MEDIA_VISUAL_USER_SELECTED).toTypedArray(), 10)
    }
    override fun onStart() {
        super.onStart()
        if (browser != null) {
            observing = true
            contentResolver.registerContentObserver(Uri.parse("content://media/"), true, observer)
        }
    }
    override fun onPause() {
        foreground = false
        preview?.pause()
        if (secure) { preview?.close(); finish() }
        super.onPause()
    }
    override fun onStop() {
        if (observing) {
            observing = false
            contentResolver.unregisterContentObserver(observer)
            handler.removeCallbacks(refresh)
            signal?.cancel()
            browser?.suspendViews()
            preview?.suspendViews()
        }
        super.onStop()
    }
    override fun onDestroy() {
        if (secure) unregisterReceiver(off)
        editor?.close()
        preview?.close()
        browser?.close()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun reload() {
        if (!observing || cropping) return
        signal?.cancel()
        val token = CancellationSignal().also { signal = it }
        val partial = granted(READ_MEDIA_VISUAL_USER_SELECTED)
        val collections = permissions.filter { partial || granted(it) }.map { if (it == READ_MEDIA_IMAGES) images else videos }
        val offer = permissions.any { !granted(it) }
        val hidden = archived()
        worker.execute {
            val data = try { contentResolver.index(collections, requested, types, !picker && !wallpaper, token) }
                catch (_: OperationCanceledException) { return@execute }
                catch (_: Exception) { null }
            val lib = Library(data.orEmpty(), hidden)
            runOnUiThread {
                if (token.isCanceled || isDestroyed || !observing || cropping) return@runOnUiThread
                browser?.update(lib, offer, data == null)
                preview?.let { viewer ->
                    if (!viewer.stillAllowed(lib)) {
                        viewer.close()
                        preview = null
                        setContentView(browser!!.root)
                    }
                }
            }
        }
    }
    private fun restoreBrowser() {
        if (browser!!.root.parent == null) setContentView(browser!!.root)
        reload()
    }

    internal fun archive(album: Album) {
        if (album.system) return
        val old = archived()
        val remove = album.key in old
        AlertDialog.Builder(this).setTitle(album.title).setItems(arrayOf(if (remove) "取消收纳" else "收纳此相册")) { _, _ ->
            val next = if (remove) old - album.key else old + album.key
            prefs.edit().putStringSet(ARCHIVE, next).apply()
            reload()
        }.show()
    }
    internal fun choose(items: List<Media>) {
        if (items.isEmpty()) return
        if (items.size > 2000) return message("选择的文件过多，请分批选择")
        val uris = items.map { Uri.parse(it.uri) }
        if (wallpaper || cropPick) return crop(uris.first())
        val result = Intent().addFlags(READ)
        if (uris.size == 1) result.setDataAndType(uris.first(), items.first().mime)
        result.clipData = clips(uris)
        setResult(RESULT_OK, result)
        finish()
    }
    private fun clips(uris: List<Uri>) = ClipData.newRawUri(null, uris.first()).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    internal fun share(items: List<Media>) {
        if (secure) return
        if (items.size > SHARE_LIMIT) return message("一次最多支持分享100个文件")
        val type = shareType(items) ?: return
        val uris = ArrayList(items.map { Uri.parse(it.uri) })
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.type = type
        send.clipData = clips(uris)
        try { startActivity(Intent.createChooser(send.addFlags(READ), "分享")) }
        catch (_: Exception) { message("无法分享") }
    }
    internal fun showPreview(items: List<Media>, index: Int) {
        preview = Preview(this, items, index, secure)
        setContentView(preview!!.root)
    }
    internal fun change(items: List<Media>, erase: Boolean = false) {
        if (secure || browser == null || picker || wallpaper || items.isEmpty()) return
        val trash = items.first().trashed
        if (items.any { it.trashed != trash } || (erase && !trash)) return
        if (items.size > 2000) return message("一次最多可操作 2000 个文件，请分批选择")
        val action = if (erase) "彻底删除" else if (trash) "恢复" else "删除"
        AlertDialog.Builder(this).setMessage(action + "选中的 " + items.size + " 个文件？")
            .setNegativeButton("取消", null).setPositiveButton(action) { _, _ ->
                try {
                    val uris = items.map { Uri.parse(it.uri) }
                    val request = if (erase) MediaStore.createDeleteRequest(contentResolver, uris)
                        else MediaStore.createTrashRequest(contentResolver, uris, !trash)
                    startIntentSenderForResult(request.intentSender, 11, null, 0, 0, 0)
                } catch (_: Exception) { message("无法" + action) }
            }.show()
    }
    @Deprecated("Platform result callback")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 14) {
            val item = pendingLocation
            pendingLocation = null
            if (result == RESULT_OK && item != null) showLocationEditor(item)
            return
        }
        if (result != RESULT_OK) return
        if (code == 11) browser?.unselect()
        if (code == 11 || code == 12) reload()
    }
    internal fun message(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    internal fun goBack() {
        when {
            editor != null -> editor?.back()
            cropping -> cancelCrop()
            preview?.back() == true -> Unit
            preview != null && browser != null -> {
                preview?.close()
                preview = null
                restoreBrowser()
            }
            browser?.back() != true -> finish()
        }
    }
    internal fun editLocation(item: Media) {
        if (secure || !canModify || item.video || item.trashed || Uri.parse(item.uri).authority != MediaStore.AUTHORITY) return
        if (item.mime !in setOf("image/jpeg", "image/png", "image/webp")) {
            message("此图片格式不支持编辑拍摄地点")
            return
        }
        if (!granted(ACCESS_MEDIA_LOCATION)) {
            pendingLocation = item
            requestPermissions(arrayOf(ACCESS_MEDIA_LOCATION), 13)
            return
        }
        val uri = Uri.parse(item.uri)
        if (checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(), WRITE) != PERMISSION_GRANTED) {
            try {
                pendingLocation = item
                val request = MediaStore.createWriteRequest(contentResolver, listOf(uri))
                startIntentSenderForResult(request.intentSender, 14, null, 0, 0, 0)
            } catch (_: Exception) {
                pendingLocation = null
                message("无法请求图片写入授权")
            }
            return
        }
        showLocationEditor(item)
    }

    private fun showLocationEditor(item: Media) {
        val uri = Uri.parse(item.uri)
        background {
            val point = mediaOrNull {
                contentResolver.openFileDescriptor(MediaStore.setRequireOriginal(uri), "r")?.use { fd ->
                    val exif = android.media.ExifInterface(fd.fileDescriptor)
                    val pair = FloatArray(2)
                    if (exif.getLatLong(pair)) GeoPoint(pair[0].toDouble(), pair[1].toDouble()) else null
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val latitude = EditText(this).apply {
                    hint = "纬度（-90 至 90）"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                    point?.let { setText(it.latitude.toString()) }
                }
                val longitude = EditText(this).apply {
                    hint = "经度（-180 至 180）"
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                    point?.let { setText(it.longitude.toString()) }
                }
                val fields = column().apply {
                    setPadding(p(32), p(12), p(32), 0)
                    addView(latitude, -1, p(100))
                    addView(longitude, -1, p(100))
                }
                AlertDialog.Builder(this).setTitle("编辑拍摄地点")
                    .setMessage("输入坐标，清空两项可移除地点信息。")
                    .setView(fields)
                    .setNegativeButton("取消", null)
                    .setPositiveButton("保存", null)
                    .show().also { dialog ->
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            val lat = latitude.text.toString().trim()
                            val lon = longitude.text.toString().trim()
                            val next = if (lat.isEmpty() && lon.isEmpty()) null else GeoPoint.parse(lat, lon)
                            if ((lat.isNotEmpty() || lon.isNotEmpty()) && next == null) {
                                message("请输入有效的纬度和经度")
                                return@setOnClickListener
                            }
                            dialog.dismiss()
                            background {
                                val saved = mediaOrNull {
                                    contentResolver.openFileDescriptor(uri, "rw")?.use { fd ->
                                        val exif = android.media.ExifInterface(fd.fileDescriptor)
                                        if (next == null) {
                                            listOf(android.media.ExifInterface.TAG_GPS_LATITUDE,
                                                android.media.ExifInterface.TAG_GPS_LATITUDE_REF,
                                                android.media.ExifInterface.TAG_GPS_LONGITUDE,
                                                android.media.ExifInterface.TAG_GPS_LONGITUDE_REF,
                                                android.media.ExifInterface.TAG_GPS_ALTITUDE,
                                                android.media.ExifInterface.TAG_GPS_ALTITUDE_REF,
                                                android.media.ExifInterface.TAG_GPS_DATESTAMP,
                                                android.media.ExifInterface.TAG_GPS_TIMESTAMP,
                                                android.media.ExifInterface.TAG_GPS_PROCESSING_METHOD,
                                                android.media.ExifInterface.TAG_GPS_SPEED,
                                                android.media.ExifInterface.TAG_GPS_SPEED_REF,
                                                android.media.ExifInterface.TAG_GPS_TRACK,
                                                android.media.ExifInterface.TAG_GPS_TRACK_REF).forEach { exif.setAttribute(it, null) }
                                        } else {
                                            exif.setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE,
                                                exifCoordinate(kotlin.math.abs(next.latitude)))
                                            exif.setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE_REF,
                                                if (next.latitude < 0) "S" else "N")
                                            exif.setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE,
                                                exifCoordinate(kotlin.math.abs(next.longitude)))
                                            exif.setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE_REF,
                                                if (next.longitude < 0) "W" else "E")
                                        }
                                        exif.saveAttributes()
                                        true
                                    } ?: false
                                } == true
                                runOnUiThread {
                                    if (saved) {
                                        message("拍摄地点已更新")
                                        preview?.refreshDetails()
                                    } else message("无法保存拍摄地点")
                                }
                            }
                        }
                    }
            }
        }
    }

    private fun exifCoordinate(value: Double): String {
        val degrees = kotlin.math.floor(value).toInt()
        val minutesValue = (value - degrees) * 60.0
        val minutes = kotlin.math.floor(minutesValue).toInt()
        val seconds = (minutesValue - minutes) * 60.0
        return "${degrees}/1,${minutes}/1,${(seconds * 1_000_000).toLong()}/1000000"
    }
    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        if (code == 13) {
            val item = pendingLocation
            pendingLocation = null
            if (results.firstOrNull() == PERMISSION_GRANTED && item != null) editLocation(item)
            else preview?.refreshDetails()
        }
    }
    internal fun favorite(item: Media) {
        if (!canModify || item.trashed) return
        try {
            val request = MediaStore.createFavoriteRequest(contentResolver, listOf(Uri.parse(item.uri)), !item.favorite)
            startIntentSenderForResult(request.intentSender, 12, null, 0, 0, 0)
        } catch (_: Exception) { message("无法更改收藏状态") }
    }
    internal fun edit(item: Media, angle: Int) {
        if (secure || preview == null || item.video || item.trashed || cropping) return
        cropping = true
        signal?.cancel()
        preview?.pause()
        editor = EditorPage(this, item, angle)
        setContentView(editor!!.root)
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }
    internal fun finishEditor() {
        editor?.close()
        editor = null
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_DEFAULT
            show(WindowInsets.Type.systemBars())
        }
        cancelCrop()
        if (browser == null) preview?.resume()
    }
    private var settingWallpaper = false
    internal fun setBackgroundImage(item: Media) {
        if (secure || preview == null) return
        settingWallpaper = true
        crop(Uri.parse(item.uri))
    }
    internal fun cancelCrop() {
        if (cropPage?.saving == true) return
        cropPage = null
        cropping = false
        settingWallpaper = false
        when {
            preview != null -> {
                if (preview!!.root.parent == null) setContentView(preview!!.root)
                reload()
            }
            browser != null -> restoreBrowser()
            else -> finish()
        }
    }
    internal fun cropComplete(result: Intent) {
        if (preview != null) {
            message(if (settingWallpaper) "壁纸已设置" else "已保存至相册")
            cancelCrop()
            return
        }
        setResult(RESULT_OK, result)
        finish()
    }
    private fun crop(uri: Uri) {
        if (secure) return finish()
        if (cropping) return
        cropping = true
        if (wallpaper || settingWallpaper) {
            AlertDialog.Builder(this).setItems(arrayOf("锁屏壁纸", "桌面壁纸")) { _, i ->
                renderCrop(uri, if (i == 0) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM)
            }.setOnCancelListener { cancelCrop() }.show()
        } else renderCrop(uri, 0)
    }
    private var cropId = 0
    private fun renderCrop(uri: Uri, target: Int) {
        val output = if (target != 0) null else intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)
        val needsOutput = target == 0 && intent.hasExtra(MediaStore.EXTRA_OUTPUT)
        val id = ++cropId
        background {
            val valid = !needsOutput || (output != null && output != uri && intent.flags and WRITE != 0 &&
                intent.clipData?.let { clip -> (0 until clip.itemCount).any { clip.getItemAt(it).uri == output } } == true &&
                allowed(output, WRITE))
            runOnUiThread {
                if (isFinishing || isDestroyed || !cropping || id != cropId) return@runOnUiThread
                if (!valid) return@runOnUiThread finish()
                cropPage = CropPage(this, uri, target, output)
                setContentView(cropPage!!.root)
            }
        }
    }
}
