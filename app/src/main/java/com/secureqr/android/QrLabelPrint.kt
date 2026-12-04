package com.secureqr.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.util.concurrent.Executors
import kotlin.math.floor

private data class LabelArea(
    val widthPoints: Float,
    val heightPoints: Float,
    val left: Float,
    val top: Float,
    val widthDots: Int,
    val heightDots: Int,
    val dpi: Int,
)

private fun labelArea(attributes: PrintAttributes): LabelArea {
    val media = attributes.mediaSize
    val width = (media?.widthMils ?: 1890) * 72f / 1000
    val height = (media?.heightMils ?: 1890) * 72f / 1000
    val margins = attributes.minMargins
    val left = (margins?.leftMils ?: 0) * 72f / 1000
    val top = (margins?.topMils ?: 0) * 72f / 1000
    val printableWidth = width - left - (margins?.rightMils ?: 0) * 72f / 1000
    val printableHeight = height - top - (margins?.bottomMils ?: 0) * 72f / 1000
    val resolution = attributes.resolution
    val dpi = minOf(resolution?.horizontalDpi ?: 203, resolution?.verticalDpi ?: 203)
    require(dpi > 0)
    // Limit the square to the B21's 48 mm print width, preserving whole printer dots.
    val side = minOf(printableWidth, printableHeight, 48f * 72f / 25.4f)
    val dots = floor(side * dpi / 72f).toInt()
    require(dots in 1..2048)
    val xDots = floor((printableWidth * dpi / 72f - dots) / 2).toInt()
    val yDots = floor((printableHeight * dpi / 72f - dots) / 2).toInt()
    return LabelArea(width, height, left + xDots * 72f / dpi, top + yDots * 72f / dpi, dots, dots, dpi)
}

internal fun printQrLabel(context: Context, bitmap: Bitmap, labelMm: Int = 50) {
    require(labelMm in setOf(30, 40, 50))
    val mediaMils = kotlin.math.round(labelMm * 1000f / 25.4f).toInt()
    val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
    manager.print(
        "XQR label",
        object : PrintDocumentAdapter() {
            private val worker = Executors.newSingleThreadExecutor()
            private var area: LabelArea? = null

            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal,
                callback: LayoutResultCallback,
                extras: Bundle?,
            ) {
                if (cancellationSignal.isCanceled) { callback.onLayoutCancelled(); return }
                area = null
                val next = try {
                    labelArea(newAttributes).also {
                        // This validates the original module grid and the two-dot minimum.
                        makeThermalLabelBitmap(bitmap, it.widthDots, it.heightDots).recycle()
                    }
                } catch (_: IllegalArgumentException) {
                    callback.onLayoutFailed(context.getString(R.string.error_label_too_small))
                    return
                }
                area = next
                callback.onLayoutFinished(
                    PrintDocumentInfo.Builder("qr-label.pdf")
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(1).build(),
                    oldAttributes != newAttributes,
                )
            }

            override fun onWrite(
                pages: Array<out PageRange>,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal,
                callback: WriteResultCallback,
            ) {
                if (pages.none { it.start <= 0 && it.end >= 0 }) {
                    destination.close()
                    callback.onWriteFailed(context.getString(R.string.error_export))
                    return
                }
                val selected = area
                worker.execute {
                    val document = PdfDocument()
                    var failure = false
                    var raster: Bitmap? = null
                    try {
                        checkNotNull(selected)
                        val width = kotlin.math.ceil(selected.widthPoints).toInt().coerceAtLeast(1)
                        val height = kotlin.math.ceil(selected.heightPoints).toInt().coerceAtLeast(1)
                        raster = makeThermalLabelBitmap(bitmap, selected.widthDots, selected.heightDots)
                        val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, 1).create())
                        page.canvas.drawColor(Color.WHITE)
                        val x = selected.left
                        val y = selected.top
                        val side = selected.widthDots * 72f / selected.dpi
                        page.canvas.drawBitmap(raster, null, RectF(x, y, x + side, y + side),
                            Paint().apply { isAntiAlias = false; isFilterBitmap = false })
                        document.finishPage(page)
                        if (!cancellationSignal.isCanceled) {
                            ParcelFileDescriptor.AutoCloseOutputStream(destination).use { document.writeTo(it) }
                        }
                    } catch (_: Exception) {
                        failure = true
                    } finally {
                        document.close()
                        raster?.recycle()
                        destination.close()
                    }
                    when {
                        cancellationSignal.isCanceled -> callback.onWriteCancelled()
                        failure -> callback.onWriteFailed(context.getString(R.string.error_export))
                        else -> callback.onWriteFinished(arrayOf(PageRange(0, 0)))
                    }
                }
            }

            override fun onFinish() { worker.shutdown() }
        },
        PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize("XQR_LABEL_$labelMm", "XQR $labelMm × $labelMm mm", mediaMils, mediaMils))
            .setResolution(PrintAttributes.Resolution("XQR_203", "203 dpi", 203, 203))
            .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build(),
    )
}
