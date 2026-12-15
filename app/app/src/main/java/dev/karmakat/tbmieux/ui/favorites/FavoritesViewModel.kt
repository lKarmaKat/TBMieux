package dev.karmakat.tbmieux.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
import java.time.Instant
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ReferentielInfo(
    val lineCount: Int = 0,
    val stopPointCount: Int = 0,
    /** `null` : aucune mise à jour réussie à ce jour. */
    val lastUpdated: Instant? = null,
)

data class FavoritesUiState(
    /** `null` tant que la première lecture de la base n'est pas terminée. */
    val favorites: List<Favorite>? = null,
    val referentiel: ReferentielInfo = ReferentielInfo(),
)

/** Ce que l'écran « Mes favoris » affiche. */
sealed interface FavoritesScreenState {
    data object Loading : FavoritesScreenState
    data object Empty : FavoritesScreenState
    data class Content(val favorites: List<Favorite>) : FavoritesScreenState
}

fun FavoritesUiState.toScreenState(): FavoritesScreenState = when {
    favorites == null -> FavoritesScreenState.Loading
    favorites.isEmpty() -> FavoritesScreenState.Empty
    else -> FavoritesScreenState.Content(favorites)
}

sealed interface FavoritesEvent {
    /** Un favori vient d'être supprimé : proposer « Annuler ». */
    data class Removed(val favorite: Favorite) : FavoritesEvent

    /** L'annulation a échoué (un favori identique a été recréé entre-temps). */
    data object RestoreFailed : FavoritesEvent
}

class FavoritesViewModel(
    private val favorites: FavoriteRepository,
    referentiel: ReferentielInfoSource,
) : ViewModel() {

    private val referentielInfo: Flow<ReferentielInfo> = combine(
        referentiel.lineCount,
        referentiel.stopPointCount,
        referentiel.lastUpdated,
    ) { lines, stops, updated -> ReferentielInfo(lines, stops, updated) }

    val uiState: StateFlow<FavoritesUiState> = combine(favorites.favorites, referentielInfo) { list, info ->
        FavoritesUiState(favorites = list, referentiel = info)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FavoritesUiState())

    private val _events = Channel<FavoritesEvent>(Channel.BUFFERED)
    val events: Flow<FavoritesEvent> = _events.receiveAsFlow()

    fun remove(id: Long) {
        viewModelScope.launch {
            favorites.remove(id)?.let { _events.send(FavoritesEvent.Removed(it)) }
        }
    }

    fun undoRemove(favorite: Favorite) {
        viewModelScope.launch {
            if (favorites.restore(favorite) == AddFavoriteResult.AlreadyPresent) {
                _events.send(FavoritesEvent.RestoreFailed)
            }
        }
    }

    /** Enregistre l'ordre final (identifiants) après un glisser-déposer. */
    fun reorder(orderedIds: List<Long>) {
        viewModelScope.launch { favorites.reorder(orderedIds) }
    }

    /** Alternative accessible au glisser-déposer : décale un favori d'un cran (`delta` = -1 ou +1). */
    fun move(id: Long, delta: Int) {
        val ids = uiState.value.favorites?.map { it.id } ?: return
        val from = ids.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in ids.indices) return
        reorder(ids.toMutableList().apply { add(to, removeAt(from)) })
    }
}
