package com.colorstruction.ui.favorites

import android.database.sqlite.SQLiteException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.colorstruction.ColorStructionApp
import com.colorstruction.R
import com.colorstruction.color.SchemeDraft
import com.colorstruction.data.FavoriteSchemeDao
import com.colorstruction.data.FavoriteSchemeEntity
import com.colorstruction.data.toFavoriteScheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Shared by the editor and Favorites so a save can finish after leaving the editor. */
internal class SchemeFavoritesViewModel(private val dao: FavoriteSchemeDao) : ViewModel() {
    val schemes = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val feedback = Channel<Int>(Channel.BUFFERED)
    val messages = feedback.receiveAsFlow()

    fun save(draft: SchemeDraft) = insert(draft.toFavoriteScheme(), notify = true)

    fun restore(scheme: FavoriteSchemeEntity) = insert(scheme, notify = false)

    private fun insert(scheme: FavoriteSchemeEntity, notify: Boolean) {
        viewModelScope.launch {
            try {
                if (dao.insert(scheme) != -1L && notify) feedback.send(R.string.scheme_saved)
            } catch (_: SQLiteException) {
                feedback.send(R.string.scheme_save_failed)
            }
        }
    }

    suspend fun delete(scheme: FavoriteSchemeEntity): Boolean = try {
        dao.delete(scheme.schemeKey) != 0
    } catch (_: SQLiteException) {
        feedback.send(R.string.scheme_delete_failed)
        false
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ColorStructionApp
                SchemeFavoritesViewModel(app.container.database.favoriteSchemeDao())
            }
        }
    }
}
