package org.smartiscan.gallery

import android.app.AlertDialog
import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore.MediaColumns as Col
import android.widget.EditText

internal fun GalleryActivity.newAlbum(existing: List<Media>, ready: (String) -> Unit) {
    val field = EditText(this).apply { hint = "相册名称"; setSingleLine() }
    val dialog = AlertDialog.Builder(this).setTitle("新建相册").setView(field)
        .setNegativeButton("取消", null).setPositiveButton("确定", null).show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val path = newAlbumPath(field.text.toString())
        when {
            path == null -> message("请输入有效的相册名称")
            existing.any { it.path.equals(path, true) } -> message("相册已存在")
            else -> { dialog.dismiss(); ready(path) }
        }
    }
}

// Move through MediaProvider on the source volume. Never copy then delete the source.
internal fun ContentResolver.moveToAlbum(item: Media, destination: String): Boolean {
    if (!item.movableTo(destination)) return false
    val uri = Uri.parse(item.uri)
    val where = "generation_added=? AND generation_modified=? AND is_trashed=0 AND is_pending=0"
    val args = arrayOf(item.added.toString(), item.generation.toString())
    val values = ContentValues().apply { put(Col.RELATIVE_PATH, destination) }
    if (update(uri, values, where, args) != 1) return false
    return query(uri, arrayOf(Col.RELATIVE_PATH), null, null, null)?.use {
        it.moveToFirst() && it.getString(0).equals(destination, true)
    } == true
}
