package dev.karmakat.tbmieux.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.domain.SuspectDirectionTracker
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Nombre maximal de passages affichés sur l'écran de détail (specs/02 : « jusqu'à ~8 »). */
const val DETAIL_DEPARTURES = 8

sealed interface FavoriteDetailUiState {
    /** Première lecture de la base en cours. */
    data object Loading : FavoriteDetailUiState

    /** Le favori n'existe pas ou plus (supprimé) : l'écran se referme. */
    data object NotFound : FavoriteDetailUiState

    data class Content(
        val favorite: Favorite,
        val departures: FavoriteDepartures,
        val refreshing: Boolean,
        val problem: RefreshProblem?,
    ) : FavoriteDetailUiState
}

class FavoriteDetailViewModel(
    private val favoriteId: Long,
    private val favorites: FavoriteRepository,
    private val departureCache: DepartureCache,
    private val refreshDepartures: RefreshDepartures,
    private val clock: Clock,
    private val presenter: DeparturePresenter = DeparturePresenter(),
    private val suspectTracker: SuspectDirectionTracker = SuspectDirectionTracker(),
    private val tickInterval: Duration = Duration.ofSeconds(15),
    private val staleAfter: Duration = Duration.ofSeconds(30),
) : ViewModel() {

    private data class RefreshState(val refreshing: Boolean = false, val problem: RefreshProblem? = null)

    private val refreshState = MutableStateFlow(RefreshState())

    /** Top de recalcul périodique (« maintenant » est relu à chaque calcul). */
    private val ticker: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(tickInterval.toMillis())
        }
    }

    private val favorite: Flow<Favorite?> = favorites.favorites
        .map { list -> list.firstOrNull { it.id == favoriteId } }
        .distinctUntilChanged()

    /** Observation du cache relancée seulement si l'arrêt du favori change (pas à chaque réordonnancement). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val cachedStop: Flow<StopDepartures?> = favorite
        .map { it?.stopPointRef }
        .distinctUntilChanged()
        .flatMapLatest { stop -> if (stop == null) flowOf(null) else departureCache.observe(listOf(stop)).map { it.firstOrNull() } }

    private val board: Flow<FavoriteDetailUiState> = combine(favorite, cachedStop, ticker, refreshDepartures.coverage) { favorite, stop, _, coverage ->
        if (favorite == null) {
            FavoriteDetailUiState.NotFound
        } else {
            val now = clock.instant()
            val neverFetched = coverage[favorite.stopPointRef]?.let { favorite.lineRef !in it } ?: false
            FavoriteDetailUiState.Content(
                favorite = favorite,
                departures = if (neverFetched) {
                    FavoriteDepartures.NoData
                } else {
                    suspectTracker.apply(favorite, stop, presenter.presentFavorite(favorite, stop, now, DETAIL_DEPARTURES))
                },
                refreshing = false,
                problem = null,
            )
        }
    }

    val uiState: StateFlow<FavoriteDetailUiState> = combine(board, refreshState) { state, refresh ->
        if (state is FavoriteDetailUiState.Content) state.copy(refreshing = refresh.refreshing, problem = refresh.problem) else state
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FavoriteDetailUiState.Loading)

    /** Ouverture de l'écran : actualise l'arrêt si sa donnée a plus de [staleAfter] (ou n'existe pas). */
    fun onScreenStarted() {
        viewModelScope.launch {
            val content = uiState.first { it !is FavoriteDetailUiState.Loading } as? FavoriteDetailUiState.Content ?: return@launch
            val age = content.departures.age?.age
            if (age == null || age >= staleAfter) refreshStop(content.favorite, force = false)
        }
    }

    /** Tirer pour rafraîchir : l'arrêt de ce favori seulement (une requête). */
    fun refresh() {
        viewModelScope.launch {
            val content = uiState.first { it !is FavoriteDetailUiState.Loading } as? FavoriteDetailUiState.Content ?: return@launch
            refreshStop(content.favorite, force = true)
        }
    }

    private suspend fun refreshStop(favorite: Favorite, force: Boolean) {
        if (refreshState.value.refreshing) return
        refreshState.update { it.copy(refreshing = true) }
        val problem = try {
            refreshDepartures(only = setOf(favorite.stopPointRef), force = force).dominantFailure?.let { RefreshProblem(it, partial = false) }
        } catch (e: CancellationException) {
            refreshState.update { it.copy(refreshing = false) }
            throw e
        } catch (e: Exception) {
            RefreshProblem(RefreshFailure.Storage, partial = false)
        }
        refreshState.value = RefreshState(refreshing = false, problem = problem)
    }

    /** Supprime le favori ; l'écran se referme quand l'état passe à [FavoriteDetailUiState.NotFound]. */
    fun delete() {
        viewModelScope.launch { favorites.remove(favoriteId) }
    }
}
