package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.api.dto.MonitoredStopVisitDto
import dev.karmakat.tbmieux.data.db.DepartureCacheEntity
import dev.karmakat.tbmieux.data.db.StopFetchWithDepartures
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.StopDepartures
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

/**
 * Passages vers lignes du cache. La clé primaire est (arrêt, ligne, direction, course) : sans référence de course,
 * une valeur de repli est fabriquée à partir de l'heure ; les doublons exacts (même course vue deux fois à l'arrêt)
 * reçoivent un suffixe `#n` pour qu'aucune ligne ne s'écrase. Les passages sans aucune heure sont écartés.
 */
fun List<Departure>.toEntities(stopPointRef: String): List<DepartureCacheEntity> {
    val seen = HashMap<List<String>, Int>()
    return mapNotNull { departure ->
        if (departure.expectedAt == null && departure.aimedAt == null) return@mapNotNull null
        val base = departure.journeyRef
            ?: "anonymous:${(departure.aimedAt ?: departure.expectedAt)!!.toEpochMilli()}"
        val key = listOf(departure.lineRef, departure.directionRef, base)
        val rank = seen.merge(key, 1, Int::plus)!!
        DepartureCacheEntity(
            stopPointRef = stopPointRef,
            lineRef = departure.lineRef,
            directionRef = departure.directionRef,
            journeyRef = if (rank == 1) base else "$base#$rank",
            expectedAt = departure.expectedAt?.toEpochMilli(),
            aimedAt = departure.aimedAt?.toEpochMilli(),
            directionName = departure.directionName,
        )
    }
}

fun StopFetchWithDepartures.toDomain() = StopDepartures(
    stopPointRef = fetch.stopPointRef,
    responseAt = fetch.responseAt?.let(Instant::ofEpochMilli),
    fetchedAt = Instant.ofEpochMilli(fetch.fetchedAt),
    departures = departures.map {
        Departure(
            lineRef = it.lineRef,
            directionRef = it.directionRef,
            directionName = it.directionName,
            journeyRef = it.journeyRef,
            expectedAt = it.expectedAt?.let(Instant::ofEpochMilli),
            aimedAt = it.aimedAt?.let(Instant::ofEpochMilli),
        )
    },
)
