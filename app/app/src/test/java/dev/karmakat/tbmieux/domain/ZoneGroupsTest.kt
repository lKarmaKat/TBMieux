package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.MapScenario.l1
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Arrêts de la zone visible (C8 U2, D3) : limites incluses, regroupement par nom, tri par distance au centre, plafond de 30. */
class ZoneGroupsTest {
    private val center = GeoPoint(44.84, -0.64)
    private val bounds = GeoBounds(south = 44.83, west = -0.65, north = 44.85, east = -0.63)

    private fun stop(ref: String, name: String, lat: Double, lon: Double) =
        MapStop("bordeaux:StopPoint:BP:$ref:LOC", null, name, lat, lon, listOf(l1))

    @Test
    fun `bords de la zone inclus, au-dela exclu`() {
        val stops = listOf(
            stop("1", "Bord sud", 44.83, -0.64),
            stop("2", "Bord est", 44.84, -0.63),
            stop("3", "Juste dehors", 44.8299, -0.64),
            stop("4", "Dedans", 44.84, -0.64),
        )
        val result = zoneGroups(stops, bounds, center)
        assertEquals(setOf("Bord sud", "Bord est", "Dedans"), result.groups.map { it.name }.toSet())
        assertFalse(result.truncated)
    }

    @Test
    fun `tri par distance au centre, sans rayon (un arret a 1 km est liste)`() {
        val stops = listOf(stop("1", "Loin", 44.848, -0.64), stop("2", "Proche", 44.8402, -0.64), stop("3", "Moyen", 44.843, -0.64))
        assertEquals(listOf("Proche", "Moyen", "Loin"), zoneGroups(stops, bounds, center).groups.map { it.name })
    }

    @Test
    fun `quais du meme nom regroupes dans la zone, ceux hors zone n'y entrent pas`() {
        val stops = listOf(stop("1", "Mixte", 44.8401, -0.64), stop("2", "Mixte", 44.8405, -0.64), stop("3", "Mixte", 44.9, -0.64))
        val group = zoneGroups(stops, bounds, center).groups.single()
        assertEquals(2, group.quays)
        assertEquals(listOf("bordeaux:StopPoint:BP:1:LOC", "bordeaux:StopPoint:BP:2:LOC"), group.quayRefs)
    }

    @Test
    fun `homonyme a 3 km dans la zone - deux groupes, pas un`() {
        val wide = GeoBounds(south = 44.7, west = -0.8, north = 45.0, east = -0.4)
        val stops = listOf(
            stop("1", "Mixte", 44.8400, -0.64),
            stop("2", "Mixte", 44.8405, -0.64),
            stop("3", "Mixte", 44.8400 + 3000.0 / 111_194.93, -0.64),
        )
        val groups = zoneGroups(stops, wide, center).groups
        assertEquals(2, groups.size)
        assertEquals(listOf("bordeaux:StopPoint:BP:1:LOC", "bordeaux:StopPoint:BP:2:LOC"), groups[0].quayRefs)
        assertEquals(listOf("bordeaux:StopPoint:BP:3:LOC"), groups[1].quayRefs)
    }

    @Test
    fun `chainage - un quai a 300 m ou moins du plus proche du groupe le rejoint, a 301 m non`() {
        val wide = GeoBounds(south = 44.7, west = -0.8, north = 45.0, east = -0.4)
        val step = 1.0 / 111_194.93
        val stops = listOf(
            stop("1", "Chaine", 44.84, -0.64),
            stop("2", "Chaine", 44.84 + 299 * step, -0.64),
            stop("3", "Chaine", 44.84 + 598 * step, -0.64),
            stop("4", "Chaine", 44.84 + 899 * step, -0.64),
        )
        val sizes = zoneGroups(stops, wide, center).groups.map { it.quays }.sorted()
        assertEquals(listOf(1, 3), sizes)
    }

    @Test
    fun `plafond de 30 groupes, mention de troncature, les plus proches gardes`() {
        val stops = (1..35).map { stop("$it", "Arret %02d".format(it), 44.84 + it * 0.0001, -0.64) }
        val result = zoneGroups(stops, bounds, center)
        assertEquals(30, result.groups.size)
        assertTrue(result.truncated)
        assertEquals("Arret 01", result.groups.first().name)
        assertEquals("Arret 30", result.groups.last().name)
        assertFalse(zoneGroups(stops.take(30), bounds, center).truncated)
    }

    @Test
    fun `zone vide - aucun groupe`() {
        val result = zoneGroups(listOf(stop("1", "Loin", 45.5, 1.0)), bounds, center)
        assertTrue(result.groups.isEmpty())
        assertFalse(result.truncated)
    }
}
