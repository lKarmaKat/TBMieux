package dev.karmakat.tbmieux.domain

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Point géographique (WGS 84, degrés). */
data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * Identifiants du référentiel S1 reconstruits depuis le GTFS statique (specs/09 §5, constaté sur les exemples et le vrai flux) :
 * - ligne : `route_id` « 01 » <-> `bordeaux:Line:01:LOC` ;
 * - arrêt physique (quai) : `stop_id` « 4970 » <-> `bordeaux:StopPoint:BP:4970:LOC` ;
 * - zone d'arrêts : `stop_id` d'une zone (location_type 1) « BEPIS66 » = `parent_station` des quais <-> `bordeaux:StopPoint:BP:BEPIS66:LOC`
 *   (valeur de `StopAreaRef`).
 * Clé fiable et sans approximation : aucun rapprochement par nom ou proximité n'est nécessaire.
 */
fun gtfsLineRef(routeId: String): String = "bordeaux:Line:$routeId:LOC"

fun gtfsStopRef(stopId: String): String = "bordeaux:StopPoint:BP:$stopId:LOC"

/** Accessibilité d'un arrêt (`wheelchair_boarding` : 0 inconnue, 1 accessible, 2 non accessible). */
enum class Wheelchair(val code: Int) {
    Unknown(0), Accessible(1), NotAccessible(2);

    companion object {
        fun of(code: Int): Wheelchair = entries.firstOrNull { it.code == code } ?: Unknown
    }
}

data class GtfsRoute(
    val lineRef: String,
    val routeId: String,
    val shortName: String,
    /** RRGGBB sans dièse, `null` si absente ou invalide. */
    val colorHex: String?,
    val textColorHex: String?,
    val routeType: Int,
)

data class GtfsStop(
    val stopRef: String,
    /** Zone parente (`parent_station`) pour un quai ; `null` pour une zone. */
    val parentRef: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** 0 = quai, 1 = zone d'arrêts. */
    val locationType: Int,
    val wheelchair: Wheelchair,
)

/** Tracé simplifié d'un couple ligne + sens ; [polyline] vide quand aucun tracé n'est connu (seul [headsign] l'est). */
data class GtfsLineShape(
    val lineRef: String,
    val directionRef: String,
    /** Terminus le plus fréquent (`trip_headsign`). */
    val headsign: String?,
    val polyline: ByteArray,
    val pointCount: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is GtfsLineShape && lineRef == other.lineRef && directionRef == other.directionRef && headsign == other.headsign &&
            pointCount == other.pointCount && polyline.contentEquals(other.polyline)

    override fun hashCode(): Int = 31 * (31 * lineRef.hashCode() + directionRef.hashCode()) + polyline.contentHashCode()
}

/** Contenu validé d'un GTFS prêt à être stocké. */
data class GtfsData(
    val routes: List<GtfsRoute>,
    val stops: List<GtfsStop>,
    val shapes: List<GtfsLineShape>,
    /** Horaires théoriques compacts (C2) ; vide pour un GTFS construit sans `stop_times.txt`. */
    val timetable: GtfsTimetable = GtfsTimetable.EMPTY,
) {
    val tracedShapeCount: Int get() = shapes.count { it.pointCount >= 2 }
}

/** Distance en mètres (haversine). */
fun distanceMeters(a: GeoPoint, b: GeoPoint): Double = distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)

fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6_371_008.8
    val p1 = lat1 * PI / 180
    val p2 = lat2 * PI / 180
    val dp = (lat2 - lat1) * PI / 180
    val dl = (lon2 - lon1) * PI / 180
    val h = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
    return 2 * r * asin(sqrt(h))
}
