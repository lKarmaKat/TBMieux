package dev.karmakat.tbmieux.app

import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.testutil.HermeticApplication
import dev.karmakat.tbmieux.testutil.step
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Câblage de S9b : le conteneur fournit un cas d'usage unique qui passe par le vrai client (ici hors ligne) et classe l'échec. */
@RunWith(RobolectricTestRunner::class)
class TripResultsContainerTest {
    @Test
    fun `le conteneur fournit ComputeTripResults qui classe un echec reseau sans exception`() {
        val container = ApplicationProvider.getApplicationContext<TbmieuxApplication>().container
        assertSame(container.computeTripResults, container.computeTripResults)
        val before = HermeticApplication.blockedRequests.get()
        val trip = Trip(1, "T", 0, listOf(Itinerary(listOf(step("bordeaux:Line:01:LOC", "A", "0", "B")))), null)
        val result = runBlocking { container.computeTripResults(trip) }
        assertEquals(RefreshFailure.Network, result.itineraries.single().dataFailure)
        assertTrue(HermeticApplication.blockedRequests.get() > before)
    }

    @Test
    fun `le depot d'horaires du conteneur n'appelle rien a la construction`() {
        val container = ApplicationProvider.getApplicationContext<TbmieuxApplication>().container
        val before = HermeticApplication.blockedRequests.get()
        container.estimatedTimetableRepository
        assertEquals(0, container.estimatedTimetableRepository.requestCount)
        assertEquals(before, HermeticApplication.blockedRequests.get())
    }
}
