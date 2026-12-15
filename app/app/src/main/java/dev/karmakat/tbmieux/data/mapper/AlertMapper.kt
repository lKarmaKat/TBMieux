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
import kotlinx.serialization.json.JsonNull

/**
 * Tous les messages du réseau, un [Alert] par couple (message, ligne).
 *
 * @throws TbmApiException si la réponse est « cassée » alors que le HTTP est 200 : elle ne doit jamais passer pour
 * « aucun message » (cela effacerait un cache valide). Sont invalides : aucune livraison, aucun `ResponseTimestamp`
 * exploitable, une `ErrorCondition`, ou des messages dont aucun n'a d'identifiant. Une livraison `Status: false` sans aucun
 * message est ambiguë : elle est signalée par [AlertBatch.unconfirmedEmpty] (la source décide, voir `AlertRepository`).
 * Un jeu valide sans aucun message (ou dont tous les messages sont échus) est un cas normal, qui remplace le cache.
 * Le `Status: false` d'une livraison **avec** messages n'est pas une erreur : la vraie réponse du réseau le porte.
 *
 * Messages sans `LineRef` : ignorés (rien à quoi les rattacher ; aucun cas constaté sur 77). Identifiant en double :
 * seule la version la plus élevée est gardée (les lignes des entrées de cette version sont réunies).
 */
fun GeneralMessageResponse.toAlertBatch(onWarning: (String) -> Unit = {}): AlertBatch {
    val deliveries = siri.serviceDelivery.deliveries
    if (deliveries.isEmpty()) throw TbmApiException("Réponse general-message sans GeneralMessageDelivery")
    val responseAt = deliveries.firstNotNullOfOrNull { parseInstant(it.responseTimestamp) }
        ?: throw TbmApiException("Réponse general-message sans ResponseTimestamp exploitable")
    if (deliveries.any { it.errorCondition != null && it.errorCondition !is JsonNull }) {
        throw TbmApiException("Réponse general-message avec ErrorCondition")
    }
    val messages = deliveries.flatMap { it.messages }
    val unconfirmedEmpty = messages.isEmpty() && deliveries.any { it.status == false }
    val identified = messages.filter { !it.identifier?.value.isNullOrBlank() }
    if (messages.isNotEmpty() && identified.isEmpty()) {
        throw TbmApiException("Réponse general-message : ${messages.size} message(s), aucun exploitable")
    }
    val alerts = identified.groupBy { it.identifier!!.value!!.trim() }.flatMap { (id, entries) ->
        val version = entries.maxOf { it.version ?: 0L }
        val latest = entries.filter { (it.version ?: 0L) == version }
        val lineRefs = latest.flatMap { it.content?.lineRefs.orEmpty() }
            .mapNotNull { it.value?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        // Canal, textes et fin de validité ne dépendent pas de la ligne : calculés (et nettoyés) une seule fois par message.
        val base = latest.last().toAlert(id, version, lineRef = "", onWarning)
        lineRefs.map { lineRef -> base.copy(lineRef = lineRef) }
    }
    return AlertBatch(responseAt = responseAt, alerts = alerts, unconfirmedEmpty = unconfirmedEmpty)
}

private fun GeneralMessageDto.toAlert(id: String, version: Long, lineRef: String, onWarning: (String) -> Unit): Alert {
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
        validUntil = parseInstant(validUntilTime).also {
            if (it == null && !validUntilTime.isNullOrBlank()) {
                onWarning("ValidUntilTime illisible pour le message $id : « ${validUntilTime.take(40)} » (fin de validité inconnue)")
            }
        },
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
