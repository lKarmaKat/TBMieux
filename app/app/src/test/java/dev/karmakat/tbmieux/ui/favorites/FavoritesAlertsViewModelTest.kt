package dev.karmakat.tbmieux.ui.favorites

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertBatch
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** E1 : indicateur de perturbation/information par favori, compteur de l'action « Perturbations », échecs indépendants. */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesAlertsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class FakeReferentiel : ReferentielInfoSource {
        override val lineCount = MutableStateFlow(202)
        override val stopPointCount = MutableStateFlow(3_926)
        override val lastUpdated = MutableStateFlow<Instant?>(Instant.parse("2026-12-15T10:00:00Z"))
    }

    private val clock = TestClock()
    private val repo = FakeFavoriteRepository()
    private val cache = FakeDepartureCache()
    private val source = FakeDepartureSource()
    private val alertCache = FakeAlertCache()
    private val alertSource = FakeAlertSource()
    private lateinit var viewModel: FavoritesViewModel

    @Before
    fun setUp() {
        viewModel = FavoritesViewModel(
            repo, FakeReferentiel(), cache, RefreshDepartures(source, cache, repo, clock),
            alertCache, RefreshAlerts(alertSource, alertCache, clock), clock,
        )
    }

    private suspend fun add(stop: String, line: String) =
        repo.add(NewFavorite(stop, line, "0", "Arrêt $stop", line.removePrefix("L"), "Direction"))

    private fun alert(
        id: String,
        line: String,
        channel: AlertChannel = AlertChannel.Perturbation,
        validUntil: Instant? = null,
    ) = Alert(id, 1, channel, line, "court $id", "long $id", validUntil)

    private fun TestScope.advance(duration: Duration) {
        clock.advance(duration)
        advanceTimeBy(duration.toMillis())
        runCurrent()
    }

    private fun TestScope.latest(turbine: ReceiveTurbine<FavoritesUiState>): FavoritesUiState {
        runCurrent()
        return turbine.expectMostRecentItem()
    }

    private fun FavoritesUiState.favorite(stop: String) = favorites!!.first { it.stopPointRef == stop }

    @Test
    fun `indicateur par favori - perturbation, information seule, rien`() = runTest(main.dispatcher) {
        add("S1", "L1"); add("S2", "L2"); add("S3", "L3")
        alertCache.put(
            listOf(
                alert("a", "L1", AlertChannel.Information),
                alert("b", "L1", AlertChannel.Perturbation), // la perturbation l'emporte sur l'information de la même ligne
                alert("c", "L2", AlertChannel.Information),
                alert("d", "L9", AlertChannel.Perturbation), // ligne sans favori
            ),
        )
        viewModel.uiState.test {
            val state = latest(this)
            assertEquals(AlertLevel.Perturbation, state.alertLevelOf(state.favorite("S1")))
            assertEquals(AlertLevel.Information, state.alertLevelOf(state.favorite("S2")))
            assertEquals(AlertLevel.None, state.alertLevelOf(state.favorite("S3")))
            assertEquals(setOf("L1", "L2"), state.alertLevels.keys) // L9 n'est pas une ligne de favori
            assertEquals(1, state.perturbationCount) // seule « b » : d est hors favoris, a et c sont des informations
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `le compteur compte une seule fois un message present sur plusieurs lignes de favoris`() = runTest(main.dispatcher) {
        add("S1", "L1"); add("S2", "L2")
        alertCache.put(listOf(alert("m", "L1"), alert("m", "L2"), alert("n", "L2")))
        viewModel.uiState.test {
            assertEquals(2, latest(this).perturbationCount)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `un message dont la fin de validite arrive disparait au tick suivant (horloge injectee)`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("a", "L1", validUntil = clock.now.plusSeconds(20))))
        viewModel.uiState.test {
            val before = latest(this)
            assertEquals(AlertLevel.Perturbation, before.alertLevelOf(before.favorite("S1")))
            advance(Duration.ofSeconds(14)) // pas encore échu
            advance(Duration.ofSeconds(2)) // 16 s écoulées, tick à 15 s : encore actif (état inchangé, donc pas d'émission)
            assertEquals(AlertLevel.Perturbation, viewModel.uiState.value.alertLevels["L1"])
            advance(Duration.ofSeconds(15)) // 31 s : échu, tick passé
            val after = latest(this)
            assertEquals(AlertLevel.None, after.alertLevelOf(after.favorite("S1")))
            assertEquals(0, after.perturbationCount)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `fin de validite exactement a l'instant courant - plus de signalement`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("a", "L1", validUntil = clock.now)))
        viewModel.uiState.test {
            val state = latest(this)
            assertEquals(AlertLevel.None, state.alertLevelOf(state.favorite("S1")))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `suppression d'un favori retire son indicateur et le compte`() = runTest(main.dispatcher) {
        add("S1", "L1"); add("S2", "L2")
        alertCache.put(listOf(alert("a", "L1"), alert("b", "L2")))
        viewModel.uiState.test {
            assertEquals(2, latest(this).perturbationCount)
            viewModel.remove(repo.current[0].id)
            val state = latest(this)
            assertEquals(1, state.perturbationCount)
            assertEquals(setOf("L2"), state.alertLevels.keys)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ouverture de l'ecran actualise les messages, plafond de 5 min, tirer pour rafraichir force`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertSource.batch = AlertBatch(clock.now, listOf(alert("a", "L1")))
        viewModel.uiState.test {
            viewModel.onScreenStarted()
            val state = latest(this)
            assertEquals(1, alertSource.calls)
            assertEquals(AlertLevel.Perturbation, state.alertLevels["L1"])

            advance(Duration.ofSeconds(45)) // au-delà des 30 s des passages, sous les 5 min des messages
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(1, alertSource.calls)

            viewModel.refresh() // geste explicite : sans plafond
            runCurrent()
            assertEquals(2, alertSource.calls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // --- Échecs indépendants ------------------------------------------------------------------------

    @Test
    fun `echec des messages - passages actualises et affiches, aucun bandeau, cache des messages conserve`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("a", "L1")), fetchedAt = clock.now.minusSeconds(3_600))
        source.batches["S1"] = DepartureBatch("S1", clock.now, listOf(Departure("L1", "0", "Dir", "J1", clock.now.plusSeconds(240), clock.now.plusSeconds(240))))
        alertSource.error = IOException("coupure")
        viewModel.uiState.test {
            viewModel.refresh()
            val state = latest(this)
            assertEquals(1, alertSource.calls)
            assertNull("l'échec des messages ne produit pas de bandeau de passages", state.problem)
            assertEquals(1, state.departuresOf(state.favorite("S1")).departures.size)
            assertEquals(AlertLevel.Perturbation, state.alertLevels["L1"]) // dernier cache conservé
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur imprevue des messages - sans effet sur les passages, pas de plantage`() = runTest(main.dispatcher) {
        add("S1", "L1")
        source.batches["S1"] = DepartureBatch("S1", clock.now, listOf(Departure("L1", "0", "Dir", "J1", clock.now.plusSeconds(240), clock.now.plusSeconds(240))))
        alertCache.writeError = IllegalStateException("stockage")
        alertSource.batch = AlertBatch(clock.now, listOf(alert("a", "L1")))
        viewModel.uiState.test {
            viewModel.refresh()
            val state = latest(this)
            assertNull(state.problem)
            assertEquals(1, state.departuresOf(state.favorite("S1")).departures.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `echec des passages - les indicateurs de perturbation sont quand meme mis a jour`() = runTest(main.dispatcher) {
        add("S1", "L1")
        source.errors["S1"] = IOException("coupure")
        alertSource.batch = AlertBatch(clock.now, listOf(alert("a", "L1")))
        viewModel.uiState.test {
            viewModel.refresh()
            val state = latest(this)
            assertNotNull("l'échec des passages est signalé", state.problem)
            assertEquals(AlertLevel.Perturbation, state.alertLevels["L1"])
            assertEquals(1, state.perturbationCount)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sans favori - aucun indicateur, compteur a zero`() = runTest(main.dispatcher) {
        alertCache.put(listOf(alert("a", "L1")))
        viewModel.uiState.test {
            val state = latest(this)
            assertTrue(state.alertLevels.isEmpty())
            assertEquals(0, state.perturbationCount)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `age des messages expose, donnees anciennes au-dela de 15 min`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("a", "L1")), fetchedAt = clock.now.minus(Duration.ofMinutes(10)))
        viewModel.uiState.test {
            val recent = latest(this)
            assertEquals(10L, recent.alertAge!!.minutes)
            assertEquals(false, recent.alertAge!!.dimmed)
            advance(Duration.ofMinutes(6))
            val old = latest(this)
            assertEquals(16L, old.alertAge!!.minutes)
            assertTrue(old.alertAge!!.dimmed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `jamais recupere - pas d'age`() = runTest(main.dispatcher) {
        add("S1", "L1")
        viewModel.uiState.test {
            assertNull(latest(this).alertAge)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `cache de plus de 24 h - les messages sans fin de validite ne comptent plus, ceux avec fin oui`() = runTest(main.dispatcher) {
        add("S1", "L1"); add("S2", "L2")
        alertCache.put(
            listOf(alert("ouvert", "L1"), alert("date", "L2", validUntil = clock.now.plus(Duration.ofDays(30)))),
            fetchedAt = clock.now.minus(Duration.ofHours(25)),
        )
        viewModel.uiState.test {
            val state = latest(this)
            assertEquals(setOf("L2"), state.alertLevels.keys)
            assertEquals(1, state.perturbationCount)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `le seuil de 24 h est franchi avec l'horloge injectee`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("ouvert", "L1")), fetchedAt = clock.now.minus(Duration.ofHours(23)).minus(Duration.ofMinutes(50)))
        viewModel.uiState.test {
            assertEquals(AlertLevel.Perturbation, latest(this).alertLevels["L1"])
            advance(Duration.ofMinutes(15)) // 24 h 05 : le tick de 15 s passe le seuil
            assertTrue(latest(this).alertLevels.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }
}
