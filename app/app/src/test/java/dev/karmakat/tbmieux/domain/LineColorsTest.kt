package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineColorsTest {
    @Test
    fun `chaque ligne de tram a sa couleur`() {
        val colors = listOf("A", "B", "C", "D").map { lineBadgeColors(it, "Tram $it").light.background }
        assertEquals(4, colors.toSet().size)
    }

    @Test
    fun `le code seul suffit pour le tram`() {
        assertEquals(LineCategory.TramB, lineCategory("B"))
        assertEquals(LineCategory.TramD, lineCategory("d", null))
    }

    @Test
    fun `categories de bus par nom`() {
        assertEquals(LineCategory.Lianes, lineCategory("1", "Lianes 1"))
        assertEquals(LineCategory.Lianes, lineCategory("15", "Lianes+ 15"))
        assertEquals(LineCategory.Corol, lineCategory("32", "Corol 32"))
        assertEquals(LineCategory.Citeis, lineCategory("41", "Citéis 41"))
        assertEquals(LineCategory.Flexo, lineCategory("54", "Flexo 54"))
        assertEquals(LineCategory.Navette, lineCategory("18", "Navette Stade Atlantique"))
        assertEquals(LineCategory.Boat, lineCategory("BAT3", null))
        assertEquals(LineCategory.Night, lineCategory("N52", null))
    }

    @Test
    fun `repli sur le code numerique puis defaut`() {
        assertEquals(LineCategory.Lianes, lineCategory("7"))
        assertEquals(LineCategory.Corol, lineCategory("34"))
        assertEquals(LineCategory.Default, lineCategory("999"))
        assertEquals(LineCategory.Default, lineCategory("???", "Inconnue"))
        assertEquals(LineCategory.Default, lineCategory(""))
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
