package dev.karmakat.tbmieux.domain

import java.time.Instant

/** Ce qu'on peut dire d'un itinéraire calculé (affichage du détail et du widget). */
sealed interface ItineraryStatus {
    /** Au moins un départ utilisable. */
    data object Departures : ItineraryStatus

    /** Aucun départ : vraie fin de service ou horaire sans course (« Aucun départ »). */
    data object NoDeparture : ItineraryStatus

    /** Un arrêt de montée ou de descente n'est pas desservi dans ce sens : erreur de saisie probable (« Arrêt non desservi »). */
    data object StopNotServed : ItineraryStatus

    /**
     * Des passages existent mais leur course est absente de l'horaire (qui se limite à une dizaine de courses) : on ne peut pas
     * conclure à une fin de service (« Horaire incomplet »).
     */
    data object IncompleteTimetable : ItineraryStatus

    /** La descente est avant la montée : l'itinéraire est incohérent. */
    data object Invalid : ItineraryStatus

    /** Données non récupérées (réseau ou serveur) : « Données indisponibles ». */
    data class Unavailable(val failure: RefreshFailure) : ItineraryStatus
}

val ItineraryResult.status: ItineraryStatus
    get() = when {
        dataFailure != null -> ItineraryStatus.Unavailable(dataFailure)
        completeChains.isNotEmpty() -> ItineraryStatus.Departures
        isInvalid -> ItineraryStatus.Invalid
        chains.any { it is ChainOutcome.Failed && it.reason == ChainFailure.TimetableUnavailable } ->
            ItineraryStatus.Unavailable(RefreshFailure.Server)
        failedWith(ChainFailure.BoardStopNotServed, ChainFailure.AlightStopNotServed) -> ItineraryStatus.StopNotServed
        failedWith(ChainFailure.JourneyUnknown) -> ItineraryStatus.IncompleteTimetable
        else -> ItineraryStatus.NoDeparture
    }

private fun ItineraryResult.failedWith(vararg reasons: ChainFailure): Boolean =
    chains.any { it is ChainOutcome.Failed && it.reason in reasons }

/** Garde les chaînes dont le départ n'est pas passé à [now] (avec elles, « précédent » ne revient jamais sur un bus parti). */
fun ItineraryResult.upcoming(now: Instant): ItineraryResult = copy(chains = chains.filter { !it.departureAt.isBefore(now) })

/** Résultat réduit aux départs à venir ; l'itinéraire le plus rapide est recalculé. */
fun TripResult.upcoming(now: Instant): TripResult {
    val kept = itineraries.map { it.upcoming(now) }
    return copy(itineraries = kept, fastestIndex = fastestItineraryIndex(kept))
}

/** Résultat d'une fusion : [degraded] = au moins un itinéraire garde ses anciennes données faute de nouvelles. */
data class MergedTripResult(val result: TripResult, val degraded: Boolean)

/**
 * Une réponse en échec ne vide jamais le cache : un itinéraire dont les nouvelles données sont indisponibles garde son ancien
 * résultat (même itinéraire, ancien résultat exploitable). Les autres prennent le nouveau.
 */
fun mergeKeepingGood(previous: TripResult?, fresh: TripResult): MergedTripResult {
    if (previous == null) return MergedTripResult(fresh, degraded = false)
    var degraded = false
    val merged = fresh.itineraries.mapIndexed { index, itinerary ->
        val old = previous.itineraries.getOrNull(index)
        if (itinerary.status is ItineraryStatus.Unavailable && old != null && old.itinerary == itinerary.itinerary &&
            old.status !is ItineraryStatus.Unavailable
        ) {
            degraded = true
            old
        } else {
            itinerary
        }
    }
    if (!degraded) return MergedTripResult(fresh, degraded = false)
    val computedAt = if (previous.computedAt.isBefore(fresh.computedAt)) previous.computedAt else fresh.computedAt
    return MergedTripResult(TripResult(fresh.trip, merged, fastestItineraryIndex(merged), computedAt), degraded = true)
}

/** Vrai si tous les itinéraires sont « Données indisponibles » (rien à montrer). */
val TripResult.allUnavailable: Boolean get() = itineraries.isNotEmpty() && itineraries.all { it.status is ItineraryStatus.Unavailable }
