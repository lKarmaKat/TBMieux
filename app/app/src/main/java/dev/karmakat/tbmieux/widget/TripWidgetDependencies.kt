package dev.karmakat.tbmieux.widget

import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripRepository
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.domain.TripResultsStore

/** Ce dont le widget des trajets a besoin en plus des dépendances communes (absent des tests des autres widgets). */
interface TripWidgetDependencies {
    val tripRepository: TripRepository

    /** Calcule les résultats des trajets donnés (production : `ComputeTripResults`, requêtes mutualisées et plafonnées). */
    suspend fun compute(trips: List<Trip>): List<TripResult>

    val results: TripResultsStore

    /** Identifiants des widgets de trajets posés (système). */
    val liveTripWidgetIds: LiveWidgetIds
}
