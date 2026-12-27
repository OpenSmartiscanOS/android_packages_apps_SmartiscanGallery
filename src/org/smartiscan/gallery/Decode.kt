package org.smartiscan.gallery

import android.content.ContentResolver
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri

private val limit = ImageDecoder.OnHeaderDecodedListener { decoder, info, _ ->
    val size = info.size
    require(size.width.toLong() * size.height <= 64L * 1024 * 1024)
    val target = bounded(size.width, size.height, if (info.isAnimated) 2_000_000 else PREVIEW_PIXELS)
    decoder.setTargetSize(target.width, target.height)
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
}
internal fun ContentResolver.readPhoto(uri: Uri) = ImageDecoder.decodeBitmap(ImageDecoder.createSource(this, uri), limit)
internal fun ContentResolver.readDrawable(uri: Uri) = ImageDecoder.decodeDrawable(ImageDecoder.createSource(this, uri), limit)

internal inline fun <T> mediaOrNull(read: () -> T): T? = try { read() }
    catch (_: Exception) { null }
    catch (_: OutOfMemoryError) { null }
