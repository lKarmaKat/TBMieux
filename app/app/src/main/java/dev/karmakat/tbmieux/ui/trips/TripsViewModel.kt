package dev.karmakat.tbmieux.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.karmakat.tbmieux.domain.ItineraryStatus
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import dev.karmakat.tbmieux.domain.TripResult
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Calcule les résultats de plusieurs trajets d'un coup (production : `ComputeTripResults`). */
fun interface TripsResultsProvider {
    suspend fun compute(trips: List<Trip>): List<TripResult>
}

data class TripsUiState(
    val loading: Boolean = true,
    val trips: List<Trip> = emptyList(),
    /** Lecture de la base en échec : message à la place de la liste. */
    val failed: Boolean = false,
    /** Le dernier déplacement n'a pas pu être enregistré (l'ordre affiché est resté celui de la base). */
    val moveFailed: Boolean = false,
    /** Prochains départs par trajet (réduits aux départs à venir) ; absent tant que rien n'est calculé. */
    val results: Map<Long, TripResult> = emptyMap(),
    /** Calcul des horaires en cours (aucun résultat encore). */
    val loadingResults: Boolean = false,
    /** Dernier calcul en échec : les résultats déjà affichés sont conservés. */
    val resultsFailure: RefreshFailure? = null,
    val now: Instant = Instant.EPOCH,
)

/** Écran « Mes trajets » : liste dans l'ordre fixe, réordonnée par Monter / Descendre. */
class TripsViewModel(
    private val repository: TripRepository,
    private val provider: TripsResultsProvider? = null,
    private val clock: Clock = Clock.systemUTC(),
    private val tickInterval: Duration = Duration.ofSeconds(15),
    private val startInterval: Duration = Duration.ofSeconds(30),
) : ViewModel() {

    private data class Local(
        val results: Map<Long, TripResult> = emptyMap(),
        val loading: Boolean = false,
        val failure: RefreshFailure? = null,
    )

    private val moveFailed = MutableStateFlow(false)
    private val local = MutableStateFlow(Local())
    private var refreshJob: Job? = null
    private var lastAttemptAt: Instant? = null

    // Sans calcul d'horaires, rien à recalculer avec le temps : pas de boucle (elle empêcherait aussi les tests d'écran de se stabiliser).
    private val ticker: Flow<Unit> = if (provider == null) {
        flowOf(Unit)
    } else {
        flow {
            while (true) {
                emit(Unit)
                delay(tickInterval.toMillis())
            }
        }
    }

    /** Un seul déplacement à la fois : chacun part de l'ordre à jour en base, jamais d'un état affiché périmé. */
    private val moveLock = Mutex()

    val uiState: StateFlow<TripsUiState> = combine(repository.trips, moveFailed, local, ticker) { trips, failed, local, _ ->
        val now = clock.instant()
        TripsUiState(
            loading = false,
            trips = trips,
            moveFailed = failed,
            // Seuls les trajets encore présents, et inchangés depuis le calcul, gardent leur résultat.
            results = local.results.filter { (id, result) -> trips.any { it.id == id && it == result.trip } }.mapValues { it.value.upcoming(now) },
            loadingResults = local.loading,
            resultsFailure = local.failure,
            now = now,
        )
    }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(TripsUiState(loading = false, failed = true))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripsUiState())

    /**
     * Ouverture ou retour de l'écran (`ON_START`) : calcule les prochains départs de tous les trajets, au plus une fois toutes
     * les [startInterval]. Jamais en boucle ; une seule actualisation à la fois ; un échec ne vide jamais les résultats affichés.
     */
    fun onScreenStarted() {
        val provider = provider ?: return
        val last = lastAttemptAt
        if (last != null && Duration.between(last, clock.instant()) < startInterval) return
        if (refreshJob?.isActive == true) return
        lastAttemptAt = clock.instant()
        refreshJob = viewModelScope.launch {
            val trips = try {
                repository.trips.first()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch
            }
            if (trips.isEmpty()) return@launch
            local.update { it.copy(loading = true) }
            try {
                val fresh = provider.compute(trips)
                local.update { current ->
                    val merged = fresh.associate { r -> r.trip.id to mergeKeepingGood(current.results[r.trip.id]?.takeIf { it.trip == r.trip }, r).result }
                    val statuses = fresh.flatMap { r -> r.itineraries.map { it.status } }
                    val allDown = statuses.isNotEmpty() && statuses.all { it is ItineraryStatus.Unavailable }
                    Local(
                        results = merged,
                        loading = false,
                        failure = if (allDown) (statuses.first() as ItineraryStatus.Unavailable).failure else null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.update { it.copy(loading = false, failure = RefreshFailure.Server) }
            }
        }
    }

    /** Déplace le trajet [id] de [delta] rang (-1 = monter, +1 = descendre) ; sans effet aux extrémités. Un échec est signalé par [TripsUiState.moveFailed]. */
    fun move(id: Long, delta: Int) {
        viewModelScope.launch {
            moveLock.withLock {
                try {
                    val ids = repository.trips.first().map { it.id }.toMutableList()
                    val from = ids.indexOf(id)
                    val to = from + delta
                    if (from < 0 || to !in ids.indices) return@withLock
                    ids.add(to, ids.removeAt(from))
                    repository.reorder(ids)
                    moveFailed.value = false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    moveFailed.value = true
                }
            }
        }
    }
}
