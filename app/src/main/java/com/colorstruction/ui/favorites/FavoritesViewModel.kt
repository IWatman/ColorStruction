package com.colorstruction.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.colorstruction.ColorStructionApp
import com.colorstruction.data.FavoriteRecipe
import com.colorstruction.data.FavoriteRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Snapshot of the "Favorites" screen. */
data class FavoritesUiState(val favorites: List<FavoriteRecipe> = emptyList())

/** State holder of the "Favorites" screen: the saved recipes and undo of individual deletes. */
class FavoritesViewModel(private val repository: FavoriteRepository) : ViewModel() {

    class DeletedFavorite internal constructor(internal val favorite: FavoriteRecipe) {
        internal var consumed = false
    }

    private val deletions = Mutex()

    /** Currently stored favorites, newest first. */
    val uiState: StateFlow<FavoritesUiState> = repository.favorites()
        .map(::FavoritesUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FavoritesUiState())

    /** Deletes the given favorite and returns the undo token for that specific deletion. */
    suspend fun delete(id: Long): DeletedFavorite? = deletions.withLock {
        val favorite = repository.favorites().first().firstOrNull { it.id == id } ?: return@withLock null
        repository.delete(id)
        DeletedFavorite(favorite)
    }

    /** Re-adds the snapshot for this deletion under a new id. */
    suspend fun undoDelete(deleted: DeletedFavorite) {
        deletions.withLock {
            if (!deleted.consumed) {
                repository.add(deleted.favorite.copy(id = 0L))
                deleted.consumed = true
            }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** Creates the view model from the application container. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ColorStructionApp
                FavoritesViewModel(repository = app.container.favoriteRepository)
            }
        }
    }
}
