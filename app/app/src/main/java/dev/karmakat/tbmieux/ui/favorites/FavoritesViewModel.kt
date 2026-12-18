package dev.karmakat.tbmieux.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.AlertCache
import dev.karmakat.tbmieux.domain.AlertRefreshLauncher
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.displayable
import dev.karmakat.tbmieux.domain.levelByLine
import dev.karmakat.tbmieux.domain.perturbationCount
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.domain.FavoriteRepository
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.domain.SuspectDirectionTracker
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
import dev.karmakat.tbmieux.ui.settings.LiveRefreshPreferences
import dev.karmakat.tbmieux.ui.settings.NoLiveRefreshPreferences
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    /** Passages par identifiant de favori (voir [departuresOf]). */
    val departures: Map<Long, FavoriteDepartures> = emptyMap(),
    /** Donnée la plus ancienne parmi les favoris qui en ont : « màj il y a X min ». `null` si aucune donnée. */
    val oldestAge: DataAge? = null,
    val refreshing: Boolean = false,
    /** Non bloquant : dernière actualisation en échec (même partiel), `null` après un succès complet. */
    val problem: RefreshProblem? = null,
    /** Gravité des messages actifs par ligne (identifiant de ligne) ; seules les lignes des favoris y figurent. */
    val alertLevels: Map<String, AlertLevel> = emptyMap(),
    /** Perturbations actives (messages distincts) sur les lignes des favoris : compteur de l'action « Perturbations ». */
    val perturbationCount: Int = 0,
    /** Âge de la dernière récupération réussie des messages ; `null` : jamais récupérés. Grisé au-delà de 15 min. */
    val alertAge: DataAge? = null,
) {
    fun departuresOf(favorite: Favorite): FavoriteDepartures = departures[favorite.id] ?: FavoriteDepartures.NoData

    fun alertLevelOf(favorite: Favorite): AlertLevel = alertLevels[favorite.lineRef] ?: AlertLevel.None

    /** Ce favori n'a aucune donnée et la dernière actualisation a échoué : « Données indisponibles » (≠ « Aucun passage prévu »). */
    fun isUnavailable(favorite: Favorite): Boolean = problem != null && !favorite.obsolete && !departuresOf(favorite).hasData

    /**
     * Rien n'est chargé pour aucun favori actif et la récupération échoue : écran « Données indisponibles » avec « Réessayer ».
     * Dès qu'un favori a des données (cache), il n'y a pas de message bloquant, seulement le bandeau discret.
     */
    val unavailable: Boolean
        get() {
            val active = favorites.orEmpty().filter { !it.obsolete }
            return problem != null && active.isNotEmpty() && active.none { departuresOf(it).hasData }
        }
}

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

/** Passages affichés sous chaque favori (specs/02 : 2 à 3). */
const val FAVORITE_ROW_DEPARTURES = 3

/**
 * @param clock horloge injectable : base de tous les calculs de temps (minutes restantes, âge, limitation).
 * @param tickInterval période de recalcul des minutes restantes tant que l'écran est visible (sans requête réseau).
 * @param autoRefreshInterval délai minimal entre deux actualisations déclenchées par l'ouverture de l'écran.
 */
class FavoritesViewModel(
    private val favorites: FavoriteRepository,
    referentiel: ReferentielInfoSource,
    private val departureCache: DepartureCache,
    private val refreshDepartures: RefreshDepartures,
    private val alertCache: AlertCache,
    private val refreshAlerts: RefreshAlerts,
    private val clock: Clock,
    private val presenter: DeparturePresenter = DeparturePresenter(),
    private val suspectTracker: SuspectDirectionTracker = SuspectDirectionTracker(),
    private val tickInterval: Duration = DEFAULT_TICK,
    private val autoRefreshInterval: Duration = DEFAULT_AUTO_REFRESH_INTERVAL,
    private val liveRefresh: LiveRefreshPreferences = NoLiveRefreshPreferences,
) : ViewModel() {

    private val referentielInfo: Flow<ReferentielInfo> = combine(
        referentiel.lineCount,
        referentiel.stopPointCount,
        referentiel.lastUpdated,
    ) { lines, stops, updated -> ReferentielInfo(lines, stops, updated) }

    private class Board(
        val favorites: List<Favorite>,
        val departures: Map<Long, FavoriteDepartures>,
        val alertLevels: Map<String, AlertLevel>,
        val perturbationCount: Int,
        val alertAge: DataAge?,
    )

    private data class RefreshState(val refreshing: Boolean = false, val problem: RefreshProblem? = null)

    private val refreshState = MutableStateFlow(RefreshState())
    private val alertRefresh = AlertRefreshLauncher(refreshAlerts)
    private var lastRefreshStartedAt: Instant? = null

    /** Une actualisation est en cours (silencieuse ou non) : garde contre les appels concurrents. */
    private var inFlight = false
    private var liveJob: Job? = null
    private var currentRefresh: Job? = null

    /** Top émis toutes les [tickInterval] tant que le flux est collecté (écran visible) : déclenche le recalcul. */
    private val ticker: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(tickInterval.toMillis())
        }
    }

    /**
     * L'observation du cache ne dépend que de l'ensemble des arrêts : un réordonnancement ne la relance pas.
     * « Maintenant » est relu à chaque calcul (une actualisation entre deux ticks ne doit pas être affichée avec
     * l'instant du tick précédent) ; le ticker ne fait que déclencher le recalcul, sans requête réseau.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val cachedStops: Flow<List<StopDepartures>> = favorites.favorites
        .map { list -> list.map { it.stopPointRef }.distinct().sorted() }
        .distinctUntilChanged()
        .flatMapLatest { stops -> departureCache.observe(stops) }

    private val board: Flow<Board> = combine(
        favorites.favorites,
        cachedStops,
        ticker,
        refreshDepartures.coverage,
        alertCache.observe(),
    ) { list, cached, _, coverage, alertState ->
        val now = clock.instant()
        val byStop = cached.associateBy { it.stopPointRef }
        // Messages actifs d'après l'horloge de l'appareil, restreints aux lignes des favoris.
        val favoriteLines = list.map { it.lineRef }.toSet()
        val activeAlerts = alertState.alerts.displayable(now, alertState.fetchedAt).filter { it.lineRef in favoriteLines }
        Board(
            alertLevels = activeAlerts.levelByLine(),
            perturbationCount = activeAlerts.perturbationCount(favoriteLines),
            alertAge = alertState.fetchedAt?.let { DataAge.of(it, now) },
            favorites = list,
            departures = list.associate { favorite ->
                val stop = byStop[favorite.stopPointRef]
                // Arrêt déjà actualisé, mais jamais pour cette ligne (favori ajouté depuis) : pas de « Aucun passage prévu ».
                val neverFetched = coverage[favorite.stopPointRef]?.let { favorite.lineRef !in it } ?: false
                favorite.id to if (neverFetched || favorite.obsolete) {
                    FavoriteDepartures.NoData
                } else {
                    suspectTracker.apply(favorite, stop, presenter.presentFavorite(favorite, stop, now, FAVORITE_ROW_DEPARTURES))
                }
            },
        )
    }

    /**
     * La collecte s'arrête 5 s après la sortie de l'écran (collectAsStateWithLifecycle) : le ticker et l'observation
     * du cache ne tournent donc que lorsque l'écran est visible.
     */
    val uiState: StateFlow<FavoritesUiState> = combine(board, referentielInfo, refreshState) { board, info, refresh ->
        FavoritesUiState(
            favorites = board.favorites,
            referentiel = info,
            departures = board.departures,
            oldestAge = board.departures.values.mapNotNull { it.age }.maxByOrNull { it.age },
            refreshing = refresh.refreshing,
            problem = refresh.problem,
            alertLevels = board.alertLevels,
            perturbationCount = board.perturbationCount,
            alertAge = board.alertAge,
        )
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

    /**
     * Ouverture de l'écran ou retour de l'appli au premier plan : actualise au plus une fois par [autoRefreshInterval],
     * sauf si un favori courant n'a jamais été récupéré (ajouté depuis la dernière actualisation) : la limite est alors
     * contournée, pour ne pas laisser « Passages non chargés » jusqu'à 30 s.
     */
    fun onScreenStarted() {
        val last = lastRefreshStartedAt
        val opening: Job? = if (last == null || Duration.between(last, clock.instant()) >= autoRefreshInterval) {
            refresh(force = false)
        } else {
            viewModelScope.launch { if (hasUnfetchedFavorite()) refresh(force = false)?.join() }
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
     * d'un tour (ou de l'actualisation d'ouverture, [opening]) au début du suivant. Chaque tour est silencieux et sauté si
     * une actualisation est déjà en cours.
     */
    private fun startLiveRefresh(opening: Job?) {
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
            opening?.join()
            currentRefresh?.join()
            while (true) {
                delay(delayMillis)
                refresh(force = false, silent = true)?.join()
            }
        }
    }

    private suspend fun hasUnfetchedFavorite(): Boolean {
        val current = favorites.favorites.first().filter { !it.obsolete }
        if (current.isEmpty()) return false
        val coverage = refreshDepartures.coverage.value
        val cachedStops = departureCache.observe(current.map { it.stopPointRef }.distinct()).first().map { it.stopPointRef }.toSet()
        return current.any { favorite ->
            coverage[favorite.stopPointRef]?.let { favorite.lineRef !in it } ?: (favorite.stopPointRef !in cachedStops)
        }
    }

    /** Tirer pour rafraîchir : toujours exécuté (sans plafond) ; pendant une actualisation en cours, seul l'indicateur s'affiche. */
    fun refresh() {
        refresh(force = true)
    }

    /**
     * @param silent actualisation périodique : pas d'indicateur de chargement (un échec reste signalé).
     * @return la tâche en cours (lancée ici ou déjà en cours : le tour est alors sauté).
     */
    private fun refresh(force: Boolean, silent: Boolean = false): Job? {
        if (inFlight) {
            // Tirer pour rafraîchir pendant une actualisation silencieuse : l'indicateur s'affiche jusqu'à sa fin.
            if (!silent) refreshState.update { it.copy(refreshing = true) }
            return currentRefresh
        }
        inFlight = true
        lastRefreshStartedAt = clock.instant()
        if (!silent) refreshState.update { it.copy(refreshing = true) }
        alertRefresh.launch(viewModelScope, force)
        val job = viewModelScope.launch {
            try {
                val problem = try {
                    val result = refreshDepartures(force = force)
                    result.dominantFailure?.let { RefreshProblem(it, partial = result.succeeded.isNotEmpty()) }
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
        currentRefresh = job
        return job
    }

    companion object {
        val DEFAULT_TICK: Duration = Duration.ofSeconds(15)
        val DEFAULT_AUTO_REFRESH_INTERVAL: Duration = Duration.ofSeconds(30)

        /** Borne basse de l'actualisation automatique : le plafond d'un appel par arrêt toutes les 15 s. */
        const val MIN_LIVE_SECONDS = 15
    }
}
