package dev.karmakat.tbmieux.data.api

import java.io.IOException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/** Erreur contrôlée de l'accès à l'API : réseau, statut HTTP non 2xx, ou réponse illisible. */
class TbmApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /**
     * Vrai pour un problème de réseau (hors ligne, délai dépassé) ; faux pour une erreur HTTP ou une réponse illisible.
     * Remonte toute la chaîne des causes : la récupération de traces de coroutines peut envelopper l'exception d'origine.
     */
    val isNetworkError: Boolean get() = generateSequence<Throwable>(cause) { it.cause }.any { it is IOException }
}

/**
 * Exécute un appel d'API en convertissant les erreurs attendues en [TbmApiException].
 * Les annulations de coroutine et les erreurs de programmation ne sont pas capturées.
 */
internal suspend inline fun <T> apiCall(block: () -> T): T = try {
    block()
} catch (e: HttpException) {
    throw TbmApiException("Réponse HTTP ${e.code()} de l'API TBM", e)
} catch (e: IOException) {
    throw TbmApiException("Erreur réseau : ${e.message}", e)
} catch (e: SerializationException) {
    throw TbmApiException("Réponse illisible de l'API TBM : ${e.message}", e)
}
