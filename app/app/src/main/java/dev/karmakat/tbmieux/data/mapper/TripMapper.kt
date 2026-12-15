package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.db.TripEntity
import dev.karmakat.tbmieux.data.db.TripStepEntity
import dev.karmakat.tbmieux.data.db.TripWithItineraries
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.END_OF_DAY
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import java.time.DayOfWeek
import java.time.LocalTime

fun Set<DayOfWeek>.toMask(): Int = fold(0) { mask, day -> mask or (1 shl (day.value - 1)) }

fun Int.toDays(): Set<DayOfWeek> = DayOfWeek.entries.filter { this and (1 shl (it.value - 1)) != 0 }.toSet()

/** Minutes depuis minuit ; [END_OF_DAY] (24:00) donne 1440. */
fun LocalTime.toMinuteOfDay(): Int = if (this == END_OF_DAY) MINUTES_PER_DAY else hour * 60 + minute

/** Réciproque de [toMinuteOfDay] : 1440 (ou plus) = [END_OF_DAY]. */
fun Int.toLocalTime(): LocalTime = if (this >= MINUTES_PER_DAY) END_OF_DAY else LocalTime.ofSecondOfDay(coerceAtLeast(0) * 60L)

private const val MINUTES_PER_DAY = 24 * 60

fun TripWithItineraries.toDomain(): Trip {
    val days = trip.rangeDays
    val start = trip.rangeStartMinute
    val end = trip.rangeEndMinute
    val range = if (days != null && start != null && end != null) {
        ActivationRange(days.toDays(), start.toLocalTime(), end.toLocalTime())
    } else {
        null
    }
    return Trip(
        id = trip.id,
        name = trip.name,
        position = trip.position,
        itineraries = itineraries.sortedBy { it.itinerary.position }.map { itinerary ->
            Itinerary(itinerary.steps.sortedBy { it.position }.map { it.toDomain() })
        },
        range = range,
    )
}

private fun TripStepEntity.toDomain() = Step(
    lineRef = lineRef,
    lineCode = lineCode,
    boardStopRef = boardStopRef,
    boardStopName = boardStopName,
    directionRef = directionRef,
    directionLabel = directionLabel,
    alightStopRef = alightStopRef,
    alightStopName = alightStopName,
    walkMarginMinutes = walkMarginMinutes,
)

fun Trip.toEntity() = TripEntity(
    id = id,
    name = name,
    position = position,
    rangeDays = range?.days?.toMask(),
    rangeStartMinute = range?.start?.toMinuteOfDay(),
    rangeEndMinute = range?.end?.toMinuteOfDay(),
)

fun Step.toEntity() = TripStepEntity(
    itineraryId = 0,
    position = 0,
    lineRef = lineRef,
    lineCode = lineCode,
    boardStopRef = boardStopRef,
    boardStopName = boardStopName,
    directionRef = directionRef,
    directionLabel = directionLabel,
    alightStopRef = alightStopRef,
    alightStopName = alightStopName,
    walkMarginMinutes = walkMarginMinutes,
)
