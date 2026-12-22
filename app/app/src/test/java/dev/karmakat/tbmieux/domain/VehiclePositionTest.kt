package dev.karmakat.tbmieux.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class VehiclePositionTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z")

    private fun vehicle(id: String, age: Long, line: String = "L", direction: String = "0") =
        VehiclePosition(id, line, direction, GeoPoint(44.8, -0.6), null, now.minusSeconds(age), null)

    @Test
    fun `une position de plus de trois minutes est masquee`() {
        val list = listOf(vehicle("frais", 20), vehicle("limite", 180), vehicle("vieux", 181), vehicle("futur", -5))

        assertEquals(listOf("frais", "limite", "futur"), list.visibleFor("L", "0", now).map { it.id })
    }

    @Test
    fun `l'autre ligne et l'autre sens sont ecartes`() {
        val list = listOf(vehicle("oui", 0), vehicle("ligne", 0, line = "M"), vehicle("sens", 0, direction = "1"))

        assertEquals(listOf("oui"), list.visibleFor("L", "0", now).map { it.id })
    }
}
