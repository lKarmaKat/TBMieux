package dev.karmakat.tbmieux.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Tables du GTFS statique (C1). Sans clé étrangère vers les référentiels S1 : les identifiants sont reconstruits (voir
 * `gtfsStopRef`) et les deux jeux sont remplacés indépendamment.
 */
@Entity(tableName = "gtfs_route")
data class GtfsRouteEntity(
    @PrimaryKey val lineRef: String,
    val routeId: String,
    val shortName: String,
    val color: String?,
    val textColor: String?,
    val routeType: Int,
)

@Entity(tableName = "gtfs_stop", indices = [Index("parentRef")])
data class GtfsStopEntity(
    @PrimaryKey val stopRef: String,
    val parentRef: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val locationType: Int,
    val wheelchair: Int,
)

@Entity(tableName = "gtfs_line_shape", primaryKeys = ["lineRef", "directionRef"])
data class GtfsLineShapeEntity(
    val lineRef: String,
    val directionRef: String,
    val headsign: String?,
    val pointCount: Int,
    /** Polyligne simplifiée, encodée par `PolylineCodec` ; vide si aucun tracé n'est connu. */
    val polyline: ByteArray,
)

// --- Horaires théoriques (C2, Room 8) : forme compacte, voir `domain/GtfsTimetable.kt` --------------------------------------

/** Calendrier d'un service : jours de la semaine (bits, lundi = bit 0) et validité `yyyyMMdd`. */
@Entity(tableName = "gtfs_service")
data class GtfsServiceEntity(
    @PrimaryKey val serviceNum: Int,
    val serviceId: String,
    val weekdays: Int,
    val startDate: Int,
    val endDate: Int,
)

/** Exception de calendrier : service ajouté (1) ou retiré (0) à une date `yyyyMMdd`. */
@Entity(tableName = "gtfs_service_date", primaryKeys = ["serviceNum", "date"], indices = [Index("date")])
data class GtfsServiceDateEntity(
    val serviceNum: Int,
    val date: Int,
    val added: Boolean,
)

/** Séquence d'arrêts distincte (ligne, sens, quais dans l'ordre). Les quais sont dans `gtfs_pattern_stop`. */
@Entity(tableName = "gtfs_pattern", indices = [Index("lineRef", "directionRef")])
data class GtfsPatternEntity(
    @PrimaryKey val patternId: Int,
    val lineRef: String,
    val directionRef: String,
    val stopCount: Int,
    val lastStopName: String,
)

@Entity(tableName = "gtfs_pattern_stop", primaryKeys = ["patternId", "idx"], indices = [Index("stopRef")])
data class GtfsPatternStopEntity(
    val patternId: Int,
    val idx: Int,
    val stopRef: String,
)

/** Décalages de temps d'une séquence, blob encodé par `TimeProfileCodec`. */
@Entity(tableName = "gtfs_time_profile")
data class GtfsTimeProfileEntity(
    @PrimaryKey val profileId: Int,
    val patternId: Int,
    val offsets: ByteArray,
)

/** Une course : service, séquence, profil et départ du premier arrêt (secondes depuis minuit du jour de service, peut dépasser 86 400). */
@Entity(tableName = "gtfs_trip", indices = [Index("patternId", "serviceNum")])
data class GtfsTripEntity(
    @PrimaryKey val tripNum: Int,
    val serviceNum: Int,
    val patternId: Int,
    val profileId: Int,
    val startSeconds: Int,
)
