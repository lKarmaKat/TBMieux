package dev.karmakat.tbmieux.ui.trips

import dev.karmakat.tbmieux.domain.ComputeTripResults
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.testutil.FakeTripSources
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TripDetailViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock(TripScenario.now)
    private val sources = TripScenario.sources()
    private val repo = FakeTripRepository(listOf(TripScenario.trip(id = 7)))
    private var computeCalls = 0
    private var gate: CompletableDeferred<Unit>? = null
    private val provider = TripResultsProvider { trip ->
        computeCalls++
        gate?.await()
        ComputeTripResults(sources, sources, clock, computeDispatcher = main.dispatcher)(trip)
    }

    private fun vm(id: Long = 7, p: TripResultsProvider = provider) = TripDetailViewModel(id, repo, p, clock)

    private fun kotlinx.coroutines.test.TestScope.start(v: TripDetailViewModel): Job {
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { v.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        return scope.coroutineContext[Job]!!
    }

    /** Collecte l'état pendant [block] et arrête toujours le ticker infini (sinon `runTest` ne rend jamais la main après un échec). */
    private fun kotlinx.coroutines.test.TestScope.inVm(v: TripDetailViewModel, block: () -> Unit) {
        val job = start(v)
        try {
            block()
        } finally {
            job.cancel()
        }
    }

    private fun idle() = main.dispatcher.scheduler.runCurrent()

    @Test
    fun `charge le trajet puis calcule a l'ouverture de l'ecran`() = runTest {
        val v = vm()
        inVm(v) {
        assertFalse(v.uiState.value.loading)
        assertEquals("Aller travail", v.uiState.value.trip?.name)
        assertNull(v.uiState.value.result)
        v.onScreenStarted()
        idle()
        assertEquals(1, computeCalls)
        assertNotNull(v.uiState.value.result)
        assertFalse(v.uiState.value.refreshing)
        assertNull(v.uiState.value.failure)
        }
    }

    @Test
    fun `ON_START repete - une seule actualisation dans la limite de frequence puis une apres`() = runTest {
        val v = vm()
        inVm(v) {
        v.onScreenStarted()
        idle()
        v.onScreenStarted()
        idle()
        assertEquals(1, computeCalls)
        clock.advance(Duration.ofSeconds(31))
        v.onScreenStarted()
        idle()
        assertEquals(2, computeCalls)
        }
    }

    @Test
    fun `tirer pour rafraichir pendant une actualisation en cours est ignore`() = runTest {
        gate = CompletableDeferred()
        val v = vm()
        inVm(v) {
        v.onScreenStarted()
        idle()
        assertTrue(v.uiState.value.refreshing)
        v.refresh()
        v.refresh()
        idle()
        assertEquals(1, computeCalls)
        gate!!.complete(Unit)
        idle()
        assertFalse(v.uiState.value.refreshing)
        v.refresh()
        idle()
        assertEquals(2, computeCalls)
        }
    }

    @Test
    fun `jamais en boucle - pas d'actualisation sans ouverture ni tirer pour rafraichir`() = runTest {
        val v = vm()
        inVm(v) {
        main.dispatcher.scheduler.advanceTimeBy(10 * 60_000L)
        idle()
        assertEquals(0, computeCalls)
        v.onScreenStarted()
        idle()
        main.dispatcher.scheduler.advanceTimeBy(10 * 60_000L)
        idle()
        assertEquals(1, computeCalls)
        }
    }

    @Test
    fun `echec reseau avec cache - donnees conservees et echec signale`() = runTest {
        val v = vm()
        inVm(v) {
        v.onScreenStarted()
        idle()
        val before = v.uiState.value.result
        sources.failDepartures = true
        v.refresh()
        idle()
        assertEquals(RefreshFailure.Network, v.uiState.value.failure)
        assertEquals(before!!.itineraries, v.uiState.value.result!!.itineraries)
        sources.failDepartures = false
        v.refresh()
        idle()
        assertNull(v.uiState.value.failure)
        }
    }

    @Test
    fun `echec sans cache - resultat indisponible et echec signale`() = runTest {
        sources.failDepartures = true
        val v = vm()
        inVm(v) {
        v.onScreenStarted()
        idle()
        assertEquals(RefreshFailure.Network, v.uiState.value.failure)
        assertTrue(v.uiState.value.result!!.itineraries.all { it.dataFailure == RefreshFailure.Network })
        }
    }

    @Test
    fun `une exception du fournisseur ne plante pas et garde le dernier resultat`() = runTest {
        var fail = false
        val v = vm(p = TripResultsProvider { trip ->
            if (fail) error("panne") else ComputeTripResults(sources, sources, clock, computeDispatcher = main.dispatcher)(trip)
        })
        inVm(v) {
        v.onScreenStarted()
        idle()
        val before: TripResult? = v.uiState.value.result
        fail = true
        v.refresh()
        idle()
        assertEquals(RefreshFailure.Server, v.uiState.value.failure)
        assertEquals(before, v.uiState.value.result)
        }
    }

    @Test
    fun `onglets et departs - selection, precedent et suivant, bornes sans effet`() = runTest {
        val v = vm()
        inVm(v) {
        v.onScreenStarted()
        idle()
        v.selectItinerary(1)
        idle()
        v.selectItinerary(5)
        idle()
        assertEquals(1, v.uiState.value.selectedItinerary)
        v.showPrevious()
        idle()
        assertTrue(v.uiState.value.selectedDepartures.isEmpty())
        v.showNext()
        idle()
        assertEquals(at("08:30"), v.uiState.value.selectedDepartures[1])
        v.showNext()
        idle()
        assertEquals(at("09:10"), v.uiState.value.selectedDepartures[1])
        v.showNext()
        idle()
        assertEquals(at("09:10"), v.uiState.value.selectedDepartures[1])
        v.showPrevious()
        idle()
        assertEquals(at("08:30"), v.uiState.value.selectedDepartures[1])
        v.selectItinerary(0)
        idle()
        assertTrue(v.uiState.value.selectedDepartures[0] == null)
        }
    }

    @Test
    fun `trajet inconnu ou supprime - indique absent sans calcul`() = runTest {
        val v = vm(id = 99)
        inVm(v) {
        v.onScreenStarted()
        idle()
        assertTrue(v.uiState.value.missing)
        assertEquals(0, computeCalls)
        }
    }

    @Test
    fun `lecture du trajet en echec - indique l'echec de lecture`() = runTest {
        val failing = object : dev.karmakat.tbmieux.domain.TripRepository by repo {
            override val trips = kotlinx.coroutines.flow.flow<List<dev.karmakat.tbmieux.domain.Trip>> { error("lecture") }
        }
        val v = TripDetailViewModel(7, failing, provider, clock)
        inVm(v) {
        assertTrue(v.uiState.value.loadFailed)
        assertFalse(v.uiState.value.missing)
        }
    }

    @Test
    fun `les departs passes disparaissent avec l'horloge sans nouvelle requete`() = runTest {
        val v = vm()
        inVm(v) {
        v.onScreenStarted()
        idle()
        assertEquals(3, v.uiState.value.result!!.itineraries[1].completeChains.size)
        clock.advance(Duration.ofMinutes(20))
        main.dispatcher.scheduler.advanceTimeBy(16_000)
        idle()
        assertEquals(2, v.uiState.value.result!!.itineraries[1].completeChains.size)
        assertEquals(1, computeCalls)
        }
    }

    @Test
    fun `trajet modifie pendant une actualisation - l'ancien calcul est annule et relance, jamais d'anciennes etapes`() = runTest {
        gate = CompletableDeferred()
        val computedFor = mutableListOf<dev.karmakat.tbmieux.domain.Trip>()
        val recording = TripResultsProvider { trip ->
            computedFor += trip
            gate?.await()
            ComputeTripResults(sources, sources, clock, computeDispatcher = main.dispatcher)(trip)
        }
        val v = vm(p = recording)
        inVm(v) {
        v.onScreenStarted()
        idle()
        assertTrue(v.uiState.value.refreshing)
        assertEquals(1, computedFor.size)
        // Modification : un seul itineraire (le 2e).
        val edited = TripScenario.trip(id = 7).copy(itineraries = listOf(TripScenario.itinerary2))
        kotlinx.coroutines.runBlocking { repo.save(edited) }
        idle()
        // Un nouveau calcul demarre pour le trajet modifie ; l'ancien est annule.
        assertEquals(2, computedFor.size)
        assertEquals(1, computedFor[1].itineraries.size)
        gate!!.complete(Unit)
        idle()
        val state = v.uiState.value
        assertFalse(state.refreshing)
        assertEquals(1, state.trip!!.itineraries.size)
        assertEquals(1, state.result!!.itineraries.size)
        assertEquals(state.trip, state.result!!.trip)
        }
    }

    @Test
    fun `trajet modifie pendant l'actualisation puis supprime - rien n'est affiche et plus de chargement`() = runTest {
        gate = CompletableDeferred()
        val v = vm()
        inVm(v) {
        v.onScreenStarted()
        idle()
        kotlinx.coroutines.runBlocking { repo.delete(7) }
        idle()
        gate!!.complete(Unit)
        idle()
        assertTrue(v.uiState.value.missing)
        assertFalse(v.uiState.value.refreshing)
        assertNull(v.uiState.value.result)
        }
    }
}
