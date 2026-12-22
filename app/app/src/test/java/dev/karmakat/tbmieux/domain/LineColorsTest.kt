package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineColorsTest {
    @Test
    fun `chaque ligne de tram a sa couleur`() {
        val colors = listOf("A", "B", "C", "D", "E", "F").map { lineBadgeColors(it, "Tram $it").light.background }
        assertEquals(6, colors.toSet().size)
    }

    @Test
    fun `le code seul suffit pour le tram`() {
        assertEquals(LineCategory.TramB, lineCategory("B"))
        assertEquals(LineCategory.TramD, lineCategory("d", null))
        assertEquals(LineCategory.TramE, lineCategory("E"))
        assertEquals(LineCategory.TramF, lineCategory("F"))
    }

    @Test
    fun `couleurs officielles des trams telles quelles`() {
        val officiel = mapOf("A" to 0x831F82, "B" to 0xE50040, "C" to 0xD35098, "D" to 0x9262A3, "E" to 0x967651, "F" to 0xF08700)
        for ((code, rgb) in officiel) assertEquals("tram $code", rgb, lineBadgeColors(code).light.background and 0xFFFFFF)
    }

    @Test
    fun `categories de bus par nom`() {
        assertEquals(LineCategory.Lianes, lineCategory("1", "Lianes 1"))
        assertEquals(LineCategory.Lianes, lineCategory("15", "Lianes+ 15"))
        assertEquals(LineCategory.Principale, lineCategory("22", "Principale 22"))
        assertEquals(LineCategory.Locale, lineCategory("32", "Locale 32"))
        assertEquals(LineCategory.Directe, lineCategory("54", "Directe 54"))
        assertEquals(LineCategory.Scodi, lineCategory("S10", "SCODI S10"))
        assertEquals(LineCategory.Navette, lineCategory("18", "Navette Stade Atlantique"))
        assertEquals(LineCategory.Boat, lineCategory("BAT3", null))
        assertEquals(LineCategory.Night, lineCategory("N52", null))
    }

    @Test
    fun `repli sur le code d'apres le GTFS`() {
        assertEquals(LineCategory.Lianes, lineCategory("7"))
        assertEquals(LineCategory.Lianes, lineCategory("31"))
        assertEquals(LineCategory.Lianes, lineCategory("39"))
        assertEquals(LineCategory.Principale, lineCategory("25"))
        assertEquals(LineCategory.Locale, lineCategory("34"))
        assertEquals(LineCategory.Locale, lineCategory("78"))
        assertEquals(LineCategory.Directe, lineCategory("51"))
        assertEquals(LineCategory.Express, lineCategory("952"))
        assertEquals(LineCategory.BusG, lineCategory("H1"))
        assertEquals(LineCategory.Scodi, lineCategory("S13"))
        assertEquals(LineCategory.Default, lineCategory("999"))
        assertEquals(LineCategory.Default, lineCategory("???", "Inconnue"))
        assertEquals(LineCategory.Default, lineCategory(""))
    }

    @Test
    fun `les lignes de nuit ont chacune leur couleur officielle`() {
        val colors = (1..8).map { lineBadgeColors("N$it").light.background }
        assertEquals(8, colors.toSet().size)
    }

    @Test
    fun `la couleur officielle du GTFS prime sur la table`() {
        val c = lineBadgeColors(RouteColors("00B1EB", "FFFFFF"), "F")
        assertEquals(lineBadgeColors("1").light.background, c.light.background)
    }

    @Test
    fun `memes couleurs en clair et en sombre avec texte blanc, comme TBM`() {
        for (category in LineCategory.entries) {
            val colors = lineBadgeColors(category)
            assertEquals(colors.light, colors.dark)
            assertEquals(0xFFFFFF, colors.light.text and 0xFFFFFF)
            assertEquals(0xFF, colors.light.background ushr 24)
        }
        assertEquals(0x00B1EB, lineBadgeColors(RouteColors("00B1EB", "FFFFFF"), "1").dark.background and 0xFFFFFF)
    }

    @Test
    fun `contraste connu noir sur blanc`() {
        assertEquals(21.0, contrastRatio(0x000000, 0xFFFFFF), 0.01)
        assertEquals(1.0, contrastRatio(0x777777, 0x777777), 0.001)
    }
}
