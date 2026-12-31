package org.smartiscan.gallery

internal const val MAX_INCOMING_IMAGES = 128
internal const val FILE_MANAGER = "org.smartiscan.filemanager"
internal const val FILE_MANAGER_FILES = "org.smartiscan.filemanager.files"
internal data class IncomingImageList<T>(val items: List<T>, val selectedIndex: Int)

// A missing, duplicate, or unreadable entry invalidates the whole list. Keep sender ordering.
internal fun <U : Any, T : Any> incomingImageList(
    selected: U,
    count: Int,
    itemAt: (Int) -> U?,
    verify: (U) -> T?,
): IncomingImageList<T>? {
    if (count !in 2..MAX_INCOMING_IMAGES) return null
    val ordered = ArrayList<U>(count)
    val unique = HashSet<U>(count)
    repeat(count) { i ->
        val item = itemAt(i) ?: return null
        if (!unique.add(item)) return null
        ordered.add(item)
    }
    val index = ordered.indexOf(selected)
    if (index < 0) return null
    val images = ordered.map { verify(it) ?: return null }
    return IncomingImageList(images, index)
}
