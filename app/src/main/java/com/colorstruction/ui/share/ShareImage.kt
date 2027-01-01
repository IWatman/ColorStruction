package com.colorstruction.ui.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import com.colorstruction.color.Rgb
import com.colorstruction.ui.SharedFileUriFactory
import com.colorstruction.ui.fileProviderUriFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Cache directory holding images that are handed to the share sheet. */
private const val SHARED_IMAGE_DIR = "shared_images"

private const val PNG_MIME = "image/png"

/** Colour of the virtual water component: a light blue-gray. */
internal val WATER_SWATCH: Rgb = Rgb.fromArgbInt(0xFFAFC3CE.toInt())

/**
 * Writes [bitmap] as a PNG into the cache and opens the system share sheet for it.
 *
 * Encoding happens on [Dispatchers.IO]; nothing happens when no app can receive the image.
 */
suspend fun shareRecipeImage(context: Context, bitmap: Bitmap, chooserTitle: String) {
    val uri = withContext(Dispatchers.IO) { writeSharedImage(context, bitmap) } ?: return
    val send = Intent(Intent.ACTION_SEND).apply {
        type = PNG_MIME
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, chooserTitle)
    try {
        context.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        // No app can receive the image: nothing to open.
    }
}

/** Creates an independent file so a later share cannot change an earlier attachment. */
internal fun writeSharedImage(
    context: Context,
    bitmap: Bitmap,
    uriFactory: SharedFileUriFactory = fileProviderUriFactory,
): Uri? = runCatching {
    val dir = File(context.cacheDir, SHARED_IMAGE_DIR).apply { mkdirs() }
    val file = File.createTempFile("recipe-", ".png", dir)
    try {
        file.outputStream().use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw IOException("PNG encoding failed")
        }
        uriFactory.create(context, file)
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}.getOrNull()
