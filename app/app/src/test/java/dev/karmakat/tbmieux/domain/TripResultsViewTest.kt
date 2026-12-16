package dev.karmakat.tbmieux.domain

import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import dev.karmakat.tbmieux.testutil.jc
import dev.karmakat.tbmieux.testutil.journey
import dev.karmakat.tbmieux.testutil.timetable
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TripResultsViewTest {
    private suspend fun compute(sources: dev.karmakat.tbmieux.testutil.FakeTripSources = TripScenario.sources()) =
        ComputeTripResults(sources, sources, TestClock(TripScenario.now))(TripScenario.trip())

    @Test
    fun `upcoming ecarte les departs passes et recalcule le plus rapide`() = runTest {
        val result = compute()
        assertEquals(3, result.itineraries[1].completeChains.size)
        val later = result.upcoming(at("08:20"))
        assertEquals(listOf(at("08:30"), at("09:10")), later.itineraries[1].completeChains.map { it.departureAt })
        assertEquals(1, later.fastestIndex)
        assertTrue(result.upcoming(at("23:00")).itineraries.all { it.status == ItineraryStatus.NoDeparture })
        assertEquals(null, result.upcoming(at("23:00")).fastestIndex)
    }

    @Test
    fun `statut - departs, fin de service, invalide et indisponible`() = runTest {
        assertEquals(ItineraryStatus.Departures, compute().itineraries[0].status)
        val offline = TripScenario.sources().apply { failDepartures = true }
        assertEquals(ItineraryStatus.Unavailable(RefreshFailure.Network), compute(offline).itineraries[0].status)
        val noTimetable = TripScenario.sources().apply { failTimetables = true }
        assertEquals(ItineraryStatus.Unavailable(RefreshFailure.Server), compute(noTimetable).itineraries[1].status)
        val endOfService = TripScenario.sources().also { it.byStop = emptyMap() }
        assertEquals(ItineraryStatus.NoDeparture, compute(endOfService).itineraries[0].status)
    }

    @Test
    fun `une nouvelle reponse en echec ne vide jamais l'ancien resultat`() = runTest {
        val good = compute()
        val failed = compute(TripScenario.sources().apply { failDepartures = true })
        assertTrue(failed.allUnavailable)
        val merged = mergeKeepingGood(good, failed)
        assertTrue(merged.degraded)
        assertEquals(good.itineraries, merged.result.itineraries)
        assertEquals(good.fastestIndex, merged.result.fastestIndex)
    }

    @Test
    fun `fusion - sans ancien resultat ou sans echec, le nouveau est pris tel quel`() = runTest {
        val good = compute()
        assertSame(good, mergeKeepingGood(null, good).result)
        val merged = mergeKeepingGood(good, good)
        assertFalse(merged.degraded)
        assertSame(good, merged.result)
    }

    @Test
    fun `fusion - un itineraire modifie ne reprend pas l'ancien resultat`() = runTest {
        val good = compute()
        val changedTrip = TripScenario.trip().copy(itineraries = listOf(TripScenario.itinerary2, TripScenario.itinerary1))
        val sources = TripScenario.sources().apply { failDepartures = true }
        val failed = ComputeTripResults(sources, sources, TestClock(TripScenario.now))(changedTrip)
        val merged = mergeKeepingGood(good, failed)
        assertFalse(merged.degraded)
    }

    @Test
    fun `statut - arret de descente non desservi n'est pas une fin de service`() = runTest {
        val sources = TripScenario.sources()
        sources.timetables = listOf(
            timetable("L1", "0", journey("j1", "L1", "0", jc("A", at("08:10")), jc("B", at("08:14")))),
            TripScenario.tt2,
        )
        val result = compute(sources)
        assertEquals(ItineraryStatus.StopNotServed, result.itineraries[0].status)
        assertEquals(ItineraryStatus.StopNotServed, result.itineraries[1].status)
    }

    @Test
    fun `statut - course inconnue de l'horaire est un horaire incomplet et pas une fin de service`() = runTest {
        val sources = TripScenario.sources()
        // Passages j1..j3 mais l'horaire (limite a quelques courses) ne contient que d'autres courses.
        sources.timetables = listOf(timetable("L1", "0", journey("autre", "L1", "0", jc("A", at("07:00")), jc("C", at("07:20")))), TripScenario.tt2)
        val result = compute(sources)
        assertEquals(ItineraryStatus.IncompleteTimetable, result.itineraries[1].status)
        assertEquals(ItineraryStatus.IncompleteTimetable, result.upcoming(at("08:05")).itineraries[1].status)
    }

    @Test
    fun `statut - sans aucun passage ou apres le dernier depart, c'est bien une fin de service`() = runTest {
        val result = compute(TripScenario.sources().also { it.byStop = emptyMap() })
        assertEquals(ItineraryStatus.NoDeparture, result.itineraries[1].status)
        assertEquals(ItineraryStatus.NoDeparture, compute().upcoming(at("23:00")).itineraries[1].status)
    }
}
