package dev.karmakat.tbmieux.ui.add

import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DirectionOption
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.LineDirection
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.StopGroup
import dev.karmakat.tbmieux.domain.StopPointChoice
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AddFavoriteViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val l1 = LineSummary("L1", "1")
    private val l10 = LineSummary("L10", "10")
    private val manege = StopGroup("Manège", "manege", listOf("A1", "A2"), listOf(l1, l10))
    private val sp1 = StopPointChoice("S1", "Manège", listOf(l1, l10))
    private val sp2 = StopPointChoice("S2", "Manège", listOf(l1))
    private val quinconces = StopGroup("Quinconces", "quinconces", listOf("Q1"), listOf(l1))

    private val catalog = FakeStopCatalog(
        groups = listOf(manege, quinconces),
        stopPoints = mapOf(
            listOf("A1", "A2") to listOf(sp1, sp2),
            listOf("Q1") to listOf(StopPointChoice("QS1", "Quinconces", listOf(l1))),
        ),
        directions = mapOf("L1" to listOf(LineDirection("L1", "0", "MERIGNAC"), LineDirection("L1", "1", "ARTIGUES"))),
    )
    private val favorites = FakeFavoriteRepository()
    private var departures: suspend () -> List<Departure> = {
        listOf(departure("1", "ARTIGUES BLANCHERIE"), departure("0", "MERIGNAC BEAUDESERT"))
    }
    private var downloadRequests = 0

    private fun departure(direction: String, name: String?) =
        Departure("L1", direction, name, null, Instant.EPOCH, Instant.EPOCH)

    private fun viewModel() = AddFavoriteViewModel(
        catalog = catalog,
        directionResolver = DirectionResolver(
            departureSource = { stop, line -> DepartureBatch(stop, null, departures()) },
            catalog = catalog,
            genericLabel = { "Sens $it" },
        ),
        favorites = favorites,
        requestReferentielDownload = { downloadRequests++ },
    )

    private fun TestScope.search(vm: AddFavoriteViewModel, text: String) {
        vm.onQueryChange(text)
        advanceTimeBy(AddFavoriteViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        advanceUntilIdle()
    }

    @Test
    fun `recherche avec debounce - une seule requete pour une saisie rapide`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onQueryChange("m")
        advanceTimeBy(100)
        vm.onQueryChange("ma")
        advanceTimeBy(100)
        vm.onQueryChange("MANÈ")
        advanceTimeBy(AddFavoriteViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        advanceUntilIdle()
        assertEquals(listOf("MANÈ"), catalog.queries)
        assertEquals(SearchState.Results(listOf(manege)), vm.uiState.value.search)
    }

    @Test
    fun `aucun resultat, saisie vide et erreur de recherche`() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "zzz")
        assertEquals(SearchState.NoResults("zzz"), vm.uiState.value.search)
        search(vm, "   ")
        assertEquals(SearchState.Idle, vm.uiState.value.search)
        catalog.searchError = IOException("base indisponible")
        search(vm, "manege")
        assertEquals(SearchState.Error, vm.uiState.value.search)
    }

    @Test
    fun `parcours complet recherche - arret - ligne - direction - ajout`() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "manege")
        vm.selectGroup(manege)
        advanceUntilIdle()
        assertEquals(AddStep.StopPoints("Manège", listOf(sp1, sp2)), vm.uiState.value.step)

        vm.selectStopPoint(sp1)
        assertEquals(AddStep.Lines(sp1), vm.uiState.value.step)

        vm.selectLine(l1)
        assertEquals(DirectionsState.Loading, (vm.uiState.value.step as AddStep.Directions).directions)
        advanceUntilIdle()
        val step = vm.uiState.value.step as AddStep.Directions
        val proposal = (step.directions as DirectionsState.Loaded).proposal
        assertTrue(proposal.confirmed)
        assertEquals(
            listOf(DirectionOption("0", "MERIGNAC BEAUDESERT"), DirectionOption("1", "ARTIGUES BLANCHERIE")),
            proposal.options,
        )

        vm.events.test {
            vm.confirm() // sans direction choisie : sans effet
            advanceUntilIdle()
            expectNoEvents()
            vm.selectDirection("1")
            vm.confirm()
            assertEquals(AddFavoriteEvent.Added, awaitItem())
        }
        val saved = favorites.current.single()
        assertEquals("S1", saved.stopPointRef)
        assertEquals("L1", saved.lineRef)
        assertEquals("1", saved.directionRef)
        assertEquals("Manège", saved.stopName)
        assertEquals("1", saved.lineCode)
        assertEquals("ARTIGUES BLANCHERIE", saved.directionLabel)
    }

    @Test
    fun `un seul arret physique - l'etape de choix est sautee et le retour revient a la recherche`() = runTest(main.dispatcher) {
        val vm = viewModel()
        search(vm, "quinconces")
        vm.selectGroup(quinconces)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.step is AddStep.Lines)
        assertTrue(vm.back())
        assertEquals(AddStep.Search, vm.uiState.value.step)
        assertFalse(vm.back())
        // La requête est conservée au retour.
        assertEquals("quinconces", vm.uiState.value.query)
    }

    @Test
    fun `doublon - message et un seul favori`() = runTest(main.dispatcher) {
        val vm = viewModel()
        suspend fun addOnce() {
            vm.selectGroup(manege); advanceUntilIdle()
            vm.selectStopPoint(sp1)
            vm.selectLine(l1); advanceUntilIdle()
            vm.selectDirection("1")
            vm.confirm()
        }
        vm.events.test {
            addOnce()
            assertEquals(AddFavoriteEvent.Added, awaitItem())
            // Même parcours depuis un nouvel écran.
            val vm2 = viewModel()
            vm2.selectGroup(manege); advanceUntilIdle()
            vm2.selectStopPoint(sp1)
            vm2.selectLine(l1); advanceUntilIdle()
            vm2.selectDirection("1")
            vm2.events.test {
                vm2.confirm()
                assertEquals(AddFavoriteEvent.AlreadyPresent, awaitItem())
            }
            assertEquals(1, favorites.current.size)
            // Après un doublon, on reste sur l'étape de direction (bouton de nouveau actif).
            assertFalse((vm2.uiState.value.step as AddStep.Directions).submitting)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `erreur d'ecriture - evenement d'echec sans plantage`() = runTest(main.dispatcher) {
        favorites.addError = IllegalStateException("disque plein")
        val vm = viewModel()
        vm.selectGroup(manege); advanceUntilIdle()
        vm.selectStopPoint(sp2)
        vm.selectLine(l1); advanceUntilIdle()
        vm.selectDirection("0")
        vm.events.test {
            vm.confirm()
            assertEquals(AddFavoriteEvent.Failed, awaitItem())
        }
    }

    @Test
    fun `reseau indisponible - directions connues signalees comme non confirmees`() = runTest(main.dispatcher) {
        departures = { throw IOException("hors ligne") }
        val vm = viewModel()
        vm.selectGroup(manege); advanceUntilIdle()
        vm.selectStopPoint(sp1)
        vm.selectLine(l1); advanceUntilIdle()
        val proposal = ((vm.uiState.value.step as AddStep.Directions).directions as DirectionsState.Loaded).proposal
        assertFalse(proposal.confirmed)
        assertEquals(listOf("MERIGNAC", "ARTIGUES"), proposal.options.map { it.label })
        // Le favori peut quand même être créé, avec le libellé de repli.
        vm.selectDirection("0")
        vm.events.test {
            vm.confirm()
            assertEquals(AddFavoriteEvent.Added, awaitItem())
        }
        assertEquals("MERIGNAC", favorites.current.single().directionLabel)
    }

    @Test
    fun `retour pendant le chargement des directions annule l'appel`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.selectGroup(manege); advanceUntilIdle()
        vm.selectStopPoint(sp1)
        vm.selectLine(l1)
        assertTrue(vm.back())
        advanceUntilIdle()
        assertTrue(vm.uiState.value.step is AddStep.Lines)
        // Un second choix de ligne repart proprement.
        vm.selectLine(l10); advanceUntilIdle()
        assertEquals(l10, (vm.uiState.value.step as AddStep.Directions).line)
    }

    @Test
    fun `referentiel vide et relance du telechargement`() = runTest(main.dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.referentielEmpty)
        catalog.emptyFlow.value = true
        advanceUntilIdle()
        assertEquals(true, vm.uiState.value.referentielEmpty)
        vm.retryReferentielDownload()
        assertEquals(1, downloadRequests)
        catalog.emptyFlow.value = false
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.referentielEmpty)
    }
}
