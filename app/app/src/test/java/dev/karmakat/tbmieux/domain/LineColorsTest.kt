package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun `couleurs officielles GTFS du tram, F orange`() {
        val officiel = mapOf("A" to 0x831F82, "B" to 0xE50040, "C" to 0xD35098, "D" to 0x9262A3, "E" to 0x967651, "F" to 0xF08700)
        for ((code, rgb) in officiel) {
            // Le fond brut est la couleur officielle ; le thème clair ne l'ajuste que si le contraste l'exige.
            val light = lineBadgeColors(code).light.background and 0xFFFFFF
            val close = (0..2).all { i -> kotlin.math.abs(((light shr (16 - 8 * i)) and 0xFF) - ((rgb shr (16 - 8 * i)) and 0xFF)) <= 60 }
            assertTrue("tram $code : ${Integer.toHexString(light)} loin de ${Integer.toHexString(rgb)}", close)
        }
        // F : dominante orange (rouge fort, vert moyen, bleu faible), et surtout plus le bordeaux de l'ancienne table.
        val f = lineBadgeColors("F").light.background and 0xFFFFFF
        assertTrue(((f shr 16) and 0xFF) > 0xA0 && ((f shr 8) and 0xFF) in 0x50..0xA0 && (f and 0xFF) < 0x40)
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
    fun `clair et sombre different`() {
        val c = lineBadgeColors(LineCategory.Lianes)
        assertNotEquals(c.light.background, c.dark.background)
    }

    @Test
    fun `contraste texte fond d'au moins 4,5 pour toutes les categories et les deux themes`() {
        for (category in LineCategory.entries) {
            val colors = lineBadgeColors(category)
            for (pair in listOf(colors.light, colors.dark)) {
                val ratio = contrastRatio(pair.background, pair.text)
                assertTrue("$category : contraste $ratio", ratio >= 4.5)
                assertEquals(0xFF, pair.background ushr 24)
                assertEquals(0xFF, pair.text ushr 24)
            }
        }
    }

    @Test
    fun `contraste connu noir sur blanc`() {
        assertEquals(21.0, contrastRatio(0x000000, 0xFFFFFF), 0.01)
        assertEquals(1.0, contrastRatio(0x777777, 0x777777), 0.001)
    }
}
