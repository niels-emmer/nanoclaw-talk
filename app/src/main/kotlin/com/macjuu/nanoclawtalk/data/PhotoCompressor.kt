package com.macjuu.nanoclawtalk.data

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/** Turns a camera capture into a bounded JPEG ready to upload. */
interface PhotoCompressor {
    /**
     * Decode [source] (orientation applied), scale it to fit [MAX_DIMENSION] px on the long side
     * and write a JPEG to [dest] without metadata. Returns false when the file cannot be decoded.
     */
    suspend fun compress(
        source: File,
        dest: File,
    ): Boolean

    companion object {
        const val MAX_DIMENSION = 1280
        const val JPEG_QUALITY = 82
    }
}

/**
 * ImageDecoder-backed compressor: the pixels are decoded and re-encoded, so EXIF (including
 * GPS) and any other metadata from the camera file never leave the phone.
 */
class AndroidPhotoCompressor : PhotoCompressor {
    override suspend fun compress(
        source: File,
        dest: File,
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val bitmap = decodeBounded(source)
                try {
                    dest.parentFile?.mkdirs()
                    val written =
                        FileOutputStream(dest).use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, PhotoCompressor.JPEG_QUALITY, out)
                        }
                    if (!written) {
                        dest.delete()
                        return@withContext false
                    }
                } finally {
                    bitmap.recycle()
                }
                dest.length() > 0
            } catch (_: Exception) {
                dest.delete()
                false
            }
        }

    private fun decodeBounded(source: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longSide = maxOf(info.size.width, info.size.height)
            if (longSide > PhotoCompressor.MAX_DIMENSION) {
                val scale = PhotoCompressor.MAX_DIMENSION.toFloat() / longSide
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
}
