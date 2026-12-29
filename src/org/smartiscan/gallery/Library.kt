package org.smartiscan.gallery

import java.time.Instant
import java.time.ZoneId

internal const val SHARE_LIMIT = 100
internal const val TRASH = "trash"
internal const val ARCHIVE = "archive"
internal const val FAVORITES = "favorites"
internal const val VIDEOS = "videos"

// Public MediaStore has no facing flag. Accept only explicit album or file markers.
private val selfieMarker = Regex("(^|[_. -])(selfie|自拍|front)([_. -]|$)", RegexOption.IGNORE_CASE)
internal enum class Filter(val title: String) { ALL("全部"), SELFIE("自拍"), VIDEO("视频") }

private val systemAlbums = linkedMapOf(
    "dcim/camera" to "相机胶卷", VIDEOS to "视频", FAVORITES to "收藏",
    "pictures/screenshots" to "截屏", "dcim/screenshots" to "截屏",
    "video/screenrecorder" to "录屏", "movies/screenrecordings" to "录屏",
    "download" to "下载", "bluetooth" to "蓝牙", "download/bluetooth" to "蓝牙",
    "pictures/notes" to "便签", "smartisan/notes" to "便签", "smartisan/write" to "写作",
    "dcim/frommac" to "来自 Mac", "dcim/fromwindows" to "来自 Windows",
    "video/videoexport" to "导出视频", "pictures/doublevideoexport" to "双摄视频",
    "dcim/camera/quickcapture" to "快速拍摄", "dcim/camera/raw" to "RAW"
)

// MediaProvider can clear INFERRED_DATE on a trash/restore update. Only DATE_TAKEN is in ms.
internal fun mediaTime(taken: Long, modified: Long, added: Long): Long {
    if (taken > 0) return taken
    fun seconds(value: Long) = if (value in 1..Long.MAX_VALUE / 1000) value * 1000 else 0L
    return seconds(modified).takeIf { it > 0 } ?: seconds(added)
}

internal data class Media(
    val uri: String, val mime: String, val time: Long, val path: String, val name: String,
    val generation: Long, val favorite: Boolean, val trashed: Boolean, val duration: Long,
    val added: Long = 0, val place: String = ""
) {
    val placeKey get() = "$uri#$added"
    fun matches(query: String, zone: ZoneId) = name.contains(query, true) || label.contains(query, true) ||
        place.contains(query, true) || day(zone).toString().contains(query)
    val video = mime.startsWith("video/")
    val folder = path.trim('/').lowercase()
    val bucket = uri.removePrefix("content://media/").substringBefore('/') + ":" + folder
    val system = folder in systemAlbums
    val label = systemAlbums[folder] ?: path.trim('/').substringAfterLast('/').ifEmpty { "根目录" }
    fun matches(filter: Filter) = when (filter) {
        Filter.ALL -> true
        Filter.VIDEO -> video
        Filter.SELFIE -> !video && (folder.substringAfterLast('/') in listOf("自拍", "selfie", "selfies") ||
            selfieMarker.containsMatchIn(name))
    }
    fun day(zone: ZoneId) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
}

internal data class Album(val key: String, val title: String, val items: List<Media>, val system: Boolean)

internal class Library(rows: List<Media>, archived: Set<String>) {
    val files = rows.filterNot { it.trashed }.sortedWith(compareByDescending<Media> { it.time }
        .thenByDescending { it.uri.substringAfterLast('/').toLongOrNull() }.thenBy { it.uri })
    val places by lazy { files.mapNotNull { it.place.takeIf(String::isNotBlank) }.distinct() }
    val trash = rows.filter { it.trashed }.sortedByDescending { it.time }
    private val folders = files.groupBy { it.bucket }.map { (key, items) ->
        Album(key, items.first().label, items, items.first().system)
    }
    val systems = (folders.filter { it.system } + listOf(
        Album(VIDEOS, "视频", files.filter { it.video }, true),
        Album(FAVORITES, "收藏", files.filter { it.favorite }, true)
    ).filter { it.items.isNotEmpty() }).sortedBy { systemAlbums.keys.indexOf(if (it.key.contains(':')) it.items.first().folder else it.key) }
    val collected = folders.filter { !it.system && it.key in archived }
    val apps = folders.filter { !it.system && it.key !in archived }
    val other = listOfNotNull(
        if (trash.isEmpty()) null else Album(TRASH, "回收站", trash, true),
        if (collected.isEmpty()) null else Album(ARCHIVE, "收纳相册", collected.map { it.items.first() }, true)
    )
    val byKey = (systems + apps + collected + other).associateBy { it.key }
}

internal fun accepts(mime: String, requested: String, types: List<String>): Boolean {
    fun match(pattern: String) = pattern == "*/*" || pattern == mime ||
        (pattern.endsWith("/*") && pattern.substringBefore('/') == mime.substringBefore('/'))
    return match(requested) && (types.isEmpty() || types.any { match(it) })
}

internal fun mediaTypes(requested: String, types: List<String>): List<String> =
    listOf("image", "video").filter { kind ->
        fun supported(pattern: String) = pattern == "*/*" || pattern.startsWith("$kind/")
        supported(requested) && (types.isEmpty() || types.any(::supported))
    }

internal fun shareType(items: List<Media>): String? = when {
    items.size !in 1..SHARE_LIMIT || items.any { it.trashed } -> null
    items.all { it.video } -> "video/*"
    items.none { it.video } -> "image/*"
    else -> "*/*"
}

internal fun newAlbumPath(input: String): String? {
    val name = input.trim()
    if (name.isEmpty() || name.startsWith('.') || name.endsWith('.') || name.toByteArray().size > 255 ||
        name.any { it.isISOControl() || it in "/\\:*?\"<>|" }) return null
    return "Pictures/$name/".takeUnless { it.trim('/').lowercase() in systemAlbums }
}

internal fun Media.movableTo(destination: String): Boolean {
    if (trashed || destination.equals(path, true) || !destination.endsWith('/')) return false
    val parts = destination.dropLast(1).split('/')
    return parts.size > 1 && parts.all { it.isNotBlank() && !it.startsWith('.') && '\\' !in it } &&
        (parts.first() in listOf("DCIM", "Pictures") || (video && parts.first() == "Movies"))
}

internal fun Library.destinations(items: List<Media>): List<String> = files.asSequence()
    .filter { it.bucket.substringBefore(':') == items.firstOrNull()?.bucket?.substringBefore(':') }
    .map { it.path }.distinct().filter { path -> items.all { it.movableTo(path) } }.sorted().toList()
