package dev.karmakat.tbmieux.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.AlertRefreshLauncher
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.displayable
import dev.karmakat.tbmieux.domain.alertComparator
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.domain.SuspectDirectionTracker
import dev.karmakat.tbmieux.ui.settings.LiveRefreshPreferences
import dev.karmakat.tbmieux.ui.settings.NoLiveRefreshPreferences
import dev.karmakat.tbmieux.widget.NoWidgetPinner
import dev.karmakat.tbmieux.widget.PinResult
import dev.karmakat.tbmieux.widget.WidgetPinner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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

/** Une seule ligne : Perturbation avant Information, puis identifiant. */
private val AlertOrder = alertComparator { it }

/** Borne basse de l'actualisation automatique : le plafond d'un appel par arrêt toutes les 15 s. */
const val MIN_LIVE_SECONDS = 15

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
        /** Messages actifs sur la ligne du favori : perturbations d'abord, puis informations. Vide : rien à signaler. */
        val alerts: List<Alert> = emptyList(),
        /** Au moins une récupération des messages a réussi : « aucun message » est alors une information fiable. */
        val alertsLoaded: Boolean = false,
        /** Âge de la dernière récupération réussie des messages ; `null` : jamais. Plus de 15 min : « données anciennes ». */
        val alertAge: DataAge? = null,
        /** Instant du calcul (horloge injectée) : année de référence des dates de fin de validité. */
        val now: Instant = Instant.EPOCH,
        /** Dernière issue d'« Ajouter un widget » à signaler (échec ou lanceur incompatible) ; `null` : rien à dire. */
        val widgetPinProblem: PinResult? = null,
    ) : FavoriteDetailUiState
}

class FavoriteDetailViewModel(
    private val favoriteId: Long,
    private val favorites: FavoriteRepository,
    private val departureCache: DepartureCache,
    private val refreshDepartures: RefreshDepartures,
    private val alertCache: AlertCache,
    private val refreshAlerts: RefreshAlerts,
    private val clock: Clock,
    private val widgetPinner: WidgetPinner = NoWidgetPinner,
    private val presenter: DeparturePresenter = DeparturePresenter(),
    private val suspectTracker: SuspectDirectionTracker = SuspectDirectionTracker(),
    private val tickInterval: Duration = Duration.ofSeconds(15),
    private val staleAfter: Duration = Duration.ofSeconds(30),
    private val liveRefresh: LiveRefreshPreferences = NoLiveRefreshPreferences,
) : ViewModel() {

    private data class RefreshState(val refreshing: Boolean = false, val problem: RefreshProblem? = null)

    private val refreshState = MutableStateFlow(RefreshState())

    /** Une actualisation est en cours (silencieuse ou non) : garde contre les appels concurrents. */
    private var inFlight = false
    private var liveJob: Job? = null

    /** Issue de la dernière demande d'épinglage qui mérite d'être affichée (`Requested` : le système prend le relais). */
    private val pinProblem = MutableStateFlow<PinResult?>(null)
    private var pinRequest: Job? = null
    private val alertRefresh = AlertRefreshLauncher(refreshAlerts)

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

    private val board: Flow<FavoriteDetailUiState> = combine(
        favorite,
        cachedStop,
        ticker,
        refreshDepartures.coverage,
        alertCache.observe(),
    ) { favorite, stop, _, coverage, alertState ->
        if (favorite == null) {
            FavoriteDetailUiState.NotFound
        } else {
            val now = clock.instant()
            val neverFetched = coverage[favorite.stopPointRef]?.let { favorite.lineRef !in it } ?: false
            FavoriteDetailUiState.Content(
                favorite = favorite,
                departures = if (neverFetched || favorite.obsolete) {
                    FavoriteDepartures.NoData
                } else {
                    suspectTracker.apply(favorite, stop, presenter.presentFavorite(favorite, stop, now, DETAIL_DEPARTURES))
                },
                refreshing = false,
                problem = null,
                alerts = alertState.alerts.filter { it.lineRef == favorite.lineRef }.displayable(now, alertState.fetchedAt).sortedWith(AlertOrder),
                alertsLoaded = alertState.fetchedAt != null,
                alertAge = alertState.fetchedAt?.let { DataAge.of(it, now) },
                now = now,
            )
        }
    }

    val uiState: StateFlow<FavoriteDetailUiState> = combine(board, refreshState, pinProblem) { state, refresh, pin ->
        if (state is FavoriteDetailUiState.Content) {
            state.copy(refreshing = refresh.refreshing, problem = refresh.problem, widgetPinProblem = pin)
        } else {
            state
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FavoriteDetailUiState.Loading)

    /** Ouverture de l'écran : actualise l'arrêt si sa donnée a plus de [staleAfter] (ou n'existe pas). */
    fun onScreenStarted() {
        alertRefresh.launch(viewModelScope, force = false)
        val opening = viewModelScope.launch {
            val content = uiState.first { it !is FavoriteDetailUiState.Loading } as? FavoriteDetailUiState.Content ?: return@launch
            // Favori obsolète : aucune requête réseau (l'arrêt ou la ligne n'existe plus).
            if (content.favorite.obsolete) return@launch
            val age = content.departures.age?.age
            if (age == null || age >= staleAfter) refreshStop(content.favorite, force = false)
        }
        startLiveRefresh(opening)
    }

    /** Sortie de l'écran (ON_STOP) : arrête l'actualisation automatique. */
    fun onScreenStopped() {
        liveJob?.cancel()
        liveJob = null
    }

    /**
     * Actualisation automatique tant que l'écran est visible (specs/02, v0.20) : le délai est lu à l'ouverture de l'écran ;
     * 0 = désactivée ; une valeur positive est plafonnée en dessous à [MIN_LIVE_SECONDS]. Le délai se mesure de la fin
     * d'un tour (ou de l'actualisation d'ouverture, [opening]) au début du suivant. Chaque tour actualise l'arrêt du favori sans indicateur, et est sauté si une actualisation est en cours.
     */
    private fun startLiveRefresh(opening: Job) {
        liveJob?.cancel()
        liveJob = viewModelScope.launch {
            val seconds = try {
                liveRefresh.seconds.first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                0
            }
            if (seconds <= 0) return@launch
            val delayMillis = maxOf(seconds, MIN_LIVE_SECONDS) * 1_000L
            opening.join()
            while (true) {
                delay(delayMillis)
                val content = uiState.first { it !is FavoriteDetailUiState.Loading } as? FavoriteDetailUiState.Content ?: return@launch
                if (!content.favorite.obsolete) refreshStop(content.favorite, force = false, silent = true)
            }
        }
    }

    /** Tirer pour rafraîchir : l'arrêt de ce favori seulement (une requête). */
    fun refresh() {
        alertRefresh.launch(viewModelScope, force = true)
        viewModelScope.launch {
            val content = uiState.first { it !is FavoriteDetailUiState.Loading } as? FavoriteDetailUiState.Content ?: return@launch
            if (!content.favorite.obsolete) refreshStop(content.favorite, force = true)
        }
    }

    private suspend fun refreshStop(favorite: Favorite, force: Boolean, silent: Boolean = false) {
        if (inFlight) {
            // Tirer pour rafraîchir pendant une actualisation silencieuse : l'indicateur s'affiche jusqu'à sa fin.
            if (!silent) refreshState.update { it.copy(refreshing = true) }
            return
        }
        inFlight = true
        try {
            if (!silent) refreshState.update { it.copy(refreshing = true) }
            val problem = try {
                refreshDepartures(only = setOf(favorite.stopPointRef), force = force).dominantFailure?.let { RefreshProblem(it, partial = false) }
            } catch (e: CancellationException) {
                refreshState.update { it.copy(refreshing = false) }
                throw e
            } catch (e: Exception) {
                RefreshProblem(RefreshFailure.Storage, partial = false)
            }
            refreshState.value = RefreshState(refreshing = false, problem = problem)
        } finally {
            inFlight = false
        }
    }

    /**
     * « Ajouter un widget » : demande à Android d'épingler un widget ; la configuration du nouveau widget présélectionne ce favori.
     * Un second appui pendant une demande en cours est ignoré.
     */
    fun addWidget() {
        if (pinRequest?.isActive == true) return
        pinProblem.value = null
        pinRequest = viewModelScope.launch {
            val result = try {
                widgetPinner.requestPin(favoriteId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                PinResult.Failed
            }
            pinProblem.value = result.takeIf { it != PinResult.Requested }
        }
    }

    /** Supprime le favori ; l'écran se referme quand l'état passe à [FavoriteDetailUiState.NotFound]. */
    fun delete() {
        viewModelScope.launch { favorites.remove(favoriteId) }
    }
}
