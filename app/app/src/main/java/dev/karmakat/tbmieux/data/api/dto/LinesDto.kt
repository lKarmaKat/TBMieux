package dev.karmakat.tbmieux.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LinesDiscoveryResponse(
    @SerialName("Siri") val siri: LinesSiriDto = LinesSiriDto(),
)

@Serializable
data class LinesSiriDto(
    @SerialName("LinesDelivery") val linesDelivery: LinesDeliveryDto = LinesDeliveryDto(),
)

@Serializable
data class LinesDeliveryDto(
    @SerialName("ResponseTimestamp") val responseTimestamp: String? = null,
    @SerialName("AnnotatedLineRef") val lines: List<AnnotatedLineRefDto> = emptyList(),
)

@Serializable
data class AnnotatedLineRefDto(
    @SerialName("LineRef") val lineRef: ValueDto? = null,
    @SerialName("LineCode") val lineCode: LocalizedValueDto? = null,
    @SerialName("LineName") val lineName: List<LocalizedValueDto> = emptyList(),
    /** Absent ou vide pour de nombreuses lignes (74 sur 202 constatées). */
    @SerialName("Destinations") val destinations: List<DestinationDto> = emptyList(),
)

@Serializable
data class DestinationDto(
    @SerialName("DirectionRef") val directionRef: ValueDto? = null,
    @SerialName("PlaceName") val placeName: List<LocalizedValueDto> = emptyList(),
)
