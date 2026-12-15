package dev.karmakat.tbmieux.ui.detail

import app.cash.turbine.ReceiveTurbine
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.domain.TimeLabel
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeAlertSource
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.widget.PinResult
import dev.karmakat.tbmieux.widget.WidgetPinner
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import app.cash.turbine.test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteDetailViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock()
    private val repo = FakeFavoriteRepository()
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource()
    private val alertCache = FakeAlertCache()
    private val alertSource = FakeAlertSource()
    private lateinit var refresh: RefreshDepartures
    private lateinit var refreshAlerts: RefreshAlerts

    @Before
    fun setUp() {
        refresh = RefreshDepartures(source, cache, repo, clock)
        refreshAlerts = RefreshAlerts(alertSource, alertCache, clock)
    }

    private fun viewModel(id: Long) = FavoriteDetailViewModel(id, repo, cache, refresh, alertCache, refreshAlerts, clock)

    private suspend fun add(stop: String, line: String = "L1", direction: String = "0") =
        repo.add(NewFavorite(stop, line, direction, "Arrêt $stop", line.removePrefix("L"), "Dir $direction"))

    private fun dep(secondsFromNow: Long, direction: String = "0", line: String = "L1") = Departure(
        line, direction, "Dir", "J$secondsFromNow$direction$line",
        expectedAt = clock.now.plusSeconds(secondsFromNow), aimedAt = clock.now.plusSeconds(secondsFromNow - 120),
    )

    private fun TestScope.content(turbine: ReceiveTurbine<FavoriteDetailUiState>): FavoriteDetailUiState.Content {
        runCurrent()
        return turbine.expectMostRecentItem() as FavoriteDetailUiState.Content
    }

    @Test
    fun `jusqu'a huit passages avec ecart et heure`() = runTest(main.dispatcher) {
        add("S1")
        val deps = (1..10L).map { dep(it * 120) } + dep(30, direction = "1")
        cache.put(StopDepartures("S1", clock.now, clock.now, deps))
        viewModel(repo.current[0].id).uiState.test {
            val state = content(this)
            assertEquals(8, state.departures.departures.size)
            val first = state.departures.departures.first()
            assertEquals(TimeLabel.Minutes(2), first.label)
            assertEquals(2, first.deviationMinutes) // prévu 2 min après le théorique
            assertEquals("13:02", first.clockTime.let { "%02d:%02d".format(it.hour, it.minute) })
            assertFalse(state.departures.directionSuspect) // la direction du favori apparaît
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `favori obsolete - expose tel quel et aucune requete reseau a l'ouverture ni au tirer pour rafraichir`() = runTest(main.dispatcher) {
        add("S1")
        val id = repo.current[0].id
        repo.setObsolete(id)
        val viewModel = viewModel(id)
        viewModel.uiState.test {
            val state = content(this)
            assertTrue(state.favorite.obsolete)
            assertFalse(state.departures.hasData)
            viewModel.onScreenStarted()
            viewModel.refresh()
            runCurrent()
            assertTrue(source.calls.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
        // « Proposition de suppression » : la suppression retire le favori (jamais silencieuse ailleurs).
        viewModel.delete()
        runCurrent()
        assertTrue(repo.current.isEmpty())
    }

    @Test
    fun `rien en cache et reseau en echec - probleme expose avec donnees absentes (donnees indisponibles)`() = runTest(main.dispatcher) {
        add("S1")
        source.errors["S1"] = IOException("hors ligne")
        val viewModel = viewModel(repo.current[0].id)
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val state = content(this)
            assertEquals(RefreshFailure.Network, state.problem!!.failure)
            assertFalse(state.departures.hasData)
            // « Réessayer » : le réseau revient, l'état disparaît.
            source.errors.clear()
            source.batches["S1"] = DepartureBatch("S1", clock.now, listOf(dep(120)))
            clock.advance(Duration.ofSeconds(20))
            viewModel.refresh()
            runCurrent()
            val ok = content(this)
            assertNull(ok.problem)
            assertTrue(ok.departures.hasData)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sens a verifier confirme apres deux actualisations, comme sur la liste`() = runTest(main.dispatcher) {
        add("S1")
        cache.put(StopDepartures("S1", clock.now, clock.now, listOf(dep(60, direction = "1"))))
        val tracker = dev.karmakat.tbmieux.domain.SuspectDirectionTracker()
        val viewModel = FavoriteDetailViewModel(repo.current[0].id, repo, cache, refresh, alertCache, refreshAlerts, clock, suspectTracker = tracker)
        viewModel.uiState.test {
            assertFalse(content(this).departures.directionSuspect) // première observation
            clock.advance(Duration.ofSeconds(20))
            cache.put(StopDepartures("S1", clock.now, clock.now, listOf(dep(90, direction = "1"))))
            assertTrue(content(this).departures.directionSuspect) // deuxième actualisation, même anomalie
            clock.advance(Duration.ofSeconds(20))
            cache.put(StopDepartures("S1", clock.now, clock.now, listOf(dep(90, direction = "0"))))
            assertFalse(content(this).departures.directionSuspect)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `nouvelle ligne sur un arret deja actualise ne montre pas aucun passage prevu`() = runTest(main.dispatcher) {
        add("S1", "L1")
        add("S1", "L2")
        source.batches["S1"] = DepartureBatch("S1", clock.now, listOf(dep(300)))
        refresh(force = true) // couverture : L1 et L2
        add("S1", "L3") // ajouté ensuite
        val viewModel = viewModel(repo.current[2].id)
        viewModel.uiState.test {
            runCurrent()
            assertFalse(content(this).departures.hasData)
            source.batches["S1"] = DepartureBatch("S1", clock.now, listOf(dep(300), dep(600, line = "L3")))
            viewModel.onScreenStarted() // données du cache toutes fraîches, mais L3 jamais récupérée
            runCurrent()
            assertEquals(2, source.calls.size)
            assertTrue(content(this).departures.hasData)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `favori inconnu`() = runTest(main.dispatcher) {
        viewModel(42).uiState.test {
            assertEquals(FavoriteDetailUiState.Loading, awaitItem())
            runCurrent()
            assertEquals(FavoriteDetailUiState.NotFound, expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `suppression referme l'ecran via l'etat introuvable`() = runTest(main.dispatcher) {
        add("S1"); add("S2")
        val id = repo.current[0].id
        val viewModel = viewModel(id)
        viewModel.uiState.test {
            content(this)
            viewModel.delete()
            runCurrent()
            assertEquals(FavoriteDetailUiState.NotFound, expectMostRecentItem())
            assertEquals(listOf("S2"), repo.current.map { it.stopPointRef })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ouverture actualise seulement l'arret du favori quand la donnee est ancienne ou absente`() = runTest(main.dispatcher) {
        add("S1"); add("S2")
        source.batches["S1"] = DepartureBatch("S1", clock.now, listOf(dep(300)))
        val viewModel = viewModel(repo.current[0].id)
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(listOf("S1"), source.calls.map { it.stopPointRef })
            assertEquals(TimeLabel.Minutes(5), content(this).departures.departures.first().label)

            // Donnée toute fraîche (< 30 s) : pas de nouvelle requête à la réouverture.
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size)

            clock.advance(Duration.ofSeconds(31))
            advanceTimeBy(31_000)
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(2, source.calls.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur reseau a l'actualisation conserve les passages`() = runTest(main.dispatcher) {
        add("S1")
        cache.put(StopDepartures("S1", clock.now, clock.now, listOf(dep(300))))
        source.errors["S1"] = IOException("hors ligne")
        val viewModel = viewModel(repo.current[0].id)
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val state = content(this)
            assertEquals(RefreshProblem(RefreshFailure.Network, partial = false), state.problem)
            assertEquals(1, state.departures.departures.size)
            assertFalse(state.refreshing)
            source.errors.clear()
            viewModel.refresh()
            runCurrent()
            assertNull(content(this).problem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class RecordingPinner(var result: PinResult = PinResult.Requested, var error: Exception? = null) : WidgetPinner {
        val requested = mutableListOf<Long>()
        var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

        override suspend fun requestPin(favoriteId: Long): PinResult {
            requested += favoriteId
            gate?.await()
            error?.let { throw it }
            return result
        }
    }

    private fun viewModel(id: Long, pinner: WidgetPinner) =
        FavoriteDetailViewModel(id, repo, cache, refresh, alertCache, refreshAlerts, clock, widgetPinner = pinner)

    @Test
    fun `Ajouter un widget - demande l'epinglage pour CE favori, sans message quand le systeme prend le relais`() = runTest(main.dispatcher) {
        add("S1")
        add("S2")
        val pinner = RecordingPinner()
        val viewModel = viewModel(repo.current[1].id, pinner)
        viewModel.uiState.test {
            runCurrent()
            viewModel.addWidget()
            runCurrent()
            assertEquals(listOf(repo.current[1].id), pinner.requested)
            assertNull(content(this).widgetPinProblem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Ajouter un widget - lanceur incompatible ou echec - message, puis efface a la demande suivante`() = runTest(main.dispatcher) {
        add("S1")
        val pinner = RecordingPinner(PinResult.Unsupported)
        val viewModel = viewModel(repo.current[0].id, pinner)
        viewModel.uiState.test {
            runCurrent()
            viewModel.addWidget()
            runCurrent()
            assertEquals(PinResult.Unsupported, content(this).widgetPinProblem)
            pinner.result = PinResult.Requested
            viewModel.addWidget()
            runCurrent()
            assertNull(content(this).widgetPinProblem)
            pinner.error = IllegalStateException("système")
            viewModel.addWidget()
            runCurrent()
            assertEquals(PinResult.Failed, content(this).widgetPinProblem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Ajouter un widget - un second appui pendant la demande est ignore`() = runTest(main.dispatcher) {
        add("S1")
        val pinner = RecordingPinner().apply { gate = kotlinx.coroutines.CompletableDeferred() }
        val viewModel = viewModel(repo.current[0].id, pinner)
        viewModel.uiState.test {
            runCurrent()
            viewModel.addWidget()
            runCurrent()
            viewModel.addWidget()
            runCurrent()
            assertEquals(1, pinner.requested.size)
            pinner.gate!!.complete(Unit)
            runCurrent()
            viewModel.addWidget()
            runCurrent()
            assertEquals(2, pinner.requested.size)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
