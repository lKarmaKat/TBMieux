package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LineOrderTest {
    private fun sorted(vararg codes: String) = codes.map { LineSummary("ref:$it", it) }.sortedNaturally().map { it.code }

    @Test
    fun `numeriques par valeur puis alphanumeriques`() {
        assertEquals(
            listOf("1", "2", "10", "100", "A", "B", "C"),
            sorted("100", "C", "10", "B", "2", "A", "1"),
        )
    }

    @Test
    fun `codes reels du reseau TBM`() {
        assertEquals(
            listOf("1", "2", "4", "9", "15", "39", "39 Est", "100", "951", "A", "Arena", "Artigues", "B", "H1", "H2", "N1", "N8", "S1", "S2", "S9", "S10", "S64"),
            sorted("S64", "S10", "S9", "S2", "S1", "N8", "N1", "H2", "H1", "B", "Artigues", "Arena", "A", "951", "100", "39 Est", "39", "15", "9", "4", "2", "1"),
        )
    }

    @Test
    fun `insensible a la casse et zeros initiaux`() {
        assertEquals(listOf("a", "B", "c"), sorted("c", "B", "a"))
        assertEquals(listOf("2", "03", "10"), sorted("10", "03", "2"))
    }

    @Test
    fun `ordre stable pour deux lignes de meme code`() {
        val lines = listOf(LineSummary("z", "1"), LineSummary("a", "1")).sortedNaturally()
        assertEquals(listOf("a", "z"), lines.map { it.lineRef })
    }
}
