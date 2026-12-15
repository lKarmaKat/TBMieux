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
