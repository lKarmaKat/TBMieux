package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.domain.DepartureBatch

/** Prochains passages à un arrêt. Sans cache en S1 (le cache `DepartureCache` arrive en S3). */
class DepartureRepository(private val api: TbmApi) {

    /**
     * @param lineRef filtre optionnel côté serveur ; le filtre par direction reste à faire côté client.
     * @throws TbmApiException en cas d'erreur réseau, HTTP ou de réponse illisible.
     */
    suspend fun fetchDepartures(stopPointRef: String, lineRef: String? = null): DepartureBatch =
        apiCall { api.stopMonitoring(stopPointRef, lineRef) }.toDomain(stopPointRef)
}
