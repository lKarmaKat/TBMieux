package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LineGridTest {
    private fun line(code: String, name: String? = null) = LineSummary("L:$code", code, name)
    private fun colors(vararg lines: LineSummary) = lines.associate { it.lineRef to RouteColors("123456", "FFFFFF") }

    private val catalog = listOf(
        line("A", "Tram A"), line("F", "Tram F"), line("B", "Tram B"),
        line("34", "Locale 34"), line("2", "Lianes 2"), line("100"), line("39", "Lianes 39"), line("39 Est"), line("15", "Lianes 15"),
        line("H2"), line("G"), line("H1"),
        line("N2"), line("N1"),
        line("Arena", "Navette Arena"), line("S1"), line("401"),
    )

    private fun codes(sections: List<LineGridSectionItems>, section: LineSection) =
        sections.single { it.section == section }.items.map { it.line.code }

    @Test
    fun `classement par section`() {
        assertEquals(LineSection.Tram, lineSection("A", "Tram A"))
        assertEquals(LineSection.Tram, lineSection("F"))
        assertEquals(LineSection.Bus, lineSection("34"))
        assertEquals(LineSection.Bus, lineSection("39 Est"))
        assertEquals(LineSection.Bus, lineSection("G"))
        assertEquals(LineSection.Bus, lineSection("H2"))
        assertEquals(LineSection.Night, lineSection("N3"))
        assertEquals(LineSection.Other, lineSection("S1"))
        assertEquals(LineSection.Other, lineSection("Arena", "Navette Arena"))
        assertEquals(LineSection.Other, lineSection("Flex'"))
    }

    @Test
    fun `ordre des sections et des lignes - G H1 H2 puis numeros, 39 Est apres 39`() {
        val grid = buildLineGrid(catalog, emptyMap(), null, LineGridFilter.All)
        assertEquals(listOf(LineSection.Tram, LineSection.Bus, LineSection.Night, LineSection.Other), grid.map { it.section })
        assertEquals(listOf("A", "B", "F"), codes(grid, LineSection.Tram))
        // « 100 » n'a ni couleur ni catégorie sans GTFS : navette de tram, masquée.
        assertEquals(listOf("G", "H1", "H2", "2", "15", "34", "39", "39 Est"), codes(grid, LineSection.Bus))
        assertEquals(listOf("N1", "N2"), codes(grid, LineSection.Night))
        assertEquals(listOf("Arena", "S1"), codes(grid, LineSection.Other))
    }

    @Test
    fun `avec le GTFS, une ligne sans couleur est masquee et une ligne coloree est gardee`() {
        val colored = listOf(catalog.first { it.code == "34" }, catalog.first { it.code == "100" }, catalog.first { it.code == "401" })
        val map = colors(colored[0], colored[1]) + (colored[2].lineRef to RouteColors(null, null))
        val grid = buildLineGrid(catalog, map, null, LineGridFilter.All)
        assertEquals(listOf("34", "100"), codes(grid, LineSection.Bus))
        assertEquals(listOf(LineSection.Bus), grid.map { it.section })
    }

    @Test
    fun `une couleur invalide compte comme sans couleur`() {
        val l = line("34")
        assertFalse(isLineListed(l, mapOf(l.lineRef to RouteColors("zz", null), "X" to RouteColors("123456", null))))
        assertTrue(isLineListed(l, mapOf(l.lineRef to RouteColors("00B1EB", "FFFFFF"))))
    }

    @Test
    fun `sans GTFS, les numeros inconnus sont masques mais les lignes reconnues et les codes lettres restent`() {
        assertFalse(isLineListed(line("100"), emptyMap()))
        assertFalse(isLineListed(line("401"), emptyMap()))
        assertTrue(isLineListed(line("34"), emptyMap()))
        assertTrue(isLineListed(line("952"), emptyMap()))
        assertTrue(isLineListed(line("L1"), emptyMap()))
    }

    @Test
    fun `filtre Lignes de l'arret ne garde que les lignes desservies`() {
        val served = ServedLines(LineStop("S", "Manège"), setOf("L:A", "L:34"))
        assertEquals(LineGridFilter.Served, defaultLineFilter(served))
        val grid = buildLineGrid(catalog, emptyMap(), served, LineGridFilter.Served)
        assertEquals(listOf("A"), codes(grid, LineSection.Tram))
        assertEquals(listOf("34"), codes(grid, LineSection.Bus))
        assertEquals(2, grid.size)
        assertTrue(grid.flatMap { it.items }.none { it.dimmed })
    }

    @Test
    fun `filtre Toutes les lignes garde tout et estompe les non desservies`() {
        val served = ServedLines(LineStop("S", "Manège"), setOf("L:34"))
        val items = buildLineGrid(catalog, emptyMap(), served, LineGridFilter.All).flatMap { it.items }
        assertFalse(items.first { it.line.code == "34" }.dimmed)
        assertTrue(items.first { it.line.code == "A" }.dimmed)
        assertEquals(15, items.size)
    }

    @Test
    fun `sans arret connu ou sans ligne desservie, toutes les lignes et aucune estompee`() {
        assertEquals(LineGridFilter.All, defaultLineFilter(null))
        assertEquals(LineGridFilter.All, defaultLineFilter(ServedLines(LineStop("S", "X"), emptySet())))
        val grid = buildLineGrid(catalog, emptyMap(), ServedLines(LineStop("S", "X"), emptySet()), LineGridFilter.Served)
        assertEquals(15, grid.sumOf { it.items.size })
        assertTrue(grid.flatMap { it.items }.none { it.dimmed })
    }

    @Test
    fun `une ligne desservie masquee faute de couleur reste masquee`() {
        val served = ServedLines(LineStop("S", "X"), setOf("L:100"))
        val grid = buildLineGrid(catalog, emptyMap(), served, LineGridFilter.Served)
        assertTrue(grid.isEmpty())
    }

    @Test
    fun `la couleur officielle est transmise a la pastille`() {
        val l = line("34")
        val grid = buildLineGrid(listOf(l), mapOf(l.lineRef to RouteColors("76B82A", "FFFFFF")), null, LineGridFilter.All)
        assertEquals("76B82A", grid.single().items.single().official?.backgroundHex)
    }
}
