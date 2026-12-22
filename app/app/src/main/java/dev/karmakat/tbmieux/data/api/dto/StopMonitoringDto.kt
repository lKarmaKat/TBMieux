package dev.karmakat.tbmieux.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StopMonitoringResponse(
    @SerialName("Siri") val siri: StopMonitoringSiriDto = StopMonitoringSiriDto(),
)

@Serializable
data class StopMonitoringSiriDto(
    @SerialName("ServiceDelivery") val serviceDelivery: StopMonitoringServiceDeliveryDto = StopMonitoringServiceDeliveryDto(),
)

@Serializable
data class StopMonitoringServiceDeliveryDto(
    @SerialName("ResponseTimestamp") val responseTimestamp: String? = null,
    @SerialName("StopMonitoringDelivery") val deliveries: List<StopMonitoringDeliveryDto> = emptyList(),
)

@Serializable
data class StopMonitoringDeliveryDto(
    @SerialName("ResponseTimestamp") val responseTimestamp: String? = null,
    /** `false` : le serveur déclare la livraison en échec (à ne pas confondre avec « aucun passage »). */
    @SerialName("Status") val status: Boolean? = null,
    @SerialName("MonitoredStopVisit") val visits: List<MonitoredStopVisitDto> = emptyList(),
)

@Serializable
data class MonitoredStopVisitDto(
    @SerialName("MonitoredVehicleJourney") val journey: MonitoredVehicleJourneyDto? = null,
)

@Serializable
data class MonitoredVehicleJourneyDto(
    @SerialName("LineRef") val lineRef: ValueDto? = null,
    @SerialName("DirectionRef") val directionRef: ValueDto? = null,
    @SerialName("FramedVehicleJourneyRef") val framedVehicleJourneyRef: FramedVehicleJourneyRefDto? = null,
    @SerialName("DirectionName") val directionName: List<LocalizedValueDto> = emptyList(),
    @SerialName("DestinationName") val destinationName: List<LocalizedValueDto> = emptyList(),
    @SerialName("MonitoredCall") val call: MonitoredCallDto? = null,
)

@Serializable
data class FramedVehicleJourneyRefDto(
    @SerialName("DatedVehicleJourneyRef") val datedVehicleJourneyRef: String? = null,
)

/** Seuls les champs utilisés sont déclarés (les autres, ex. Order, sont ignorés). Les heures « Expected* » peuvent être absentes (course non suivie en temps réel). */
@Serializable
data class MonitoredCallDto(
    @SerialName("ExpectedArrivalTime") val expectedArrivalTime: String? = null,
    @SerialName("ExpectedDepartureTime") val expectedDepartureTime: String? = null,
    @SerialName("AimedArrivalTime") val aimedArrivalTime: String? = null,
    @SerialName("AimedDepartureTime") val aimedDepartureTime: String? = null,
)
