package com.colorstruction.ui.eyedropper

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageDecodingTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun bitmapFactoryHonorsAllExifOrientations() {
        val cases = listOf(
            ExifInterface.ORIENTATION_NORMAL to listOf("012", "345"),
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL to listOf("210", "543"),
            ExifInterface.ORIENTATION_ROTATE_180 to listOf("543", "210"),
            ExifInterface.ORIENTATION_FLIP_VERTICAL to listOf("345", "012"),
            ExifInterface.ORIENTATION_TRANSPOSE to listOf("03", "14", "25"),
            ExifInterface.ORIENTATION_ROTATE_90 to listOf("30", "41", "52"),
            ExifInterface.ORIENTATION_TRANSVERSE to listOf("52", "41", "30"),
            ExifInterface.ORIENTATION_ROTATE_270 to listOf("25", "14", "03"),
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        val colors = intArrayOf(
            0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(),
            0xFF00FFFF.toInt(), 0xFFFF00FF.toInt(), 0xFFFFFF00.toInt(),
        )
        val source = Bitmap.createBitmap(colors, 3, 2, Bitmap.Config.ARGB_8888)
        for ((orientation, rows) in cases) {
            val file = temporaryFolder.newFile("$orientation.png")
            file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }

            val bitmap = requireNotNull(decodeWithBitmapFactory(context, Uri.fromFile(file), 2048))
            val actual = bitmap.toImagePixels()
            assertEquals("width for orientation $orientation", rows.first().length, actual.width)
            assertEquals("height for orientation $orientation", rows.size, actual.height)
            assertArrayEquals(
                "pixels for orientation $orientation",
                rows.joinToString("").map { colors[it.digitToInt()] }.toIntArray(),
                actual.pixels,
            )
            bitmap.recycle()
        }
        source.recycle()
    }
}
