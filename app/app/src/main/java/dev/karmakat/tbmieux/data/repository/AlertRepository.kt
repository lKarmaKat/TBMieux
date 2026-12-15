package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.mapper.toAlertBatch
import dev.karmakat.tbmieux.domain.AlertBatch
import dev.karmakat.tbmieux.domain.AlertFetchException
import dev.karmakat.tbmieux.domain.AlertSource
import dev.karmakat.tbmieux.domain.RefreshFailure

/** Messages du réseau (appel réseau seul : le cache est géré par `AlertCache`). */
class AlertRepository(private val api: TbmApi) {

    /**
     * Tous les messages du réseau, y compris ceux dont la fin de validité est passée (le filtre « actif » relève de
     * l'affichage, avec l'horloge de l'appareil).
     * @throws TbmApiException en cas d'erreur réseau, HTTP ou de réponse illisible ou invalide.
     */
    suspend fun fetchAlerts(): AlertBatch = apiCall { api.generalMessage() }.toAlertBatch()

    /** Source pour `RefreshAlerts` : les erreurs d'API sont classées en réseau / serveur. */
    fun asRefreshSource(): AlertSource = AlertSource {
        try {
            fetchAlerts()
        } catch (e: TbmApiException) {
            throw AlertFetchException(
                failure = if (e.isNetworkError) RefreshFailure.Network else RefreshFailure.Server,
                message = e.message ?: "Erreur de l'API TBM",
                cause = e,
            )
        }
    }
}
