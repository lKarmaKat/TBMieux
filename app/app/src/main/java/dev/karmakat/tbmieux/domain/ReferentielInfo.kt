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

/** Avancement du téléchargement initial des référentiels. */
enum class ReferentielDownloadState {
    /** Aucune information (aucun téléchargement planifié ou terminé). */
    Unknown,
    Downloading,

    /** Planifié, en attente de connexion Internet. */
    WaitingForNetwork,

    /** Dernière tentative échouée (réseau ou serveur) ; une nouvelle tentative est planifiée ou abandonnée. */
    Failed,
}
