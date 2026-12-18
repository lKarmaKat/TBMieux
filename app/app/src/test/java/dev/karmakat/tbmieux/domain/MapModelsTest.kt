package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.MapScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapModelsTest {

    @Test
    fun `la distance haversine est correcte a quelques metres pres`() {
        // Deux points distants d'environ 1 113 m en latitude (0,01 degre).
        assertEquals(1112.0, distanceMeters(44.0, -0.6, 44.01, -0.6), 5.0)
        assertEquals(0.0, distanceMeters(GeoPoint(44.8, -0.6), GeoPoint(44.8, -0.6)), 0.0)
    }

    @Test
    fun `arrets du centre - deux quais de meme nom donnent une entree, distance du plus proche, lignes sans doublon, tri par distance`() {
        val center = MapScenario.manege2.position
        val groups = nearbyCenterGroups(MapScenario.stops, center, radiusMeters = Int.MAX_VALUE)
        assertEquals(MapScenario.stops.map { it.name }.map(::normalizeForSearch).distinct().size, groups.size)
        val manege = groups.single { normalizeForSearch(it.name) == normalizeForSearch(MapScenario.manege.name) }
        assertEquals(MapScenario.manege2.stopPointRef, manege.stopPointRef)
        assertEquals(0, manege.distanceMeters)
        assertEquals(2, manege.quays)
        assertEquals(manege.lines.map { it.lineRef }.distinct(), manege.lines.map { it.lineRef })
        assertEquals(
            (MapScenario.manege.lines + MapScenario.manege2.lines).map { it.lineRef }.toSet(),
            manege.lines.map { it.lineRef }.toSet(),
        )
        assertTrue(groups.zipWithNext().all { (a, b) -> a.distanceMeters <= b.distanceMeters })
        assertEquals(1, nearbyCenterGroups(MapScenario.stops, center, limit = 1, radiusMeters = Int.MAX_VALUE).size)
        assertEquals(emptyList<NearbyGroup>(), nearbyCenterGroups(emptyList(), center))
    }

    @Test
    fun `couleurs officielles - le fond officiel est conserve quand il est lisible, la variante sombre est eclaircie`() {
        val official = RouteColors("00B1EB", "FFFFFF")
        val colors = lineBadgeColors(official, "1", "Lianes 1")
        assertTrue(contrastRatio(colors.light.background, colors.light.text) >= 4.5)
        assertTrue(contrastRatio(colors.dark.background, colors.dark.text) >= 4.5)
        assertNotEquals(colors.light.background, colors.dark.background)
        assertTrue("la variante sombre est plus claire", relativeLuminance(colors.dark.background) > relativeLuminance(colors.light.background))
    }

    @Test
    fun `couleur officielle trop claire pour du texte blanc - contraste garanti dans les deux themes (vert de la 34)`() {
        val green = lineBadgeColors(RouteColors("76B82A", "FFFFFF"), "34", "Locale 34")
        listOf(green.light, green.dark).forEach { assertTrue(contrastRatio(it.background, it.text) >= 4.5) }
    }

    @Test
    fun `sans couleur officielle ou couleur invalide - repli sur la table de categories`() {
        assertEquals(lineBadgeColors("1", "Lianes 1"), lineBadgeColors(null, "1", "Lianes 1"))
        assertEquals(lineBadgeColors("A", "Tram A"), lineBadgeColors(RouteColors("pas-une-couleur", null), "A", "Tram A"))
        assertEquals(lineBadgeColors("A", "Tram A"), lineBadgeColors(RouteColors(null, "FFFFFF"), "A", "Tram A"))
    }
}
