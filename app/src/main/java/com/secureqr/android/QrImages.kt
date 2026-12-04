package com.secureqr.android

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.CancellationSignal
import androidx.core.content.FileProvider
import com.secureqr.core.QrSymbol
import com.secureqr.core.ThermalLabelRaster
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

private const val MODULE_SIZE = 8
private const val MAX_MODULES = 185
private const val MAX_IMPORTED_BYTES = 12 * 1024 * 1024
private const val IMPORT_TIMEOUT_MS = 8_000L
private const val MAX_SOURCE_PIXELS = 48_000_000
private const val MAX_SOURCE_SIDE = 16_384
private const val MAX_DECODE_SIDE = 2048
private const val SHARE_PREFIX = "qr-"
private const val SHARE_MAX_FILES = 16
private const val SHARE_EXPIRY_MS = 24 * 60 * 60 * 1000L

// A provider can ignore cancellation. Keep even permanently blocked requests bounded.
private val imageReaders = imageExecutor(2, "qr-image-reader")
private val imageCancellation = imageExecutor(4, "qr-image-cancel")

internal fun makeQrBitmap(code: String): Bitmap {
    val modules = QrSymbol.encodeForLabel(code)
    require(modules.size in 1..MAX_MODULES && modules.all { it.size == modules.size })
    val side = modules.size * MODULE_SIZE
    val pixels = IntArray(side * side)
    for (y in 0 until side) {
        val row = modules[y / MODULE_SIZE]
        for (x in 0 until side) {
            pixels[y * side + x] = if (row[x / MODULE_SIZE]) Color.BLACK else Color.WHITE
        }
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
}

/** Receives the original bitmap from makeQrBitmap, before any preview scaling. */
internal fun makeThermalLabelBitmap(bitmap: Bitmap, widthDots: Int = 384, heightDots: Int = 384): Bitmap {
    require(bitmap.width == bitmap.height)
    val source = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(source, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val raster = ThermalLabelRaster.fromScaledArgb(source, bitmap.width, MODULE_SIZE, widthDots, heightDots)
    return Bitmap.createBitmap(raster.pixels, raster.width, raster.height, Bitmap.Config.ARGB_8888).apply {
        density = Bitmap.DENSITY_NONE
    }
}

internal suspend fun findQrInImage(resolver: ContentResolver, uri: Uri): String? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
    return withTimeoutOrNull(IMPORT_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            val resource = AtomicReference<Closeable?>()
            val complete = AtomicReference<((String?) -> Unit)?>({ continuation.resume(it) })
            val request = FutureTask(
                Runnable {
                    val result = try {
                        val active = { complete.get() != null }
                        val encoded = readImage(resolver, uri, signal, resource, active)
                        if (encoded != null && active()) decodeImage(encoded) else null
                    } catch (_: Exception) {
                        null
                    }
                    complete.getAndSet(null)?.invoke(result)
                },
                Unit,
            )
            continuation.invokeOnCancellation {
                complete.set(null)
                request.cancel(true)
                try {
                    imageCancellation.execute {
                        try {
                            val opened = resource.getAndSet(null)
                            if (opened == null) signal.cancel() else opened.close()
                        } catch (_: Exception) {
                            // The read can already have released its resource.
                        }
                    }
                } catch (_: RejectedExecutionException) {
                    // The worker still closes its resource in finally if it returns.
                }
            }
            try {
                imageReaders.execute(request)
            } catch (_: RejectedExecutionException) {
                complete.getAndSet(null)?.invoke(null)
            }
        }
    }
}

private fun imageExecutor(maxThreads: Int, name: String) = ThreadPoolExecutor(
    0,
    maxThreads,
    30,
    TimeUnit.SECONDS,
    SynchronousQueue(),
    { task -> Thread(task, name).apply { isDaemon = true } },
)

private fun readImage(
    resolver: ContentResolver,
    uri: Uri,
    signal: CancellationSignal,
    resource: AtomicReference<Closeable?>,
    active: () -> Boolean,
): ByteArray? {
    if (!active()) return null
    val descriptor = resolver.openAssetFileDescriptor(uri, "r", signal) ?: return null
    resource.set(descriptor)
    try {
        if (!active()) return null
        val input = descriptor.createInputStream()
        if (!resource.compareAndSet(descriptor, input)) {
            input.close()
            return null
        }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (active()) {
            val count = input.read(buffer)
            if (count < 0) return output.toByteArray()
            if (count == 0 || output.size() > MAX_IMPORTED_BYTES - count) return null
            output.write(buffer, 0, count)
        }
        return null
    } finally {
        resource.getAndSet(null)?.close()
    }
}

private fun decodeImage(encoded: ByteArray): String? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(encoded, 0, encoded.size, bounds)
    if (bounds.outWidth !in 1..MAX_SOURCE_SIDE || bounds.outHeight !in 1..MAX_SOURCE_SIDE ||
        bounds.outWidth.toLong() * bounds.outHeight > MAX_SOURCE_PIXELS
    ) {
        return null
    }

    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    while ((longest + sampleSize - 1) / sampleSize > MAX_DECODE_SIDE) sampleSize *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = BitmapFactory.decodeByteArray(encoded, 0, encoded.size, options) ?: return null
    try {
        val width = bitmap.width
        val height = bitmap.height
        if (width !in 1..MAX_DECODE_SIDE || height !in 1..MAX_DECODE_SIDE) return null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        compositeOverWhite(pixels)
        return QrSymbol.decodePixels(pixels, width, height)
    } finally {
        bitmap.recycle()
    }
}

internal fun saveQrPng(resolver: ContentResolver, uri: Uri, bitmap: Bitmap) {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open output")
    stream.use { it.writeQrPng(bitmap) }
}

internal fun shareableQrPng(context: Context, bitmap: Bitmap): Uri {
    val directory = File(context.cacheDir, "qr-exports")
    if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Cannot open cache")
    pruneSharedImages(directory)
    val file = File.createTempFile(SHARE_PREFIX, ".png", directory)
    try {
        file.outputStream().use { it.writeQrPng(bitmap) }
        return FileProvider.getUriForFile(context, context.packageName + ".qrfiles", file)
    } catch (failure: Exception) {
        file.delete()
        throw failure
    }
}

private fun compositeOverWhite(pixels: IntArray) {
    for (index in pixels.indices) {
        val pixel = pixels[index]
        val alpha = Color.alpha(pixel)
        if (alpha == 255) continue
        val inverse = 255 * (255 - alpha)
        pixels[index] = Color.rgb(
            (Color.red(pixel) * alpha + inverse + 127) / 255,
            (Color.green(pixel) * alpha + inverse + 127) / 255,
            (Color.blue(pixel) * alpha + inverse + 127) / 255,
        )
    }
}

private fun OutputStream.writeQrPng(bitmap: Bitmap) {
    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, this)) throw IOException("PNG failed")
}

private fun pruneSharedImages(directory: File) {
    val cutoff = System.currentTimeMillis() - SHARE_EXPIRY_MS
    val files = directory.listFiles { file ->
        file.isFile && file.name.startsWith(SHARE_PREFIX) && file.extension == "png"
    }.orEmpty().sortedByDescending(File::lastModified)
    for ((index, file) in files.withIndex()) {
        if (index >= SHARE_MAX_FILES - 1 || file.lastModified() < cutoff) file.delete()
    }
}
