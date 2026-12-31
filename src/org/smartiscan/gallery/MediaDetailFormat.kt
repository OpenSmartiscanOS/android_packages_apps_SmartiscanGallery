package org.smartiscan.gallery

import android.content.Context
import android.text.format.DateFormat
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun detailDate(context: Context, millis: Long): String {
    if (millis <= 0) return ""
    val date = Date(millis)
    val day = SimpleDateFormat("yyyy/MM/dd", context.resources.configuration.locales[0] ?: Locale.getDefault())
    return day.format(date) + " " + DateFormat.getTimeFormat(context).format(date)
}

internal fun detailPath(volume: String?, relative: String): String {
    val path = relative.trim('/')
    if (path.isEmpty()) return ""
    return if (volume == "external_primary") "/Phone Storage/$path" else path
}

internal fun detailPixels(width: Int, height: Int): String {
    if (width <= 0 || height <= 0) return ""
    val count = width.toLong() * height
    val scale = if (count < 1_000_000) 1_000 else 1_000_000
    val unit = if (scale == 1_000) "KP" else "MP"
    val magnitude = DecimalFormat("#.0").format(count.toDouble() / scale)
    return "$width x $height = $magnitude$unit"
}
