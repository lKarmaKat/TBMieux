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

/**
 * Message du réseau (`general-message`) pour une ligne : une ligne de table par couple (message, ligne). Un message qui
 * concerne plusieurs lignes occupe donc plusieurs lignes. Sans clé étrangère vers `line` (la ligne peut être absente du
 * référentiel : ex. `bordeaux:Line:460:LOC`) ni vers les favoris. On met en cache **tous** les messages du réseau ;
 * le filtrage par lignes de favoris se fait à l'affichage.
 */
@Entity(
    tableName = "alert_cache",
    primaryKeys = ["messageId", "lineRef"],
)
data class AlertCacheEntity(
    val messageId: String,
    val version: Long,
    /** `Perturbation` ou `Information` (le canal inconnu est ramené à `Information` avant l'écriture). */
    val channel: String,
    val lineRef: String,
    val shortText: String?,
    val longText: String?,
    /** Fin de validité, millisecondes epoch ; `null` : inconnue (le message reste tant que le serveur le renvoie). */
    val validUntil: Long?,
    /** Instant (horloge de l'appareil) de la récupération qui a produit cette ligne. */
    val fetchedAt: Long,
)

/** Dernière récupération **réussie** des messages (ligne unique, `id = 1`) : âge de la donnée affichée. */
@Entity(tableName = "alert_fetch")
data class AlertFetchEntity(
    @PrimaryKey val id: Int = SINGLE_ID,
    /** Instant (horloge de l'appareil) où la réponse a été reçue et écrite. */
    val fetchedAt: Long,
    /** `ResponseTimestamp` du serveur ; `null` si absent. */
    val responseAt: Long?,
) {
    companion object {
        const val SINGLE_ID = 1
    }
}

/**
 * Ligne de la requête d'observation : la date de récupération jointe à chaque message (ou seule, sans aucun message).
 * Une requête unique = un instantané cohérent, sans état intermédiaire entre deux écritures.
 */
data class AlertSnapshotRow(
    @Embedded(prefix = "fetch_") val fetch: AlertFetchEntity,
    @Embedded val alert: AlertCacheEntity?,
)

/**
 * Favori affiché par un widget (S5). Un widget (`appWidgetId`) a une liste ordonnée de favoris ([position] : 0..n-1).
 * **Volontairement sans clé étrangère CASCADE vers `favorite`** : « Annuler » après une suppression réinsère le favori avec
 * le même identifiant et ne doit pas faire perdre la configuration d'un widget. Les lignes orphelines (favori supprimé
 * pour de bon, widget disparu) sont nettoyées paresseusement par `WidgetConfigDao.purgeOrphans` (voir `WidgetRefreshWorker`).
 */
@Entity(
    tableName = "widget_config",
    primaryKeys = ["appWidgetId", "favoriteId"],
    indices = [Index("appWidgetId")],
)
data class WidgetConfigEntity(
    val appWidgetId: Int,
    val favoriteId: Long,
    val position: Int,
)
