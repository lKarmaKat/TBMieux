package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StopSearchTest {
    private val l1 = LineSummary("L1", "1")
    private val l10 = LineSummary("L10", "10")
    private val la = LineSummary("LA", "A")

    @Test
    fun `zones homonymes regroupees en une ligne avec toutes les zones et lignes`() {
        val areas = listOf(
            StopArea("A1", "Quinconces"),
            StopArea("A2", "QUINCONCES"),
            StopArea("A3", "Manège"),
            StopArea("A4", "Quinconces"),
        )
        val lines = mapOf(
            "A1" to listOf(la, l10),
            "A2" to listOf(l1, l10),
            "A3" to listOf(l1),
            "A4" to listOf(la),
        )
        val groups = groupStopAreas(areas, lines)
        assertEquals(listOf("quinconces", "manege"), groups.map { it.normalizedName })
        assertEquals(listOf("A1", "A2", "A4"), groups[0].areaRefs)
        assertEquals("Quinconces", groups[0].name)
        // Lignes dédoublonnées et triées naturellement : 1, 10, A.
        assertEquals(listOf("1", "10", "A"), groups[0].lines.map { it.code })
    }

    @Test
    fun `les noms differant par accents ou tirets sont des homonymes`() {
        val areas = listOf(StopArea("A1", "Saint-Jean"), StopArea("A2", "Saint Jean"))
        val groups = groupStopAreas(areas, mapOf("A1" to listOf(l1), "A2" to listOf(l1)))
        assertEquals(1, groups.size)
        assertEquals(listOf("A1", "A2"), groups[0].areaRefs)
    }

    @Test
    fun `une zone sans ligne n'est pas proposee`() {
        val areas = listOf(StopArea("A1", "Dépôt"), StopArea("A2", "Dépôt"), StopArea("A3", "Manège"))
        val groups = groupStopAreas(areas, mapOf("A2" to listOf(l1)))
        // Le groupe « Dépôt » reste (une zone a des lignes) ; « Manège » est écarté.
        assertEquals(listOf("depot"), groups.map { it.normalizedName })
        assertEquals(listOf("A1", "A2"), groups[0].areaRefs)
    }
}
