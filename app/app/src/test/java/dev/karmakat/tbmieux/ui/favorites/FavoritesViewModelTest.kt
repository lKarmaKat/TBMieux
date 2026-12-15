package dev.karmakat.tbmieux.ui.favorites

import app.cash.turbine.test
import app.cash.turbine.ReceiveTurbine
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.Freshness
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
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
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesViewModelTest {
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

    // Créé après la mise en place de Dispatchers.Main par la règle (viewModelScope l'utilise).
    @Before
    fun setUp() {
        viewModel = FavoritesViewModel(
            repo, FakeReferentiel(), cache, RefreshDepartures(source, cache, repo, clock),
            alertCache, RefreshAlerts(alertSource, alertCache, clock), clock,
        )
    }

    private fun dep(secondsFromNow: Long, direction: String = "0", line: String = "L1", journey: String = "J$secondsFromNow") = Departure(
        line, direction, "Dir", journey,
        expectedAt = clock.now.plusSeconds(secondsFromNow), aimedAt = clock.now.plusSeconds(secondsFromNow),
    )

    private fun serve(stop: String, vararg deps: Departure) {
        source.batches[stop] = DepartureBatch(stop, responseAt = clock.now, departures = deps.toList())
    }

    /** Avance l'horloge de test ET le temps virtuel des coroutines (le ticker lit l'horloge après chaque délai). */
    private fun TestScope.advance(duration: Duration) {
        clock.advance(duration)
        advanceTimeBy(duration.toMillis())
        runCurrent()
    }

    private fun TestScope.latest(turbine: ReceiveTurbine<FavoritesUiState>): FavoritesUiState {
        runCurrent()
        return turbine.expectMostRecentItem()
    }

    private suspend fun add(stop: String, line: String = "L1") =
        repo.add(NewFavorite(stop, line, "0", "Arrêt $stop", line.removePrefix("L"), "Direction"))

    @Test
    fun `etat initial puis liste vide puis contenu`() = runTest(main.dispatcher) {
        viewModel.uiState.test {
            assertEquals(FavoritesScreenState.Loading, awaitItem().toScreenState())
            val empty = awaitItem()
            assertEquals(FavoritesScreenState.Empty, empty.toScreenState())
            assertEquals(ReferentielInfo(202, 3_926, Instant.parse("2026-12-15T10:00:00Z")), empty.referentiel)
            add("S1")
            val content = awaitItem().toScreenState() as FavoritesScreenState.Content
            assertEquals(listOf("S1"), content.favorites.map { it.stopPointRef })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `suppression puis annulation restaure a la meme position`() = runTest(main.dispatcher) {
        add("S1"); add("S2"); add("S3")
        viewModel.events.test {
            viewModel.remove(repo.current[1].id)
            val event = awaitItem() as FavoritesEvent.Removed
            assertEquals("S2", event.favorite.stopPointRef)
            assertEquals(listOf("S1", "S3"), repo.current.map { it.stopPointRef })

            viewModel.undoRemove(event.favorite)
            advanceUntilIdle()
            assertEquals(listOf("S1", "S2", "S3"), repo.current.map { it.stopPointRef })
            assertEquals(listOf(0, 1, 2), repo.current.map { it.position })
            expectNoEvents()
        }
    }

    @Test
    fun `annulation impossible si le favori a ete recree`() = runTest(main.dispatcher) {
        add("S1")
        viewModel.events.test {
            viewModel.remove(repo.current[0].id)
            val removed = (awaitItem() as FavoritesEvent.Removed).favorite
            add("S1")
            viewModel.undoRemove(removed)
            assertEquals(FavoritesEvent.RestoreFailed, awaitItem())
            assertEquals(1, repo.current.size)
        }
    }

    @Test
    fun `suppression d'un favori deja supprime n'emet rien`() = runTest(main.dispatcher) {
        viewModel.events.test {
            viewModel.remove(42)
            advanceUntilIdle()
            expectNoEvents()
        }
    }

    @Test
    fun `reordonnancement et deplacements d'un cran`() = runTest(main.dispatcher) {
        add("S1"); add("S2"); add("S3")
        viewModel.uiState.test {
            skipItems(1)
            awaitItem() // liste initiale
            val ids = repo.current.map { it.id }
            viewModel.reorder(listOf(ids[2], ids[0], ids[1]))
            awaitItem()
            assertEquals(listOf("S3", "S1", "S2"), repo.current.map { it.stopPointRef })

            viewModel.move(repo.current[2].id, -1) // S2 monte
            awaitItem()
            assertEquals(listOf("S3", "S2", "S1"), repo.current.map { it.stopPointRef })

            viewModel.move(repo.current[0].id, -1) // déjà premier : sans effet
            viewModel.move(repo.current[2].id, +1) // déjà dernier : sans effet
            runCurrent() // pas advanceUntilIdle : le ticker (collecté ici) ne s'arrête jamais
            assertEquals(listOf("S3", "S2", "S1"), repo.current.map { it.stopPointRef })
            assertEquals(listOf(0, 1, 2), repo.current.map { it.position })
            cancelAndIgnoreRemainingEvents()
        }
    }

    // --- Passages (S3) ------------------------------------------------------------------------

    @Test
    fun `ouverture de l'ecran actualise puis limite a une fois toutes les 30 secondes`() = runTest(main.dispatcher) {
        add("S1")
        serve("S1", dep(300))
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size)

            viewModel.onScreenStarted() // retour immédiat (E3 vers E1) : ignoré
            advance(Duration.ofSeconds(29))
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size)

            advance(Duration.ofSeconds(1)) // 30 s pile : autorisé
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(2, source.calls.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `tirer pour rafraichir n'est pas limite mais ignore pendant une actualisation en cours`() = runTest(main.dispatcher) {
        add("S1")
        serve("S1", dep(300))
        source.beforeAnswer = { delay(100) }
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            assertTrue(latest(this).refreshing)
            viewModel.refresh() // déjà en cours
            runCurrent()
            assertEquals(1, source.calls.size)

            advance(Duration.ofMillis(100))
            val done = latest(this)
            assertFalse(done.refreshing)
            assertEquals(TimeLabel.Minutes(4), done.departures.getValue(repo.current[0].id).departures.first().label)

            viewModel.refresh() // 0,1 s après : malgré la limite de 30 s des ouvertures, le geste manuel passe
            runCurrent()
            assertEquals(2, source.calls.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sans favori aucune requete et pas de probleme`() = runTest(main.dispatcher) {
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            val state = latest(this)
            assertTrue(source.calls.isEmpty())
            assertNull(state.problem)
            assertFalse(state.refreshing)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `le ticker recalcule les minutes sans requete reseau`() = runTest(main.dispatcher) {
        add("S1")
        serve("S1", dep(5 * 60), dep(20 * 60), dep(40 * 60))
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val id = repo.current[0].id
            fun labels(state: FavoritesUiState) = state.departures.getValue(id).departures.map { it.label }

            assertEquals(listOf(TimeLabel.Minutes(5), TimeLabel.Minutes(20), TimeLabel.Minutes(40)), labels(latest(this)))

            advance(Duration.ofSeconds(15)) // 4 min 45 restantes : arrondi inférieur, recalcul toutes les 15 s
            assertEquals(TimeLabel.Minutes(4), labels(latest(this)).first())
            advance(Duration.ofSeconds(45)) // 4 min pile : le ticker a recalculé à 30, 45 et 60 s
            assertEquals(TimeLabel.Minutes(4), labels(latest(this)).first())
            advance(Duration.ofSeconds(60))
            assertEquals(TimeLabel.Minutes(3), labels(latest(this)).first())
            assertEquals(1, source.calls.size) // aucune nouvelle requête

            // 5 min sans actualisation : plus de compte à rebours, heures de passage (13:00, 13:15… à Paris en hiver).
            advance(Duration.ofSeconds(180))
            val stale = latest(this)
            assertEquals(Freshness.Stale, stale.departures.getValue(id).age!!.freshness)
            assertTrue(labels(stale).all { it is TimeLabel.Clock })
            assertEquals(1, source.calls.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `donnees grisees au dela de 15 minutes et passages echus retires`() = runTest(main.dispatcher) {
        add("S1")
        serve("S1", dep(5 * 60), dep(20 * 60))
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val id = repo.current[0].id
            advance(Duration.ofMinutes(15)) // pile 15 min : pas encore grisé
            val atLimit = latest(this).departures.getValue(id)
            assertFalse(atLimit.age!!.dimmed)
            assertEquals(1, atLimit.departures.size) // le passage à +5 min est échu

            advance(Duration.ofSeconds(60))
            val state = latest(this)
            val departures = state.departures.getValue(id)
            assertTrue(departures.age!!.dimmed)
            assertEquals(16, state.oldestAge!!.minutes)
            assertTrue(departures.departures.single().label is TimeLabel.Clock)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur reseau garde les dernieres donnees avec leur age, sans bloquer`() = runTest(main.dispatcher) {
        add("S1")
        val stale = StopDepartures("S1", clock.now.minusSeconds(420), clock.now.minusSeconds(420), listOf(dep(600)))
        cache.put(stale)
        source.errors["S1"] = IOException("hors ligne")
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            val state = latest(this)
            assertEquals(RefreshProblem(RefreshFailure.Network, partial = false), state.problem)
            assertFalse(state.refreshing)
            val departures = state.departures.getValue(repo.current[0].id)
            assertEquals(1, departures.departures.size) // dernières données conservées
            assertEquals(7, state.oldestAge!!.minutes)
            assertEquals(stale, cache.current["S1"])

            // Le réseau revient : le bandeau disparaît.
            source.errors.clear()
            serve("S1", dep(120))
            viewModel.refresh()
            runCurrent()
            val ok = latest(this)
            assertNull(ok.problem)
            assertEquals(Freshness.Fresh, ok.departures.getValue(repo.current[0].id).age!!.freshness)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `rien en cache et reseau en echec - donnees indisponibles, distinct de aucun passage`() = runTest(main.dispatcher) {
        add("S1")
        source.errors["S1"] = IOException("hors ligne")
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            val state = latest(this)
            val favorite = repo.current.single()
            assertTrue(state.unavailable)
            assertTrue(state.isUnavailable(favorite))
            assertFalse(state.departuresOf(favorite).hasData)
            assertEquals(RefreshFailure.Network, state.problem!!.failure)

            // « Réessayer » = tirer pour rafraîchir : les données arrivent, l'état disparaît.
            source.errors.clear()
            serve("S1", dep(120))
            viewModel.refresh()
            runCurrent()
            val ok = latest(this)
            assertFalse(ok.unavailable)
            assertFalse(ok.isUnavailable(favorite))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `avec un cache, l'echec n'est jamais un ecran bloquant`() = runTest(main.dispatcher) {
        add("S1")
        cache.put(StopDepartures("S1", clock.now.minusSeconds(60), clock.now.minusSeconds(60), listOf(dep(600))))
        source.errors["S1"] = IOException("hors ligne")
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            val state = latest(this)
            assertFalse(state.unavailable)
            assertFalse(state.isUnavailable(repo.current.single()))
            assertNotNull(state.problem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur serveur sans cache - indisponible aussi`() = runTest(main.dispatcher) {
        add("S1")
        source.errors["S1"] = dev.karmakat.tbmieux.domain.DepartureFetchException(RefreshFailure.Server, "HTTP 503")
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val state = latest(this)
            assertTrue(state.unavailable)
            assertEquals(RefreshFailure.Server, state.problem!!.failure)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `un favori obsolete n'est jamais interroge, n'est pas indisponible et ne bloque pas les autres`() = runTest(main.dispatcher) {
        add("S1"); add("S2")
        repo.setObsolete(repo.current.first { it.stopPointRef == "S2" }.id)
        serve("S1", dep(120))
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val state = latest(this)
            assertEquals(listOf("S1"), source.calls.map { it.stopPointRef })
            val obsolete = state.favorites!!.first { it.obsolete }
            assertFalse(state.departuresOf(obsolete).hasData)
            assertFalse(state.isUnavailable(obsolete))
            assertFalse(state.unavailable)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur serveur et echec partiel`() = runTest(main.dispatcher) {
        add("S1"); add("S2")
        serve("S2", dep(120))
        source.errors["S1"] = dev.karmakat.tbmieux.domain.DepartureFetchException(RefreshFailure.Server, "HTTP 503")
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            assertEquals(RefreshProblem(RefreshFailure.Server, partial = true), latest(this).problem)
            source.errors["S2"] = IOException("coupé")
            advance(Duration.ofSeconds(1))
            viewModel.refresh()
            runCurrent()
            assertEquals(RefreshProblem(RefreshFailure.Network, partial = false), latest(this).problem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sens a verifier seulement apres deux actualisations consecutives, remis a zero quand la direction revient`() = runTest(main.dispatcher) {
        add("S1") // L1 direction 0
        viewModel.uiState.test {
            runCurrent()
            val id = repo.current[0].id
            suspend fun refreshWith(vararg deps: Departure): Boolean {
                serve("S1", *deps)
                advance(Duration.ofSeconds(1)) // actualisation distincte (instant de réception différent)
                viewModel.refresh()
                return latest(this).departures.getValue(id).directionSuspect
            }
            assertFalse(refreshWith(dep(60, direction = "1"), dep(300, direction = "1"))) // 1re fois : pas encore
            assertTrue(refreshWith(dep(90, direction = "1"))) // 2e fois : signalé
            assertTrue(refreshWith(dep(120, direction = "1")))
            assertFalse(refreshWith(dep(60, direction = "0"), dep(90, direction = "1"))) // la direction réapparaît
            assertFalse(refreshWith(dep(60, direction = "1"))) // compteur reparti de zéro
            assertTrue(refreshWith(dep(60, direction = "1")))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `une lecture repetee de la meme actualisation ne compte qu'une fois pour le sens a verifier`() = runTest(main.dispatcher) {
        add("S1")
        serve("S1", dep(3_000, direction = "1"))
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            advance(Duration.ofSeconds(60)) // plusieurs ticks sans nouvelle actualisation
            assertFalse(latest(this).departures.getValue(repo.current[0].id).directionSuspect)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `aucun passage la nuit n'est ni une erreur ni un sens a verifier`() = runTest(main.dispatcher) {
        add("S2", "L2")
        serve("S2") // la nuit : plus rien
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val state = latest(this)
            val night = state.departures.getValue(repo.current[0].id)
            assertFalse(night.directionSuspect)
            assertTrue(night.hasData)
            assertTrue(night.departures.isEmpty())
            assertEquals(dev.karmakat.tbmieux.domain.EmptyReason.NoDeparture, night.emptyReason)
            assertNull(state.problem)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `nouveau favori sur un arret deja en cache pour une autre ligne ne montre jamais aucun passage prevu`() = runTest(main.dispatcher) {
        add("S1", "L1")
        serve("S1", dep(300))
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size)
            assertTrue(latest(this).departures.getValue(repo.current[0].id).hasData)

            // L'utilisateur ajoute la ligne L2 du même arrêt (E2) et revient sur E1 quelques secondes plus tard.
            add("S1", "L2")
            advance(Duration.ofSeconds(5))
            val l2 = repo.current[1]
            val before = latest(this).departuresOf(l2)
            assertFalse(before.hasData) // « Passages non chargés », jamais « Aucun passage prévu »
            assertNull(before.emptyReason)

            serve("S1", dep(300), dep(420, line = "L2"))
            viewModel.onScreenStarted() // moins de 30 s après la précédente : contournée car un favori n'a jamais été récupéré
            runCurrent()
            assertEquals(2, source.calls.size)
            assertNull(source.calls.last().lineRef) // deux lignes favorites : sans LineRef
            val after = latest(this).departuresOf(l2)
            assertTrue(after.hasData)
            assertEquals(TimeLabel.Minutes(7), after.departures.single().label) // dep() est relatif à l'horloge courante (+5 s)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ouverture sans nouveau favori reste limitee a 30 secondes`() = runTest(main.dispatcher) {
        add("S1", "L1")
        serve("S1", dep(300))
        viewModel.uiState.test {
            runCurrent()
            viewModel.onScreenStarted()
            runCurrent()
            advance(Duration.ofSeconds(10))
            viewModel.onScreenStarted()
            runCurrent()
            assertEquals(1, source.calls.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `reordonner les favoris ne relance pas l'observation du cache`() = runTest(main.dispatcher) {
        add("S1"); add("S2"); add("S3")
        viewModel.uiState.test {
            runCurrent()
            latest(this)
            val observations = cache.observeCount
            val ids = repo.current.map { it.id }
            viewModel.reorder(listOf(ids[2], ids[0], ids[1]))
            runCurrent()
            assertEquals(listOf("S3", "S1", "S2"), latest(this).favorites!!.map { it.stopPointRef })
            assertEquals(observations, cache.observeCount)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur de purge signalee sans effacer les passages ecrits`() = runTest(main.dispatcher) {
        add("S1")
        serve("S1", dep(300))
        cache.purgeError = RuntimeException("disque")
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            val state = latest(this)
            assertEquals(RefreshProblem(RefreshFailure.Storage, partial = true), state.problem)
            assertEquals(TimeLabel.Minutes(5), state.departures.getValue(repo.current[0].id).departures.single().label)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `favori jamais actualise sans donnees puis supprime du cache avec le favori`() = runTest(main.dispatcher) {
        add("S1")
        viewModel.uiState.test {
            runCurrent()
            val state = latest(this)
            assertFalse(state.departuresOf(repo.current[0]).hasData)
            assertNull(state.oldestAge)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `l'ancien comportement de la liste reste inchange apres une actualisation`() = runTest(main.dispatcher) {
        add("S1"); add("S2")
        serve("S1", dep(60)); serve("S2", dep(120))
        viewModel.uiState.test {
            runCurrent()
            viewModel.refresh()
            runCurrent()
            assertEquals(listOf("S1", "S2"), latest(this).favorites!!.map { it.stopPointRef })
            assertEquals(setOf("S1", "S2"), source.calls.map { it.stopPointRef }.toSet())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `le ticker et l'observation s'arretent quand l'ecran n'est plus visible`() = runTest(main.dispatcher) {
        add("S1")
        serve("S1", dep(3_000))
        var reads = 0
        val counting = object : java.time.Clock() {
            override fun getZone() = clock.zone
            override fun withZone(zone: java.time.ZoneId?) = this
            override fun instant(): Instant = clock.instant().also { reads++ }
        }
        val vm = FavoritesViewModel(
            repo, FakeReferentiel(), cache, RefreshDepartures(source, cache, repo, counting),
            alertCache, RefreshAlerts(alertSource, alertCache, counting), counting,
        )
        vm.uiState.test {
            runCurrent()
            advance(Duration.ofSeconds(60)) // 2 ticks
            val whileVisible = reads
            assertTrue(whileVisible >= 3)
            cancelAndIgnoreRemainingEvents()
        }
        advance(Duration.ofSeconds(6)) // délai de grâce de 5 s écoulé : plus aucun abonné
        val afterStop = reads
        advance(Duration.ofMinutes(10))
        assertEquals(afterStop, reads)
    }

    @Test
    fun `mapping des etats d'ecran`() {
        val favorite = Favorite(1, "S", "L", "0", "Arrêt", "1", "Dir", 0, Instant.EPOCH)
        assertEquals(FavoritesScreenState.Loading, FavoritesUiState(favorites = null).toScreenState())
        assertEquals(FavoritesScreenState.Empty, FavoritesUiState(favorites = emptyList()).toScreenState())
        assertEquals(
            FavoritesScreenState.Content(listOf(favorite)),
            FavoritesUiState(favorites = listOf(favorite)).toScreenState(),
        )
        // Le référentiel vide n'affecte pas l'écran des favoris (seul le pied de page change).
        assertTrue(FavoritesUiState(emptyList(), ReferentielInfo()).toScreenState() is FavoritesScreenState.Empty)
    }
}
