package dev.karmakat.tbmieux.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BusLayerTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private val key = CoupleKey("L1", "0")
    private val lines = mapOf(key to BusLine("1", "Beaudésert", 0x112233, 0x445566))
    private val bus = VehiclePosition("b1", "L1", "0", GeoPoint(44.8, -0.6), 90f, now.minusSeconds(25), null)

    @Test
    fun `indisponible apres un echec sans donnee ou avec une donnee de plus de trois minutes`() {
        assertTrue(VehicleFeed(lastFailed = true).isUnavailable(now))
        assertFalse(VehicleFeed(fetchedAt = now.minusSeconds(180), lastFailed = true).isUnavailable(now))
        assertTrue(VehicleFeed(fetchedAt = now.minusSeconds(181), lastFailed = true).isUnavailable(now))
        assertFalse(VehicleFeed(fetchedAt = now.minusSeconds(600)).isUnavailable(now))
    }

    @Test
    fun `le marqueur porte la couleur de la ligne et le cap, sans ligne connue il est ecarte`() {
        val layer = BusLayer(listOf(bus, bus.copy(id = "b2", lineRef = "L9")), false)
        assertEquals(listOf(BusMarker("b1", bus.point, 90f, 0x112233, 0x445566)), layer.markers(lines))
    }

    @Test
    fun `la bulle donne la ligne, la destination et l age, jamais negatif`() {
        val layer = BusLayer(listOf(bus), false, selectedId = "b1", shownAt = now)
        assertEquals(BusBubble(bus.point, "1", "Beaudésert", 25), layer.bubble(lines))
        assertEquals(0L, layer.copy(shownAt = now.minusSeconds(60)).bubble(lines)?.ageSeconds)
        assertNull(layer.copy(selectedId = null).bubble(lines))
        assertNull(layer.copy(vehicles = emptyList()).bubble(lines))
    }
}
