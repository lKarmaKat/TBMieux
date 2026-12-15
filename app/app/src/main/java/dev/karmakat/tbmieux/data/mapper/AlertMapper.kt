package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.dto.GeneralMessageDto
import dev.karmakat.tbmieux.data.api.dto.GeneralMessageResponse
import dev.karmakat.tbmieux.data.db.AlertCacheEntity
import dev.karmakat.tbmieux.domain.ALERT_LONG_TEXT_MAX
import dev.karmakat.tbmieux.domain.ALERT_SHORT_TEXT_MAX
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertBatch
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.cleanAlertText
import java.time.Instant

/**
 * Tous les messages du réseau, un [Alert] par couple (message, ligne).
 *
 * @throws TbmApiException si la réponse est « cassée » alors que le HTTP est 200 : elle ne doit jamais passer pour
 * « aucun message » (cela effacerait un cache valide). Sont invalides : aucune livraison, aucun `ResponseTimestamp`
 * exploitable, des messages dont aucun n'a d'identifiant, ou une livraison `Status: false` sans aucun message.
 * Un jeu valide sans aucun message (ou dont tous les messages sont échus) est un cas normal, qui remplace le cache.
 * Le `Status: false` d'une livraison **avec** messages n'est pas une erreur : la vraie réponse du réseau le porte.
 *
 * Messages sans `LineRef` : ignorés (rien à quoi les rattacher ; aucun cas constaté sur 77). Identifiant en double :
 * seule la version la plus élevée est gardée (les lignes des entrées de cette version sont réunies).
 */
fun GeneralMessageResponse.toAlertBatch(): AlertBatch {
    val deliveries = siri.serviceDelivery.deliveries
    if (deliveries.isEmpty()) throw TbmApiException("Réponse general-message sans GeneralMessageDelivery")
    val responseAt = deliveries.firstNotNullOfOrNull { parseInstant(it.responseTimestamp) }
        ?: throw TbmApiException("Réponse general-message sans ResponseTimestamp exploitable")
    val messages = deliveries.flatMap { it.messages }
    if (messages.isEmpty() && deliveries.any { it.status == false }) {
        throw TbmApiException("Réponse general-message vide avec Status=false")
    }
    val identified = messages.filter { !it.identifier?.value.isNullOrBlank() }
    if (messages.isNotEmpty() && identified.isEmpty()) {
        throw TbmApiException("Réponse general-message : ${messages.size} message(s), aucun exploitable")
    }
    val alerts = identified.groupBy { it.identifier!!.value!!.trim() }.flatMap { (id, entries) ->
        val version = entries.maxOf { it.version ?: 0L }
        val latest = entries.filter { (it.version ?: 0L) == version }
        val lineRefs = latest.flatMap { it.content?.lineRefs.orEmpty() }
            .mapNotNull { it.value?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        val message = latest.last()
        lineRefs.map { lineRef -> message.toAlert(id, version, lineRef) }
    }
    return AlertBatch(responseAt = responseAt, alerts = alerts)
}

private fun GeneralMessageDto.toAlert(id: String, version: Long, lineRef: String): Alert {
    val texts = content?.messages.orEmpty()
    fun text(type: String) = texts.firstOrNull { it.messageType.equals(type, ignoreCase = true) && !it.messageText?.value.isNullOrBlank() }
        ?.messageText?.value
    return Alert(
        id = id,
        version = version,
        // Canal inconnu : traité comme simple information (moins alarmant qu'une perturbation).
        channel = if (channel?.value?.trim().equals("Perturbation", ignoreCase = true)) AlertChannel.Perturbation else AlertChannel.Information,
        lineRef = lineRef,
        shortText = cleanAlertText(text("shortMessage"), ALERT_SHORT_TEXT_MAX, singleLine = true),
        longText = cleanAlertText(text("longMessage"), ALERT_LONG_TEXT_MAX),
        validUntil = parseInstant(validUntilTime),
    )
}

/** Alertes vers lignes du cache. [fetchedAt] : instant de la récupération. */
fun List<Alert>.toEntities(fetchedAt: Instant): List<AlertCacheEntity> = map {
    AlertCacheEntity(
        messageId = it.id,
        version = it.version,
        channel = it.channel.name,
        lineRef = it.lineRef,
        shortText = it.shortText,
        longText = it.longText,
        validUntil = it.validUntil?.toEpochMilli(),
        fetchedAt = fetchedAt.toEpochMilli(),
    )
}

fun AlertCacheEntity.toDomain() = Alert(
    id = messageId,
    version = version,
    channel = if (channel == AlertChannel.Perturbation.name) AlertChannel.Perturbation else AlertChannel.Information,
    lineRef = lineRef,
    shortText = shortText,
    longText = longText,
    validUntil = validUntil?.let(Instant::ofEpochMilli),
)
