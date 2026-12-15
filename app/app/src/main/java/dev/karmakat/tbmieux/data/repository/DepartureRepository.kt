package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureFetchException
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.RefreshFailure

/** Prochains passages à un arrêt (appel réseau seul : le cache est géré par `DepartureCache`). */
class DepartureRepository(private val api: TbmApi) {

    /**
     * @param lineRef filtre optionnel côté serveur ; le filtre par direction reste à faire côté client.
     * @throws TbmApiException en cas d'erreur réseau, HTTP ou de réponse illisible.
     */
    suspend fun fetchDepartures(stopPointRef: String, lineRef: String? = null): DepartureBatch =
        apiCall { api.stopMonitoring(stopPointRef, lineRef) }.toDomain(stopPointRef)

    /** Source pour `RefreshDepartures` : les erreurs d'API sont classées en réseau / serveur. */
    fun asRefreshSource(): DepartureSource = DepartureSource { stopPointRef, lineRef ->
        try {
            fetchDepartures(stopPointRef, lineRef)
        } catch (e: TbmApiException) {
            throw DepartureFetchException(
                failure = if (e.isNetworkError) RefreshFailure.Network else RefreshFailure.Server,
                message = e.message ?: "Erreur de l'API TBM",
                cause = e,
            )
        }
    }
}
