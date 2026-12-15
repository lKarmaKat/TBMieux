package dev.karmakat.tbmieux.domain

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Compteurs et date de mise à jour des référentiels (pied de page de l'écran des favoris). */
interface ReferentielInfoSource {
    val lineCount: Flow<Int>
    val stopPointCount: Flow<Int>

    /** `null` : aucune mise à jour réussie à ce jour. */
    val lastUpdated: Flow<Instant?>
}
