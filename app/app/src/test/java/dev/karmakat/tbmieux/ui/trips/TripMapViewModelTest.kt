package dev.karmakat.tbmieux.ui.trips

import dev.karmakat.tbmieux.domain.ComputeTripResults
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.MapStop
import dev.karmakat.tbmieux.domain.MarkerKind
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.testutil.FakeGtfs
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.vehicle
import dev.karmakat.tbmieux.testutil.FakeVehiclePositions
import dev.karmakat.tbmieux.domain.VehicleFeed
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Carte d'un trajet sans Compose ni MapLibre : tracé par itinéraire, étape mise en avant, prochains passages, échecs isolés. */
@OptIn(ExperimentalCoroutinesApi::class)
class TripMapViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock(TripScenario.now)
    private val sources = TripScenario.sources()
    private val repo = FakeTripRepository(listOf(TripScenario.trip(id = 7)))
    private val provider = TripResultsProvider { trip -> ComputeTripResults(sources, sources, clock, computeDispatcher = main.dispatcher)(trip) }
    private val l1 = LineSummary("L1", "L1")
    private val l2 = LineSummary("L2", "L2")
    private val line = (0..4).map { GeoPoint(44.80 + it * 0.01, -0.60) }

    private fun stop(ref: String, lat: Double, lon: Double) = MapStop(ref, null, ref, lat, lon, listOf(l1, l2))

    private val catalog = FakeStopCatalog().also {
        it.mapStopList = listOf(
            stop("A", 44.80, -0.60), stop("B", 44.82, -0.60), stop("C", 44.84, -0.60), stop("D", 44.841, -0.595), stop("E", 44.88, -0.59),
        )
    }
    private val gtfs = FakeGtfs(
        colors = mapOf("L1" to RouteColors("00B1EB", "FFFFFF")),
        shapes = mapOf(("L1" to "0") to line, ("L2" to "0") to listOf(GeoPoint(44.841, -0.595), GeoPoint(44.88, -0.59))),
    )
    private var fetches = mutableListOf<String>()
    private var fetchBehaviour: suspend (String) -> DepartureBatch = { DepartureBatch(it, TripScenario.now, TripScenario.departuresAtA("08:10").getValue("A")) }
    private val departures = DepartureSource { stop, _ ->
        fetches += stop
        fetchBehaviour(stop)
    }

    private fun detail() = TripDetailViewModel(7, repo, provider, clock)

    private fun vm(detail: TripDetailViewModel = detail()) = TripMapViewModel(detail, catalog, gtfs, departures, clock)

    /** Collecte les deux états (le ticker du détail est infini : toujours annulé en fin de test). */
    private fun TestScope.inVm(v: TripMapViewModel, block: () -> Unit) {
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { v.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        try {
            block()
        } finally {
            scope.coroutineContext[Job]!!.cancel()
        }
    }

    private fun idle() = main.dispatcher.scheduler.runCurrent()

    @Test
    fun `l'itineraire 1 est dessine avec ses deux etapes, la marche et les pastilles`() = runTest {
        val v = vm()
        inVm(v) {
            idle()
            val state = v.uiState.value
            assertFalse(state.overlayLoading)
            val overlay = state.overlay!!
            assertEquals(0, overlay.itineraryIndex)
            assertEquals(listOf(0, 1), overlay.segments.filter { !it.dashed }.map { it.stepIndex })
            // Descente en C, montée en C (même arrêt) : pas de marche.
            assertTrue(overlay.segments.none { it.dashed })
            assertEquals(4, overlay.markers.size)
            assertNull(state.selectedStep)
            assertTrue(state.camera.id > 0)
        }
    }

    @Test
    fun `changer d'onglet redessine la carte sur l'itineraire 2 et les autres sont masques`() = runTest {
        val v = vm()
        inVm(v) {
            idle()
            v.selectItinerary(1)
            idle()
            val overlay = v.uiState.value.overlay!!
            assertEquals(1, overlay.itineraryIndex)
            assertEquals(listOf(0), overlay.segments.map { it.stepIndex })
            assertEquals(2, overlay.markers.size)
            assertEquals(1, v.uiState.value.detail.selectedItinerary)
        }
    }

    @Test
    fun `l'onglet choisi dans le detail partage est celui de la carte`() = runTest {
        val d = detail()
        val v = vm(d)
        inVm(v) {
            idle()
            d.selectItinerary(1)
            idle()
            assertEquals(1, v.uiState.value.overlay!!.itineraryIndex)
        }
    }

    @Test
    fun `toucher une etape la met en avant, cadre la carte et lit les passages de son arret de montee`() = runTest {
        val v = vm()
        inVm(v) {
            idle()
            val camera = v.uiState.value.camera.id
            v.selectStep(1)
            idle()
            val state = v.uiState.value
            assertEquals(1, state.selectedStep)
            assertEquals(1, state.overlay!!.selectedStep)
            assertEquals(listOf("C"), fetches)
            assertTrue(state.stepPassages is SheetPassages.Loaded)
            assertTrue(state.camera.id > camera)
        }
    }

    @Test
    fun `changer d'onglet efface l'etape choisie et ses passages`() = runTest {
        val v = vm()
        inVm(v) {
            idle()
            v.selectStep(0)
            idle()
            v.selectItinerary(1)
            idle()
            assertNull(v.uiState.value.selectedStep)
            assertNull(v.uiState.value.stepPassages)
        }
    }

    @Test
    fun `une etape qui n'existe pas est ignoree`() = runTest {
        val v = vm()
        inVm(v) {
            idle()
            v.selectStep(5)
            v.selectStep(-1)
            idle()
            assertNull(v.uiState.value.selectedStep)
            assertTrue(fetches.isEmpty())
        }
    }

    @Test
    fun `echec des passages - message, la carte et les etapes restent, et un nouveau toucher peut reussir`() = runTest {
        fetchBehaviour = { throw IOException("hors ligne") }
        val v = vm()
        inVm(v) {
            idle()
            v.selectStep(0)
            idle()
            assertEquals(SheetPassages.Failed, v.uiState.value.stepPassages)
            assertNotNull(v.uiState.value.overlay)
            fetchBehaviour = { DepartureBatch(it, TripScenario.now, emptyList()) }
            v.selectStep(0)
            idle()
            assertTrue(v.uiState.value.stepPassages is SheetPassages.Loaded)
        }
    }

    @Test
    fun `un echec d'actualisation ne vide pas les passages deja affiches`() = runTest {
        val v = vm()
        inVm(v) {
            idle()
            v.selectStep(0)
            idle()
            val loaded = v.uiState.value.stepPassages
            assertTrue(loaded is SheetPassages.Loaded)
            fetchBehaviour = { throw IOException("hors ligne") }
            clock.advance(Duration.ofSeconds(20))
            v.selectStep(0)
            idle()
            assertEquals(loaded, v.uiState.value.stepPassages)
        }
    }

    @Test
    fun `retoucher la meme etape dans la limite de frequence ne relit pas les passages`() = runTest {
        val v = vm()
        inVm(v) {
            idle()
            v.selectStep(0)
            idle()
            v.selectStep(0)
            idle()
            assertEquals(1, fetches.size)
            clock.advance(Duration.ofSeconds(16))
            v.selectStep(0)
            idle()
            assertEquals(2, fetches.size)
        }
    }

    @Test
    fun `passages tardifs d'une ancienne etape ne remplacent pas ceux de l'etape choisie ensuite`() = runTest {
        val gate = CompletableDeferred<Unit>()
        fetchBehaviour = { stop ->
            if (stop == "A") gate.await()
            DepartureBatch(stop, TripScenario.now, TripScenario.departuresAtA("08:10").getValue("A"))
        }
        val v = vm()
        inVm(v) {
            idle()
            v.selectStep(0)
            idle()
            v.selectStep(1)
            idle()
            gate.complete(Unit)
            idle()
            assertEquals(1, v.uiState.value.selectedStep)
            assertEquals("C", (v.uiState.value.stepPassages as SheetPassages.Loaded).batch.stopPointRef)
        }
    }

    @Test
    fun `positions illisibles - pas de trace, message, et Reessayer relit tout`() = runTest {
        catalog.mapStopsError = IOException("base illisible")
        val v = vm()
        inVm(v) {
            idle()
            assertTrue(v.uiState.value.mapFailed)
            assertNull(v.uiState.value.overlay)
            assertFalse(v.uiState.value.overlayLoading)
            catalog.mapStopsError = null
            v.retryMap()
            idle()
            assertFalse(v.uiState.value.mapFailed)
            assertNotNull(v.uiState.value.overlay)
        }
    }

    @Test
    fun `traces illisibles - Reessayer relit aussi les traces echoues`() = runTest {
        gtfs.shapeError = IOException("base illisible")
        val v = vm()
        inVm(v) {
            idle()
            val straight = v.uiState.value.overlay!!.segments.sumOf { it.points.size }
            gtfs.shapeError = null
            v.retryMap()
            idle()
            assertTrue(v.uiState.value.overlay!!.segments.sumOf { it.points.size } > straight)
        }
    }

    @Test
    fun `tracs GTFS illisibles - droites entre les arrets, la carte reste utilisable`() = runTest {
        gtfs.shapes = emptyMap()
        val v = vm()
        inVm(v) {
            idle()
            val overlay = v.uiState.value.overlay!!
            assertEquals(2, overlay.segments.count { !it.dashed })
            assertTrue(overlay.markers.any { it.kind == MarkerKind.Alight })
        }
    }

    @Test
    fun `precedent et suivant partages avec le detail changent le depart choisi`() = runTest {
        val d = detail()
        val v = vm(d)
        inVm(v) {
            idle()
            v.onScreenStarted()
            idle()
            assertNotNull(v.uiState.value.detail.result)
            assertTrue(v.uiState.value.detail.selectedDepartures.isEmpty())
            v.showNext()
            idle()
            val next = v.uiState.value.detail.selectedDepartures.getValue(0)
            assertEquals(dev.karmakat.tbmieux.testutil.at("08:30"), next)
            v.showPrevious()
            idle()
            assertEquals(dev.karmakat.tbmieux.testutil.at("08:10"), v.uiState.value.detail.selectedDepartures.getValue(0))
        }
    }

    private val buses = FakeVehiclePositions(
        VehicleFeed(
            positions = listOf(vehicle("l1", "L1", "0", TripScenario.now), vehicle("l2", "L2", "0", TripScenario.now), vehicle("contresens", "L1", "1", TripScenario.now)),
            fetchedAt = TripScenario.now,
        ),
    )

    private fun busVm() = TripMapViewModel(detail(), catalog, gtfs, departures, clock, vehiclePositions = buses, busRefreshInterval = Duration.ofSeconds(20))

    private fun TripMapViewModel.busIds() = uiState.value.buses?.vehicles?.map { it.id }?.sorted()

    private fun cycle(by: Duration = Duration.ofSeconds(20)) {
        clock.advance(by)
        main.dispatcher.scheduler.advanceTimeBy(by.toMillis())
        idle()
    }

    /** La boucle des bus est infinie : l'ecran est toujours quitte avant la fin du test. */
    private fun TestScope.withBuses(v: TripMapViewModel, block: () -> Unit) = inVm(v) {
        try {
            v.onScreenStarted()
            idle()
            block()
        } finally {
            v.onScreenStopped()
            idle()
        }
    }

    @Test
    fun `bus de chaque etape de l'itineraire affiche, relus toutes les 20 secondes`() = runTest {
        val v = busVm()
        withBuses(v) {
            assertEquals(listOf("l1", "l2"), v.busIds())
            val calls = buses.calls
            cycle()
            assertEquals(calls + 1, buses.calls)
        }
    }

    @Test
    fun `changer d'onglet change les bus suivis`() = runTest {
        val v = busVm()
        withBuses(v) {
            v.selectItinerary(1)
            idle()
            assertEquals(listOf("l1"), v.busIds())
        }
    }

    @Test
    fun `avant l'ouverture de l'ecran et en arriere-plan - aucun appel, reprise au retour`() = runTest {
        val v = busVm()
        inVm(v) {
            idle()
            assertEquals(0, buses.calls)
            try {
                v.onScreenStarted()
                idle()
                v.onScreenStopped()
                idle()
                val calls = buses.calls
                cycle(Duration.ofSeconds(120))
                assertEquals(calls, buses.calls)
                assertNull(v.uiState.value.buses)
                buses.feed = VehicleFeed(lastFailed = true)
                v.onScreenStarted()
                idle()
                assertTrue(v.uiState.value.buses!!.unavailable)
            } finally {
                v.onScreenStopped()
                idle()
            }
        }
    }

    @Test
    fun `positions non rafraichies - elles expirent a 3 minutes`() = runTest {
        val v = busVm()
        withBuses(v) {
            buses.feed = buses.feed.copy(lastFailed = true)
            cycle(Duration.ofSeconds(200))
            assertEquals(emptyList<String>(), v.busIds())
        }
    }

    @Test
    fun `trajet supprime - aucune carte, pas de plantage`() = runTest {
        val v = vm(TripDetailViewModel(404, repo, provider, clock))
        inVm(v) {
            idle()
            assertTrue(v.uiState.value.detail.missing)
            assertNull(v.uiState.value.overlay)
        }
    }
}
