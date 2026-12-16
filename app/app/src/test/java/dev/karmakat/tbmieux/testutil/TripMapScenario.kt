package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.AppContainer
import dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity
import dev.karmakat.tbmieux.data.db.GtfsRouteEntity
import dev.karmakat.tbmieux.data.db.GtfsStopEntity
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.data.gtfs.PolylineCodec
import dev.karmakat.tbmieux.domain.GeoPoint

/**
 * Réseau de test des cartes de trajets (C4) : L1 passe par A, B, C ; L2 par C, D, E (sens 0). Les identifiants sont ceux de
 * [TripScenario] (trajet « Aller travail » : L1 A vers C, puis L2 C vers E). Positions sur un méridien, 2 km environ entre A et C.
 */
object TripMapScenario {
    val a = GeoPoint(44.800, -0.600)
    val b = GeoPoint(44.810, -0.600)
    val c = GeoPoint(44.820, -0.600)
    val d = GeoPoint(44.830, -0.590)
    val e = GeoPoint(44.840, -0.590)

    val positions = mapOf("A" to a, "B" to b, "C" to c, "D" to d, "E" to e)
    val line1 = listOf("A", "B", "C")
    val line2 = listOf("C", "D", "E")

    /** Séquences d'arrêts du GTFS (ordre des courses). */
    fun sequences() = mapOf(("L1" to "0") to listOf(line1), ("L2" to "0") to listOf(line2))

    /** Référentiel (arrêts avec leurs lignes) et GTFS (couleurs et tracés) dans la vraie base du conteneur. */
    fun seed(container: AppContainer) = kotlinx.coroutines.runBlocking {
        val lines = listOf("L1", "L2")
        container.database.referentielDao().replaceAll(
            lines = lines.map { LineEntity(it, it, "Ligne $it") },
            directions = emptyList(),
            areas = emptyList(),
            stopPoints = positions.map { (ref, p) -> StopPointEntity(ref, null, ref, p.latitude, p.longitude) },
            stopPointLines = line1.map { StopPointLineEntity(it, "L1") } + line2.map { StopPointLineEntity(it, "L2") },
        )
        val shape1 = listOf(a, b, c)
        val shape2 = listOf(c, d, e)
        container.database.gtfsDao().replaceAll(
            routes = listOf(
                GtfsRouteEntity("L1", "L1", "L1", "00B1EB", "FFFFFF", 0),
                GtfsRouteEntity("L2", "L2", "L2", "76B82A", "FFFFFF", 0),
            ),
            // Au moins un quai : sans lui, le démarrage de l'application remplacerait ce GTFS par l'extrait embarqué.
            stops = positions.map { (ref, p) -> GtfsStopEntity(ref, null, ref, p.latitude, p.longitude, 0, 0) },
            shapes = listOf(
                GtfsLineShapeEntity("L1", "0", "Terminus 1", shape1.size, PolylineCodec.encode(shape1)),
                GtfsLineShapeEntity("L2", "0", "Terminus 2", shape2.size, PolylineCodec.encode(shape2)),
            ),
        )
    }
}
