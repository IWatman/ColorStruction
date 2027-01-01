package com.colorstruction.ui

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Suffix of the [FileProvider] authority declared in the manifest. */
private const val FILE_PROVIDER_AUTHORITY_SUFFIX = ".fileprovider"

/**
 * Builds the `content://` URI other apps read a shared cache file through.
 *
 * A seam for tests: [FileProvider] decides whether a file belongs to a configured root by
 * comparing canonical paths with a `/` separator, which cannot match the `\` separators of
 * Windows paths under Robolectric.
 */
internal fun interface SharedFileUriFactory {
    fun create(context: Context, file: File): Uri
}

/** The production factory backed by the app's [FileProvider]. */
internal val fileProviderUriFactory = SharedFileUriFactory { context, file ->
    FileProvider.getUriForFile(context, context.packageName + FILE_PROVIDER_AUTHORITY_SUFFIX, file)
}
