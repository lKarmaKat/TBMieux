package dev.karmakat.tbmieux.ui.detail

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertBatch
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeAlertSource
import dev.karmakat.tbmieux.testutil.FakeDepartureCache
import dev.karmakat.tbmieux.testutil.FakeDepartureSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** E3 : section « Perturbations et informations » de la ligne du favori. */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoriteDetailAlertsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock()
    private val repo = FakeFavoriteRepository()
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource()
    private val alertCache = FakeAlertCache()
    private val alertSource = FakeAlertSource()

    private fun viewModel(id: Long) = FavoriteDetailViewModel(
        id, repo, cache, RefreshDepartures(source, cache, repo, clock), alertCache, RefreshAlerts(alertSource, alertCache, clock), clock,
    )

    private suspend fun add(stop: String, line: String) =
        repo.add(NewFavorite(stop, line, "0", "Arrêt $stop", line.removePrefix("L"), "Dir"))

    private fun alert(id: String, line: String, channel: AlertChannel = AlertChannel.Perturbation, validUntil: Instant? = null) =
        Alert(id, 1, channel, line, "court $id", "long $id", validUntil)

    private fun TestScope.content(turbine: ReceiveTurbine<FavoriteDetailUiState>): FavoriteDetailUiState.Content {
        runCurrent()
        return turbine.expectMostRecentItem() as FavoriteDetailUiState.Content
    }

    @Test
    fun `messages actifs de la ligne du favori seulement, perturbations d'abord`() = runTest(main.dispatcher) {
        add("S1", "L1"); add("S2", "L2")
        alertCache.put(
            listOf(
                alert("z-info", "L1", AlertChannel.Information),
                alert("b", "L1"),
                alert("a", "L1"),
                alert("autre-ligne", "L2"),
                alert("echu", "L1", validUntil = clock.now),
            ),
        )
        viewModel(repo.current[0].id).uiState.test {
            val state = content(this)
            assertEquals(listOf("a", "b", "z-info"), state.alerts.map { it.id })
            assertTrue(state.alertsLoaded)
            assertEquals(clock.now, state.now)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `jamais charge - rien a afficher mais pas de fausse affirmation`() = runTest(main.dispatcher) {
        add("S1", "L1")
        viewModel(repo.current[0].id).uiState.test {
            val state = content(this)
            assertTrue(state.alerts.isEmpty())
            assertFalse(state.alertsLoaded)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `charge sans message sur la ligne`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("autre", "L2")))
        viewModel(repo.current[0].id).uiState.test {
            val state = content(this)
            assertTrue(state.alerts.isEmpty())
            assertTrue(state.alertsLoaded)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ouverture actualise les messages (plafond), tirer pour rafraichir force`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertSource.batch = AlertBatch(clock.now, listOf(alert("a", "L1")))
        val vm = viewModel(repo.current[0].id)
        vm.uiState.test {
            vm.onScreenStarted()
            val state = content(this)
            assertEquals(listOf("a"), state.alerts.map { it.id })
            assertEquals(1, alertSource.calls)

            clock.advance(Duration.ofSeconds(40))
            advanceTimeBy(40_000)
            vm.onScreenStarted()
            runCurrent()
            assertEquals(1, alertSource.calls)

            vm.refresh()
            runCurrent()
            assertEquals(2, alertSource.calls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `echec des messages - passages inchanges, aucun bandeau`() = runTest(main.dispatcher) {
        add("S1", "L1")
        source.batches["S1"] = DepartureBatch("S1", clock.now, listOf(Departure("L1", "0", "Dir", "J1", clock.now.plusSeconds(240), clock.now.plusSeconds(240))))
        alertSource.error = IOException("coupure")
        val vm = viewModel(repo.current[0].id)
        vm.uiState.test {
            vm.refresh()
            val state = content(this)
            assertNull(state.problem)
            assertEquals(1, state.departures.departures.size)
            assertTrue(state.alerts.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `favori supprime pendant l'affichage - l'ecran passe a introuvable sans plantage`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("a", "L1")))
        val vm = viewModel(repo.current[0].id)
        vm.uiState.test {
            assertEquals(1, content(this).alerts.size)
            repo.remove(repo.current[0].id)
            runCurrent()
            assertEquals(FavoriteDetailUiState.NotFound, expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `age des messages expose et messages sans fin ecartes au-dela de 24 h`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(
            listOf(alert("ouvert", "L1"), alert("date", "L1", validUntil = clock.now.plusSeconds(3_600))),
            fetchedAt = clock.now.minus(Duration.ofHours(30)),
        )
        viewModel(repo.current[0].id).uiState.test {
            val state = content(this)
            assertEquals(listOf("date"), state.alerts.map { it.id })
            assertEquals(30L * 60, state.alertAge!!.minutes)
            assertTrue(state.alertAge!!.dimmed)
            assertTrue(state.alertsLoaded)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `jamais recupere - pas d'age`() = runTest(main.dispatcher) {
        add("S1", "L1")
        viewModel(repo.current[0].id).uiState.test {
            assertNull(content(this).alertAge)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `rafale d'ouvertures et de tirer pour rafraichir - une seule requete de messages a la fois`() = runTest(main.dispatcher) {
        add("S1", "L1")
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        alertSource.beforeAnswer = { release.await() }
        val vm = viewModel(repo.current[0].id)
        vm.uiState.test {
            repeat(4) { vm.onScreenStarted(); vm.refresh() }
            runCurrent()
            release.complete(Unit)
            runCurrent()
            assertEquals(1, alertSource.calls)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
