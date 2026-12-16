package dev.karmakat.tbmieux.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.ChainOutcome
import dev.karmakat.tbmieux.domain.ItineraryStatus
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.domain.allUnavailable
import dev.karmakat.tbmieux.domain.mergeKeepingGood
import dev.karmakat.tbmieux.domain.status
import dev.karmakat.tbmieux.domain.upcoming
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Calcule les résultats d'un trajet (production : `ComputeTripResults`). */
fun interface TripResultsProvider {
    suspend fun compute(trip: Trip): TripResult
}

data class TripDetailUiState(
    val loading: Boolean = true,
    /** Le trajet a été supprimé (ou n'a jamais existé). */
    val missing: Boolean = false,
    /** Lecture du trajet en base impossible. */
    val loadFailed: Boolean = false,
    val trip: Trip? = null,
    /** Résultat réduit aux départs à venir ; `null` tant que rien n'a été calculé. */
    val result: TripResult? = null,
    val selectedItinerary: Int = 0,
    /** Départ choisi par itinéraire (instant de montée de la 1re étape) ; absent = le premier. */
    val selectedDepartures: Map<Int, Instant> = emptyMap(),
    val refreshing: Boolean = false,
    /** Dernière actualisation en échec (données conservées si [result] existe, sinon « Données indisponibles »). */
    val failure: RefreshFailure? = null,
    val now: Instant = Instant.EPOCH,
)

/**
 * Détail d'un trajet (specs/08 §3.3). Actualisation à l'ouverture de l'écran ([onScreenStarted], au plus une fois toutes les
 * [startInterval]) et par tirer pour rafraîchir ([refresh]) : jamais en boucle, une seule actualisation à la fois, un échec
 * ne vide jamais le dernier résultat. Les « dans N min » se recalculent toutes les [tickInterval] sans requête.
 */
class TripDetailViewModel(
    private val tripId: Long,
    private val trips: TripRepository,
    private val provider: TripResultsProvider,
    private val clock: Clock,
    private val tickInterval: Duration = Duration.ofSeconds(15),
    private val startInterval: Duration = Duration.ofSeconds(30),
) : ViewModel() {

    private data class Local(
        val result: TripResult? = null,
        val selectedItinerary: Int = 0,
        val selectedDepartures: Map<Int, Instant> = emptyMap(),
        val refreshing: Boolean = false,
        val failure: RefreshFailure? = null,
    )

    private data class TripState(val loaded: Boolean = false, val trip: Trip? = null, val failed: Boolean = false)

    private val local = MutableStateFlow(Local())
    private val tripState = MutableStateFlow(TripState())
    private var refreshJob: Job? = null
    private var lastAttemptAt: Instant? = null
    private var started = false

    private val ticker: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(tickInterval.toMillis())
        }
    }

    init {
        viewModelScope.launch {
            trips.trips
                .map { list -> list.firstOrNull { it.id == tripId } }
                .distinctUntilChanged()
                .catch { e ->
                    if (e is CancellationException) throw e
                    tripState.value = TripState(loaded = true, failed = true)
                }
                .collect { trip ->
                    val changed = tripState.value.trip != null && tripState.value.trip != trip
                    tripState.value = TripState(loaded = true, trip = trip)
                    // Trajet modifié pendant que l'écran est ouvert : les anciens résultats ne le décrivent plus, et une
                    // actualisation en cours (calculée pour l'ancien trajet) est annulée puis relancée.
                    if (changed) {
                        refreshJob?.cancel()
                        refreshJob = null
                        local.update { it.copy(result = null, selectedDepartures = emptyMap(), refreshing = false, failure = null) }
                    }
                    if (trip != null && started && (changed || lastAttemptAt == null)) startRefresh()
                }
        }
    }

    val uiState: StateFlow<TripDetailUiState> = combine(tripState, local, ticker) { trip, local, _ ->
        val now = clock.instant()
        TripDetailUiState(
            loading = !trip.loaded,
            missing = trip.loaded && !trip.failed && trip.trip == null,
            loadFailed = trip.failed,
            trip = trip.trip,
            result = local.result?.upcoming(now),
            selectedItinerary = local.selectedItinerary,
            selectedDepartures = local.selectedDepartures,
            refreshing = local.refreshing,
            failure = local.failure,
            now = now,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripDetailUiState())

    /** Ouverture ou retour de l'écran (`ON_START`) : actualise sauf si la dernière tentative date de moins de [startInterval]. */
    fun onScreenStarted() {
        started = true
        val last = lastAttemptAt
        if (last != null && Duration.between(last, clock.instant()) < startInterval) return
        startRefresh()
    }

    /** Tirer pour rafraîchir : sans limite de fréquence propre (les dépôts gardent leurs plafonds), ignoré si une actualisation tourne. */
    fun refresh() = startRefresh()

    private fun startRefresh() {
        val trip = tripState.value.trip ?: return
        if (refreshJob?.isActive == true) return
        lastAttemptAt = clock.instant()
        local.update { it.copy(refreshing = true) }
        refreshJob = viewModelScope.launch {
            try {
                val fresh = provider.compute(trip)
                // Garde-fou : jamais d'étapes de l'ancien trajet si celui-ci a changé pendant le calcul.
                if (tripState.value.trip != trip) return@launch
                val merged = mergeKeepingGood(local.value.result, fresh)
                val failure = when {
                    fresh.allUnavailable -> fresh.itineraries.firstNotNullOfOrNull { (it.status as? ItineraryStatus.Unavailable)?.failure } ?: RefreshFailure.Server
                    merged.degraded -> fresh.itineraries.firstNotNullOfOrNull { (it.status as? ItineraryStatus.Unavailable)?.failure } ?: RefreshFailure.Server
                    else -> null
                }
                local.update { it.copy(result = merged.result, refreshing = false, failure = failure) }
            } catch (e: CancellationException) {
                // Annulation : l'appelant (changement de trajet) remet lui-même l'indicateur à jour ; ne rien écrire ici, une
                // nouvelle actualisation a pu démarrer entre-temps.
                throw e
            } catch (e: Exception) {
                if (tripState.value.trip != trip) return@launch
                local.update { it.copy(refreshing = false, failure = RefreshFailure.Server) }
            }
        }
    }

    fun selectItinerary(index: Int) {
        val count = tripState.value.trip?.itineraries?.size ?: return
        if (index in 0 until count) local.update { it.copy(selectedItinerary = index) }
    }

    fun showPrevious() = moveDeparture(forward = false)

    fun showNext() = moveDeparture(forward = true)

    private fun moveDeparture(forward: Boolean) {
        val now = clock.instant()
        val state = local.value
        val itinerary = state.result?.upcoming(now)?.itineraries?.getOrNull(state.selectedItinerary) ?: return
        val current = resolveChain(itinerary, state.selectedDepartures[state.selectedItinerary]) ?: return
        val target: ChainOutcome.Complete = (if (forward) itinerary.nextOf(current) else itinerary.previousOf(current)) ?: return
        local.update { it.copy(selectedDepartures = it.selectedDepartures + (state.selectedItinerary to target.departureAt)) }
    }
}
