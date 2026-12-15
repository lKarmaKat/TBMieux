package dev.karmakat.tbmieux.ui.alerts

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertBatch
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.Freshness
import dev.karmakat.tbmieux.domain.LineInfo
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.testutil.FakeAlertCache
import dev.karmakat.tbmieux.testutil.FakeAlertSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLineDirectory
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** E4 : liste groupée par ligne, lignes des favoris d'abord, interrupteur « Toutes les lignes du réseau », hors ligne. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val clock = TestClock()
    private val repo = FakeFavoriteRepository()
    private val alertCache = FakeAlertCache()
    private val alertSource = FakeAlertSource()
    private val lines = FakeLineDirectory(
        mapOf(
            "L1" to LineInfo("1", "Lianes 1"),
            "L2" to LineInfo("2", "Lianes 2"),
            "L10" to LineInfo("10", "Corol 10"),
            "LA" to LineInfo("A", "Tram A"),
        ),
    )
    private lateinit var viewModel: AlertsViewModel

    @Before
    fun setUp() {
        viewModel = AlertsViewModel(repo, alertCache, lines, RefreshAlerts(alertSource, alertCache, clock), clock)
    }

    private suspend fun add(stop: String, line: String) =
        repo.add(NewFavorite(stop, line, "0", "Arrêt $stop", line.removePrefix("L"), "Dir"))

    private fun alert(id: String, line: String, channel: AlertChannel = AlertChannel.Perturbation, validUntil: Instant? = null) =
        Alert(id, 1, channel, line, "court $id", "long $id", validUntil)

    private fun TestScope.latest(turbine: ReceiveTurbine<AlertsUiState>): AlertsUiState {
        runCurrent()
        return turbine.expectMostRecentItem()
    }

    private fun TestScope.advance(duration: Duration) {
        clock.advance(duration)
        advanceTimeBy(duration.toMillis())
        runCurrent()
    }

    @Test
    fun `lignes des favoris seulement par defaut, groupees par ligne, perturbations d'abord`() = runTest(main.dispatcher) {
        add("S1", "L10"); add("S2", "L2")
        alertCache.put(
            listOf(
                alert("i", "L2", AlertChannel.Information),
                alert("p", "L2"),
                alert("x", "L10"),
                alert("reseau", "L1"), // ligne sans favori : masquée
            ),
        )
        viewModel.uiState.test {
            val state = latest(this)
            assertTrue(state.loaded)
            assertFalse(state.showAllLines)
            assertTrue(state.groups.isEmpty()) // mode favoris : une carte par message, pas de groupes par ligne
            assertEquals(listOf("p", "x", "i"), state.messages.map { it.alert.id }) // perturbations d'abord, tri naturel : 2 avant 10
            assertEquals(listOf(listOf("2"), listOf("10"), listOf("2")), state.messages.map { it.lineCodes })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `interrupteur - toutes les lignes du reseau, favoris d'abord puis le reste en tri naturel`() = runTest(main.dispatcher) {
        add("S1", "L10")
        alertCache.put(listOf(alert("a", "LA"), alert("b", "L10"), alert("c", "L1"), alert("d", "L2")))
        viewModel.uiState.test {
            assertEquals(listOf("10"), latest(this).messages.flatMap { it.lineCodes })

            viewModel.setShowAllLines(true)
            val all = latest(this)
            assertTrue(all.showAllLines)
            assertEquals(listOf("10", "1", "2", "A"), all.groups.map { it.code })
            assertEquals(listOf(true, false, false, false), all.groups.map { it.isFavoriteLine })

            viewModel.setShowAllLines(false)
            val back = latest(this)
            assertEquals(listOf("10"), back.messages.flatMap { it.lineCodes })
            assertTrue(back.groups.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ligne inconnue du referentiel - code deduit de l'identifiant, groupe tout de meme affiche`() = runTest(main.dispatcher) {
        add("S1", "bordeaux:Line:460:LOC")
        alertCache.put(listOf(alert("a", "bordeaux:Line:460:LOC"), alert("b", "LA")))
        viewModel.setShowAllLines(true)
        viewModel.uiState.test {
            val state = latest(this)
            val unknown = state.groups.first { it.lineRef == "bordeaux:Line:460:LOC" }
            assertEquals("460", unknown.code)
            assertFalse(unknown.known)
            assertNull(unknown.name)
            assertTrue(unknown.isFavoriteLine)
            assertEquals("bordeaux:Line:460:LOC", state.groups.first().lineRef) // favori d'abord
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `identifiant de ligne illisible - repli sur l'identifiant lui-meme`() = runTest(main.dispatcher) {
        alertCache.put(listOf(alert("a", "bizarre")))
        viewModel.setShowAllLines(true)
        viewModel.uiState.test {
            assertEquals("bizarre", latest(this).groups.single().code)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `messages echus ecartes, et plus affiches quand la fin de validite passe (horloge injectee)`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(
            listOf(
                alert("echu", "L1", validUntil = clock.now),
                alert("bientot", "L1", validUntil = clock.now.plusSeconds(20)),
                alert("sans-fin", "L1"),
            ),
        )
        viewModel.uiState.test {
            assertEquals(listOf("bientot", "sans-fin"), latest(this).messages.map { it.alert.id })
            advance(Duration.ofSeconds(31))
            assertEquals(listOf("sans-fin"), latest(this).messages.map { it.alert.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `etats vides - jamais charge, pas de favori, rien a signaler`() = runTest(main.dispatcher) {
        viewModel.uiState.test {
            val never = latest(this)
            assertTrue(never.messages.isEmpty())
            assertNull(never.age) // jamais chargé : l'écran dit « non chargées », pas « aucune perturbation »
            assertFalse(never.hasFavorites)

            alertCache.put(listOf(alert("a", "L1")))
            val noFavorite = latest(this)
            assertTrue(noFavorite.messages.isEmpty())
            assertFalse(noFavorite.hasFavorites)
            assertEquals(0L, noFavorite.age!!.minutes)

            add("S2", "L2")
            val nothingOnMyLines = latest(this)
            assertTrue(nothingOnMyLines.messages.isEmpty())
            assertTrue(nothingOnMyLines.hasFavorites)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `age de la derniere recuperation et donnees anciennes au-dela de 15 minutes`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("a", "L1")), fetchedAt = clock.now.minus(Duration.ofMinutes(5)))
        viewModel.uiState.test {
            val recent = latest(this)
            assertEquals(5L, recent.age!!.minutes)
            assertFalse(recent.stale)

            advance(Duration.ofMinutes(10)) // 15 min : limite incluse, pas encore « ancien »
            assertFalse(latest(this).stale)
            advance(Duration.ofMinutes(1))
            val old = latest(this)
            assertTrue(old.stale)
            assertEquals(Freshness.Outdated, old.age!!.freshness)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `hors ligne - echec signale, dernier cache et son age conserves, effacement par un succes`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(listOf(alert("a", "L1")), fetchedAt = clock.now.minus(Duration.ofMinutes(20)))
        alertSource.error = IOException("hors ligne")
        viewModel.uiState.test {
            viewModel.onScreenStarted()
            val offline = latest(this)
            assertEquals(RefreshFailure.Network, offline.problem)
            assertEquals(listOf("a"), offline.messages.map { it.alert.id })
            assertEquals(20L, offline.age!!.minutes)
            assertFalse(offline.refreshing)

            advance(Duration.ofSeconds(6))
            alertSource.error = null
            alertSource.batch = AlertBatch(clock.now, listOf(alert("b", "L1")))
            viewModel.refresh() // tirer pour rafraîchir : force
            val back = latest(this)
            assertNull(back.problem)
            assertEquals(listOf("b"), back.messages.map { it.alert.id })
            assertEquals(0L, back.age!!.minutes)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `jamais charge et echec - donnees indisponibles, puis jamais avec un cache`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertSource.error = IOException("hors ligne")
        viewModel.uiState.test {
            viewModel.onScreenStarted()
            val unavailable = latest(this)
            assertTrue(unavailable.unavailable)
            assertEquals(RefreshFailure.Network, unavailable.problem)

            // « Réessayer » : tirer pour rafraîchir, le réseau est revenu.
            advance(Duration.ofSeconds(6))
            alertSource.error = null
            alertSource.batch = AlertBatch(clock.now, listOf(alert("b", "L1")))
            viewModel.refresh()
            val back = latest(this)
            assertFalse(back.unavailable)
            assertEquals(listOf("b"), back.messages.map { it.alert.id })

            // Une panne ultérieure avec cache : bandeau discret, pas d'état bloquant.
            advance(Duration.ofSeconds(6))
            alertSource.error = IOException("hors ligne")
            viewModel.refresh()
            val offline = latest(this)
            assertFalse(offline.unavailable)
            assertEquals(RefreshFailure.Network, offline.problem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `un echec reste signale quand l'ouverture suivante est ignoree par le delai apres echec`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertSource.error = IOException("hors ligne")
        viewModel.uiState.test {
            viewModel.onScreenStarted()
            assertEquals(RefreshFailure.Network, latest(this).problem)
            viewModel.onScreenStarted() // moins de 30 s après l'échec : Skipped
            val still = latest(this)
            assertEquals(1, alertSource.calls)
            assertEquals(RefreshFailure.Network, still.problem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur de serveur ou de stockage signalee, jamais d'exception`() = runTest(main.dispatcher) {
        alertSource.error = IllegalStateException("réponse invalide")
        viewModel.uiState.test {
            viewModel.refresh()
            assertEquals(RefreshFailure.Server, latest(this).problem)
            advance(Duration.ofSeconds(6))
            alertSource.error = null
            alertCache.writeError = IllegalStateException("disque")
            viewModel.refresh()
            assertEquals(RefreshFailure.Storage, latest(this).problem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `tirer pour rafraichir pendant une actualisation est ignore`() = runTest(main.dispatcher) {
        val release = CompletableDeferred<Unit>()
        alertSource.beforeAnswer = { release.await() }
        viewModel.uiState.test {
            viewModel.refresh()
            runCurrent()
            assertTrue(expectMostRecentItem().refreshing)
            viewModel.refresh()
            viewModel.refresh()
            release.complete(Unit)
            val done = latest(this)
            assertFalse(done.refreshing)
            assertEquals(1, alertSource.calls)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `favori supprime pendant l'affichage - la liste se recalcule sans plantage`() = runTest(main.dispatcher) {
        add("S1", "L1"); add("S2", "L2")
        alertCache.put(listOf(alert("a", "L1"), alert("b", "L2")))
        viewModel.uiState.test {
            assertEquals(listOf("1", "2"), latest(this).messages.flatMap { it.lineCodes })
            repo.remove(repo.current[0].id)
            assertEquals(listOf("2"), latest(this).messages.flatMap { it.lineCodes })
            repo.remove(repo.current[0].id)
            val empty = latest(this)
            assertTrue(empty.messages.isEmpty())
            assertFalse(empty.hasFavorites)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `referentiel remplace pendant l'affichage - le code est relu`() = runTest(main.dispatcher) {
        add("S1", "L9")
        alertCache.put(listOf(alert("a", "L9")))
        viewModel.setShowAllLines(true)
        viewModel.uiState.test {
            assertFalse(latest(this).groups.single().known)
            lines.state.value = lines.state.value + ("L9" to LineInfo("9", "Corol 9"))
            val known = latest(this).groups.single()
            assertTrue(known.known)
            assertEquals("9", known.code)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun multi(id: String, vararg refs: String) = refs.map { alert(id, it) }

    @Test
    fun `mode favoris - une carte par message, seulement les lignes favorites concernees, favorites en tri naturel`() = runTest(main.dispatcher) {
        add("S1", "L10"); add("S2", "L2")
        alertCache.put(multi("m", "L10", "L1", "L2", "LA") + alert("seul", "L10"))
        viewModel.uiState.test {
            val state = latest(this)
            assertTrue(state.groups.isEmpty())
            assertEquals(listOf("m", "seul"), state.messages.map { it.alert.id }.sorted().sortedBy { if (it == "m") 0 else 1 })
            val m = state.messages.first { it.alert.id == "m" }
            assertEquals(listOf("2", "10"), m.lineCodes) // L1 et LA ne sont pas des favoris : absentes
            assertTrue(m.hasFavoriteLine)
            assertEquals(2, state.messages.size) // un message sur 4 lignes = une seule carte
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `mode favoris - un message sans aucune ligne favorite n'apparait pas`() = runTest(main.dispatcher) {
        add("S1", "L1")
        alertCache.put(multi("m", "L2", "L10", "LA"))
        viewModel.uiState.test {
            assertTrue(latest(this).messages.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `mode reseau - section multi-lignes a partir de 4 lignes, groupes par ligne pour les autres`() = runTest(main.dispatcher) {
        add("S1", "LA")
        alertCache.put(multi("grand", "L1", "L2", "L10", "LA") + multi("trois", "L1", "L2", "L10") + alert("seul", "L2"))
        viewModel.setShowAllLines(true)
        viewModel.uiState.test {
            val state = latest(this)
            assertEquals(listOf("grand"), state.messages.map { it.alert.id })
            assertEquals(listOf("A", "1", "2", "10"), state.messages.single().lineCodes) // favorite d'abord, puis tri naturel
            assertEquals(listOf("1", "2", "10"), state.groups.map { it.code })
            assertEquals(listOf("trois"), state.groups[0].alerts.map { it.id })
            assertEquals(listOf("seul", "trois"), state.groups[1].alerts.map { it.id }.sorted())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `message multi-lignes avec une ligne hors referentiel - code deduit, compteur d'E1 inchange`() = runTest(main.dispatcher) {
        add("S1", "bordeaux:Line:460:LOC")
        alertCache.put(multi("m", "L1", "L2", "L10", "bordeaux:Line:460:LOC"))
        viewModel.setShowAllLines(true)
        viewModel.uiState.test {
            assertEquals(listOf("460", "1", "2", "10"), latest(this).messages.single().lineCodes)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
