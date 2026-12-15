package dev.karmakat.tbmieux.domain

import kotlinx.coroutines.flow.Flow

/** Nombre maximal de favoris par widget : ce que le plus grand format affiche (specs/03 : « jusqu'à ~6 ») ; au-delà, le choix est refusé avec un message. */
const val MAX_WIDGET_FAVORITES = 6

/** Configuration des widgets posés : pour chaque `appWidgetId`, la liste ordonnée des favoris affichés. */
interface WidgetConfigRepository {
    /** Favoris du widget, dans l'ordre ; vide si le widget n'est pas configuré. */
    suspend fun favoriteIds(appWidgetId: Int): List<Long>

    fun observe(appWidgetId: Int): Flow<List<Long>>

    /** Remplace atomiquement la liste ; renvoie les identifiants réellement enregistrés (favoris inconnus et doublons écartés). */
    suspend fun setFavorites(appWidgetId: Int, favoriteIds: List<Long>): List<Long>

    suspend fun delete(appWidgetId: Int)

    /** Identifiants des widgets ayant au moins un favori configuré. */
    suspend fun configuredWidgetIds(): List<Int>

    /** Identifiants des widgets configurés, réémis à chaque changement (bandeau de l'écran E1). */
    fun observeConfiguredWidgetIds(): Flow<List<Int>>

    /** Toutes les configurations (`appWidgetId` vers favoris ordonnés). */
    suspend fun all(): Map<Int, List<Long>>

    /**
     * Nettoyage paresseux des lignes orphelines : favoris supprimés, widgets qui ne sont plus dans [liveWidgetIds].
     * Compromis : pas de clé étrangère CASCADE (l'annulation d'une suppression de favori réinsère le même identifiant et
     * doit retrouver la configuration), donc on ne purge qu'au rafraîchissement du worker, jamais à la suppression.
     */
    suspend fun purgeOrphans(liveWidgetIds: Collection<Int>): Int
}
