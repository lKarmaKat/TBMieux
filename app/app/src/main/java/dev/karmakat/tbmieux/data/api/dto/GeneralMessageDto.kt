package dev.karmakat.tbmieux.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class GeneralMessageResponse(
    @SerialName("Siri") val siri: GeneralMessageSiriDto = GeneralMessageSiriDto(),
)

@Serializable
data class GeneralMessageSiriDto(
    @SerialName("ServiceDelivery") val serviceDelivery: GeneralMessageServiceDeliveryDto = GeneralMessageServiceDeliveryDto(),
)

@Serializable
data class GeneralMessageServiceDeliveryDto(
    @SerialName("GeneralMessageDelivery") val deliveries: List<GeneralMessageDeliveryDto> = emptyList(),
)

@Serializable
data class GeneralMessageDeliveryDto(
    @SerialName("ResponseTimestamp") val responseTimestamp: String? = null,
    /**
     * Ne PAS s'y fier : la réponse réelle du 2026-12-15 (77 messages, exemple de specs/exemples) porte `Status: false`.
     */
    @SerialName("Status") val status: Boolean? = null,
    /** Présent (non nul) : la livraison est une erreur du serveur, quelle que soit sa forme. */
    @SerialName("ErrorCondition") val errorCondition: JsonElement? = null,
    @SerialName("GeneralMessage") val messages: List<GeneralMessageDto> = emptyList(),
)

@Serializable
data class GeneralMessageDto(
    @SerialName("InfoMessageIdentifier") val identifier: ValueDto? = null,
    @SerialName("InfoMessageVersion") val version: Long? = null,
    @SerialName("InfoChannelRef") val channel: ValueDto? = null,
    /** Absent pour certains messages (9 sur 77 constatés) : fin de validité inconnue. */
    @SerialName("ValidUntilTime") val validUntilTime: String? = null,
    @SerialName("Content") val content: GeneralMessageContentDto? = null,
)

@Serializable
data class GeneralMessageContentDto(
    @SerialName("LineRef") val lineRefs: List<ValueDto> = emptyList(),
    @SerialName("StopPointRef") val stopPointRefs: List<ValueDto> = emptyList(),
    @SerialName("Message") val messages: List<MessageTextDto> = emptyList(),
)

@Serializable
data class MessageTextDto(
    /** `shortMessage` ou `longMessage`. */
    @SerialName("MessageType") val messageType: String? = null,
    @SerialName("MessageText") val messageText: LocalizedValueDto? = null,
)
