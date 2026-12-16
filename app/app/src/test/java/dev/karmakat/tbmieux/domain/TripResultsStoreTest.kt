package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripResultsStoreTest {
    private fun results(failing: Boolean, vararg ids: Long): List<TripResult> {
        val sources = TripScenario.sources().also { it.failDepartures = failing }
        return runBlocking { ComputeTripResults(sources, sources, TestClock(TripScenario.now))(ids.map { TripScenario.trip(it) }) }
    }

    @Test
    fun `l'echec est memorise par trajet et non globalement`() {
        val store = TripResultsStore()
        assertTrue(store.update(results(true, 1)))
        assertEquals(setOf(1L), store.snapshot.failedTripIds)
        // Le trajet 2 reussit : le trajet 1, absent de cette actualisation, garde son echec.
        assertFalse(store.update(results(false, 2)))
        assertEquals(setOf(1L), store.snapshot.failedTripIds)
        // Le trajet 1 reussit enfin.
        store.update(results(false, 1))
        assertTrue(store.snapshot.failedTripIds.isEmpty())
        assertFalse(store.snapshot.lastFailed)
    }

    @Test
    fun `un trajet oublie n'est plus en echec`() {
        val store = TripResultsStore()
        store.update(results(true, 1, 2))
        store.retainOnly(setOf(2L))
        assertEquals(setOf(2L), store.snapshot.failedTripIds)
    }
}
