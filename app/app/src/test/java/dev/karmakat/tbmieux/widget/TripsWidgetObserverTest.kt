package dev.karmakat.tbmieux.widget

import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestTripWidgetDependencies
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import dev.karmakat.tbmieux.testutil.TripScenario
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Le widget des trajets suit la liste des trajets : redessin et actualisation sans `force`, jamais au démarrage seul. */
@OptIn(ExperimentalCoroutinesApi::class)
class TripsWidgetObserverTest {
    private val clock = TestClock(TripScenario.now)
    private val tripDeps = TestTripWidgetDependencies(clock)
    private val deps = TestWidgetDependencies(clock = clock, live = emptySet(), tripWidget = tripDeps)

    @Test
    fun `sans widget des trajets fourni - rien n'est observe`() = runTest {
        val plain = TestWidgetDependencies(clock = clock)
        assertNull(WidgetRedrawObserver(plain).startTrips(backgroundScope))
    }

    @Test
    fun `premiere emission - redessin seulement, aucune actualisation`() = runTest {
        WidgetRedrawObserver(deps, debounceMillis = 400).startTrips(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(1, deps.widgetUpdater.count)
        assertEquals(0, deps.scheduler.count("refreshSoon"))
    }

    @Test
    fun `trajet cree ou modifie ou supprime - redessin et une actualisation`() = runTest {
        WidgetRedrawObserver(deps, debounceMillis = 400).startTrips(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        val id = tripDeps.repository.save(TripScenario.trip(0))!!
        advanceTimeBy(1_000); runCurrent()
        assertEquals(2, deps.widgetUpdater.count)
        assertEquals(1, deps.scheduler.count("refreshSoon"))
        tripDeps.repository.delete(id)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(2, deps.scheduler.count("refreshSoon"))
        assertEquals(3, deps.widgetUpdater.count)
    }

    @Test
    fun `plusieurs ecritures rapprochees - une seule actualisation`() = runTest {
        WidgetRedrawObserver(deps, debounceMillis = 400).startTrips(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        tripDeps.repository.save(TripScenario.trip(0, "A"))
        tripDeps.repository.save(TripScenario.trip(0, "B"))
        advanceTimeBy(1_000); runCurrent()
        assertEquals(1, deps.scheduler.count("refreshSoon"))
    }

    @Test
    fun `aucun widget pose - ni redessin ni actualisation`() = runTest {
        tripDeps.live = emptySet()
        WidgetRedrawObserver(deps, debounceMillis = 400).startTrips(backgroundScope)
        advanceTimeBy(1_000); runCurrent()
        tripDeps.repository.save(TripScenario.trip(0))
        advanceTimeBy(1_000); runCurrent()
        assertEquals(0, deps.widgetUpdater.count)
        assertEquals(0, deps.scheduler.count("refreshSoon"))
    }

    @Test
    fun `cycle de vie - le dernier widget retire n'annule rien tant qu'un widget de trajets reste pose`() = kotlinx.coroutines.runBlocking {
        WidgetLifecycle(deps).onDisabled()
        assertEquals(0, deps.scheduler.count("cancelAll"))
        tripDeps.live = emptySet()
        WidgetLifecycle(deps).onDisabled()
        assertEquals(1, deps.scheduler.count("cancelAll"))
    }

    @Test
    fun `cycle de vie - la pose planifie la periodique et demande une actualisation`() = kotlinx.coroutines.runBlocking {
        WidgetLifecycle(deps).onEnabled()
        WidgetLifecycle(deps).onUpdate()
        assertNotNull(deps.scheduler.calls.firstOrNull { it == "ensurePeriodic" })
        assertEquals(1, deps.scheduler.count("refreshSoon"))
    }
}
