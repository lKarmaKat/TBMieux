package dev.karmakat.tbmieux.domain

import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException

/**
 * Passages **en retard** que stop-monitoring ne (ou plus) renvoie pas : une course dont l'heure théorique est déjà passée mais dont
 * l'heure prévue (temps réel) est encore à venir (ex. théorique il y a 30 min, prévue dans 1 min). `estimated-timetable` les conserve.
 *
 * Seuls sont retenus les passages absents de [known] (références de course déjà présentes dans stop-monitoring), au temps réel
 * exploitable, dont la théorique est échue et la prévue à venir. Le filtrage et le tri se font donc sur l'heure **prévue**.
 */
fun delayedDepartures(
    timetable: EstimatedTimetable,
    stopPointRef: String,
    known: Set<String>,
    now: Instant,
    directionNames: Map<String, String> = emptyMap(),
): List<Departure> = timetable.journeys.mapNotNull { journey ->
    if (journey.cancelled) return@mapNotNull null
    val ref = journey.vehicleJourneyRef.removeSuffix(EstimatedTimetable.LOC_SUFFIX)
    if (ref in known || journey.vehicleJourneyRef in known) return@mapNotNull null
    val call = journey.calls.firstOrNull { it.stopPointRef == stopPointRef }?.alightTime ?: return@mapNotNull null
    val aimed = call.aimed ?: return@mapNotNull null
    if (!call.isRealtime || aimed.isAfter(now) || !call.at.isAfter(now)) return@mapNotNull null
    Departure(
        lineRef = journey.lineRef,
        directionRef = journey.directionRef,
        directionName = directionNames[journey.directionRef],
        journeyRef = ref,
        expectedAt = call.at,
        aimedAt = aimed,
    )
}

/**
 * Complète stop-monitoring avec les passages en retard de [delayedDepartures]. Un échec de `estimated-timetable` n'est jamais une
 * erreur : on garde stop-monitoring tel quel (seule l'annulation se propage). `estimated-timetable` n'est lu qu'une fois stop-monitoring
 * réussi, par ligne et par sens (cache mémoire de 60 s côté dépôt).
 */
class DelayedDepartureSource(
    private val delegate: DepartureSource,
    private val timetables: TimetableSource,
    private val clock: Clock,
    private val directions: List<String> = listOf("0", "1"),
) : DelayScopedDepartureSource {

    override suspend fun fetch(stopPointRef: String, lineRef: String?): DepartureBatch {
        val batch = delegate.fetch(stopPointRef, lineRef)
        return complete(batch, stopPointRef, if (lineRef != null) setOf(lineRef) else batch.departures.map { it.lineRef }.toSet())
    }

    /** `stop-monitoring` pour toutes les lignes du quai ; `estimated-timetable` seulement pour [delayLines] (coût réseau des favoris). */
    override suspend fun fetchDelayScoped(stopPointRef: String, delayLines: Set<String>): DepartureBatch =
        complete(delegate.fetch(stopPointRef, null), stopPointRef, delayLines)

    private suspend fun complete(batch: DepartureBatch, stopPointRef: String, lines: Set<String>): DepartureBatch {
        if (lines.isEmpty()) return batch
        val known = batch.departures.mapNotNull { it.journeyRef }.toSet()
        val names = batch.departures.mapNotNull { d -> d.directionName?.let { d.directionRef to it } }.toMap()
        val now = clock.instant()
        val extra = ArrayList<Departure>()
        for (line in lines) for (direction in directions) {
            try {
                extra += delayedDepartures(timetables.timetable(line, direction), stopPointRef, known, now, names)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // estimated-timetable est un complément : son échec ne doit jamais faire échouer l'actualisation.
            }
        }
        if (extra.isEmpty()) return batch
        val sorted = (batch.departures + extra).sortedWith(compareBy<Departure, Instant?>(nullsLast()) { it.expectedAt ?: it.aimedAt })
        return batch.copy(departures = sorted)
    }
}
