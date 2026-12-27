package org.smartiscan.gallery

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.ExifInterface.*
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.io.FileDescriptor
import kotlin.math.abs

private val gpsTags = listOf(
    TAG_GPS_LATITUDE, TAG_GPS_LATITUDE_REF, TAG_GPS_LONGITUDE, TAG_GPS_LONGITUDE_REF,
    TAG_GPS_ALTITUDE, TAG_GPS_ALTITUDE_REF, TAG_GPS_DATESTAMP, TAG_GPS_TIMESTAMP,
    TAG_GPS_PROCESSING_METHOD, TAG_GPS_SPEED, TAG_GPS_SPEED_REF, TAG_GPS_TRACK, TAG_GPS_TRACK_REF,
    TAG_GPS_AREA_INFORMATION, TAG_GPS_DEST_BEARING, TAG_GPS_DEST_BEARING_REF, TAG_GPS_DEST_DISTANCE,
    TAG_GPS_DEST_DISTANCE_REF, TAG_GPS_DEST_LATITUDE, TAG_GPS_DEST_LATITUDE_REF, TAG_GPS_DEST_LONGITUDE,
    TAG_GPS_DEST_LONGITUDE_REF, TAG_GPS_DIFFERENTIAL, TAG_GPS_DOP, TAG_GPS_IMG_DIRECTION,
    TAG_GPS_IMG_DIRECTION_REF, TAG_GPS_MAP_DATUM, TAG_GPS_MEASURE_MODE, TAG_GPS_SATELLITES,
    TAG_GPS_STATUS, TAG_GPS_VERSION_ID
)

internal fun ExifInterface.point(): GeoPoint? {
    val pair = FloatArray(2)
    if (!getLatLong(pair)) return null
    return GeoPoint.parse(pair[0].toString(), pair[1].toString())
}

private fun File.imageBounds(): Pair<Int, Int> {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, options)
    check(options.outWidth > 0 && options.outHeight > 0)
    return options.outWidth to options.outHeight
}

private fun File.updateGps(next: GeoPoint?) {
    val bounds = imageBounds()
    val exif = ExifInterface(path)
    if (next == null) {
        gpsTags.forEach { exif.setAttribute(it, null) }
    } else {
        exif.setAttribute(TAG_GPS_LATITUDE, GeoPoint.dms(next.latitude))
        exif.setAttribute(TAG_GPS_LATITUDE_REF, next.latitudeRef)
        exif.setAttribute(TAG_GPS_LONGITUDE, GeoPoint.dms(next.longitude))
        exif.setAttribute(TAG_GPS_LONGITUDE_REF, next.longitudeRef)
    }
    exif.saveAttributes()
    check(imageBounds() == bounds)
    val saved = ExifInterface(path)
    if (next == null) {
        check(gpsTags.none { saved.getAttribute(it) != null })
    } else {
        val point = checkNotNull(saved.point())
        // The platform EXIF reader returns single-precision coordinates.
        check(abs(point.latitude - next.latitude) <= 0.00002 && abs(point.longitude - next.longitude) <= 0.00002)
    }
}

private const val MAX_BYTES = 96L * 1024 * 1024

private fun FileDescriptor.matches(file: File): Boolean {
    ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(this)).use { input ->
        input.channel.position(0)
        file.inputStream().use { expected ->
            val a = ByteArray(65536)
            val b = ByteArray(a.size)
            do {
                val n = expected.readNBytes(a, 0, a.size)
                if (input.readNBytes(b, 0, b.size) != n || !a.contentEquals(b)) return false
            } while (n == a.size)
            return true
        }
    }
}

private fun FileDescriptor.replaceWith(file: File) {
    ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(this)).use { output ->
        output.channel.position(0)
        file.inputStream().use { it.copyTo(output) }
        output.channel.truncate(file.length())
        output.fd.sync()
    }
    check(matches(file))
}

// Keep the same MediaStore row. Stage the EXIF rewrite privately and recheck the
// source before changing it. Retain the backup if even the rollback fails.
internal fun Context.saveLocation(item: Media, next: GeoPoint?) {
    val uri = Uri.parse(item.uri)
    val backup = File.createTempFile("location-", ".bak", noBackupFilesDir)
    var keep = false
    try {
        val original = MediaStore.setRequireOriginal(uri)
        ParcelFileDescriptor.AutoCloseInputStream(checkNotNull(contentResolver.openFileDescriptor(original, "r"))).use { input ->
            val size = input.channel.size()
            check(size in 1..MAX_BYTES)
            backup.outputStream().use { output ->
                var copied = 0L
                val buffer = ByteArray(65536)
                while (copied < size) {
                    val read = input.read(buffer)
                    check(read > 0)
                    output.write(buffer, 0, read)
                    copied += read
                }
                check(copied == size)
                output.fd.sync()
            }
        }
        val staged = File.createTempFile("location-", ".tmp", cacheDir)
        try {
            backup.copyTo(staged, overwrite = true)
            staged.updateGps(next)
            val column = MediaStore.MediaColumns.GENERATION_MODIFIED
            contentResolver.query(uri, arrayOf(column), null, null, null).use {
                check(it != null && it.moveToFirst() && it.getLong(0) == item.generation)
            }
            // createWriteRequest grants the exact row URI without requireOriginal.
            checkNotNull(contentResolver.openFileDescriptor(uri, "rw")).use { pfd ->
                val fd = pfd.fileDescriptor
                check(fd.matches(backup))
                try {
                    fd.replaceWith(staged)
                } catch (failure: Throwable) {
                    keep = true
                    fd.replaceWith(backup)
                    keep = false
                    throw failure
                }
            }
        } finally { staged.delete() }
    } finally { if (!keep) backup.delete() }
}
