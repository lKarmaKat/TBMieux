package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.db.TripEntity
import dev.karmakat.tbmieux.data.db.TripStepEntity
import dev.karmakat.tbmieux.data.db.TripWithItineraries
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import java.time.DayOfWeek
import java.time.LocalTime

fun Set<DayOfWeek>.toMask(): Int = fold(0) { mask, day -> mask or (1 shl (day.value - 1)) }

fun Int.toDays(): Set<DayOfWeek> = DayOfWeek.entries.filter { this and (1 shl (it.value - 1)) != 0 }.toSet()

fun TripWithItineraries.toDomain(): Trip {
    val days = trip.rangeDays
    val start = trip.rangeStartMinute
    val end = trip.rangeEndMinute
    val range = if (days != null && start != null && end != null) {
        ActivationRange(days.toDays(), LocalTime.ofSecondOfDay(start * 60L), LocalTime.ofSecondOfDay(end * 60L))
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
    rangeStartMinute = range?.start?.let { it.hour * 60 + it.minute },
    rangeEndMinute = range?.end?.let { it.hour * 60 + it.minute },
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
