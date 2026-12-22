package dev.karmakat.tbmieux.ui.map

import dev.karmakat.tbmieux.domain.BusLayer
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.VehicleFeed
import dev.karmakat.tbmieux.testutil.FakeVehiclePositions
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.vehicle
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BusLoopTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z")
    private val present = VehicleFeed(listOf(vehicle("b1", "L1", "0", now)), fetchedAt = now)
    private val source = FakeVehiclePositions(present)

    @Test
    fun `un bus disparu ferme sa bulle et ne la rouvre pas a son retour`() = runTest {
        var layer: BusLayer? = null
        val loop = BusLoop(backgroundScope, source, TestClock(now), BusLoop.REFRESH_INTERVAL) { layer = it }
        fun next() {
            advanceTimeBy(BusLoop.REFRESH_INTERVAL.toMillis())
            runCurrent()
        }
        loop.watch(setOf(CoupleKey("L1", "0")))
        runCurrent()
        loop.tap("b1")
        assertEquals("b1", layer?.selectedId)
        source.feed = VehicleFeed(fetchedAt = now)
        next()
        assertNull(layer?.selectedId)
        source.feed = present
        next()
        assertEquals(1, layer?.vehicles?.size)
        assertNull(layer?.selectedId)
        loop.watch(emptySet())
    }

    @Test
    fun `au toucher le bus le plus proche l emporte, a egalite l arret`() {
        assertTrue(busIsCloser(5f, null))
        assertTrue(busIsCloser(5f, 8f))
        assertFalse(busIsCloser(8f, 5f))
        assertFalse(busIsCloser(5f, 5f))
        assertFalse(busIsCloser(null, 5f))
        assertFalse(busIsCloser(null, null))
    }
}
