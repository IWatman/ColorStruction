package com.colorstruction.ui.paints

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.colorstruction.R
import com.colorstruction.data.PaletteFileCodec
import com.colorstruction.data.PaletteFileException
import com.colorstruction.ui.SharedFileUriFactory
import com.colorstruction.ui.fileProviderUriFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files

/** MIME type of palette files. */
internal const val JSON_MIME = "application/json"

/** Types accepted by the "import palette" file picker. */
internal val IMPORT_MIME_TYPES = arrayOf(JSON_MIME, "text/plain", "application/octet-stream")

private const val SHARED_DIR = "shared"
private const val PENDING_DIR = "palette_exports"
private const val SNAPSHOT_PREFIX = "palette-"

/** Snackbar text for a rejected palette file. */
internal fun PaletteFileException.Reason.messageRes(): Int = when (this) {
    PaletteFileException.Reason.NOT_A_PALETTE -> R.string.import_error_not_palette
    PaletteFileException.Reason.UNSUPPORTED_VERSION -> R.string.import_error_newer_version
    PaletteFileException.Reason.TOO_LARGE -> R.string.import_error_too_large
    PaletteFileException.Reason.INVALID -> R.string.import_error_damaged
    PaletteFileException.Reason.STORAGE -> R.string.import_error_storage
}

/** Opens the system share sheet with the palette [uri] attached. */
internal fun sharePalette(context: Context, uri: Uri, subject: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = JSON_MIME
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        clipData = ClipData.newRawUri(subject, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, context.getString(R.string.share_palette_chooser))
    try {
        context.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        // No app can receive the file: nothing to open.
    }
}

/** Keeps each shared copy independent so a later share cannot invalidate outstanding URI grants. */
internal fun createSharedFileUri(
    context: Context,
    fileName: String,
    json: String,
    uriFactory: SharedFileUriFactory = fileProviderUriFactory,
): Uri? =
    onFileAccess {
        if (File(fileName).name != fileName || !fileName.endsWith(".json")) return@onFileAccess null
        val dir = File(context.cacheDir, SHARED_DIR).apply { mkdirs() }
        val shareDir = Files.createTempDirectory(dir.toPath(), SNAPSHOT_PREFIX).toFile()
        val file = File(shareDir, fileName)
        try {
            file.writeText(json)
            uriFactory.create(context, file)
        } catch (e: Exception) {
            file.delete()
            shareDir.delete()
            throw e
        }
    }

/** Stages the exact exported snapshot; only its short cache file name goes in saved state. */
internal fun stagePaletteExport(context: Context, json: String): String? = onFileAccess {
    val dir = File(context.cacheDir, PENDING_DIR).apply { mkdirs() }
    val file = File.createTempFile(SNAPSHOT_PREFIX, ".json", dir)
    try {
        file.writeText(json)
        file.name
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}

/** Copies and consumes the staged snapshot, or just discards it when the picker was cancelled. */
internal fun finishPaletteExport(context: Context, fileName: String, uri: Uri?): Boolean =
    onFileAccess {
        if (File(fileName).name != fileName || !fileName.startsWith(SNAPSHOT_PREFIX)) {
            return@onFileAccess false
        }
        val file = File(context.cacheDir, "$PENDING_DIR/$fileName")
        try {
            if (uri == null) {
                true
            } else {
                file.inputStream().use { input ->
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: return@onFileAccess false
                    output.use { input.copyTo(it) }
                }
                true
            }
        } finally {
            file.delete()
        }
    } ?: false

internal sealed interface PaletteReadResult {
    data class Text(val value: String) : PaletteReadResult
    data object TooLarge : PaletteReadResult
    data object Unreadable : PaletteReadResult
}

/** Reads bounded UTF-8 without confusing provider or stream failures with malformed JSON. */
internal fun readPaletteFile(context: Context, uri: Uri): PaletteReadResult = onFileAccess {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (bytes.size() + read > PaletteFileCodec.MAX_UTF8_BYTES) {
                return@onFileAccess PaletteReadResult.TooLarge
            }
            bytes.write(buffer, 0, read)
        }
        PaletteReadResult.Text(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString())
    }
} ?: PaletteReadResult.Unreadable

private inline fun <T> onFileAccess(block: () -> T?): T? = try {
    block()
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
} catch (_: IllegalArgumentException) {
    null
}
