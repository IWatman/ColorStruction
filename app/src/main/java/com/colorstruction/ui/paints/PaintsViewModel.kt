package com.colorstruction.ui.paints

import android.database.sqlite.SQLiteConstraintException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.colorstruction.ColorStructionApp
import com.colorstruction.data.Paint
import com.colorstruction.data.PaintRepository
import com.colorstruction.data.Palette
import com.colorstruction.data.PaletteFileCodec
import com.colorstruction.data.PaletteFileException
import com.colorstruction.data.PaletteImportResult
import com.colorstruction.data.PaletteTransfer
import com.colorstruction.data.SettingsStore
import com.colorstruction.data.resolveActivePalette
import com.colorstruction.data.suggestedFileName
import com.colorstruction.mixing.PaletteType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Snapshot of the "My paints" screen. */
data class PaintsUiState(
    val palettes: List<Palette> = emptyList(),
    val activePalette: Palette? = null,
    val paints: List<Paint> = emptyList(),
)

/** One-off message of the "My paints" screen. */
sealed interface PaintsEvent {
    /** A palette file became the new active palette [name] holding [paintCount] paints. */
    data class Imported(val name: String, val paintCount: Int) : PaintsEvent

    /** A palette file was rejected for [reason]. */
    data class ImportFailed(val reason: PaletteFileException.Reason) : PaintsEvent
}

/** State holder of the "My paints" screen: palettes, the active palette and its paints. */
@OptIn(ExperimentalCoroutinesApi::class)
class PaintsViewModel(
    private val paintRepository: PaintRepository,
    private val settingsRepository: SettingsStore,
    private val paletteTransfer: PaletteTransfer = PaletteTransfer(paintRepository),
    private val transferDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    class DeletedPaint internal constructor(internal val paint: Paint) {
        internal var consumed = false
    }

    private val deletions = Mutex()

    private val eventChannel = Channel<PaintsEvent>(Channel.BUFFERED)

    /** One-off messages; buffered until the screen collects them. */
    val events: Flow<PaintsEvent> = eventChannel.receiveAsFlow()

    /** Current screen state, refreshed after every change in the repositories. */
    val uiState: StateFlow<PaintsUiState> = combine(
        paintRepository.observePalettes(),
        settingsRepository.settings,
    ) { palettes, settings ->
        palettes to resolveActivePalette(palettes, settings)
    }.flatMapLatest { (palettes, active) ->
        if (active == null) {
            flowOf(PaintsUiState(palettes = palettes))
        } else {
            paintRepository.observePaints(active.id).map { paints ->
                PaintsUiState(palettes = palettes, activePalette = active, paints = paints)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), PaintsUiState())
    /** Makes [id] the active palette. */
    fun selectPalette(id: Long) {
        viewModelScope.launch { settingsRepository.setActivePalette(id) }
    }

    /** Creates an empty palette with [name] and makes it active; blank names are ignored. */
    fun createPalette(name: String, type: PaletteType) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val id = paintRepository.createPalette(trimmed, type)
            settingsRepository.setActivePalette(id)
        }
    }

    /** Renames the palette [id]; blank names are ignored. */
    fun renamePalette(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { paintRepository.renamePalette(id, trimmed) }
    }

    /** Changes how mixtures of the palette [id] are lightened. */
    fun setPaletteType(id: Long, type: PaletteType) {
        viewModelScope.launch { paintRepository.setPaletteType(id, type) }
    }

    /** Deletes the palette [id] with all its paints, falling back to another palette. */
    fun deletePalette(id: Long) {
        viewModelScope.launch {
            deletions.withLock {
                val wasActive = uiState.value.activePalette?.id == id
                paintRepository.deletePalette(id)
                if (wasActive) {
                    settingsRepository.setActivePalette(paintRepository.getPalettes().firstOrNull()?.id)
                }
            }
        }
    }

    /** Deletes one paint and returns the undo token for that specific deletion. */
    suspend fun deletePaint(id: Long): DeletedPaint? = deletions.withLock {
        val paint = paintRepository.getPaint(id) ?: return@withLock null
        paintRepository.deletePaint(id)
        DeletedPaint(paint)
    }

    /** Re-adds this paint at its saved sort order, unless its owning palette was deleted. */
    suspend fun undoDeletePaint(deleted: DeletedPaint): Boolean = deletions.withLock {
        if (deleted.consumed) return@withLock true
        deleted.consumed = true
        val paint = deleted.paint
        if (paintRepository.getPalettes().none { it.id == paint.paletteId }) return@withLock false
        try {
            paintRepository.restorePaint(paint)
            true
        } catch (_: SQLiteConstraintException) {
            false
        }
    }

    /** Moves the paint at [fromIndex] to [toIndex] inside the active palette. */
    fun movePaint(fromIndex: Int, toIndex: Int) {
        val palette = uiState.value.activePalette ?: return
        val ids = uiState.value.paints.map { it.id }.toMutableList()
        if (fromIndex !in ids.indices || toIndex !in ids.indices || fromIndex == toIndex) return
        ids.add(toIndex, ids.removeAt(fromIndex))
        viewModelScope.launch { paintRepository.reorderPaints(palette.id, ids) }
    }

    /**
     * Returns the suggested file name and the JSON of the active palette, or `null` when there is
     * no active palette.
     */
    suspend fun exportActivePalette(): Pair<String, String>? {
        return withContext(transferDispatcher) {
            val settings = settingsRepository.settings.first()
            val paletteId = resolveActivePalette(paintRepository.getPalettes(), settings)?.id
                ?: return@withContext null
            val data = try {
                paletteTransfer.export(paletteId)
            } catch (_: IllegalArgumentException) {
                return@withContext null
            }
            suggestedFileName(data.name) to PaletteFileCodec.encode(data)
        }
    }

    /** Imports [text] as a new active palette and reports the outcome through [events]. */
    fun importPalette(text: String) {
        viewModelScope.launch {
            when (val outcome = withContext(transferDispatcher) { paletteTransfer.import(text) }) {
                is PaletteImportResult.Success -> {
                    settingsRepository.setActivePalette(outcome.id)
                    eventChannel.send(PaintsEvent.Imported(outcome.name, outcome.paintCount))
                }
                is PaletteImportResult.Failure -> eventChannel.send(PaintsEvent.ImportFailed(outcome.reason))
            }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** Creates the view model from the application container. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ColorStructionApp
                PaintsViewModel(
                    paintRepository = app.container.paintRepository,
                    settingsRepository = app.container.settingsRepository,
                    paletteTransfer = app.container.paletteTransfer,
                )
            }
        }
    }
}
