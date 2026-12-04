package com.secureqr.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.secureqr.core.QrArtifactStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Private, bounded copies of already encrypted QR images; call on the IO dispatcher. */
internal object SavedQrArtifacts {
    data class Artifact(val id: String, val bitmap: Bitmap)
    private fun store(context: Context) = QrArtifactStore(File(context.cacheDir, "saved-qr-v1"))
    @Synchronized fun save(context: Context, bitmap: Bitmap, retained: Set<String> = emptySet()): Artifact {
        if (bitmap.width !in 1..2048 || bitmap.width != bitmap.height) throw IOException("Invalid QR bitmap")
        val bytes = ByteArrayOutputStream().use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("PNG failed")
            out.toByteArray()
        }
        return Artifact(store(context).save(bytes, retained), bitmap)
    }
    @Synchronized fun load(context: Context, id: String): Artifact {
        val bytes = store(context).read(id)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..2048 || bounds.outHeight != bounds.outWidth) throw IOException("Invalid saved QR")
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("Invalid saved PNG")
        return Artifact(id, bitmap)
    }
    @Synchronized fun writeTo(context: Context, id: String, uri: Uri) {
        if (uri.scheme != "content") throw IOException("Invalid destination")
        val bytes = store(context).read(id)
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open output")
        output.use { it.write(bytes); it.flush() }
    }
}
