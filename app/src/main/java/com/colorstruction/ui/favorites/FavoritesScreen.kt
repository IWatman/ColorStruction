package com.colorstruction.ui.favorites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.colorstruction.R
import com.colorstruction.color.SchemeDraft
import kotlinx.coroutines.launch

/**
 * Recipes open on the Mix tab. Schemes reopen in the editor with their original selection.
 *
 * @param onOpen invoked with the target ARGB of the tapped favorite.
 */
@Composable
internal fun FavoritesScreen(
    onOpen: (Int) -> Unit,
    schemeFavorites: SchemeFavoritesViewModel,
    onOpenScheme: (SchemeDraft) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FavoritesViewModel = viewModel(factory = FavoritesViewModel.Factory),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val schemes by schemeFavorites.schemes.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf<Int?>(null) }
    val tab = selectedTab ?: if (uiState.favorites.isEmpty() && schemes.isNotEmpty()) 1 else 0
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val deletedMessage = stringResource(R.string.favorite_deleted)
    val schemeDeleted = stringResource(R.string.scheme_deleted)
    val undoLabel = stringResource(R.string.undo)

    Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            listOf(R.string.recipes, R.string.scheme_title).forEachIndexed { index, label ->
                Tab(
                    selected = tab == index,
                    onClick = { selectedTab = index },
                    text = { Text(stringResource(label)) },
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxSize()) {
            val empty = if (tab == 0) uiState.favorites.isEmpty() else schemes.isEmpty()
            if (empty) {
                Text(
                    text = stringResource(if (tab == 0) R.string.no_favorites else R.string.no_favorite_schemes),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (tab == 0) {
                        items(uiState.favorites, key = { it.id }) { favorite ->
                            FavoriteCard(
                                favorite = favorite,
                                onOpen = { onOpen(favorite.target.toArgbInt()) },
                                onDelete = {
                                    selectedTab = 0
                                    scope.launch {
                                        val deleted = viewModel.delete(favorite.id) ?: return@launch
                                        val result = snackbarHostState.showSnackbar(deletedMessage, undoLabel)
                                        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(deleted)
                                    }
                                },
                            )
                        }
                    } else {
                        items(schemes, key = { it.schemeKey }) { scheme ->
                            FavoriteSchemeCard(
                                scheme = scheme,
                                onOpen = { onOpenScheme(scheme.toDraft()) },
                                onDelete = {
                                    selectedTab = 1
                                    scope.launch {
                                        if (!schemeFavorites.delete(scheme)) return@launch
                                        val result = snackbarHostState.showSnackbar(schemeDeleted, undoLabel)
                                        if (result == SnackbarResult.ActionPerformed) schemeFavorites.restore(scheme)
                                    }
                                },
                            )
                        }
                    }
                }
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
        }
    }
}
