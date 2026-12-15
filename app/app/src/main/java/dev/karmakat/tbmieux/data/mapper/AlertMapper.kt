package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.api.dto.GeneralMessageDto
import dev.karmakat.tbmieux.data.api.dto.GeneralMessageResponse
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel

fun GeneralMessageResponse.toDomain(): List<Alert> =
    siri.serviceDelivery.deliveries.flatMap { it.messages }.mapNotNull { it.toDomain() }

internal fun GeneralMessageDto.toDomain(): Alert? {
    val id = identifier?.value?.takeIf { it.isNotBlank() } ?: return null
    val texts = content?.messages.orEmpty()
    fun text(type: String) = texts.firstOrNull { it.messageType.equals(type, ignoreCase = true) }
        ?.messageText?.value?.takeIf { it.isNotBlank() }
    return Alert(
        id = id,
        version = version ?: 0L,
        // Canal inconnu : traité comme simple information (moins alarmant qu'une perturbation).
        channel = if (channel?.value.equals("Perturbation", ignoreCase = true)) {
            AlertChannel.Perturbation
        } else {
            AlertChannel.Information
        },
        lineRefs = content?.lineRefs.orEmpty().mapNotNull { it.value?.takeIf(String::isNotBlank) }.distinct(),
        shortText = text("shortMessage"),
        longText = text("longMessage"),
        validUntil = parseInstant(validUntilTime),
    )
}
