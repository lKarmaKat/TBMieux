package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.api.dto.MonitoredStopVisitDto
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import java.time.Instant

fun StopMonitoringResponse.toDomain(stopPointRef: String): DepartureBatch {
    val deliveries = siri.serviceDelivery.deliveries
    val departures = deliveries.flatMap { it.visits }
        .mapNotNull { it.toDeparture() }
        .sortedWith(compareBy<Departure, Instant?>(nullsLast()) { it.expectedAt ?: it.aimedAt })
    val responseAt = parseInstant(deliveries.firstOrNull()?.responseTimestamp)
        ?: parseInstant(siri.serviceDelivery.responseTimestamp)
    return DepartureBatch(stopPointRef = stopPointRef, responseAt = responseAt, departures = departures)
}

internal fun MonitoredStopVisitDto.toDeparture(): Departure? {
    val journey = journey ?: return null
    val lineRef = journey.lineRef?.value?.takeIf { it.isNotBlank() } ?: return null
    val directionRef = journey.directionRef?.value?.takeIf { it.isNotBlank() } ?: return null
    val call = journey.call
    // DirectionName uniquement : le repli (lines-discovery, puis « Sens N ») relève du futur résolveur de libellés.
    val directionName = journey.directionName.firstNotNullOfOrNull { it.value?.takeIf(String::isNotBlank) }
    return Departure(
        lineRef = lineRef,
        directionRef = directionRef,
        directionName = directionName,
        journeyRef = journey.framedVehicleJourneyRef?.datedVehicleJourneyRef?.takeIf { it.isNotBlank() },
        expectedAt = parseInstant(call?.expectedArrivalTime) ?: parseInstant(call?.expectedDepartureTime),
        aimedAt = parseInstant(call?.aimedArrivalTime) ?: parseInstant(call?.aimedDepartureTime),
    )
}
