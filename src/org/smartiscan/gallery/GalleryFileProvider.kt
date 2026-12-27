package org.smartiscan.gallery

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns.*
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/** Read-only per-result grants. Only crops without a caller-supplied destination live here. */
class GalleryFileProvider : ContentProvider() {
    companion object {
        private const val AUTHORITY = "org.smartiscan.gallery.files"
        private const val TTL = 24 * 60 * 60 * 1000L
        private val name = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}[.](jpg|png)")
        private fun directory(context: Context) = File(context.cacheDir, "crops")

        fun publish(context: Context, bitmap: Bitmap, png: Boolean): Uri {
            val dir = directory(context).apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - TTL
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            val file = File(dir, UUID.randomUUID().toString() + if (png) ".png" else ".jpg")
            try {
                file.outputStream().use { check(bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it)) }
                return Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(file.name).build()
            } catch (error: Exception) {
                file.delete()
                throw error
            }
        }
    }
    override fun onCreate() = true
    private fun resolve(uri: Uri): File {
        val part = uri.pathSegments.singleOrNull() ?: throw FileNotFoundException()
        if (uri.authority != AUTHORITY || !name.matches(part)) throw FileNotFoundException()
        val file = File(directory(requireNotNull(context)), part)
        if (!file.isFile || file.lastModified() < System.currentTimeMillis() - TTL) throw FileNotFoundException()
        return file
    }
    override fun getType(uri: Uri): String? = try {
        if (resolve(uri).extension == "png") "image/png" else "image/jpeg"
    } catch (_: FileNotFoundException) { null }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        val file = resolve(uri)
        val columns = (projection ?: arrayOf(DISPLAY_NAME, SIZE)).filter { it == DISPLAY_NAME || it == SIZE }
        return MatrixCursor(columns.toTypedArray()).apply {
            addRow(columns.map { if (it == SIZE) file.length() else file.name })
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Nothing = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Nothing = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Nothing = throw UnsupportedOperationException()
}
