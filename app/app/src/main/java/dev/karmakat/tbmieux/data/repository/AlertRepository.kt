package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.domain.Alert
import java.time.Instant

/** Perturbations et informations. Sans cache en S1 (le cache `AlertCache` arrive en S4). */
class AlertRepository(private val api: TbmApi) {

    /**
     * Messages encore valides à [now] : `validUntil > now`. Un message sans date de fin
     * (champ absent) est conservé, sa fin de validité étant inconnue.
     * @throws TbmApiException en cas d'erreur réseau, HTTP ou de réponse illisible.
     */
    suspend fun fetchActiveAlerts(now: Instant): List<Alert> =
        apiCall { api.generalMessage() }.toDomain()
            .filter { it.validUntil == null || it.validUntil > now }
}
