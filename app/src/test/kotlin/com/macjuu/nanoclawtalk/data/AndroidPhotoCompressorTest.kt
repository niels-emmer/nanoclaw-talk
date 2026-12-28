package com.macjuu.nanoclawtalk.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * The real on-device compressor (ImageDecoder → scaled JPEG). Robolectric native graphics
 * backs ImageDecoder, so the max-dimension bound and the JPEG re-encode are exercised here.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class AndroidPhotoCompressorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun png(
        width: Int,
        height: Int,
    ): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        val file = File(tempFolder.root, "capture-$width.png")
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        bitmap.recycle()
        return file
    }

    @Test
    fun `a large capture is scaled to 1280 px on the long side and written as JPEG`() =
        runBlocking {
            val source = png(2000, 1000)
            val dest = File(tempFolder.root, "out/photo.jpg")

            assertTrue(AndroidPhotoCompressor().compress(source, dest))

            val bytes = dest.readBytes()
            assertEquals("ffd8", bytes.take(2).joinToString("") { "%02x".format(it) })
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            assertEquals(1280, bounds.outWidth)
            assertEquals(640, bounds.outHeight)
        }

    @Test
    fun `a small capture keeps its dimensions`() =
        runBlocking {
            val source = png(120, 80)
            val dest = File(tempFolder.root, "small.jpg")

            assertTrue(AndroidPhotoCompressor().compress(source, dest))

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(dest.absolutePath, bounds)
            assertEquals(120, bounds.outWidth)
            assertEquals(80, bounds.outHeight)
        }

    @Test
    fun `a file that is not an image fails and leaves no output`() =
        runBlocking {
            val source = File(tempFolder.root, "not-image.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val dest = File(tempFolder.root, "out-fail.jpg")

            assertFalse(AndroidPhotoCompressor().compress(source, dest))
            assertFalse(dest.exists())
        }
}
