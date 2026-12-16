package dev.karmakat.tbmieux.domain

import java.io.IOException
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Résultat d'un trajet : un résultat par itinéraire (même ordre que le trajet) et l'itinéraire le plus rapide. */
data class TripResult(
    val trip: Trip,
    val itineraries: List<ItineraryResult>,
    /** Index de l'itinéraire à l'arrivée la plus tôt (égalité : le premier) ; `null` si aucun n'a de départ. */
    val fastestIndex: Int?,
    val computedAt: Instant,
)

/**
 * Calcule les résultats de trajets, À LA DEMANDE (trajet actif ou détail affiché ; jamais en boucle).
 *
 * - `stop-monitoring` : une requête par arrêt de montée de 1re étape DISTINCT, tous itinéraires et trajets confondus
 *   (`LineRef` transmis seulement si une seule ligne y est attendue).
 * - `estimated-timetable` : une requête par couple ligne + sens distinct, mutualisée entre étapes, itinéraires et trajets
 *   (et mise en cache par la source) ; seulement pour les itinéraires qui ont au moins un passage.
 * - Au plus [maxParallel] requêtes en parallèle (3), toutes sources confondues, y compris entre appels simultanés.
 * - Un échec est isolé (itinéraire concerné) ; l'annulation n'est jamais avalée.
 */
class ComputeTripResults(
    private val departures: DepartureSource,
    private val timetables: TimetableSource,
    private val clock: Clock,
    maxParallel: Int = DEFAULT_PARALLELISM,
    private val maxDepartures: Int = DEFAULT_MAX_DEPARTURES,
    /** Dispatcher du calcul pur (hors du thread principal quand l'appelant est dessus) ; injectable pour les tests. */
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val permits = Semaphore(maxParallel)

    suspend operator fun invoke(trip: Trip): TripResult = invoke(listOf(trip)).single()

    suspend operator fun invoke(trips: List<Trip>): List<TripResult> = coroutineScope {
        val now = clock.instant()
        val firstSteps = trips.flatMap { t -> t.itineraries.mapNotNull { it.steps.firstOrNull() } }

        // 1. Passages aux arrêts de montée de 1re étape.
        val stopRefs = firstSteps.map { it.boardStopRef }.distinct()
        val boardings: Map<String, Result<List<Departure>>> = stopRefs
            .map { stop ->
                val lines = firstSteps.filter { it.boardStopRef == stop }.map { it.lineRef }.distinct()
                async {
                    stop to guarded { departures.fetch(stop, lines.singleOrNull()).departures }
                }
            }
            .awaitAll().toMap()

        fun usable(step: Step): List<Departure> =
            (boardings[step.boardStopRef]?.getOrNull() ?: emptyList())
                .filter { it.lineRef == step.lineRef && it.directionRef == step.directionRef }
                .filter { d -> (d.expectedAt ?: d.aimedAt)?.let { !it.isBefore(now) } == true }
                .sortedBy { it.expectedAt ?: it.aimedAt }
                .take(maxDepartures)

        // 2. Horaires : seulement pour les couples nécessaires à un itinéraire qui a des passages.
        val needed = linkedSetOf<Pair<String, String>>()
        for (trip in trips) for (itinerary in trip.itineraries) {
            val first = itinerary.steps.firstOrNull() ?: continue
            if (usable(first).isEmpty()) continue
            // Favori converti (une étape sans descente) : le départ suffit, aucun horaire à demander.
            if (itinerary.steps.size == 1 && !first.hasAlight) continue
            itinerary.steps.forEach { needed += it.lineRef to it.directionRef }
        }
        val loaded: Map<Pair<String, String>, EstimatedTimetable?> = needed
            .map { key ->
                async { key to guarded { timetables.timetable(key.first, key.second) }.getOrNull() }
            }
            .awaitAll().toMap()

        // 3. Calcul pur, hors du thread principal (le ViewModel collecte sur Main).
        withContext(computeDispatcher) { computeAll(trips, boardings, loaded, now, ::usable) }
    }

    private fun computeAll(
        trips: List<Trip>,
        boardings: Map<String, Result<List<Departure>>>,
        loaded: Map<Pair<String, String>, EstimatedTimetable?>,
        now: Instant,
        usable: (Step) -> List<Departure>,
    ): List<TripResult> =
        trips.map { trip ->
            val results = trip.itineraries.map { itinerary ->
                val first = itinerary.steps.firstOrNull()
                val boardingResult = first?.let { boardings[it.boardStopRef] }
                if (first == null) {
                    ItineraryResult(itinerary, emptyList())
                } else if (boardingResult?.isFailure == true) {
                    ItineraryResult(itinerary, emptyList(), dataFailure = classify(boardingResult.exceptionOrNull()!!))
                } else {
                    TripCalculator.compute(itinerary, usable(first)) { line, direction -> loaded[line to direction] }
                }
            }
            TripResult(trip, results, fastestItineraryIndex(results), now)
        }

    /** Exécute une requête sous le plafond de parallélisme ; tout échec (sauf annulation) devient un [Result] en échec. */
    private suspend fun <T> guarded(block: suspend () -> T): Result<T> = permits.withPermit {
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun classify(e: Throwable): RefreshFailure = when (e) {
        is DepartureFetchException -> e.failure
        is TimetableFetchException -> e.failure
        is IOException -> RefreshFailure.Network
        else -> RefreshFailure.Server
    }

    companion object {
        const val DEFAULT_PARALLELISM = 3
        const val DEFAULT_MAX_DEPARTURES = 8
    }
}
