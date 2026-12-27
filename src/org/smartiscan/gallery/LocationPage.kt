package org.smartiscan.gallery

import android.app.Dialog
import android.graphics.Color
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.util.TypedValue
import android.view.*
import android.widget.*
import android.widget.LinearLayout.LayoutParams as LP

/** Local names belong to the gallery. Only the coordinate action modifies EXIF. */
internal class LocationPage(
    private val a: GalleryActivity, private val current: String, private val places: List<String>,
    private val onName: (String?) -> Unit, private val onCoordinates: () -> Unit
) : Dialog(a, android.R.style.Theme_Material_Light_NoActionBar) {
    private val search = EditText(context)
    private val rows = object : BaseAdapter() {
        var names = places
        var create = ""
        override fun getCount() = names.size + if (create.isEmpty()) 0 else 1
        override fun getItem(position: Int) = names.getOrNull(position) ?: create
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val name = getItem(position)
            val add = position == names.size
            return (recycled as? TextView ?: a.label("", 50).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(a.p(50), 0, a.p(38), 0)
                layoutParams = AbsListView.LayoutParams(-1, a.p(140))
            }).apply {
                text = when {
                    add -> "+  创建位置 “$name”"
                    name == current -> "✓  $name"
                    else -> name
                }
                setTextColor(if (add || name == current) 0xff295999.toInt() else Color.DKGRAY)
            }
        }
    }

    init {
        val root = a.column().apply {
            setBackgroundColor(Color.WHITE)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        root.addView(a.bar().apply {
            addView(a.label("返回") { dismiss() }, a.p(165), -1)
            fill(a.label("位置", 47).apply { paint.isFakeBoldText = true })
            addView(a.label("坐标") { dismiss(); onCoordinates() }, a.p(165), -1)
        }, -1, a.p(120))
        val clear = a.label("×", 48) { search.text.clear() }.apply {
            contentDescription = "清除内容"
            setTextColor(Color.GRAY)
            visibility = View.GONE
        }
        root.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xffeeeeee.toInt())
            setPadding(a.p(50), 0, a.p(20), 0)
            fill(search.apply {
                hint = "搜索"
                setSingleLine()
                background = null
                setTextSize(TypedValue.COMPLEX_UNIT_PX, a.p(34).toFloat())
                filters = arrayOf(InputFilter.LengthFilter(100))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun afterTextChanged(s: Editable?) = Unit
                    override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                        clear.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
                        val query = s.toString().trim()
                        rows.names = places.filter { it.contains(query, true) }
                        rows.create = if (query in rows.names) "" else query
                        rows.notifyDataSetChanged()
                    }
                })
            })
            addView(clear, a.p(100), -1)
        }, -1, a.p(120))
        root.addView(ListView(context).apply {
            adapter = rows
            setOnItemClickListener { _, _, index, _ ->
                val name = rows.getItem(index)
                dismiss()
                onName(name)
            }
        }, LP(-1, 0, 1f))
        if (current.isNotEmpty()) root.addView(a.label("移除地点名称") {
            dismiss()
            onName(null)
        }.apply { setTextColor(0xffb43a39.toInt()) }, -1, a.p(120))
        setContentView(root)
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    }
}
