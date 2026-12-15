package dev.karmakat.tbmieux.domain

import java.time.Instant

/** Favori : arrêt physique + ligne + direction. Les libellés sont mis en cache à la création. */
data class Favorite(
    val id: Long,
    val stopPointRef: String,
    val lineRef: String,
    val directionRef: String,
    val stopName: String,
    val lineCode: String,
    val directionLabel: String,
    /** Rang dans la liste : suite 0..n-1 sans trou. */
    val position: Int,
    val createdAt: Instant,
    /** Arrêt ou ligne disparu du réseau (marquage prévu en S7). */
    val obsolete: Boolean = false,
)

/** Données nécessaires pour créer un favori. */
data class NewFavorite(
    val stopPointRef: String,
    val lineRef: String,
    val directionRef: String,
    val stopName: String,
    val lineCode: String,
    val directionLabel: String,
)

sealed interface AddFavoriteResult {
    data class Added(val id: Long) : AddFavoriteResult

    /** Le triplet (arrêt, ligne, direction) existe déjà : rien n'a été modifié. */
    data object AlreadyPresent : AddFavoriteResult
}

interface FavoriteRepository {
    /** Favoris dans l'ordre choisi par l'utilisateur. */
    val favorites: kotlinx.coroutines.flow.Flow<List<Favorite>>

    suspend fun add(newFavorite: NewFavorite): AddFavoriteResult

    /** Supprime un favori ; renvoie le favori supprimé (pour [restore]) ou `null` s'il n'existe plus. */
    suspend fun remove(id: Long): Favorite?

    /** Annule une suppression : réinsère le favori à sa position d'origine. */
    suspend fun restore(favorite: Favorite): AddFavoriteResult

    /** Applique l'ordre donné (identifiants) ; les favoris absents de la liste suivent dans leur ordre actuel. */
    suspend fun reorder(orderedIds: List<Long>)
}
