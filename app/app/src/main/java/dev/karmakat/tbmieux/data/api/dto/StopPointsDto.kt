package dev.karmakat.tbmieux.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StopPointsDiscoveryResponse(
    @SerialName("Siri") val siri: StopPointsSiriDto = StopPointsSiriDto(),
)

@Serializable
data class StopPointsSiriDto(
    @SerialName("StopPointsDelivery") val stopPointsDelivery: StopPointsDeliveryDto = StopPointsDeliveryDto(),
)

@Serializable
data class StopPointsDeliveryDto(
    @SerialName("ResponseTimestamp") val responseTimestamp: String? = null,
    @SerialName("AnnotatedStopPointRef") val stopPoints: List<AnnotatedStopPointRefDto> = emptyList(),
)

@Serializable
data class AnnotatedStopPointRefDto(
    @SerialName("StopPointRef") val stopPointRef: ValueDto? = null,
    /** Absent pour ~25 % des arrêts physiques (dont la quasi-totalité de ceux sans ligne). */
    @SerialName("StopAreaRef") val stopAreaRef: ValueDto? = null,
    @SerialName("StopName") val stopName: LocalizedValueDto? = null,
    @SerialName("Lines") val lines: List<ValueDto> = emptyList(),
    @SerialName("Location") val location: LocationDto? = null,
)

@Serializable
data class LocationDto(
    val latitude: Double? = null,
    val longitude: Double? = null,
)
