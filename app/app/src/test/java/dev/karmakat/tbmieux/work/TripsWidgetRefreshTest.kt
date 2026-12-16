package dev.karmakat.tbmieux.work

import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestTripWidgetDependencies
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import dev.karmakat.tbmieux.testutil.TripScenario
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Actualisation du widget des trajets par `WidgetRefresher` (mutualisée avec celle des favoris, sans boucle ni requête inutile). */
class TripsWidgetRefreshTest {
    private val clock = TestClock(TripScenario.now)
    private val tripDeps = TestTripWidgetDependencies(clock)
    private val deps = TestWidgetDependencies(clock = clock, live = emptySet(), tripWidget = tripDeps)
    private val activeRange = ActivationRange(setOf(DayOfWeek.TUESDAY), LocalTime.of(8, 0), LocalTime.of(12, 0))
    private val inactiveRange = ActivationRange(setOf(DayOfWeek.SATURDAY), LocalTime.of(8, 0), LocalTime.of(12, 0))

    private fun addTrip(name: String, range: ActivationRange?) = runBlocking { tripDeps.repository.save(TripScenario.trip(0, name, range)) }

    @Test
    fun `aucun trajet actif - aucune requete, redessin sans planification de bascule`() = runBlocking {
        addTrip("Samedi", inactiveRange)
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertEquals(0, tripDeps.computeCalls)
        assertTrue(tripDeps.sources.departureCalls.isEmpty())
        assertTrue(tripDeps.sources.timetableCalls.isEmpty())
        assertFalse(outcome.shouldRetry)
        assertEquals(1, deps.widgetUpdater.count)
        assertNull(deps.scheduler.redrawDelay)
        assertEquals(0, deps.scheduler.count("cancelAll"))
    }

    @Test
    fun `un trajet actif - une seule demande, resultats gardes, redessin local toutes les 5 minutes`() = runBlocking {
        val id = addTrip("Aller travail", activeRange)!!
        addTrip("Samedi", inactiveRange)
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertEquals(1, tripDeps.computeCalls)
        assertEquals(listOf("A"), tripDeps.sources.departureCalls.toList()) // un seul arret, mutualise
        assertNotNull(tripDeps.results.snapshot.results[id])
        assertEquals(setOf(id), tripDeps.results.snapshot.results.keys.filter { it == id }.toSet())
        assertFalse(outcome.tripsFailed)
        assertEquals(WidgetRefresher.TRIPS_REDRAW_INTERVAL, deps.scheduler.redrawDelay)
        assertEquals(1, deps.widgetUpdater.count)
    }

    @Test
    fun `pas de boucle - un second appel proche ne redemande rien, un appel force ou apres 30 s oui`() = runBlocking {
        addTrip("Aller travail", activeRange)
        deps.widgetRefresher.refresh(force = false)
        deps.widgetRefresher.refresh(force = false)
        assertEquals(1, tripDeps.computeCalls)
        clock.advance(Duration.ofSeconds(31))
        deps.widgetRefresher.refresh(force = false)
        assertEquals(2, tripDeps.computeCalls)
        clock.advance(Duration.ofSeconds(1))
        deps.widgetRefresher.refresh(force = true) // plancher de 10 s entre deux demandes forcees : la 1re passe
        assertEquals(3, tripDeps.computeCalls)
    }

    @Test
    fun `echec reseau - anciens resultats conserves, nouvel essai demande`() = runBlocking {
        val id = addTrip("Aller travail", activeRange)!!
        deps.widgetRefresher.refresh(force = false)
        val before = tripDeps.results.snapshot.results.getValue(id)
        clock.advance(Duration.ofSeconds(40))
        tripDeps.sources.failDepartures = true
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertTrue(outcome.tripsFailed)
        assertTrue(outcome.shouldRetry)
        assertEquals(before.itineraries, tripDeps.results.snapshot.results.getValue(id).itineraries)
        assertTrue(tripDeps.results.snapshot.lastFailed)
    }

    @Test
    fun `aucun widget de tout type - planification annulee`() = runBlocking {
        tripDeps.live = emptySet()
        addTrip("Aller travail", activeRange)
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertTrue(outcome.noWidgets)
        assertEquals(1, deps.scheduler.count("cancelAll"))
        assertEquals(0, tripDeps.computeCalls)
    }

    @Test
    fun `seul le widget des trajets est pose - pas d'appel de messages ni de purge des favoris`() = runBlocking {
        addTrip("Aller travail", activeRange)
        deps.widgetRefresher.refresh(force = false)
        assertTrue(deps.widgetConfig.purges.isEmpty())
        assertEquals(0, deps.alertSource.calls)
        assertTrue(deps.departureSource.calls.isEmpty())
    }

    @Test
    fun `les deux widgets poses - les favoris sont actualises comme avant et les trajets aussi`() = runBlocking {
        deps.live = setOf(1)
        deps.favoriteRepository.add(NewFavorite("S1", "L1", "0", "Manège", "1", "Direction"))
        deps.widgetConfig.put(1, listOf(1))
        addTrip("Aller travail", activeRange)
        deps.widgetRefresher.refresh(force = false)
        assertEquals(1, tripDeps.computeCalls)
        assertTrue(deps.departureSource.calls.isNotEmpty())
    }

    @Test
    fun `un trajet supprime disparait du cache de resultats`() = runBlocking {
        val id = addTrip("Aller travail", activeRange)!!
        deps.widgetRefresher.refresh(force = false)
        tripDeps.repository.delete(id)
        clock.advance(Duration.ofMinutes(1))
        deps.widgetRefresher.refresh(force = false)
        assertTrue(tripDeps.results.snapshot.results.isEmpty())
    }
}
