package dev.karmakat.tbmieux.work

import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestTripWidgetDependencies
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import dev.karmakat.tbmieux.testutil.TripScenario
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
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
    fun `aucun trajet actif - aucune requete, redessin planifie a la prochaine borne avec actualisation`() = runBlocking {
        addTrip("Samedi", inactiveRange)
        val outcome = deps.widgetRefresher.refresh(force = false)
        assertEquals(0, tripDeps.computeCalls)
        assertTrue(tripDeps.sources.departureCalls.isEmpty())
        assertTrue(tripDeps.sources.timetableCalls.isEmpty())
        assertFalse(outcome.shouldRetry)
        assertEquals(1, deps.widgetUpdater.count)
        // Samedi 2026-12-19 08:00 Paris = 07:00Z ; maintenant mardi 15 08:00Z.
        val expected = Duration.between(TripScenario.now, Instant.parse("2026-12-19T07:00:00Z")).plus(WidgetRefresher.BOUNDARY_PAD)
        assertEquals(expected, deps.scheduler.redrawDelay)
        assertTrue(deps.scheduler.redrawRefresh)
        assertEquals(0, deps.scheduler.count("cancelAll"))
    }

    @Test
    fun `aucun trajet avec plage - aucun redessin planifie`() = runBlocking {
        addTrip("Toujours", null)
        deps.widgetRefresher.refresh(force = false)
        // Sans plage : toujours actif, redessin periodique seulement, jamais d'actualisation planifiee.
        assertEquals(WidgetRefresher.TRIPS_REDRAW_INTERVAL, deps.scheduler.redrawDelay)
        assertFalse(deps.scheduler.redrawRefresh)
    }

    @Test
    fun `borne de plage proche - redessin ET actualisation planifies a la borne, avant le redessin de 5 minutes`() = runBlocking {
        // Plage mardi 09:00-12:00 Paris (08:00Z-11:00Z) : active a 08:00Z, fin a 11:00Z. On se place 2 min avant la fin.
        addTrip("Aller travail", ActivationRange(setOf(DayOfWeek.TUESDAY), LocalTime.of(8, 0), LocalTime.of(12, 0)))
        clock.advance(Duration.ofHours(3).minusMinutes(2))
        deps.widgetRefresher.redraw()
        assertEquals(Duration.ofMinutes(2).plus(WidgetRefresher.BOUNDARY_PAD), deps.scheduler.redrawDelay)
        assertTrue(deps.scheduler.redrawRefresh)
    }

    @Test
    fun `borne de plage lointaine - le redessin de 5 minutes sans actualisation`() = runBlocking {
        addTrip("Aller travail", activeRange)
        deps.widgetRefresher.redraw()
        assertEquals(WidgetRefresher.TRIPS_REDRAW_INTERVAL, deps.scheduler.redrawDelay)
        assertFalse(deps.scheduler.redrawRefresh)
    }

    @Test
    fun `trajet devenu actif a la borne - actualise malgre le plancher de 30 s car jamais calcule`() = runBlocking {
        // Un trajet actif est calcule, puis un autre (jamais calcule) devient actif 5 s plus tard : pas de plancher pour lui.
        addTrip("Aller travail", activeRange)
        deps.widgetRefresher.refresh(force = false)
        assertEquals(1, tripDeps.computeCalls)
        val later = ActivationRange(setOf(DayOfWeek.TUESDAY), LocalTime.of(9, 0, 10), LocalTime.of(12, 0))
        val id2 = addTrip("Retour", later)!!
        clock.advance(Duration.ofSeconds(10)) // 09:00:10 Paris : le 2e devient actif, 10 s apres la derniere tentative.
        deps.widgetRefresher.refresh(force = false)
        assertEquals(2, tripDeps.computeCalls)
        assertNotNull(tripDeps.results.snapshot.results[id2])
        // Mais un trajet deja en cache reste soumis au plancher.
        clock.advance(Duration.ofSeconds(5))
        deps.widgetRefresher.refresh(force = false)
        assertEquals(2, tripDeps.computeCalls)
    }

    @Test
    fun `trajet actif jamais calcule juste apres une tentative recente - plancher outrepasse`() = runBlocking {
        val id = addTrip("Aller travail", activeRange)!!
        tripDeps.results.markAttempt(clock.instant()) // tentative a l'instant, sans resultat en cache
        deps.widgetRefresher.refresh(force = false)
        assertEquals(1, tripDeps.computeCalls)
        assertNotNull(tripDeps.results.snapshot.results[id])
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
