package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.FakeTripSources
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import dev.karmakat.tbmieux.testutil.boarding
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Étape sans arrêt de descente (favori converti, S9b) : seul le départ compte, aucun horaire n'est demandé. */
class TripNoAlightTest {
    private val favoriteStep = Step("L1", "1", "A", "Manège", "0", "Mérignac", "", "", 0)
    private val trip = Trip(1, "Ligne 1 · Manège", 0, listOf(Itinerary(listOf(favoriteStep))), null)

    @Test
    fun `une etape sans descente est valide et ne remonte pas SameStop`() {
        assertTrue(validateTrip(trip).isEmpty())
        assertFalse(favoriteStep.hasAlight)
    }

    @Test
    fun `calcul - depart seul sans arrivee ni duree et sans appel d'horaire`() = runTest {
        val sources = FakeTripSources(byStop = mapOf("A" to listOf(boarding("L1", "0", "j1", at("08:10")), boarding("L1", "0", "j2", at("08:30")))))
        val result = ComputeTripResults(sources, sources, TestClock(at("08:00")))(trip)
        val itinerary = result.itineraries.single()
        assertEquals(2, itinerary.completeChains.size)
        val first = itinerary.firstComplete!!
        assertEquals(at("08:10"), first.departureAt)
        assertFalse(first.hasArrival)
        assertTrue(sources.timetableCalls.isEmpty())
        assertNull(result.fastestIndex)
        assertEquals(ItineraryStatus.Departures, itinerary.status)
        assertEquals(at("08:30"), itinerary.nextOf(first)!!.departureAt)
    }

    @Test
    fun `un itineraire sans descente n'est jamais le plus rapide face a un itineraire complet`() = runTest {
        val sources = TripScenario.sources()
        val mixed = TripScenario.trip().copy(itineraries = listOf(Itinerary(listOf(favoriteStep)), TripScenario.itinerary2))
        val result = ComputeTripResults(sources, sources, TestClock(at("08:00")))(mixed)
        assertEquals(1, result.fastestIndex)
    }
}
