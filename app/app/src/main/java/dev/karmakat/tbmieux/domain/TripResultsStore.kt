package dev.karmakat.tbmieux.domain

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

/** Dernier résultat connu de chaque trajet actualisé, pour le widget (qui lit sans jamais appeler le réseau). */
data class TripResultsSnapshot(
    val results: Map<Long, TripResult> = emptyMap(),
    /** La dernière actualisation a échoué pour tous les trajets actifs (réseau, serveur) : « Données indisponibles » sans cache. */
    val lastFailed: Boolean = false,
    /** Début de la dernière tentative (plafond de fréquence) ; `null` si aucune. */
    val lastAttemptAt: Instant? = null,
)

/**
 * Cache mémoire des résultats de trajets, partagé par les actualisations du widget. Une réponse en échec ne vide jamais
 * l'ancien résultat ([mergeKeepingGood]). Perdu si le processus est tué : le widget affiche alors « Non chargé » jusqu'à la
 * prochaine actualisation (déclenchée par `onUpdate`, le déverrouillage ou le travail périodique).
 */
class TripResultsStore {
    private val state = AtomicReference(TripResultsSnapshot())

    val snapshot: TripResultsSnapshot get() = state.get()

    fun markAttempt(at: Instant) {
        state.updateAndGet { it.copy(lastAttemptAt = at) }
    }

    /** Fusionne [fresh] ; renvoie vrai si tous les trajets reçus sont en échec (les anciens résultats sont conservés). */
    fun update(fresh: List<TripResult>): Boolean {
        val allFailed = fresh.isNotEmpty() && fresh.all { it.allUnavailable }
        state.updateAndGet { current ->
            val merged = current.results.toMutableMap()
            fresh.forEach { result -> merged[result.trip.id] = mergeKeepingGood(current.results[result.trip.id], result).result }
            current.copy(results = merged, lastFailed = allFailed)
        }
        return allFailed
    }

    /** Oublie les résultats des trajets qui n'existent plus ou ne sont plus actifs. */
    fun retainOnly(tripIds: Set<Long>) {
        state.updateAndGet { it.copy(results = it.results.filterKeys { id -> id in tripIds }) }
    }

    fun clear() {
        state.set(TripResultsSnapshot())
    }
}
