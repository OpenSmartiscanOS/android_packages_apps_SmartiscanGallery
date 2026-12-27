package org.smartiscan.gallery

import android.content.ContentResolver
import android.media.MediaFormat
import android.net.Uri
import android.provider.MediaStore.MediaColumns as Col
import java.text.DateFormat
import java.util.Date

internal fun codecName(mime: String?) = when (mime) {
    "video/avc" -> "H.264"
    "video/hevc" -> "H.265"
    "video/x-vnd.on2.vp8" -> "VP8"
    "video/x-vnd.on2.vp9" -> "VP9"
    "audio/3gpp" -> "AMR_NB"
    "audio/amr-wb" -> "AMR_WB"
    "audio/mpeg-L1" -> "MPEG_LAYER_I"
    "audio/mpeg-L2" -> "MPEG_LAYER_II"
    "audio/mp4a-latm" -> "AAC"
    "audio/g711-alaw" -> "G711_ALAW"
    "audio/g711-mlaw" -> "G711_MLAW"
    "audio/aac-adts" -> "AAC_ADTS"
    "audio/gsm" -> "MSGSM"
    "audio/eac3-joc" -> "EAC3_JOC"
    "audio/mpeg", "audio/qcelp", "audio/vorbis", "audio/opus", "audio/raw", "audio/alac",
    "audio/flac", "audio/ac3", "audio/eac3", "audio/aiff", "audio/ape" -> mime.substringAfter('/').uppercase()
    else -> mime?.substringAfter('/')?.take(64).orEmpty().ifBlank { "-" }
}

internal fun videoFrameRate(rate: Int, name: String): String = when {
    rate <= 0 -> "-"
    rate >= 180 -> "240 fps"
    rate >= 90 -> "120 fps"
    name.startsWith("Slo-Mo_") && rate in 27..30 -> "30 fps"
    else -> "$rate fps"
}

internal fun ContentResolver.videoDetails(item: Media, name: String, size: String): Map<String, String> {
    val uri = Uri.parse(item.uri)
    var created = item.time
    var modified = 0L
    var path = item.path
    if (uri.authority == android.provider.MediaStore.AUTHORITY && uri.pathSegments.getOrNull(1) in setOf("video", "file")) {
        mediaOrNull {
            query(uri, arrayOf(Col.DATE_TAKEN, Col.DATE_MODIFIED, Col.DATE_ADDED, Col.RELATIVE_PATH), null, null, null)?.use {
                if (it.moveToFirst()) {
                    if (created <= 0) created = mediaTime(it.getLong(0), it.getLong(1), it.getLong(2))
                    modified = mediaTime(0, it.getLong(1), 0)
                    path = it.getString(3) ?: path
                }
            }
        }
    }
    var video: String? = null
    var audio: String? = null
    var rate = 0
    var resolution = ""
    mediaOrNull {
        extract(uri) { reader ->
            check(reader.trackCount in 1..32)
            for (i in 0 until reader.trackCount) {
                val format = reader.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (audio == null && mime.startsWith("audio/")) audio = mime
                if (video != null || !mime.startsWith("video/")) continue
                video = mime
                val w = format.getInteger(MediaFormat.KEY_WIDTH, 0)
                val h = format.getInteger(MediaFormat.KEY_HEIGHT, 0)
                if (w > 0 && h > 0) resolution = "$w x $h"
                rate = format.getNumber(MediaFormat.KEY_FRAME_RATE)?.toInt() ?: 0
            }
        }
    }
    val dates = DateFormat.getDateTimeInstance()
    fun date(ms: Long) = if (ms > 0) dates.format(Date(ms)) else ""
    return linkedMapOf("名称" to name, "路径" to path, "创建时间" to date(created), "修改时间" to date(modified),
        "编码" to (codecName(video) + " , " + codecName(audio)), "帧率" to videoFrameRate(rate, name),
        "大小" to size.uppercase(), "分辨率" to resolution)
}
