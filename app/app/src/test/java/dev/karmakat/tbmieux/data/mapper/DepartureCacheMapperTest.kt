package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.domain.Departure
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DepartureCacheMapperTest {
    private val t = Instant.parse("2026-12-15T12:00:00Z")

    private fun dep(journey: String?, expected: Instant? = t, aimed: Instant? = t, line: String = "L1", direction: String = "0") =
        Departure(line, direction, "Dir", journey, expected, aimed)

    @Test
    fun `une course sans reference recoit une cle de repli stable`() {
        val rows = listOf(dep(null)).toEntities("S1")
        assertEquals("anonymous:${t.toEpochMilli()}", rows.single().journeyRef)
        assertEquals(rows, listOf(dep(null)).toEntities("S1"))
    }

    @Test
    fun `les doublons exacts sont distingues sans rien perdre`() {
        val rows = listOf(dep("J"), dep("J"), dep("J", direction = "1")).toEntities("S1")
        assertEquals(listOf("J", "J#2", "J"), rows.map { it.journeyRef })
        assertEquals(3, rows.map { listOf(it.stopPointRef, it.lineRef, it.directionRef, it.journeyRef) }.toSet().size)
    }

    @Test
    fun `un passage sans aucune heure est ecarte, le theorique seul est conserve`() {
        val rows = listOf(dep("A", expected = null, aimed = null), dep("B", expected = null)).toEntities("S1")
        assertEquals(listOf("B"), rows.map { it.journeyRef })
        assertNull(rows.single().expectedAt)
        assertEquals(t.toEpochMilli(), rows.single().aimedAt)
    }
}
