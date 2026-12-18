package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.MapScenario.quinconces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fonctions pures de la position : haversine, arrêts proches regroupés par nom, cercle de précision. */
class NearbyGroupsTest {

    private fun stop(ref: String, name: String, lat: Double, lon: Double, vararg lines: LineSummary) =
        MapStop("bordeaux:StopPoint:BP:$ref:LOC", null, name, lat, lon, lines.toList())

    @Test
    fun `haversine - un degre de latitude vaut environ 111,2 km, deux points identiques 0`() {
        val d = distanceMeters(GeoPoint(44.0, -0.6), GeoPoint(45.0, -0.6))
        assertEquals(111_195.0, d, 100.0)
        assertEquals(0.0, distanceMeters(GeoPoint(44.84, -0.64), GeoPoint(44.84, -0.64)), 0.0)
        // Symétrique ; un degré de longitude est plus court qu'un degré de latitude à cette latitude.
        val a = GeoPoint(44.84, -0.64)
        val b = GeoPoint(44.85, -0.60)
        assertEquals(distanceMeters(a, b), distanceMeters(b, a), 1e-6)
        assertTrue(distanceMeters(GeoPoint(44.84, -0.64), GeoPoint(44.84, -0.63)) < 111_195.0 / 100)
    }

    @Test
    fun `seuls les arrets dans le rayon, du plus proche au plus eloigne`() {
        val origin = GeoPoint(44.8400, -0.6400)
        val near = stop("1", "Proche", 44.8405, -0.6400, l1)      // ~56 m
        val mid = stop("2", "Moyen", 44.8430, -0.6400, l1)        // ~334 m
        val far = stop("3", "Loin", 44.8460, -0.6400, l1)         // ~667 m : hors rayon
        val result = nearbyGroups(listOf(far, mid, near), origin)
        assertEquals(listOf("Proche", "Moyen"), result.map { it.name })
        assertEquals(55.6, result[0].distanceMeters.toDouble(), 1.0)
        assertEquals(333.6, result[1].distanceMeters.toDouble(), 1.0)
        assertTrue(result.zipWithNext().all { (x, y) -> x.distanceMeters <= y.distanceMeters })
    }

    @Test
    fun `rayon inclusif et configurable, aucun arret proche donne une liste vide`() {
        val origin = GeoPoint(44.84, -0.64)
        val s = stop("1", "A", 44.8405, -0.64, l1)
        val exact = distanceMeters(origin, s.position)
        assertEquals(1, nearbyGroups(listOf(s), origin, radiusMeters = Math.ceil(exact).toInt()).size)
        assertTrue(nearbyGroups(listOf(s), origin, radiusMeters = 10).isEmpty())
        assertTrue(nearbyGroups(emptyList(), origin).isEmpty())
    }

    @Test
    fun `les quais homonymes sont regroupes par nom (casse et accents ignores), quai le plus proche et lignes reunies`() {
        // Manège 100 (1 et 34) et Manège 101 (1) : un seul groupe, le quai 101 est le plus proche d'un point à l'est.
        val origin = GeoPoint(44.8401, -0.6402)
        val result = nearbyGroups(MapScenario.stops, origin)
        val group = result.single { it.name == "Manège" }
        assertEquals(manege2.stopPointRef, group.stopPointRef)
        assertEquals(2, group.quays)
        assertEquals(listOf("1", "34"), group.lines.map { it.code })
        // Même nom écrit autrement : toujours le même groupe.
        val other = stop("9", "MANEGE", 44.8403, -0.6402, l34)
        val merged = nearbyGroups(listOf(manege, other), other.position).single()
        assertEquals(2, merged.quays)
        assertEquals(other.stopPointRef, merged.stopPointRef)
    }

    @Test
    fun `limite de 12 groupes, egalite departagee par le nom puis l'identifiant`() {
        val origin = GeoPoint(44.84, -0.64)
        val many = (1..20).map { stop("$it", "Arret ${'A' + it}", 44.8400 + it * 0.0001, -0.64, l1) }
        assertEquals(12, nearbyGroups(many, origin).size)
        assertEquals(3, nearbyGroups(many, origin, limit = 3).size)
        assertEquals(listOf("Arret B", "Arret C", "Arret D"), nearbyGroups(many, origin, limit = 3).map { it.name })
        // Mêmes distances : ordre alphabétique puis identifiant.
        val twins = listOf(stop("2", "Zed", 44.8405, -0.64, l1), stop("1", "Abel", 44.8405, -0.64, l1))
        assertEquals(listOf("Abel", "Zed"), nearbyGroups(twins, origin).map { it.name })
    }

    @Test
    fun `le groupe garde la distance de son quai le plus proche`() {
        val origin = GeoPoint(44.8400, -0.6400)
        val q1 = stop("1", "Gare", 44.8420, -0.6400, l1)
        val q2 = stop("2", "Gare", 44.8405, -0.6400, l34)
        val group = nearbyGroups(listOf(q1, q2), origin).single()
        assertEquals(q2.stopPointRef, group.stopPointRef)
        assertEquals(distanceMeters(origin, q2.position).toInt(), group.distanceMeters)
    }

    @Test
    fun `quais jumeaux a distance egale - le groupe retient le plus petit identifiant`() {
        val origin = GeoPoint(44.8400, -0.6400)
        val b = stop("2", "Gare", 44.8405, -0.6400, l1)
        val a2 = stop("1", "Gare", 44.8405, -0.6400, l34)
        val group = nearbyGroups(listOf(b, a2), origin).single()
        assertEquals(a2.stopPointRef, group.stopPointRef)
        assertEquals(2, group.quays)
    }

    @Test
    fun `cercle de precision - ferme, au bon rayon, 48 points plus la fermeture`() {
        val center = GeoPoint(44.84, -0.64)
        val ring = accuracyRing(center, 100.0)
        assertEquals(49, ring.size)
        assertEquals(ring.first(), ring.last())
        ring.forEach { assertEquals(100.0, distanceMeters(center, it), 1.0) }
    }

    @Test
    fun `quinconces est a plusieurs kilometres de Merignac - jamais dans le rayon`() {
        assertTrue(nearbyGroups(MapScenario.stops, MapDefaults.MERIGNAC).none { it.name == quinconces.name })
    }
}
