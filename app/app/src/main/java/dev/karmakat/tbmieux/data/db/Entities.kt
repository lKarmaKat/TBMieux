package dev.karmakat.tbmieux.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "line")
data class LineEntity(
    @PrimaryKey val lineRef: String,
    val code: String,
    val name: String,
)

@Entity(
    tableName = "line_direction",
    primaryKeys = ["lineRef", "directionRef"],
)
data class LineDirectionEntity(
    val lineRef: String,
    val directionRef: String,
    val label: String,
)

@Entity(
    tableName = "stop_area",
    indices = [Index("normalizedName")],
)
data class StopAreaEntity(
    @PrimaryKey val areaRef: String,
    val name: String,
    /** Minuscules et sans accents (voir `normalizeForSearch`). */
    val normalizedName: String,
)

@Entity(
    tableName = "stop_point",
    indices = [Index("areaRef")],
)
data class StopPointEntity(
    @PrimaryKey val stopPointRef: String,
    val areaRef: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
)

@Entity(
    tableName = "stop_point_line",
    primaryKeys = ["stopPointRef", "lineRef"],
    indices = [Index("lineRef")],
)
data class StopPointLineEntity(
    val stopPointRef: String,
    val lineRef: String,
)

/** Arrêt physique et ses lignes desservies. */
data class StopPointWithLines(
    @Embedded val stopPoint: StopPointEntity,
    @Relation(
        parentColumn = "stopPointRef",
        entityColumn = "stopPointRef",
    )
    val lineLinks: List<StopPointLineEntity>,
) {
    val lineRefs: List<String> get() = lineLinks.map { it.lineRef }.sorted()
}

/** Ligne et ses directions connues (éventuellement aucune). */
data class LineWithDirections(
    @Embedded val line: LineEntity,
    @Relation(
        parentColumn = "lineRef",
        entityColumn = "lineRef",
    )
    val directions: List<LineDirectionEntity>,
)

/**
 * Favori. Volontairement sans clé étrangère vers `stop_point`/`line` : les référentiels sont remplacés
 * en entier à chaque mise à jour (une clé CASCADE supprimerait les favoris).
 */
@Entity(
    tableName = "favorite",
    indices = [Index(value = ["stopPointRef", "lineRef", "directionRef"], unique = true)],
)
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stopPointRef: String,
    val lineRef: String,
    val directionRef: String,
    val stopName: String,
    val lineCode: String,
    val directionLabel: String,
    val position: Int,
    /** Instant de création, en millisecondes epoch. */
    val createdAt: Long,
    val obsolete: Boolean = false,
)

/** Ligne desservant au moins un arrêt physique d'une zone. */
data class AreaLineRow(
    val areaRef: String,
    val lineRef: String,
    val code: String,
)

/**
 * Passage en cache (une ligne de `stop-monitoring`). Sans clé étrangère vers les référentiels ni vers les favoris
 * (même raison que [FavoriteEntity]) : le cache est purgé explicitement, jamais en cascade.
 *
 * Clé primaire (arrêt, ligne, direction, course). [journeyRef] n'est jamais `null` : à défaut de référence de
 * course dans la réponse, une valeur de repli est fabriquée par le mapper ; deux visites de la même course au
 * même arrêt (ligne en boucle) sont distinguées par un suffixe `#n`, de sorte qu'aucune ligne ne s'écrase.
 */
@Entity(
    tableName = "departure_cache",
    primaryKeys = ["stopPointRef", "lineRef", "directionRef", "journeyRef"],
)
data class DepartureCacheEntity(
    val stopPointRef: String,
    val lineRef: String,
    val directionRef: String,
    val journeyRef: String,
    /** Heure prévue (temps réel), millisecondes epoch ; `null` si la course n'est pas suivie en temps réel. */
    val expectedAt: Long?,
    /** Heure théorique, millisecondes epoch. */
    val aimedAt: Long?,
    val directionName: String?,
)

/** Dernière actualisation réussie d'un arrêt, même si elle n'a ramené aucun passage (nuit). */
@Entity(tableName = "stop_fetch")
data class StopFetchEntity(
    @PrimaryKey val stopPointRef: String,
    /** `ResponseTimestamp` du serveur (âge de la donnée) ; `null` si absent de la réponse. */
    val responseAt: Long?,
    /** Instant (horloge de l'appareil) où la réponse a été reçue et écrite. */
    val fetchedAt: Long,
)

/** Actualisation d'un arrêt et ses passages, lus dans une même transaction (instantané cohérent). */
data class StopFetchWithDepartures(
    @Embedded val fetch: StopFetchEntity,
    @Relation(parentColumn = "stopPointRef", entityColumn = "stopPointRef")
    val departures: List<DepartureCacheEntity>,
)
