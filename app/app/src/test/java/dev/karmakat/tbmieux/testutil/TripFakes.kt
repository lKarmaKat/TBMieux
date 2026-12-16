package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.domain.CallTime
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.EstimatedJourney
import dev.karmakat.tbmieux.domain.EstimatedTimetable
import dev.karmakat.tbmieux.domain.JourneyCall
import dev.karmakat.tbmieux.domain.Step
import java.time.Instant

/** Instant UTC du 15/12/2026 (hiver : Paris = UTC+1) ; [day] permet de passer minuit. */
fun at(hhmm: String, day: Int = 15, seconds: String = "00"): Instant =
    Instant.parse("2026-12-%02dT%s:%sZ".format(day, hhmm, seconds))

/** Appel dont l'arrivée et le départ ont la même heure théorique ; [expected] absent = course non suivie. */
fun jc(stop: String, aimed: Instant, expected: Instant? = null): JourneyCall =
    JourneyCall(stop, CallTime(aimed, expected), CallTime(aimed, expected))

fun journey(
    ref: String,
    line: String,
    direction: String,
    vararg calls: JourneyCall,
    cancelled: Boolean = false,
): EstimatedJourney = EstimatedJourney("$ref:LOC", line, direction, cancelled, calls.toList())

fun timetable(line: String, direction: String, vararg journeys: EstimatedJourney): EstimatedTimetable =
    EstimatedTimetable(line, direction, at("08:00"), journeys.toList())

fun step(line: String, board: String, direction: String, alight: String, margin: Int = 2) = Step(
    lineRef = line, lineCode = line, boardStopRef = board, boardStopName = board,
    directionRef = direction, directionLabel = direction, alightStopRef = alight, alightStopName = alight,
    walkMarginMinutes = margin,
)

/** Passage de stop-monitoring : [journeyRef] sans le suffixe `:LOC`. */
fun boarding(line: String, direction: String, journeyRef: String?, expected: Instant?, aimed: Instant? = expected) =
    Departure(line, direction, null, journeyRef, expected, aimed)

/**
 * Sources de test pour le calcul des trajets (stop-monitoring + estimated-timetable), sans réseau : [byStop] = passages par arrêt,
 * [timetables] = horaires par couple ligne + sens. [failDepartures] / [failTimetables] simulent un échec réseau.
 */
class FakeTripSources(
    var byStop: Map<String, List<Departure>> = emptyMap(),
    var timetables: List<EstimatedTimetable> = emptyList(),
) : dev.karmakat.tbmieux.domain.DepartureSource, dev.karmakat.tbmieux.domain.TimetableSource {
    @Volatile var failDepartures = false
    @Volatile var failTimetables = false
    val departureCalls = java.util.concurrent.CopyOnWriteArrayList<String>()
    val timetableCalls = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()

    override suspend fun fetch(stopPointRef: String, lineRef: String?): dev.karmakat.tbmieux.domain.DepartureBatch {
        departureCalls += stopPointRef
        if (failDepartures) {
            throw dev.karmakat.tbmieux.domain.DepartureFetchException(dev.karmakat.tbmieux.domain.RefreshFailure.Network, "hors ligne")
        }
        return dev.karmakat.tbmieux.domain.DepartureBatch(stopPointRef, at("08:00"), byStop[stopPointRef].orEmpty())
    }

    override suspend fun timetable(lineRef: String, directionRef: String): EstimatedTimetable {
        timetableCalls += lineRef to directionRef
        if (failTimetables) {
            throw dev.karmakat.tbmieux.domain.TimetableFetchException(dev.karmakat.tbmieux.domain.RefreshFailure.Network, "hors ligne")
        }
        return timetables.firstOrNull { it.lineRef == lineRef && it.directionRef == directionRef }
            ?: throw dev.karmakat.tbmieux.domain.TimetableFetchException(dev.karmakat.tbmieux.domain.RefreshFailure.Server, "inconnu")
    }
}

/** Scénario commun (UTC ; Paris = UTC+1 : 07:00Z s'affiche 08:00). Lignes L1 (A, B, C) et L2 (C, D, E), sens 0. */
object TripScenario {
    /** « Maintenant » : 08:00Z. */
    val now: Instant = at("08:00")
    val stepA = step("L1", "A", "0", "C", margin = 0)
    val stepC = step("L2", "C", "0", "E", margin = 2)

    /** Itinéraire 1 : L1 A→C puis L2 C→E ; itinéraire 2 : L1 A→C seulement. */
    val itinerary1 = dev.karmakat.tbmieux.domain.Itinerary(listOf(stepA, stepC))
    val itinerary2 = dev.karmakat.tbmieux.domain.Itinerary(listOf(stepA))
    fun trip(id: Long = 1, name: String = "Aller travail", range: dev.karmakat.tbmieux.domain.ActivationRange? = null) =
        dev.karmakat.tbmieux.domain.Trip(id, name, 0, listOf(itinerary1, itinerary2), range)

    fun departuresAtA(vararg times: String) = mapOf("A" to times.mapIndexed { i, t -> boarding("L1", "0", "j${i + 1}", at(t)) })

    private fun rt(stop: String, time: String) = jc(stop, at(time), at(time))

    val tt1 = timetable(
        "L1", "0",
        journey("j1", "L1", "0", rt("A", "08:10"), rt("B", "08:14"), rt("C", "08:25")),
        journey("j2", "L1", "0", rt("A", "08:30"), rt("B", "08:34"), rt("C", "08:45")),
        journey("j3", "L1", "0", rt("A", "09:10"), rt("B", "09:14"), rt("C", "09:25")),
    )
    val tt2 = timetable(
        "L2", "0",
        journey("k1", "L2", "0", rt("C", "08:30"), rt("D", "08:36"), rt("E", "08:45")),
        journey("k2", "L2", "0", rt("C", "08:50"), rt("D", "08:56"), rt("E", "09:05")),
        journey("k3", "L2", "0", rt("C", "09:30"), rt("D", "09:36"), rt("E", "09:45")),
    )

    /** Passages j1 (08:10), j2 (08:30), j3 (09:10) à l'arrêt A et les deux horaires. */
    fun sources() = FakeTripSources(departuresAtA("08:10", "08:30", "09:10"), listOf(tt1, tt2))
}
