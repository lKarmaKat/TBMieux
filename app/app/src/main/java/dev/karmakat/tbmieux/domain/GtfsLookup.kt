package dev.karmakat.tbmieux.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Couleurs officielles d'une ligne (`routes.txt`), RRGGBB sans dièse. */
data class RouteColors(val backgroundHex: String?, val textHex: String?, val routeType: Int? = null)

/** Lecture du GTFS stocké (couleurs, tracés, terminus, accessibilité). Toutes les méthodes tolèrent des données absentes. */
interface GtfsLookup {
    /** Couleurs par `lineRef` ; vide tant qu'aucun GTFS n'est stocké. */
    suspend fun routeColors(): Map<String, RouteColors>

    /** Une émission à l'abonnement, puis à chaque changement des données stockées. */
    fun changes(): Flow<Unit> = flowOf(Unit)

    /** Mode de chaque ligne par code (forme des pastilles) ; vide sans GTFS. */
    suspend fun lineModes(): Map<String, LineMode> = emptyMap()

    /** Tracé simplifié du couple ligne + sens ; liste vide si inconnu. */
    suspend fun shape(lineRef: String, directionRef: String): List<GeoPoint>

    /** Terminus le plus fréquent du couple ligne + sens (`trip_headsign`) ; `null` si inconnu. */
    suspend fun headsign(lineRef: String, directionRef: String): String?

    /** Accessibilité du quai [stopPointRef] ([Wheelchair.Unknown] si le GTFS ne le connaît pas). */
    suspend fun wheelchair(stopPointRef: String): Wheelchair
}

/** Sans GTFS : tout est inconnu (repli et tests). */
object NoGtfs : GtfsLookup {
    override suspend fun routeColors(): Map<String, RouteColors> = emptyMap()
    override suspend fun shape(lineRef: String, directionRef: String): List<GeoPoint> = emptyList()
    override suspend fun headsign(lineRef: String, directionRef: String): String? = null
    override suspend fun wheelchair(stopPointRef: String): Wheelchair = Wheelchair.Unknown
}
