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
