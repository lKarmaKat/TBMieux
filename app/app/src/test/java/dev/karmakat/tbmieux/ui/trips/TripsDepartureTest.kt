package dev.karmakat.tbmieux.ui.trips

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.ChainOutcome
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.ItineraryResult
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.StepLeg
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private val STEP = Step("L1", "34", "A", "Avenue du Chut", "1", "Talence", "B", "Logey", 0)

private fun trip(id: Long = 1, name: String = "maison") = Trip(id, name, 0, listOf(Itinerary(listOf(STEP))), ActivationRange.morning())

private fun complete(trip: Trip, at: Instant, alight: Instant = at.plusSeconds(600), realtime: Boolean = true) =
    ChainOutcome.Complete(listOf(StepLeg(0, STEP, "j1:LOC", at, realtime, alight, realtime, 0, null)))

private fun result(trip: Trip, vararg chains: ChainOutcome, failure: RefreshFailure? = null) =
    TripResult(trip, listOf(ItineraryResult(trip.itineraries[0], chains.toList(), failure)), if (chains.isNotEmpty()) 0 else null, Instant.EPOCH)

/** Les horaires des itinéraires s'affichent dans « Mes trajets » (calcul à l'ouverture, texte, câblage de l'affichage). */
@OptIn(ExperimentalCoroutinesApi::class)
class TripsViewModelResultsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock(Instant.parse("2026-12-16T09:00:00Z"))

    private class CountingProvider(var answer: (List<Trip>) -> List<TripResult>) : TripsResultsProvider {
        var calls = 0
        override suspend fun compute(trips: List<Trip>): List<TripResult> {
            calls++
            return answer(trips)
        }
    }

    private fun vm(repo: FakeTripRepository, provider: TripsResultsProvider?) =
        TripsViewModel(repo, provider, clock, tickInterval = Duration.ofSeconds(15), startInterval = Duration.ofSeconds(30))

    @Test
    fun `a l'ouverture les resultats de tous les trajets sont calcules et exposes`() = runTest {
        val t = trip()
        val provider = CountingProvider { trips -> trips.map { result(it, complete(it, clock.now.plusSeconds(600))) } }
        val vm = vm(FakeTripRepository(listOf(t)), provider)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        vm.onScreenStarted()
        main.dispatcher.scheduler.runCurrent()
        assertEquals(1, provider.calls)
        val state = vm.uiState.value
        assertTrue(state.results.containsKey(t.id))
        assertNotNull(state.results.getValue(t.id).itineraries[0].firstComplete)
        assertTrue(!state.loadingResults)
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `pas de nouveau calcul avant 30 s, puis un calcul apres`() = runTest {
        val provider = CountingProvider { trips -> trips.map { result(it, complete(it, clock.now.plusSeconds(600))) } }
        val vm = vm(FakeTripRepository(listOf(trip())), provider)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        vm.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        clock.advance(Duration.ofSeconds(10))
        vm.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        assertEquals(1, provider.calls)
        clock.advance(Duration.ofSeconds(25))
        vm.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        assertEquals(2, provider.calls)
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `un echec du calcul ne vide jamais les resultats deja affiches`() = runTest {
        var fail = false
        val provider = CountingProvider { trips ->
            trips.map { if (fail) result(it, failure = RefreshFailure.Network) else result(it, complete(it, clock.now.plusSeconds(600))) }
        }
        val vm = vm(FakeTripRepository(listOf(trip())), provider)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        vm.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        fail = true
        clock.advance(Duration.ofSeconds(40))
        vm.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        assertEquals(2, provider.calls)
        assertNotNull("le départ précédent est conservé", vm.uiState.value.results.getValue(1).itineraries[0].firstComplete)
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `une exception du fournisseur est isolee et signalee`() = runTest {
        val provider = CountingProvider { throw IllegalStateException("panne") }
        val vm = vm(FakeTripRepository(listOf(trip())), provider)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        vm.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        assertEquals(RefreshFailure.Server, vm.uiState.value.resultsFailure)
        assertTrue(vm.uiState.value.results.isEmpty())
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `sans fournisseur ou sans trajet, rien n'est calcule`() = runTest {
        val scope = CoroutineScope(main.dispatcher)
        val noProvider = vm(FakeTripRepository(listOf(trip())), null)
        scope.launch { noProvider.uiState.collect {} }
        noProvider.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        assertTrue(noProvider.uiState.value.results.isEmpty())
        val provider = CountingProvider { emptyList() }
        val empty = vm(FakeTripRepository(emptyList()), provider)
        scope.launch { empty.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        empty.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        assertEquals(0, provider.calls)
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `le resultat d'un trajet modifie depuis le calcul n'est plus affiche`() = runTest {
        val old = trip()
        val repo = FakeTripRepository(listOf(old))
        val provider = CountingProvider { trips -> trips.map { result(it, complete(it, clock.now.plusSeconds(600))) } }
        val vm = vm(repo, provider)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        main.dispatcher.scheduler.runCurrent()
        vm.onScreenStarted(); main.dispatcher.scheduler.runCurrent()
        assertTrue(vm.uiState.value.results.isNotEmpty())
        repo.save(old.copy(name = "renommé"))
        main.dispatcher.scheduler.runCurrent()
        assertTrue("trajet changé : ancien résultat retiré", vm.uiState.value.results.isEmpty())
        scope.coroutineContext[Job]?.cancel()
    }
}

@RunWith(RobolectricTestRunner::class)
class TripsDepartureLineTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources
    private val now = Instant.parse("2026-12-16T09:00:00Z")

    @Test
    fun `un depart affiche heure, minutes restantes et arrivee`() {
        val t = trip()
        val line = departureLine(resources, result(t, complete(t, Instant.parse("2026-12-16T09:25:00Z"), Instant.parse("2026-12-16T09:40:00Z"))).itineraries[0], now)!!
        assertTrue(line.isDeparture)
        assertEquals("Départ 10:25 (dans 25 min) · Arrivée 10:40", line.text)
    }

    @Test
    fun `un horaire theorique est signale`() {
        val t = trip()
        val line = departureLine(resources, result(t, complete(t, Instant.parse("2026-12-16T09:25:00Z"), realtime = false)).itineraries[0], now)!!
        assertTrue(line.text.endsWith("horaire théorique"))
    }

    @Test
    fun `sans depart ou sans donnees, la raison est affichee et rien avant le calcul`() {
        val t = trip()
        assertEquals("Aucun départ", departureLine(resources, result(t).itineraries[0], now)!!.text)
        assertEquals("Données indisponibles", departureLine(resources, result(t, failure = RefreshFailure.Network).itineraries[0], now)!!.text)
        assertNull(departureLine(resources, null, now))
    }
}

/** Câblage : le résultat du modèle d'état arrive jusqu'à l'écran « Mes trajets » (ligne de départ de la carte). */
@RunWith(RobolectricTestRunner::class)
class TripsScreenDepartureUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `la carte d'un trajet affiche le prochain depart de chaque itineraire`() {
        val t = trip()
        val state = TripsUiState(
            loading = false, trips = listOf(t),
            results = mapOf(t.id to result(t, complete(t, Instant.parse("2026-12-16T09:25:00Z")))),
            now = Instant.parse("2026-12-16T09:00:00Z"),
        )
        compose.setContent { TBMieuxTheme { TripsScreen(state, {}, {}, {}, {}, { _, _ -> }) } }
        compose.onNodeWithTag(tripDepartureTag(t.id, 0), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(tripDepartureTag(t.id, 0), useUnmergedTree = true).assertTextEquals("Départ 10:25 (dans 25 min) · Arrivée 10:35")
    }
}

/** Câblage complet : ouverture de l'écran → calcul par le fournisseur → ligne de départ affichée sur la carte. */
@RunWith(RobolectricTestRunner::class)
class TripsRouteDepartureWiringTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a l'ouverture de l'ecran le calcul est lance et le depart apparait`() {
        val t = trip()
        val clock = TestClock(Instant.parse("2026-12-16T09:00:00Z"))
        val vm = TripsViewModel(
            FakeTripRepository(listOf(t)),
            TripsResultsProvider { trips -> trips.map { result(it, complete(it, Instant.parse("2026-12-16T09:25:00Z"))) } },
            clock,
        )
        compose.setContent { TBMieuxTheme { TripsRoute(vm, {}, {}, {}, {}) } }
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tripDepartureTag(t.id, 0)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(tripDepartureTag(t.id, 0), useUnmergedTree = true).assertIsDisplayed()
    }
}
