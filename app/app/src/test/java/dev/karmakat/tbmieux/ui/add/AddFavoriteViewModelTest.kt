package dev.karmakat.tbmieux.ui.add

import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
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

    private fun viewModel(
        source: DepartureSource = DepartureSource { stop, _ -> DepartureBatch(stop, null, departures()) },
    ) = AddFavoriteViewModel(
        catalog = catalog,
        directionResolver = DirectionResolver(
            departureSource = source,
            catalog = catalog,
            genericLabel = { ref -> if (ref == "0") "Aller" else if (ref == "1") "Retour" else "Sens $ref" },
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

    private suspend fun TestScope.openDirections(vm: AddFavoriteViewModel, line: LineSummary = l1) {
        vm.selectGroup(manege); advanceUntilIdle()
        vm.selectStopPoint(sp1)
        vm.selectLine(line); advanceUntilIdle()
    }

    private fun AddFavoriteViewModel.directionsStep() = uiState.value.step as AddStep.Directions

    @Test
    fun `reseau indisponible - ajout refuse tant que le sens non verifie n'est pas explicitement accepte`() = runTest(main.dispatcher) {
        departures = { throw IOException("hors ligne") }
        val vm = viewModel()
        openDirections(vm)
        val proposal = (vm.directionsStep().directions as DirectionsState.Loaded).proposal
        assertFalse(proposal.confirmed)
        assertEquals(listOf("MERIGNAC", "ARTIGUES"), proposal.options.map { it.label })

        vm.selectDirection("0")
        assertFalse(vm.directionsStep().canConfirm)
        vm.events.test {
            vm.confirm() // refusé : pas de confirmation explicite
            advanceUntilIdle()
            expectNoEvents()
            assertTrue(favorites.current.isEmpty())

            vm.setUnconfirmedAcknowledged(true)
            assertTrue(vm.directionsStep().canConfirm)
            vm.confirm()
            assertEquals(AddFavoriteEvent.Added, awaitItem())
        }
        // Le libellé stocké est celui de la ligne, sans le suffixe « (non confirmé) » réservé à l'affichage.
        assertEquals("MERIGNAC", favorites.current.single().directionLabel)
    }

    @Test
    fun `reessayer relance le resolveur et reinitialise la confirmation`() = runTest(main.dispatcher) {
        departures = { throw IOException("hors ligne") }
        val vm = viewModel()
        openDirections(vm)
        vm.selectDirection("0")
        vm.setUnconfirmedAcknowledged(true)

        departures = { listOf(departure("1", "ARTIGUES BLANCHERIE")) }
        vm.retryDirections()
        assertEquals(DirectionsState.Loading, vm.directionsStep().directions)
        assertEquals(null, vm.directionsStep().selectedDirectionRef)
        assertFalse(vm.directionsStep().unconfirmedAcknowledged)
        advanceUntilIdle()
        val proposal = (vm.directionsStep().directions as DirectionsState.Loaded).proposal
        assertTrue(proposal.confirmed)
        assertEquals(listOf(DirectionOption("1", "ARTIGUES BLANCHERIE")), proposal.options)

        // Sens confirmé : aucune case à cocher n'est nécessaire.
        vm.selectDirection("1")
        assertTrue(vm.directionsStep().canConfirm)
    }

    @Test
    fun `reessayer est ignore pendant le chargement puis relance l'appel`() = runTest(main.dispatcher) {
        val gates = mutableListOf<CompletableDeferred<DepartureBatch>>()
        val vm = viewModel(
            DepartureSource { _, _ -> CompletableDeferred<DepartureBatch>().also { gates += it }.await() },
        )
        vm.selectGroup(manege); advanceUntilIdle()
        vm.selectStopPoint(sp1)
        vm.selectLine(l1); runCurrent()
        // Un appel est en cours : « Réessayer » n'est pas proposé pendant le chargement (ignoré).
        vm.retryDirections()
        runCurrent()
        assertEquals(1, gates.size)
        gates[0].complete(DepartureBatch("S1", null, emptyList()))
        advanceUntilIdle()
        vm.retryDirections(); runCurrent()
        assertEquals(2, gates.size)
        gates[1].complete(DepartureBatch("S1", null, listOf(departure("1", "ARTIGUES"))))
        advanceUntilIdle()
        assertTrue(((vm.directionsStep().directions) as DirectionsState.Loaded).proposal.confirmed)
    }

    @Test
    fun `retour puis autre ligne - la reponse tardive de la premiere ligne est ignoree et sa coroutine annulee`() = runTest(main.dispatcher) {
        val gateA = CompletableDeferred<DepartureBatch>()
        val gateB = CompletableDeferred<DepartureBatch>()
        var cancelledA = false
        val vm = viewModel(
            DepartureSource { stop, line ->
                if (line == "L1") {
                    try {
                        gateA.await()
                    } catch (e: CancellationException) {
                        cancelledA = true
                        throw e
                    }
                } else {
                    gateB.await()
                }
            },
        )
        vm.selectGroup(manege); advanceUntilIdle()
        vm.selectStopPoint(sp1)
        vm.selectLine(l1); runCurrent() // A : appel bloqué
        assertTrue(vm.back())
        runCurrent()
        assertTrue("la coroutine de A doit être annulée par le retour", cancelledA)

        vm.selectLine(l10); runCurrent() // B : appel bloqué
        // Réponse de A débloquée après coup : sans effet sur l'étape de B.
        gateA.complete(DepartureBatch("S1", null, listOf(departure("1", "DIRECTION DE A"))))
        runCurrent()
        assertEquals(l10, vm.directionsStep().line)
        assertEquals(DirectionsState.Loading, vm.directionsStep().directions)

        gateB.complete(DepartureBatch("S1", null, listOf(Departure("L10", "0", "DIRECTION DE B", null, Instant.EPOCH, Instant.EPOCH))))
        advanceUntilIdle()
        val options = ((vm.directionsStep().directions) as DirectionsState.Loaded).proposal.options
        assertEquals(listOf(DirectionOption("0", "DIRECTION DE B")), options)
    }

    @Test
    fun `gardes anti double appui`() = runTest(main.dispatcher) {
        val vm = viewModel()
        // Double appui sur un résultat : une seule étape empilée.
        vm.selectGroup(manege)
        vm.selectGroup(manege)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.stack.size)
        // Sélection d'un groupe hors de l'étape de recherche : ignorée.
        vm.selectGroup(quinconces)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.stack.size)
        // Double appui sur un arrêt physique.
        vm.selectStopPoint(sp1)
        vm.selectStopPoint(sp2)
        assertEquals(3, vm.uiState.value.stack.size)
        assertEquals(AddStep.Lines(sp1), vm.uiState.value.step)
        // Un arrêt qui n'appartient pas à l'étape est refusé.
        vm.back()
        vm.selectStopPoint(StopPointChoice("X", "Inconnu", listOf(l1)))
        assertTrue(vm.uiState.value.step is AddStep.StopPoints)
        // Double appui sur une ligne.
        vm.selectStopPoint(sp2)
        vm.selectLine(l1)
        vm.selectLine(l1)
        assertEquals(4, vm.uiState.value.stack.size)
    }

    @Test
    fun `resultats tronques signales`() = runTest(main.dispatcher) {
        val many = (1..AddFavoriteViewModel.MAX_RESULTS + 1).map {
            StopGroup("Arrêt $it", "arret $it", listOf("A$it"), listOf(l1))
        }
        catalog.groups = many
        val vm = viewModel()
        search(vm, "arret")
        val results = vm.uiState.value.search as SearchState.Results
        assertEquals(AddFavoriteViewModel.MAX_RESULTS, results.groups.size)
        assertTrue(results.truncated)
        search(vm, "arret 1")
        assertFalse((vm.uiState.value.search as SearchState.Results).truncated)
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

    // --- Voie « par ligne » ---------------------------------------------------------------------------------------

    private val lineStops = listOf(
        dev.karmakat.tbmieux.domain.LineStop("S1", "Manège"),
        dev.karmakat.tbmieux.domain.LineStop("S2", "Manège"),
        dev.karmakat.tbmieux.domain.LineStop("S9", "Quinconces"),
    )

    private fun byLineViewModel(): AddFavoriteViewModel {
        catalog.lineSummaries = listOf(l1, l10)
        catalog.lineStops = mapOf("L1" to lineStops)
        return viewModel().also { it.setMode(AddMode.ByLine) }
    }

    @Test
    fun `par ligne - parcours complet liste des lignes - direction - arrets - validation - ajout`() = runTest(main.dispatcher) {
        val vm = byLineViewModel()
        advanceUntilIdle()
        assertEquals(AddMode.ByLine, vm.uiState.value.mode)
        assertEquals(LinesListState.Loaded(listOf(l1, l10)), vm.uiState.value.lines)

        vm.selectLineInList(l1)
        advanceUntilIdle()
        val directionsStep = vm.uiState.value.step as AddStep.LineDirections
        // Libellés lisibles, jamais « 0 »/« 1 » seuls.
        assertEquals(listOf("MERIGNAC", "ARTIGUES"), directionsStep.options.map { it.label })

        vm.selectLineDirection(directionsStep.options.last())
        advanceUntilIdle()
        val stopsStep = vm.uiState.value.step as AddStep.LineStops
        assertEquals(lineStops, stopsStep.stops)

        vm.selectLineStop(lineStops[0])
        // Étape de validation habituelle : sens observés à l'arrêt, sens choisi présélectionné.
        advanceUntilIdle()
        val step = vm.uiState.value.step as AddStep.Directions
        assertEquals("1", step.selectedDirectionRef)
        assertFalse(step.intendedMissing)
        assertTrue(step.canConfirm)

        vm.events.test {
            vm.confirm()
            assertEquals(AddFavoriteEvent.Added, awaitItem())
        }
        val saved = favorites.current.single()
        assertEquals("S1", saved.stopPointRef)
        assertEquals("L1", saved.lineRef)
        assertEquals("1", saved.directionRef)
        assertEquals("Manège", saved.stopName)
        // Libellé observé sur les passages de l'arrêt (prioritaire sur lines-discovery).
        assertEquals("ARTIGUES BLANCHERIE", saved.directionLabel)
    }

    @Test
    fun `par ligne - meme regle anti-doublon que par arret`() = runTest(main.dispatcher) {
        val vm = byLineViewModel()
        advanceUntilIdle()
        suspend fun journey(model: AddFavoriteViewModel) {
            model.selectLineInList(l1); advanceUntilIdle()
            model.selectLineDirection((model.uiState.value.step as AddStep.LineDirections).options.last()); advanceUntilIdle()
            model.selectLineStop(lineStops[0]); advanceUntilIdle()
            model.confirm()
        }
        vm.events.test {
            journey(vm)
            assertEquals(AddFavoriteEvent.Added, awaitItem())
            val second = byLineViewModel()
            advanceUntilIdle()
            second.events.test {
                journey(second)
                assertEquals(AddFavoriteEvent.AlreadyPresent, awaitItem())
            }
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(1, favorites.current.size)
    }

    @Test
    fun `par ligne - arret qui ne dessert pas le sens choisi - message, aucun sens preselectionne`() = runTest(main.dispatcher) {
        departures = { listOf(departure("0", "MERIGNAC BEAUDESERT")) } // seulement le sens 0 observé à cet arrêt
        val vm = byLineViewModel()
        advanceUntilIdle()
        vm.selectLineInList(l1); advanceUntilIdle()
        vm.selectLineDirection((vm.uiState.value.step as AddStep.LineDirections).options.last()) // sens 1
        advanceUntilIdle()
        vm.selectLineStop(lineStops[0]); advanceUntilIdle()
        val step = vm.uiState.value.step as AddStep.Directions
        assertTrue(step.intendedMissing)
        assertEquals(null, step.selectedDirectionRef)
        assertFalse(step.canConfirm)
        // L'utilisateur peut tout de même choisir l'autre sens proposé.
        vm.selectDirection("0")
        assertTrue((vm.uiState.value.step as AddStep.Directions).canConfirm)
    }

    @Test
    fun `par ligne - reseau indisponible - sens choisi preselectionne mais case a cocher exigee`() = runTest(main.dispatcher) {
        departures = { throw IOException("hors ligne") }
        val vm = byLineViewModel()
        advanceUntilIdle()
        vm.selectLineInList(l1); advanceUntilIdle()
        vm.selectLineDirection((vm.uiState.value.step as AddStep.LineDirections).options.first()); advanceUntilIdle()
        vm.selectLineStop(lineStops[2]); advanceUntilIdle()
        val step = vm.uiState.value.step as AddStep.Directions
        assertEquals("0", step.selectedDirectionRef)
        assertTrue(step.needsAcknowledgement)
        assertFalse(step.canConfirm)
        vm.setUnconfirmedAcknowledged(true)
        assertTrue((vm.uiState.value.step as AddStep.Directions).canConfirm)
    }

    @Test
    fun `par ligne - filtre des arrets sans accents, retour pas a pas, bascule de voie seulement a la premiere etape`() = runTest(main.dispatcher) {
        val vm = byLineViewModel()
        advanceUntilIdle()
        vm.selectLineInList(l1); advanceUntilIdle()
        vm.selectLineDirection((vm.uiState.value.step as AddStep.LineDirections).options.first()); advanceUntilIdle()
        vm.onLineStopFilterChange("MANEGE")
        val step = vm.uiState.value.step as AddStep.LineStops
        assertEquals(listOf("S1", "S2"), step.visibleStops.map { it.stopPointRef })
        vm.onLineStopFilterChange("zzz")
        assertTrue((vm.uiState.value.step as AddStep.LineStops).visibleStops.isEmpty())

        vm.setMode(AddMode.ByStop) // ignoré hors de la première étape
        assertEquals(AddMode.ByLine, vm.uiState.value.mode)
        assertTrue(vm.back())
        assertTrue(vm.uiState.value.step is AddStep.LineDirections)
        assertTrue(vm.back())
        assertEquals(AddStep.Search, vm.uiState.value.step)
        vm.setMode(AddMode.ByStop)
        assertEquals(AddMode.ByStop, vm.uiState.value.mode)
    }

    @Test
    fun `par ligne - erreurs de lecture signalees sans plantage, nouvel essai possible`() = runTest(main.dispatcher) {
        catalog.linesError = IOException("disque")
        val vm = viewModel()
        vm.setMode(AddMode.ByLine)
        advanceUntilIdle()
        assertEquals(LinesListState.Error, vm.uiState.value.lines)
        catalog.linesError = null
        catalog.lineSummaries = listOf(l1)
        vm.loadLines()
        advanceUntilIdle()
        assertEquals(LinesListState.Loaded(listOf(l1)), vm.uiState.value.lines)

        catalog.lineStopsError = IOException("disque")
        vm.selectLineInList(l1); advanceUntilIdle()
        val option = (vm.uiState.value.step as AddStep.LineDirections).options.first()
        vm.selectLineDirection(option); advanceUntilIdle()
        assertTrue(vm.uiState.value.lineStopsFailed)
        assertTrue(vm.uiState.value.step is AddStep.LineDirections)
        catalog.lineStopsError = null
        catalog.lineStops = mapOf("L1" to lineStops)
        vm.selectLineDirection(option); advanceUntilIdle()
        assertFalse(vm.uiState.value.lineStopsFailed)
        assertTrue(vm.uiState.value.step is AddStep.LineStops)
    }

    @Test
    fun `par ligne - gardes, une etape ignoree hors de sa place`() = runTest(main.dispatcher) {
        val vm = viewModel() // voie « par arrêt »
        catalog.lineSummaries = listOf(l1)
        vm.selectLineInList(l1); advanceUntilIdle() // pas en mode par ligne
        assertEquals(AddStep.Search, vm.uiState.value.step)
        vm.selectLineStop(lineStops[0])
        vm.selectLineDirection(DirectionOption("0", "X"))
        assertEquals(AddStep.Search, vm.uiState.value.step)
    }
}
