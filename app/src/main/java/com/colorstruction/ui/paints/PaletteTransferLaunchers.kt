package com.colorstruction.ui.paints

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.colorstruction.R
import com.colorstruction.data.PaletteFileException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** File name suffix of exported palettes; stripped for the share subject. */
private const val FILE_SUFFIX = ".colorstruction.json"

/** The palette transfer actions offered by the palette menu. */
class PaletteTransferActions(
    /** Shares the active palette through the system share sheet. */
    val share: () -> Unit,
    /** Writes the active palette into a file picked by the user. */
    val saveToFile: () -> Unit,
    /** Reads a palette file into a new palette. */
    val importFromFile: () -> Unit,
)

/**
 * Remembers the palette exports / import of the screen, reporting results through
 * [snackbarHostState].
 */
@Composable
fun rememberPaletteTransfer(
    viewModel: PaintsViewModel,
    snackbarHostState: SnackbarHostState,
): PaletteTransferActions {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var preparingSave by remember { mutableStateOf(false) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(JSON_MIME),
    ) { uri ->
        val file = pendingFile
        pendingFile = null
        scope.launch {
            val saved = file != null && withContext(Dispatchers.IO) {
                finishPaletteExport(appContext, file, uri)
            }
            if (uri != null) {
                snackbarHostState.showSnackbar(
                    context.getString(
                        if (saved) R.string.palette_saved else R.string.palette_save_failed,
                    ),
                )
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                when (val result = withContext(Dispatchers.IO) { readPaletteFile(appContext, uri) }) {
                    is PaletteReadResult.Text -> viewModel.importPalette(result.value)
                    PaletteReadResult.TooLarge -> snackbarHostState.showSnackbar(
                        context.getString(R.string.import_error_too_large),
                    )
                    PaletteReadResult.Unreadable -> snackbarHostState.showSnackbar(
                        context.getString(R.string.import_error_read_failed),
                    )
                }
            }
        }
    }

    suspend fun exportOrReportFailure(): Pair<String, String>? = try {
        viewModel.exportActivePalette()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val message = if (e is PaletteFileException && e.reason == PaletteFileException.Reason.TOO_LARGE) {
            R.string.palette_export_too_large
        } else {
            R.string.palette_save_failed
        }
        snackbarHostState.showSnackbar(context.getString(message))
        null
    }

    val share: () -> Unit = {
        scope.launch {
            val exported = exportOrReportFailure() ?: return@launch
            val uri = withContext(Dispatchers.IO) {
                createSharedFileUri(appContext, exported.first, exported.second)
            }
            if (uri == null) {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.palette_save_failed),
                )
            } else {
                sharePalette(context, uri, exported.first.removeSuffix(FILE_SUFFIX))
            }
        }
    }

    val saveToFile: () -> Unit = {
        if (!preparingSave && pendingFile == null) {
            preparingSave = true
            scope.launch {
                try {
                    val exported = exportOrReportFailure() ?: return@launch
                    val file = withContext(Dispatchers.IO) { stagePaletteExport(appContext, exported.second) }
                    if (file == null) {
                        snackbarHostState.showSnackbar(context.getString(R.string.palette_save_failed))
                        return@launch
                    }
                    pendingFile = file
                    try {
                        saveLauncher.launch(exported.first)
                    } catch (_: ActivityNotFoundException) {
                        pendingFile = null
                        withContext(Dispatchers.IO) { finishPaletteExport(appContext, file, null) }
                        snackbarHostState.showSnackbar(context.getString(R.string.palette_save_failed))
                    }
                } finally {
                    preparingSave = false
                }
            }
        }
    }

    return PaletteTransferActions(
        share = share,
        saveToFile = saveToFile,
        importFromFile = {
            try {
                importLauncher.launch(IMPORT_MIME_TYPES)
            } catch (_: ActivityNotFoundException) {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.import_error_read_failed))
                }
            }
        },
    )
}
