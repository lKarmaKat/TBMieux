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
    fun `arrets les plus proches - tries par distance, limites et departages par nom puis identifiant`() {
        val center = MapScenario.manege.position
        val near = nearestStops(MapScenario.stops, center, limit = 2)
        assertEquals(listOf(MapScenario.manege.stopPointRef, MapScenario.manege2.stopPointRef), near.map { it.stop.stopPointRef })
        assertEquals(0, near.first().distanceMeters)
        assertTrue(near[1].distanceMeters in 1..50)
        assertEquals(emptyList<NearbyStop>(), nearestStops(emptyList(), center))
        val twins = listOf(MapScenario.manege2, MapScenario.manege.copy(latitude = MapScenario.manege2.latitude, longitude = MapScenario.manege2.longitude))
        assertEquals(
            twins.map { it.stopPointRef }.sorted(),
            nearestStops(twins, MapScenario.manege2.position).map { it.stop.stopPointRef },
        )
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
