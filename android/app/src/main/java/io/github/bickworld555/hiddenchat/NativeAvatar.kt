package io.github.bickworld555.hiddenchat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream

/**
 * Turns a picked photo into JPEG bytes small enough for the avatar endpoint (server MAX_AVATAR_BYTES = 5 MB), for the
 * native Profile photo edit (Phase 1). Decodes with inSampleSize first so a very large image never fully inflates (the
 * low-RAM test device would OOM), then scales to `maxDim` and compresses. No crypto — a plain profile photo.
 */
object NativeAvatar {
    fun readScaled(context: Context, uri: Uri, maxDim: Int = 1024): ByteArray? {
        return try {
            // Pass 1: read just the bounds to choose a power-of-two subsample.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxDim) }
            // Pass 2: decode subsampled, then scale down precisely to the max dimension.
            val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
            val scaled = scaleDown(decoded, maxDim)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (failed: Throwable) {
            null
        }
    }

    private fun sampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (w / 2 >= maxDim && h / 2 >= maxDim) { w /= 2; h /= 2; sample *= 2 }
        return sample
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest
        val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
