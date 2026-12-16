package dev.karmakat.tbmieux.data.mapper

import android.util.Log
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.dto.EstimatedCallDto
import dev.karmakat.tbmieux.data.api.dto.EstimatedTimetableResponse
import dev.karmakat.tbmieux.data.api.dto.EstimatedVehicleJourneyDto
import dev.karmakat.tbmieux.domain.CallTime
import dev.karmakat.tbmieux.domain.EstimatedJourney
import dev.karmakat.tbmieux.domain.EstimatedTimetable
import dev.karmakat.tbmieux.domain.JourneyCall
import java.time.Instant

/**
 * Réponse `estimated-timetable` vers le domaine, pour la ligne et le sens demandés (les courses d'une autre ligne ou d'un
 * autre sens sont ignorées).
 *
 * `Status: false` est NORMAL ici (contrairement à stop-monitoring) et n'est jamais une erreur.
 *
 * @throws TbmApiException si la réponse est « cassée » alors que le HTTP est 200 : aucune livraison, `ErrorCondition`, aucun
 * `ResponseTimestamp`, ou courses présentes dont aucune n'est exploitable. Une réponse valide (horodatage, pas d'erreur) sans
 * aucune course, avec ou sans `EstimatedJourneyVersionFrame` (fin de service), donne un horaire vide. Des courses d'une autre
 * ligne ou d'un autre sens sont journalisées (`Log.w`, sans donnée de l'utilisateur) et ignorées.
 */
fun EstimatedTimetableResponse.toDomain(
    lineRef: String,
    directionRef: String,
    warn: (String) -> Unit = ::logWarning,
): EstimatedTimetable {
    val deliveries = siri.serviceDelivery.deliveries
    if (deliveries.isEmpty()) throw TbmApiException("Réponse estimated-timetable sans EstimatedTimetableDelivery")
    if (deliveries.any { it.errorCondition != null }) throw TbmApiException("Réponse estimated-timetable avec ErrorCondition")
    val responseAt = parseInstant(deliveries.first().responseTimestamp)
        ?: parseInstant(siri.serviceDelivery.responseTimestamp)
        ?: throw TbmApiException("Réponse estimated-timetable sans ResponseTimestamp exploitable")
    val raw = deliveries.flatMap { it.frames.orEmpty() }.flatMap { it.journeys }
    val parsed = raw.mapNotNull { it.toJourney() }
    if (raw.isNotEmpty() && parsed.isEmpty()) {
        throw TbmApiException("Réponse estimated-timetable : ${raw.size} course(s), aucune exploitable")
    }
    val journeys = parsed.filter { it.lineRef == lineRef && it.directionRef == directionRef }
    if (journeys.size < parsed.size) {
        warn("estimated-timetable : ${parsed.size - journeys.size} course(s) d'une autre ligne ou d'un autre sens ignorée(s)")
    }
    return EstimatedTimetable(lineRef, directionRef, responseAt, journeys)
}

internal fun EstimatedVehicleJourneyDto.toJourney(): EstimatedJourney? {
    val ref = vehicleJourneyRef?.value?.takeIf { it.isNotBlank() } ?: return null
    val line = lineRef?.value?.takeIf { it.isNotBlank() } ?: return null
    val direction = directionRef?.value?.takeIf { it.isNotBlank() } ?: return null
    val calls = calls?.calls.orEmpty().mapNotNull { it.toCall() }
    // Une course sans aucun appel exploitable ne sert à rien, sauf annulée (on veut le savoir).
    if (calls.isEmpty() && cancellation != true) return null
    return EstimatedJourney(ref, line, direction, cancelled = cancellation == true, calls = calls)
}

internal fun EstimatedCallDto.toCall(): JourneyCall? {
    val stop = stopPointRef?.value?.takeIf { it.isNotBlank() } ?: return null
    val departure = callTime(aimedDepartureTime, expectedDepartureTime)
    // Arrivée prévue aberrante : le départ prévu du même appel, s'il est exploitable, vaut mieux que la théorique.
    val arrival = callTime(aimedArrivalTime, expectedArrivalTime, fallback = departure?.takeIf { it.isRealtime }?.at)
    if (arrival == null && departure == null) return null
    return JourneyCall(stop, arrival, departure)
}

private fun callTime(aimed: String?, expected: String?, fallback: Instant? = null): CallTime? {
    val a = parseInstant(aimed)
    val e = parseInstant(expected)
    return if (a == null && e == null) null else CallTime(a, e, fallback)
}

private fun logWarning(message: String) {
    // Hors Android (tests JVM purs), Log n'est pas disponible : le journal ne doit jamais casser la conversion.
    try {
        Log.w("EstimatedTimetable", message)
    } catch (_: Throwable) {
    }
}
