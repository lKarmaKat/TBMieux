package dev.karmakat.tbmieux.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * Trajet (S9a). Plage d'activation à plat : [rangeDays] = masque de bits (bit 0 = lundi ... bit 6 = dimanche), minutes depuis
 * minuit pour les heures ; les trois colonnes sont `null` ensemble (aucune plage = toujours actif).
 */
@Entity(tableName = "trip")
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val rangeDays: Int?,
    val rangeStartMinute: Int?,
    val rangeEndMinute: Int?,
)

/** Itinéraire d'un trajet ; supprimé avec lui (ON DELETE CASCADE). */
@Entity(
    tableName = "trip_itinerary",
    foreignKeys = [ForeignKey(entity = TripEntity::class, parentColumns = ["id"], childColumns = ["tripId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tripId")],
)
data class TripItineraryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val position: Int,
)

/** Étape d'un itinéraire ; supprimée avec lui (ON DELETE CASCADE). Sans clé étrangère vers les référentiels (remplacés à chaque mise à jour). */
@Entity(
    tableName = "trip_step",
    foreignKeys = [
        ForeignKey(entity = TripItineraryEntity::class, parentColumns = ["id"], childColumns = ["itineraryId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("itineraryId")],
)
data class TripStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itineraryId: Long,
    val position: Int,
    val lineRef: String,
    val lineCode: String,
    val boardStopRef: String,
    val boardStopName: String,
    val directionRef: String,
    val directionLabel: String,
    val alightStopRef: String,
    val alightStopName: String,
    val walkMarginMinutes: Int,
)

data class ItineraryWithSteps(
    @Embedded val itinerary: TripItineraryEntity,
    @Relation(parentColumn = "id", entityColumn = "itineraryId") val steps: List<TripStepEntity>,
)

data class TripWithItineraries(
    @Embedded val trip: TripEntity,
    @Relation(entity = TripItineraryEntity::class, parentColumn = "id", entityColumn = "tripId")
    val itineraries: List<ItineraryWithSteps>,
)
