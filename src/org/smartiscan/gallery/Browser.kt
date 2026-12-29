package org.smartiscan.gallery

import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.*
import android.util.TypedValue
import android.view.*
import android.widget.*
import android.widget.LinearLayout.LayoutParams as LP
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun GalleryActivity.p(value: Int) = Design.px(this, value.toFloat())
internal fun GalleryActivity.label(value: String, size: Int = 34, click: (() -> Unit)? = null) = TextView(this).apply {
    text = value
    setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(context, size.toFloat()))
    setTextColor(0xffeeeeee.toInt())
    gravity = Gravity.CENTER
    setSingleLine()
    ellipsize = TextUtils.TruncateAt.END
    if (click != null) setOnClickListener { click() }
}
internal fun GalleryActivity.bar(bottom: Boolean = false) = LinearLayout(this).apply {
    gravity = Gravity.CENTER
    val key = if (bottom) "tabbar" else "titlebar"
    val strip = ThemeManager.from(context).getDrawable("app.gallery.$key.bg")
    background = (strip as? BitmapDrawable)?.apply { tileModeX = Shader.TileMode.REPEAT }
        ?: strip ?: GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xff222222.toInt(), 0xff111111.toInt()))
}
internal fun GalleryActivity.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun LinearLayout.fill(view: View) = addView(view, LP(0, -1, 1f))

internal class Browser(private val a: GalleryActivity, private val pick: Boolean, private val multi: Boolean,
                       private val prefs: SharedPreferences, state: Bundle?) {
    val root = a.column()
    private val top = a.column()
    private val bottom = a.column()
    private val thumbs = Thumbnails(a.contentResolver)
    private val tabs = listOf("所有文件", "所有相册", "搜索")
    private val list = ScrollListView(a).apply { divider = null }
    private var lib = Library(emptyList(), emptySet())
    private var tab = state?.getInt("tab") ?: 0
    private var album = state?.getString("album")
    private var filter = if (pick) Filter.ALL else Filter.entries.getOrNull(prefs.getInt("filter", 0)) ?: Filter.ALL
    private var query = state?.getString("search").orEmpty()
    private var selecting = state?.getBoolean("selecting") ?: pick
    private val selected = state?.getStringArrayList("selection").orEmpty().toMutableSet()
    private var offer = false
    private var failed = false
    private var visible = emptyList<Media>()
    private var position = state?.getInt("position") ?: 0
    private var offset = state?.getInt("offset") ?: 0
    private var newDestination: String? = state?.getString("destination")
    private val positions = mutableMapOf<String, Pair<Int, Int>>()
    private var suspendedAnchor: String? = null
    private val page get() = album ?: when {
        newDestination != null -> "new-album"
        tab == 0 -> "files-$filter"
        else -> tabs[tab]
    }
    private fun anchor() = adapter.rows.getOrNull(position)?.takeIf { it.count > 0 }
        ?.let { visible.getOrNull(it.start)?.placeKey }
    private val adapter = Rows()
    private val themes = ThemeManager.from(a)
    private val listener = ThemeManager.ThemeListener { remember(); list.applyTheme(themes); render() }
    init {
        root.addView(top, -1, -2)
        root.addView(list, LP(-1, 0, 1f))
        root.addView(bottom, -1, -2)
        list.applyTheme(themes)
        list.adapter = adapter
        list.setRecyclerListener { row -> (row as? Tiles)?.clear() }
        themes.addListener(a.mainExecutor, listener)
    }
    private fun remember() {
        if (list.childCount == 0 || adapter.count == 0) return
        position = list.firstVisiblePosition
        offset = list.getChildAt(0).top
        positions[page] = position to offset
    }
    fun save(out: Bundle) {
        remember()
        out.putString("destination", newDestination)
        out.putInt("tab", tab)
        out.putString("album", album)
        out.putString("search", query)
        // Large selections must not overflow the saved-state Binder transaction.
        out.putBoolean("selecting", pick || (selecting && selected.size <= 2000))
        if (selected.size <= 2000) out.putStringArrayList("selection", ArrayList(selected))
        out.putInt("position", position)
        out.putInt("offset", offset)
    }
    fun update(data: Library, request: Boolean, error: Boolean) {
        remember()
        val anchor = suspendedAnchor ?: anchor()
        suspendedAnchor = null
        val oldAlbum = album
        lib = data
        offer = request
        failed = error
        if (album != null && album !in data.byKey) {
            album = null
            selecting = pick
            if (!pick) selected.clear()
        }
        if (selected.isNotEmpty()) selected.retainAll((if (album == TRASH) data.trash else data.files).mapTo(hashSetOf()) { it.uri })
        if (album != oldAlbum) {
            position = positions[page]?.first ?: 0
            offset = positions[page]?.second ?: 0
        }
        render(anchor.takeIf { album == oldAlbum })
    }
    fun suspendViews() {
        remember()
        suspendedAnchor = anchor() ?: suspendedAnchor
        thumbs.reset()
        lib = Library(emptyList(), emptySet())
        visible = emptyList()
        adapter.rows = emptyList()
        adapter.notifyDataSetInvalidated()
    }
    fun close() { themes.removeListener(listener); thumbs.close() }
    private fun navigate(change: () -> Unit) {
        remember()
        change()
        val previous = positions[page]
        position = previous?.first ?: 0
        offset = previous?.second ?: 0
        render()
    }
    fun places() = lib.places
    fun unselect() {
        navigate {
            if (newDestination != null) tab = 1
            newDestination = null
            selected.clear()
            selecting = pick
        }
    }
    fun move(items: List<Media>) {
        if (items.isEmpty() || !a.canModify) return
        if (items.map { it.bucket.substringBefore(':') }.distinct().size != 1) {
            return a.message("请分别移动不同存储设备上的文件")
        }
        val destination = newDestination
        if (destination != null) return a.move(items, destination)
        val paths = lib.destinations(items)
        android.app.AlertDialog.Builder(a).setTitle("移动到")
            .setItems((listOf("新建相册") + paths).toTypedArray()) { _, index ->
                if (index == 0) a.newAlbum(lib.files) { a.move(items, it) }
                else a.move(items, paths[index - 1])
            }.show()
    }
    fun back(): Boolean {
        when {
            selecting && !pick -> unselect()
            album != null -> navigate { album = if (lib.collected.any { it.key == album }) ARCHIVE else null }
            else -> return false
        }
        return true
    }
    private fun chosen() = (if (album == TRASH) lib.trash else lib.files).filter { it.uri in selected }
    private fun controls() = with(a) {
        val cursor = (top.findFocus() as? EditText)?.selectionStart
        top.removeAllViews()
        bottom.removeAllViews()
        if (pick) top.addView(label("请勾选要选择的" + selectionKind, 40), -1, p(120))
        val title = lib.byKey[album]?.title ?: tabs[tab]
        val header = bar()
        top.addView(header, -1, p(120))
        when {
            tab == 2 && !selecting -> header.fill(EditText(a).apply {
                hint = "搜索"
                setText(query)
                if (cursor != null) {
                    requestFocus()
                    setSelection(cursor.coerceIn(0, query.length))
                }
                setSingleLine()
                setPadding(p(40), 0, p(40), 0)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, p(38).toFloat())
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun afterTextChanged(s: Editable?) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        query = s.toString()
                        rebuild()
                        list.setSelection(0)
                    }
                })
            })
            else -> {
                val left = when { album != null -> "←"; selecting -> "×"; else -> "" }
                when {
                    left.isEmpty() -> header.addView(Space(a), p(120), -1)
                    album != null -> header.addView(PreviewButton(a, PhotoAction.BACK) { back() }, p(120), -1)
                    else -> header.addView(label(left, 58) { if (!back()) finish() }, p(120), -1)
                }
                header.fill(label(if (selected.isEmpty()) title else "已选择 " + selected.size + " 项", 47).apply { paint.isFakeBoldText = true })
                val right = when {
                    pick -> "✓"
                    selecting -> "全选"
                    album == ARCHIVE -> ""
                    tab == 1 && album == null -> "+"
                    else -> "☷"
                }
                header.addView(label(right, if (selecting && !pick) 34 else 52) {
                    remember()
                    if (pick) choose(chosen()) else if (right == "+") {
                        newAlbum(lib.files) { path ->
                            navigate { tab = 0; selecting = true; newDestination = path }
                        }
                    } else if (right.isNotEmpty()) {
                        if (selecting) {
                            if (selected.size == visible.size) selected.clear() else visible.forEach { selected.add(it.uri) }
                        }
                        selecting = true
                        render()
                    }
                }, p(120), -1)
            }
        }
        if (tab == 0 && !selecting) {
            val segments = LinearLayout(a).apply { gravity = Gravity.CENTER }
            Filter.entries.forEach { option ->
                segments.addView(label(option.title) {
                    navigate { this@Browser.filter = option; prefs.edit().putInt("filter", option.ordinal).apply() }
                }.apply {
                    isSelected = option == this@Browser.filter
                    setTextColor(if (isSelected) 0xe6ffffff.toInt() else 0x99ffffff.toInt())
                    background = GradientDrawable().apply {
                        setColor(if (option == this@Browser.filter) 0xff414141.toInt() else 0xff191919.toInt())
                        setStroke(p(1), 0xff060606.toInt())
                    }
                }, p(159), p(80))
            }
            top.addView(segments, -1, p(105))
        }
        if (offer) top.addView(label("选择可访问的照片和视频", 36) { requestMedia() }, -1, p(96))
        if (album == TRASH) top.addView(label("照片和视频将在回收站保留 30 天，之后将永久删除", 29), -1, p(135))
        if (selecting && !pick || album == TRASH) {
            val actions = bar(true)
            if (album == TRASH) {
                val all = !selecting
                actions.fill(label(if (all) "全部恢复" else "恢复") { change(if (all) visible else chosen()) })
                actions.fill(label(if (all) "清空" else "彻底删除") { change(if (all) visible else chosen(), true) })
            } else if (newDestination != null) {
                actions.fill(label("取消") { unselect() })
                actions.fill(label("移动到新相册") { move(chosen()) })
            } else {
                actions.fill(label("分享") { share(chosen()) })
                actions.fill(label("移动") { move(chosen()) })
                actions.fill(label("删除") { change(chosen()) })
            }
            bottom.addView(actions, -1, p(135))
        } else {
            val navigation = bar(true)
            tabs.take(if (pick) 2 else 3).forEachIndexed { i, titleText ->
                val button = column().apply {
                    gravity = Gravity.CENTER
                    alpha = if (tab == i) 1f else 0.35f
                    val icon = themes.getDrawable("app.gallery.tabbar.icon." + listOf("files", "albums", "search")[i])
                    if (icon == null) addView(label(listOf("▣", "▤", "⌕")[i], 54), -1, p(77))
                    else addView(ImageView(a).apply { setImageDrawable(icon); isSelected = tab == i || i == 2 }, p(77), p(77))
                    addView(label(titleText, 25), -1, p(40))
                    setOnClickListener { navigate { tab = i; album = null } }
                }
                navigation.addView(button, p(216), -1)
            }
            bottom.addView(navigation, -1, p(135))
        }
    }
    private fun render(anchor: String? = null) {
        controls()
        rebuild()
        if (anchor != null) {
            val index = visible.indexOfFirst { it.placeKey == anchor }
            val found = adapter.rows.indexOfFirst { index >= it.start && index < it.start + it.count }
            if (found >= 0) position = found
        }
        list.setSelectionFromTop(position.coerceIn(0, adapter.count - 1), offset)
    }
    private fun rebuild() {
        val rows = ArrayList<Row>()
        fun albums(title: String, albums: List<Album>) {
            if (albums.isEmpty()) return
            if (title.isNotEmpty()) rows.add(Row(title))
            albums.chunked(3).forEach { rows.add(Row(albums = it)) }
        }
        visible = emptyList()
        if (tab == 1 && album == null) {
            albums("系统相册", lib.systems)
            albums("应用相册", lib.apps)
            albums("其他相册", lib.other)
        } else if (album == ARCHIVE) albums("", lib.collected)
        else {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            visible = lib.byKey[album]?.items ?: when (tab) {
                2 -> lib.files.filter { it.matches(query, zone) }
                else -> lib.files.filter { newDestination != null || it.matches(filter) }
            }
            val grouped = !pick && album == null
            var last: LocalDate? = null
            var index = 0
            while (index < visible.size) {
                val day = visible[index].day(zone)
                if (grouped && last != day) {
                    val date = if (visible[index].time == 0L) "时间未知" else when (day) {
                        today -> "今天"
                        today.minusDays(1) -> "昨天"
                        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "M月d日" else "yyyy年M月d日"))
                    }
                    rows.add(Row(date))
                    last = day
                }
                val start = index++
                while (index < visible.size && index - start < 4 && (!grouped || visible[index].day(zone) == day)) index++
                rows.add(Row(start = start, count = index - start))
            }
        }
        if (rows.isEmpty()) rows.add(Row(if (failed) "无法读取媒体" else "暂无文件"))
        list.setRowHeights(rows.map { row ->
            when {
                row.heading != null -> a.p(if (tab == 1) 105 else 120)
                row.albums != null -> a.p(393) + a.p(36)
                else -> a.p(263) + a.p(5)
            }
        })
        adapter.rows = rows
        adapter.notifyDataSetChanged()
    }
    private fun toggle(item: Media) {
        remember()
        selecting = true
        if (!selected.remove(item.uri)) {
            if (pick && !multi) selected.clear()
            selected.add(item.uri)
        }
        render()
    }
    private data class Row(val heading: String? = null, val albums: List<Album>? = null, val start: Int = 0, val count: Int = 0)
    private inner class Rows : BaseAdapter() {
        var rows = emptyList<Row>()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun isEnabled(position: Int) = false
        override fun areAllItemsEnabled() = false
        override fun getViewTypeCount() = 3
        override fun getItemViewType(position: Int) = when { rows[position].heading != null -> 0; rows[position].albums != null -> 1; else -> 2 }
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            if (row.heading != null) return (convertView as? TextView ?: a.label("", 41)).apply {
                text = row.heading
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.p(55), 0, 0, 0)
                setTextColor(if (tab == 1) 0xff696969.toInt() else 0xff999999.toInt())
                height = a.p(if (tab == 1) 105 else 120)
            }
            return (convertView as? Tiles ?: Tiles(row.albums != null)).apply { bind(row) }
        }
    }
    private inner class Tiles(val covers: Boolean) : LinearLayout(a) {
        private val side = a.p(if (covers) 315 else 263)
        private val cells = List(if (covers) 3 else 4) {
            val cell = FrameLayout(a)
            cell.addView(ImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { setColor(0xff161616.toInt()); cornerRadius = if (covers) a.p(18).toFloat() else 0f }
                clipToOutline = covers
            }, side, side)
            cell.addView(a.label("", 35), FrameLayout.LayoutParams(-1, a.p(78), if (covers) Gravity.BOTTOM else Gravity.TOP))
            if (covers) cell.addView(a.label("", 34), FrameLayout.LayoutParams(a.p(90), a.p(78), Gravity.BOTTOM or Gravity.RIGHT))
            addView(cell, LP(side, if (covers) a.p(393) else side).apply { leftMargin = a.p(if (covers) 36 else 5) })
            cell
        }
        init { setPadding(if (covers) 0 else a.p(1), 0, 0, a.p(if (covers) 36 else 5)) }
        fun clear() = cells.forEach { thumbs.clear(it.getChildAt(0) as ImageView) }
        fun bind(row: Row) {
            clear()
            cells.forEachIndexed { i, cell ->
                val group = row.albums?.getOrNull(i)
                val picture = cell.getChildAt(0) as ImageView
                val caption = cell.getChildAt(1) as TextView
                if (group == null && i >= row.count) { cell.visibility = INVISIBLE; return@forEachIndexed }
                cell.visibility = VISIBLE
                val item = group?.items?.first() ?: visible[row.start + i]
                if (group?.key != ARCHIVE) thumbs.bind(picture, item, side)
                if (group != null) {
                    caption.gravity = Gravity.CENTER_VERTICAL
                    caption.setPadding(a.p(18), 0, a.p(90), 0)
                    caption.text = group.title
                    (cell.getChildAt(2) as TextView).text = group.items.size.toString()
                    cell.contentDescription = group.title
                    cell.setOnClickListener { navigate { album = group.key } }
                    cell.setOnLongClickListener(if (group.system || pick) null else OnLongClickListener { a.archive(group); true })
                } else {
                    cell.contentDescription = item.name
                    val checked = item.uri in selected
                    picture.alpha = if (selecting && !checked) 0.65f else 1f
                    caption.gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
                    caption.setPadding(0, 0, a.p(15), 0)
                    caption.setShadowLayer(5f, 0f, 1f, Color.BLACK)
                    caption.text = when { checked -> "◉"; selecting -> "○"; item.video -> "▶ " + android.text.format.DateUtils.formatElapsedTime(item.duration / 1000); else -> "" }
                    cell.setOnClickListener { if (selecting) toggle(item) else a.showPreview(visible, row.start + i) }
                    cell.setOnLongClickListener { toggle(item); true }
                }
            }
        }
    }
}
