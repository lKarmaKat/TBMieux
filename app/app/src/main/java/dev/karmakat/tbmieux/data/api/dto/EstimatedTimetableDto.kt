package dev.karmakat.tbmieux.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** Réponse `estimated-timetable` (~120 Ko) : seuls les champs utiles sont déclarés, tous tolérants. */
@Serializable
data class EstimatedTimetableResponse(
    @SerialName("Siri") val siri: EstimatedTimetableSiriDto = EstimatedTimetableSiriDto(),
)

@Serializable
data class EstimatedTimetableSiriDto(
    @SerialName("ServiceDelivery") val serviceDelivery: EstimatedTimetableServiceDeliveryDto = EstimatedTimetableServiceDeliveryDto(),
)

@Serializable
data class EstimatedTimetableServiceDeliveryDto(
    @SerialName("ResponseTimestamp") val responseTimestamp: String? = null,
    @SerialName("EstimatedTimetableDelivery") val deliveries: List<EstimatedTimetableDeliveryDto> = emptyList(),
)

@Serializable
data class EstimatedTimetableDeliveryDto(
    @SerialName("ResponseTimestamp") val responseTimestamp: String? = null,
    /** `Status: false` est NORMAL pour cette méthode (constaté sur la vraie réponse) : à ne jamais traiter comme une erreur. */
    @SerialName("Status") val status: Boolean? = null,
    /** Présent (non nul) : erreur du serveur, quelle que soit sa forme. */
    @SerialName("ErrorCondition") val errorCondition: JsonElement? = null,
    /** `null` (absent) se distingue d'une liste vide : une livraison sans cadre est une réponse cassée. */
    @SerialName("EstimatedJourneyVersionFrame") val frames: List<EstimatedJourneyVersionFrameDto>? = null,
)

@Serializable
data class EstimatedJourneyVersionFrameDto(
    @SerialName("EstimatedVehicleJourney") val journeys: List<EstimatedVehicleJourneyDto> = emptyList(),
)

@Serializable
data class EstimatedVehicleJourneyDto(
    @SerialName("LineRef") val lineRef: ValueDto? = null,
    @SerialName("DirectionRef") val directionRef: ValueDto? = null,
    @SerialName("VehicleJourneyRef") val vehicleJourneyRef: ValueDto? = null,
    @SerialName("Cancellation") val cancellation: Boolean? = null,
    @SerialName("EstimatedCalls") val calls: EstimatedCallsDto? = null,
)

@Serializable
data class EstimatedCallsDto(
    @SerialName("EstimatedCall") val calls: List<EstimatedCallDto> = emptyList(),
)

@Serializable
data class EstimatedCallDto(
    @SerialName("StopPointRef") val stopPointRef: ValueDto? = null,
    @SerialName("AimedArrivalTime") val aimedArrivalTime: String? = null,
    @SerialName("ExpectedArrivalTime") val expectedArrivalTime: String? = null,
    @SerialName("AimedDepartureTime") val aimedDepartureTime: String? = null,
    @SerialName("ExpectedDepartureTime") val expectedDepartureTime: String? = null,
)
