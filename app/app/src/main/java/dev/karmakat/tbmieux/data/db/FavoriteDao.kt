package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import kotlinx.coroutines.flow.Flow

/** Favoris. Invariant : après chaque opération, les positions forment la suite 0..n-1 sans trou. */
@Dao
abstract class FavoriteDao {

    @Query("SELECT * FROM favorite ORDER BY position, id")
    abstract fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorite ORDER BY position, id")
    abstract suspend fun getAll(): List<FavoriteEntity>

    @Query("SELECT COUNT(*) FROM favorite")
    abstract suspend fun count(): Int

    @Query("SELECT * FROM favorite WHERE id = :id")
    abstract suspend fun getById(id: Long): FavoriteEntity?

    @Query(
        "SELECT COUNT(*) FROM favorite WHERE stopPointRef = :stopPointRef AND lineRef = :lineRef AND directionRef = :directionRef",
    )
    protected abstract suspend fun countTriplet(stopPointRef: String, lineRef: String, directionRef: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertIgnoringConflict(favorite: FavoriteEntity): Long

    @Query("DELETE FROM favorite WHERE id = :id")
    protected abstract suspend fun deleteById(id: Long)

    @Query("UPDATE favorite SET position = position - 1 WHERE position > :position")
    protected abstract suspend fun shiftDownAfter(position: Int)

    @Query("UPDATE favorite SET position = position + 1 WHERE position >= :position")
    protected abstract suspend fun shiftUpFrom(position: Int)

    @Query("UPDATE favorite SET position = :position WHERE id = :id")
    protected abstract suspend fun setPosition(id: Long, position: Int)

    /** Ajoute en fin de liste ; ne modifie rien si le triplet (arrêt, ligne, direction) existe déjà. */
    @Transaction
    open suspend fun insertIfAbsent(favorite: FavoriteEntity): AddFavoriteResult {
        val rowId = insertIgnoringConflict(favorite.copy(id = 0, position = count()))
        return if (rowId == -1L) AddFavoriteResult.AlreadyPresent else AddFavoriteResult.Added(rowId)
    }

    /** Supprime et referme le trou de positions ; renvoie le favori supprimé, `null` s'il n'existait pas. */
    @Transaction
    open suspend fun delete(id: Long): FavoriteEntity? {
        val existing = getById(id) ?: return null
        deleteById(id)
        shiftDownAfter(existing.position)
        return existing
    }

    /**
     * Annule une suppression : réinsère [favorite] (même identifiant) à sa position d'origine, bornée
     * à la fin de la liste. Sans effet si un favori identique a été recréé entre-temps.
     */
    @Transaction
    open suspend fun restore(favorite: FavoriteEntity): AddFavoriteResult {
        if (countTriplet(favorite.stopPointRef, favorite.lineRef, favorite.directionRef) > 0 ||
            (favorite.id != 0L && getById(favorite.id) != null)
        ) {
            return AddFavoriteResult.AlreadyPresent
        }
        val position = favorite.position.coerceIn(0, count())
        shiftUpFrom(position)
        val rowId = insertIgnoringConflict(favorite.copy(position = position))
        return AddFavoriteResult.Added(rowId)
    }

    /**
     * Applique l'ordre donné en une transaction. Les identifiants inconnus sont ignorés, les favoris non
     * cités suivent dans leur ordre actuel : le résultat est toujours la suite 0..n-1.
     */
    @Transaction
    open suspend fun reorder(orderedIds: List<Long>) {
        val current = getAll().map { it.id }
        val known = current.toSet()
        val requested = orderedIds.filter { it in known }.distinct()
        val final = requested + current.filter { it !in requested }
        final.forEachIndexed { index, id -> setPosition(id, index) }
    }
}
