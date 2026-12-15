package dev.karmakat.tbmieux.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Trajets. Invariant : après chaque opération, les positions des trajets forment la suite 0..n-1 sans trou. */
@Dao
abstract class TripDao {

    @Transaction
    @Query("SELECT * FROM trip ORDER BY position, id")
    abstract fun observeAll(): Flow<List<TripWithItineraries>>

    @Transaction
    @Query("SELECT * FROM trip WHERE id = :id")
    abstract suspend fun getById(id: Long): TripWithItineraries?

    @Query("SELECT COUNT(*) FROM trip")
    abstract suspend fun count(): Int

    @Query("SELECT id FROM trip ORDER BY position, id")
    protected abstract suspend fun orderedIds(): List<Long>

    @Query("SELECT position FROM trip WHERE id = :id")
    protected abstract suspend fun positionOf(id: Long): Int?

    @Insert
    protected abstract suspend fun insertTrip(trip: TripEntity): Long

    @Update
    protected abstract suspend fun updateTrip(trip: TripEntity): Int

    @Insert
    protected abstract suspend fun insertItinerary(itinerary: TripItineraryEntity): Long

    @Insert
    protected abstract suspend fun insertSteps(steps: List<TripStepEntity>)

    @Query("DELETE FROM trip_itinerary WHERE tripId = :tripId")
    protected abstract suspend fun deleteItineraries(tripId: Long)

    @Query("DELETE FROM trip WHERE id = :id")
    protected abstract suspend fun deleteTrip(id: Long)

    @Query("UPDATE trip SET position = position - 1 WHERE position > :position")
    protected abstract suspend fun shiftDownAfter(position: Int)

    @Query("UPDATE trip SET position = :position WHERE id = :id")
    protected abstract suspend fun setPosition(id: Long, position: Int)

    /**
     * Crée ([TripEntity.id] = 0, en fin de liste) ou remplace le trajet et tout son contenu, en une transaction. `null` si le
     * trajet à modifier n'existe plus (rien n'est écrit). Les identifiants d'itinéraires et d'étapes sont régénérés.
     */
    @Transaction
    open suspend fun save(trip: TripEntity, itineraries: List<List<TripStepEntity>>): Long? {
        val tripId = if (trip.id == 0L) {
            insertTrip(trip.copy(position = count()))
        } else {
            val position = positionOf(trip.id) ?: return null
            updateTrip(trip.copy(position = position))
            deleteItineraries(trip.id)
            trip.id
        }
        itineraries.forEachIndexed { index, steps ->
            val itineraryId = insertItinerary(TripItineraryEntity(tripId = tripId, position = index))
            insertSteps(steps.mapIndexed { i, step -> step.copy(id = 0, itineraryId = itineraryId, position = i) })
        }
        return tripId
    }

    /** Supprime (itinéraires et étapes en cascade) et referme le trou de positions ; renvoie le trajet supprimé. */
    @Transaction
    open suspend fun delete(id: Long): TripWithItineraries? {
        val existing = getById(id) ?: return null
        deleteTrip(id)
        shiftDownAfter(existing.trip.position)
        return existing
    }

    /** Applique l'ordre donné ; les identifiants inconnus sont ignorés, les trajets non cités suivent dans leur ordre actuel. */
    @Transaction
    open suspend fun reorder(orderedIds: List<Long>) {
        val current = orderedIds()
        val known = current.toSet()
        val requested = orderedIds.filter { it in known }.distinct()
        (requested + current.filter { it !in requested }).forEachIndexed { index, id -> setPosition(id, index) }
    }
}
