package dev.karmakat.tbmieux.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Mémorise que la conversion des favoris en trajets est terminée (une seule fois par installation). */
interface FavoriteConversionState {
    suspend fun isDone(): Boolean
    suspend fun markDone()
}

/**
 * Conversion des favoris existants en trajets (specs/08 §7), faite par l'application au démarrage plutôt que par une migration Room :
 * elle ne touche jamais à la table des favoris (aucune perte possible), reste lisible et testable, et un échec se rejoue au
 * lancement suivant. Chaque favori (arrêt + ligne + sens) devient un trajet à 1 itinéraire et 1 étape, sans arrêt de descente
 * ([Step.hasAlight] faux), sans plage (toujours actif), à la suite des trajets existants et dans l'ordre des favoris.
 *
 * Idempotente : un favori dont le trajet converti existe déjà (même ligne, arrêt et sens, sans descente) est ignoré, et la
 * conversion n'est marquée terminée qu'une fois tous les favoris traités (un trajet supprimé ensuite par l'utilisateur ne revient pas).
 */
class ConvertFavoritesToTrips(
    private val favorites: FavoriteRepository,
    private val trips: TripRepository,
    private val state: FavoriteConversionState,
    /** Nom du trajet créé pour un favori (texte de `strings.xml`). */
    private val nameOf: (Favorite) -> String,
) {
    /** Renvoie le nombre de trajets créés. Les erreurs de stockage remontent (sauf par favori : voir ci-dessous) ; l'annulation aussi. */
    suspend operator fun invoke(): Int {
        if (state.isDone()) return 0
        val existing = trips.trips.first()
        val known = existing.mapNotNull { trip -> convertedKey(trip) }.toMutableSet()
        var created = 0
        var allHandled = true
        for (favorite in favorites.favorites.first()) {
            val key = Triple(favorite.lineRef, favorite.stopPointRef, favorite.directionRef)
            if (key in known) continue
            try {
                trips.save(toTrip(favorite))
                known += key
                created++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Un favori inconvertible ne bloque pas les autres ; on réessaiera au prochain lancement.
                allHandled = false
            }
        }
        if (allHandled) state.markDone()
        return created
    }

    private fun toTrip(favorite: Favorite): Trip {
        val step = Step(
            lineRef = favorite.lineRef,
            lineCode = favorite.lineCode,
            boardStopRef = favorite.stopPointRef,
            boardStopName = favorite.stopName,
            directionRef = favorite.directionRef,
            directionLabel = favorite.directionLabel,
            alightStopRef = "",
            alightStopName = "",
            walkMarginMinutes = 0,
        )
        return Trip(id = 0, name = nameOf(favorite).ifBlank { favorite.lineCode.ifBlank { favorite.stopPointRef } }, position = 0, itineraries = listOf(Itinerary(listOf(step))), range = null)
    }

    private fun convertedKey(trip: Trip): Triple<String, String, String>? {
        val step = trip.itineraries.singleOrNull()?.steps?.singleOrNull() ?: return null
        if (step.hasAlight || trip.range != null) return null
        return Triple(step.lineRef, step.boardStopRef, step.directionRef)
    }
}
