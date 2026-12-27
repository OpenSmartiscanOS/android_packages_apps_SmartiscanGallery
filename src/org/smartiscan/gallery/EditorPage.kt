package org.smartiscan.gallery

import android.app.AlertDialog
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputFilter
import android.view.*
import android.widget.*
import android.widget.LinearLayout.LayoutParams as LP
import org.smartiscan.sdk.theme.ThemeManager

internal enum class Tool(val title: String) {
    BASE("基础调整"), FILTER("照片滤镜"), LEVEL("水平调节"), CROP("画布裁剪"), DRAW("涂鸦")
}

internal class EditorPage(private val a: GalleryActivity, private val item: Media, angle: Int) {
    val root = a.column().apply { setBackgroundColor(Color.BLACK) }
    private val surface = EditSurface(a, ::mark)
    private val stage = FrameLayout(a)
    private val bottom = a.column()
    private val toolbar = a.bar(true)
    private val title = a.bar()
    private val themes = ThemeManager.from(a)
    private val listener = ThemeManager.ThemeListener { theme() }
    private val uri = Uri.parse(item.uri)
    private lateinit var source: Bitmap
    private lateinit var small: Bitmap
    private lateinit var history: EditHistory
    private val current get() = history.current
    private var mode = Tool.BASE
    private var adjustment = Adjustment.EXPOSURE
    private var level = Level()
    private var crop: CropView? = null
    private var ratio = 0
    private var ink = Ink.PEN
    private var saving = false
    @Volatile private var serial = 0
    @Volatile private var closed = false
    private var rendered: PhotoEdits? = null
    private var waiting: Tool? = null

    init {
        root.addView(a.label("正在载入…"), -1, -1)
        themes.addListener(a.mainExecutor, listener)
        a.background {
            val images = mediaOrNull {
                val photo = a.contentResolver.readPhoto(uri)
                val size = bounded(photo.width, photo.height, OUTPUT_PIXELS)
                val full = Bitmap.createScaledBitmap(photo, size.width, size.height, true)
                val preview = bounded(size.width, size.height, 1_200_000, 1440, 1440)
                full to Bitmap.createScaledBitmap(full, preview.width, preview.height, true)
            }
            a.runOnUiThread {
                if (closed) return@runOnUiThread
                if (images == null) {
                    a.message("无法读取图片")
                    return@runOnUiThread a.finishEditor()
                }
                source = images.first
                small = images.second
                history = EditHistory(PhotoEdits(Dimensions(source.width, source.height)))
                history.commit(current.add(Level((360 - angle) / 90 % 4)))
                surface.image = small
                rendered = history.original
                root.removeAllViews()
                root.addView(title, -1, a.p(120))
                root.addView(stage, LP(-1, 0, 1f))
                root.addView(bottom, -1, -2)
                root.addView(toolbar, -1, a.p(120))
                title.addView(button(EditorAction.CANCEL, ::back), a.p(120), -1)
                title.fill(Space(a))
                title.addView(button(EditorAction.SHARE) { export(true) }, a.p(180), -1)
                title.addView(button(EditorAction.DONE) { export(false) }.apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(0xff345080.toInt(), 0xff203660.toInt())).apply { cornerRadius = a.p(13).toFloat() }
                }, a.p(90), a.p(72))
                title.setPadding(0, 0, a.p(15), 0)
                theme()
                show(Tool.BASE)
                preview(current)
            }
        }
    }
    fun close() {
        closed = true
        serial++
        themes.removeListener(listener)
    }
    private fun theme() {
        val themed = themes.getDrawable("app.gallery.editor.toolbar.bg")
        if (themed is BitmapDrawable) themed.tileModeX = Shader.TileMode.REPEAT
        toolbar.background = themed ?: GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xff292929.toInt(), 0xff080808.toInt())
        )
    }
    private fun button(icon: EditorAction, action: () -> Unit) = EditorIcon(a, icon, 0xffbababa.toInt()).apply {
        contentDescription = icon.title
        setOnClickListener { if (!saving) action() }
    }

    private fun preview(edits: PhotoEdits) {
        val ticket = ++serial
        if (edits == rendered) return
        a.background {
            fun stale() = ticket != serial || closed
            if (stale()) return@background
            val image = mediaOrNull { renderEdits(small, history.original.size, edits, ::stale) }
            a.runOnUiThread {
                if (stale()) return@runOnUiThread
                if (image == null) {
                    waiting = null
                    a.message("无法生成预览")
                    return@runOnUiThread
                }
                surface.image = image
                rendered = edits
                if (edits == current) waiting?.let { show(it) }
            }
        }
    }
    private fun commit(edits: PhotoEdits) {
        if (edits.layers.size > 128) {
            a.message("编辑步骤过多，请先保存副本")
            preview(current)
            return
        }
        waiting = null
        history.commit(edits)
        preview(current)
    }
    private fun show(tool: Tool) {
        if (saving) return
        if (tool in listOf(Tool.CROP, Tool.LEVEL, Tool.DRAW) && current != rendered) {
            waiting = tool
            return
        }
        waiting = null
        mode = tool
        root.setPadding(0, a.p(120), 0, 0)
        title.visibility = if (tool == Tool.CROP || tool == Tool.LEVEL) View.GONE else View.VISIBLE
        stage.removeAllViews()
        bottom.removeAllViews()
        toolbar.removeAllViews()
        surface.tool = if (mode == Tool.DRAW) ink else null
        surface.straighten = if (mode == Tool.LEVEL) level else null
        surface.sourceWidth = current.size.width
        if (mode == Tool.CROP) {
            val view = CropView(a, current.size.width.toFloat() / current.size.height, true)
            view.setSource(checkNotNull(surface.image))
            crop = view
            stage.addView(view, -1, -1)
            ratios()
        } else {
            crop = null
            stage.addView(surface, -1, -1)
            when (mode) {
                Tool.BASE -> base()
                Tool.LEVEL -> straighten()
                Tool.FILTER -> filters()
                Tool.DRAW -> drawing()
                else -> Unit
            }
        }
        controls()
    }
    private fun controls() {
        toolbar.removeAllViews()
        if (mode == Tool.CROP || mode == Tool.LEVEL) {
            toolbar.addView(button(EditorAction.CANCEL, ::back), a.p(198), -1)
            toolbar.fill(Space(a))
            toolbar.addView(button(EditorAction.APPLY) {
                val op = crop?.cut(current.size) ?: level
                commit(current.add(op))
                show(Tool.BASE)
            }, a.p(198), -1)
        } else if (mode == Tool.DRAW) {
            toolbar.addView(button(EditorAction.UNDO) { history.undo(); surface.sourceWidth = current.size.width; preview(current); controls() }.apply {
                isEnabled = history.canUndo; alpha = if (isEnabled) 1f else .3f
            }, a.p(120), -1)
            toolbar.addView(button(EditorAction.REDO) { history.redo(); surface.sourceWidth = current.size.width; preview(current); controls() }.apply {
                isEnabled = history.canRedo; alpha = if (isEnabled) 1f else .3f
            }, a.p(120), -1)
        } else {
            Tool.entries.forEachIndexed { i, tool ->
                toolbar.fill(EditorIcon(a, tool, if (tool == mode) 0xffc4c4c4.toInt() else 0xff525252.toInt()).apply {
                    contentDescription = tool.title
                    isSelected = tool == mode
                    setPadding(if (i > 2) a.p((i - 2) * 9) else 0, 0, if (i < 2) a.p((2 - i) * 9) else 0, 0)
                    setOnClickListener {
                        level = Level()
                        ratio = 0
                        show(tool)
                    }
                })
            }
        }
    }
    private fun tile(symbol: String, caption: String, selected: Boolean, adjustment: Adjustment? = null, action: () -> Unit) = a.column().apply {
        gravity = Gravity.CENTER
        val color = if (selected) gold else 0xffdddddd.toInt()
        val icon = if (adjustment == null) a.label(symbol, 51).apply { setTextColor(color) }
            else EditorIcon(a, adjustment, if (selected) gold else Color.LTGRAY)
        addView(icon, -1, a.p(80))
        addView(a.label(caption, 23).apply { setTextColor(color); translationY = -a.p(3).toFloat() }, -1, a.p(45))
        contentDescription = caption
        isSelected = selected
        setOnClickListener { if (!saving) action() }
    }
    private fun base() {
        val key = adjustment
        bottom.addView(EditRuler(a, key.minimum, 100, current.tone[key]) { value, final ->
            if (!saving) {
                val next = current.copy(tone = current.tone.with(key, value))
                if (final) { commit(next); baseIcons() } else preview(next)
            }
        }.apply { contentDescription = key.title + "调节" }, -1, a.p(150))
        baseIcons()
    }
    private fun baseIcons() {
        if (bottom.childCount > 1) bottom.removeViewAt(1)
        val row = LinearLayout(a)
        for (key in Adjustment.entries) {
            val view = tile("", key.title, adjustment == key, key) {
                adjustment = key
                show(Tool.BASE)
            }
            view.addView(a.label(if (current.tone[key] == 0) "○" else "●", 34).apply {
                setTextColor(if (current.tone[key] == 0) Color.DKGRAY else gold)
                translationY = -a.p(7).toFloat()
            }, -1, a.p(35))
            view.setOnLongClickListener {
                if (!saving) { commit(current.copy(tone = current.tone.with(key, 0))); show(Tool.BASE) }
                true
            }
            row.fill(view)
        }
        bottom.addView(row, -1, a.p(180))
    }
    private fun filters() {
        val row = LinearLayout(a)
        Look.entries.forEach { look ->
            row.fill(tile("◉", look.title, look == current.tone.look) {
                commit(current.copy(tone = current.tone.copy(look = look)))
                show(Tool.FILTER)
            })
        }
        bottom.addView(row, -1, a.p(180))
    }
    private fun ratios() {
        val row = LinearLayout(a)
        val options = listOf("原始", "自定义", "1:1", "2:3", "3:2", "3:4", "4:3", "4:5", "5:4", "16:9", "9:16")
        options.forEachIndexed { i, name ->
            val aspect = when (i) {
                0 -> current.size.width.toFloat() / current.size.height
                1 -> 0f
                else -> name.substringBefore(':').toFloat() / name.substringAfter(':').toInt()
            }
            row.addView(tile(when { i == 1 -> "⛶"; aspect > 1 -> "▭"; aspect < 1 -> "▯"; else -> "□" }, name, ratio == i) {
                ratio = i
                crop?.ratio(aspect)
                for (n in 0 until row.childCount) {
                    val option = row.getChildAt(n) as LinearLayout
                    option.isSelected = n == ratio
                    for (k in 0..1) (option.getChildAt(k) as TextView).setTextColor(if (n == ratio) gold else Color.LTGRAY)
                }
            }, a.p(135), -1)
        }
        bottom.addView(HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            addView(row, -2, -1)
        }, -1, a.p(180))
    }
    private fun straighten() {
        val row = LinearLayout(a)
        row.addView(button(EditorAction.ROTATE) { level = level.rotate(); surface.straighten = level }, a.p(140), -1)
        row.fill(EditRuler(a, -45, 45, level.degrees) { value, _ ->
            level = level.copy(degrees = value)
            surface.straighten = level
        }.apply { contentDescription = "校平" })
        row.addView(button(EditorAction.FLIP) {
            level = level.mirror()
            surface.straighten = level
            bottom.removeAllViews()
            straighten()
        }, a.p(140), -1)
        bottom.addView(row, -1, a.p(150))
    }
    private fun drawing() {
        val row = LinearLayout(a)
        for (tool in Ink.entries) {
            row.fill(EditorIcon(a, tool, if (ink == tool) gold else Color.LTGRAY).apply {
                contentDescription = tool.title
                isSelected = ink == tool
                setOnClickListener {
                    if (saving) return@setOnClickListener
                    if (ink == tool && tool != Ink.MOSAIC) brush()
                    ink = tool
                    surface.tool = tool
                    this@EditorPage.bottom.removeAllViews()
                    drawing()
                }
            })
        }
        bottom.addView(row, -1, a.p(180))
    }
    private fun brush() {
        val colors = listOf(Color.RED, gold, Color.GREEN, Color.CYAN, Color.BLUE, Color.WHITE, Color.BLACK)
        AlertDialog.Builder(a).setTitle("画笔").setItems(arrayOf("红色", "黄色", "绿色", "青色", "蓝色", "白色", "黑色", "细", "中", "粗")) { _, i ->
            if (i < colors.size) surface.color = colors[i] else surface.weight = listOf(5, 10, 20)[i - colors.size]
        }.show()
    }
    private fun mark(mark: Mark) {
        if (saving) return
        fun add(layer: Mark) { commit(current.add(layer)); controls() }
        if (mark.tool != Ink.TEXT && mark.tool != Ink.TAG) return add(mark)
        val input = EditText(a).apply { setSingleLine(); filters = arrayOf(InputFilter.LengthFilter(80)) }
        AlertDialog.Builder(a).setTitle(mark.tool.title).setView(input).setNegativeButton("取消", null)
            .setPositiveButton("确定") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) add(mark.copy(text = text))
            }.show()
    }
    fun back() {
        if (saving) return
        if (!::history.isInitialized) return a.finishEditor()
        if (waiting != null) { waiting = null; return }
        if (mode != Tool.BASE) return show(Tool.BASE)
        if (current == history.original) return a.finishEditor()
        AlertDialog.Builder(a).setMessage("要舍弃未保存的更改吗？").setNegativeButton("取消", null)
            .setPositiveButton("舍弃") { _, _ -> a.finishEditor() }.show()
    }
    private fun export(share: Boolean) {
        if (saving) return
        val edits = current
        val original = history.original.size
        saving = true
        title.alpha = .5f
        val png = item.mime == "image/png" || source.hasAlpha()
        a.background {
            val result = mediaOrNull {
                val bitmap = renderEdits(source, original, edits) { closed }
                try {
                    check(!closed)
                    if (share) GalleryFileProvider.publish(a, bitmap, png) else a.contentResolver.publishEdit(bitmap, png)
                } finally { bitmap.recycle() }
            }
            a.runOnUiThread {
                if (closed) return@runOnUiThread
                title.alpha = 1f
                saving = false
                when {
                    result == null -> a.message("无法保存图片")
                    share && a.foreground -> a.share(listOf(item.copy(uri = result.toString(), mime = if (png) "image/png" else "image/jpeg")))
                    !share -> { a.message("已保存至相册"); a.finishEditor() }
                }
            }
        }
    }
}
