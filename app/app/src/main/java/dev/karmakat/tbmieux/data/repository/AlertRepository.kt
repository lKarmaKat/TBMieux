package dev.karmakat.tbmieux.data.repository

import android.util.Log
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.mapper.toAlertBatch
import dev.karmakat.tbmieux.domain.AlertBatch
import dev.karmakat.tbmieux.domain.AlertFetchException
import dev.karmakat.tbmieux.domain.AlertSource
import dev.karmakat.tbmieux.domain.RefreshFailure
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Messages du réseau (appel réseau seul : le cache est géré par `AlertCache`).
 * @param dispatcher exécute le mapping et le nettoyage des textes (jamais sur le thread principal) ; injectable en test.
 */
class AlertRepository(
    private val api: TbmApi,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** Réponses « vides et `Status: false` » consécutives ; remis à zéro dès qu'une réponse n'est plus de ce type. */
    private val unconfirmedEmptyStreak = AtomicInteger()

    /**
     * Tous les messages du réseau, y compris ceux dont la fin de validité est passée (le filtre « actif » relève de
     * l'affichage, avec l'horloge de l'appareil).
     *
     * Une réponse `Status: false` sans aucun message (ni `ErrorCondition`) est refusée la première fois (le cache est
     * conservé) puis acceptée à la deuxième réponse de ce type consécutive : une panne ne vide pas le cache, mais un
     * réseau réellement sans message finit par l'être.
     * @throws TbmApiException en cas d'erreur réseau, HTTP ou de réponse illisible ou invalide.
     */
    suspend fun fetchAlerts(): AlertBatch {
        val response = apiCall { api.generalMessage() }
        val batch = withContext(dispatcher) { response.toAlertBatch { Log.w(TAG, it) } }
        if (!batch.unconfirmedEmpty) {
            unconfirmedEmptyStreak.set(0)
            return batch
        }
        if (unconfirmedEmptyStreak.incrementAndGet() < 2) {
            throw TbmApiException("Réponse general-message vide avec Status=false (à confirmer par une deuxième réponse)")
        }
        return batch
    }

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

    private companion object {
        const val TAG = "AlertRepository"
    }
}
