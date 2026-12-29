package org.smartiscan.gallery

import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import android.print.pdf.PrintedPdfDocument

internal fun GalleryActivity.printPhoto(item: Media) {
    if (item.video || item.trashed) return
    val manager = getSystemService(PrintManager::class.java)
    val job = mediaOrNull { manager?.print("照片", PhotoPrint(this, Uri.parse(item.uri)), null) }
    if (job == null) message("无法打印图片")
}

private class PhotoPrint(private val activity: GalleryActivity, private val uri: Uri) : PrintDocumentAdapter() {
    private var attributes: PrintAttributes? = null

    override fun onLayout(old: PrintAttributes?, next: PrintAttributes, signal: CancellationSignal,
                          callback: LayoutResultCallback, extras: Bundle?) {
        if (signal.isCanceled) return callback.onLayoutCancelled()
        attributes = next
        callback.onLayoutFinished(PrintDocumentInfo.Builder("照片.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO).setPageCount(1).build(), next != old)
    }

    override fun onWrite(pages: Array<PageRange>, output: ParcelFileDescriptor,
                         signal: CancellationSignal, callback: WriteResultCallback) {
        val settings = checkNotNull(attributes)
        activity.background {
            val result = mediaOrNull {
                ParcelFileDescriptor.AutoCloseOutputStream(output).use { stream ->
                    signal.throwIfCanceled()
                    val photo = activity.contentResolver.readPhoto(uri)
                    try {
                        signal.throwIfCanceled()
                        val doc = PrintedPdfDocument(activity, settings)
                        try {
                            val page = doc.startPage(0)
                            val canvas = page.canvas
                            val w = canvas.width.toFloat()
                            val h = canvas.height.toFloat()
                            val (x, y) = fit(w, h, photo.width.toFloat() / photo.height)
                            val area = RectF((w - x) / 2, (h - y) / 2, (w + x) / 2, (h + y) / 2)
                            try { canvas.drawBitmap(photo, null, area, Paint(Paint.FILTER_BITMAP_FLAG)) }
                            finally { doc.finishPage(page) }
                            signal.throwIfCanceled()
                            doc.writeTo(stream)
                        } finally { doc.close() }
                    } finally { photo.recycle() }
                }
            }
            when {
                signal.isCanceled -> callback.onWriteCancelled()
                result == null -> callback.onWriteFailed("无法打印图片")
                else -> callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            }
        }
    }
}
