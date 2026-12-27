package org.smartiscan.gallery

import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as Col
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import java.util.concurrent.Executors
import java.util.concurrent.Future

internal val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
internal val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
private const val PAGE = 256
private val projection = arrayOf(Col._ID, Col.VOLUME_NAME, Col.MIME_TYPE, Col.DATE_TAKEN,
    Col.RELATIVE_PATH, Col.DISPLAY_NAME, Col.GENERATION_MODIFIED, Col.IS_FAVORITE, Col.IS_TRASHED, Col.DURATION,
    Col.DATE_MODIFIED, Col.DATE_ADDED, Col.GENERATION_ADDED)

internal fun ContentResolver.index(collections: List<Uri>, requested: String, types: List<String>,
                                  includeTrash: Boolean, cancel: CancellationSignal, places: Map<String, *>): List<Media> {
    val rows = ArrayList<Media>()
    for (base in collections) {
        // Seek by id so an insert at the head cannot shift the next window.
        var before = Long.MAX_VALUE
        do {
            val args = Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "_id < ? AND is_pending = 0")
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(before.toString()))
                putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, arrayOf(Col._ID))
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                putInt(ContentResolver.QUERY_ARG_LIMIT, PAGE)
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (includeTrash) MediaStore.MATCH_INCLUDE else MediaStore.MATCH_EXCLUDE)
            }
            val count = checkNotNull(query(base, projection, args, cancel)).use { cursor ->
                while (cursor.moveToNext()) {
                    cancel.throwIfCanceled()
                    val id = cursor.getLong(0)
                    check(id < before)
                    before = id
                    val volume = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: continue
                    if (!accepts(mime, requested, types)) continue
                    val collection = if (base == images) MediaStore.Images.Media.getContentUri(volume)
                        else MediaStore.Video.Media.getContentUri(volume)
                    val item = Media(ContentUris.withAppendedId(collection, id).toString(), mime,
                        mediaTime(cursor.getLong(3), cursor.getLong(10), cursor.getLong(11)),
                        cursor.getString(4).orEmpty(), cursor.getString(5).orEmpty(), cursor.getLong(6),
                        cursor.getInt(7) == 1, cursor.getInt(8) == 1, cursor.getLong(9), cursor.getLong(12))
                    val place = if (places.isEmpty() || item.video) null else places[item.placeKey] as? String
                    rows.add(if (place == null) item else item.copy(place = place))
                }
                cursor.count
            }
        } while (count == PAGE)
    }
    return rows
}

internal class Thumbnails(private val resolver: ContentResolver) {
    private val pool = Executors.newFixedThreadPool(3)
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val jobs = mutableMapOf<ImageView, Pair<CancellationSignal, Future<*>>>()
    fun clear(view: ImageView) {
        jobs.remove(view)?.let { (signal, task) -> signal.cancel(); task.cancel(false) }
        view.setImageDrawable(null)
    }
    fun bind(view: ImageView, item: Media, side: Int) {
        clear(view)
        val key = item.uri + ":" + item.generation + ":" + side
        cache.get(key)?.let { view.setImageBitmap(it); return }
        val cancel = CancellationSignal()
        jobs[view] = cancel to pool.submit {
            val result = try {
                resolver.loadThumbnail(Uri.parse(item.uri), Size(side, side), cancel)
            } catch (_: Exception) { null }
            view.context.mainExecutor.execute {
                if (jobs[view]?.first !== cancel) return@execute
                jobs.remove(view)
                if (result != null) {
                    cache.put(key, result)
                    view.setImageBitmap(result)
                }
            }
        }
    }
    fun reset() {
        jobs.keys.toList().forEach(::clear)
        cache.evictAll()
    }
    fun close() { reset(); pool.shutdownNow() }
}
