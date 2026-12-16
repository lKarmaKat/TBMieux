package dev.karmakat.tbmieux.ui.trips

import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.LineDirection
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripError
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TripEditViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val l1 = LineSummary("L1", "1")
    private val l2 = LineSummary("L2", "2")
    private val manege = LineStop("S1", "Manège")
    private val quinconces = LineStop("S2", "Quinconces")
    private val gambetta = LineStop("S3", "Gambetta")

    private val catalog = FakeStopCatalog(
        directions = mapOf("L1" to listOf(LineDirection("L1", "0", "MERIGNAC"), LineDirection("L1", "1", "ARTIGUES"))),
    ).apply {
        lineSummaries = listOf(l1, l2)
        lineStops = mapOf("L1" to listOf(gambetta, manege, quinconces), "L2" to listOf(gambetta, manege))
    }
    private val resolver = DirectionResolver(
        departureSource = DepartureSource { stop, _ -> DepartureBatch(stop, null, emptyList()) },
        catalog = catalog,
        genericLabel = { ref -> if (ref == "0") "Aller" else "Retour" },
    )
    private val repo = FakeTripRepository()

    private fun vm(id: Long? = null) = TripEditViewModel(id, repo, catalog, resolver)

    private fun TestScopeAlias.fill(vm: TripEditViewModel, itinerary: Int, line: LineSummary, board: LineStop, alight: LineStop, margin: Int? = null) {
        vm.openStepForm(itinerary)
        testScheduler.advanceUntilIdle()
        vm.selectLine(line)
        testScheduler.advanceUntilIdle()
        vm.selectDirection(vm.state.value.form!!.directions.first())
        vm.selectBoard(board)
        vm.selectAlight(alight)
        if (margin != null) vm.selectMargin(margin)
        vm.confirmStep()
    }

    private fun existing(): Trip {
        fun step(b: String, a: String, margin: Int) = Step("L1", "1", b, "B$b", "0", "MERIGNAC", a, "B$a", margin)
        return Trip(
            id = 5, name = "Aller travail", position = 0,
            itineraries = listOf(Itinerary(listOf(step("1", "2", 0), step("2", "3", 5)))),
            range = ActivationRange(setOf(DayOfWeek.MONDAY), LocalTime.of(7, 0), LocalTime.of(9, 0)),
        )
    }

    @Test
    fun `un nouveau trajet commence avec un itineraire vide et sans jour`() = runTest {
        val state = vm().state.value
        assertEquals(listOf(emptyList<Step>()), state.itineraries)
        assertTrue(state.days.isEmpty())
        assertTrue(state.errors.contains(TripError.NameBlank))
    }

    @Test
    fun `ajouter une etape preselectionne la descente precedente et applique la marge par defaut`() = runTest {
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        assertEquals(1, vm.state.value.itineraries[0].size)
        assertEquals(2, vm.state.value.itineraries[0][0].walkMarginMinutes)
        vm.openStepForm(0)
        assertEquals(quinconces, vm.state.value.form?.board)
    }

    @Test
    fun `la montee preselectionnee est rapprochee des arrets de la nouvelle ligne par reference ou par nom, sinon videe`() = runTest {
        // L2 desservie par Gambetta et Manège (mêmes références) ; L3 par des arrêts homonymes d'autres références.
        catalog.lineSummaries = listOf(l1, l2, LineSummary("L3", "3"))
        catalog.lineStops = catalog.lineStops + mapOf("L3" to listOf(LineStop("X9", "QUINCONCES"), LineStop("X8", "Autre")))
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        // Même nom sur L3 (références différentes) : rapprochée par nom.
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.selectLine(LineSummary("L3", "3"))
        testScheduler.advanceUntilIdle()
        assertEquals(LineStop("X9", "QUINCONCES"), vm.state.value.form!!.board)
        // Absente de L2 : vidée une fois les arrêts chargés.
        vm.selectLine(l2)
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.form!!.board)
    }

    @Test
    fun `une etape dont la montee herite d'une autre ligne est refusee tant qu'on n'a pas choisi une montee de la ligne`() = runTest {
        catalog.directions = catalog.directions + mapOf("L2" to listOf(LineDirection("L2", "0", "PESSAC")))
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.selectLine(l2)
        // Arrêts pas encore chargés : rien ne se valide.
        vm.confirmStep()
        assertEquals(StepFormError.Incomplete, vm.state.value.form?.error)
        testScheduler.advanceUntilIdle()
        vm.selectDirection(vm.state.value.form!!.directions.first())
        vm.selectAlight(gambetta)
        vm.confirmStep()
        // Montée vidée (Quinconces n'est pas sur L2) : formulaire incomplet, aucune étape ajoutée.
        assertEquals(StepFormError.Incomplete, vm.state.value.form?.error)
        assertEquals(1, vm.state.value.itineraries[0].size)
        vm.selectBoard(manege)
        vm.confirmStep()
        assertEquals(2, vm.state.value.itineraries[0].size)
        assertEquals("L2", vm.state.value.itineraries[0][1].lineRef)
    }

    @Test
    fun `une etape incomplete ou a montee egale descente est refusee`() = runTest {
        val vm = vm()
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.confirmStep()
        assertEquals(StepFormError.Incomplete, vm.state.value.form?.error)
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        vm.selectDirection(vm.state.value.form!!.directions.first())
        vm.selectBoard(manege)
        vm.selectAlight(manege)
        vm.confirmStep()
        assertEquals(StepFormError.SameStop, vm.state.value.form?.error)
        assertTrue(vm.state.value.itineraries[0].isEmpty())
    }

    @Test
    fun `les lignes en echec proposent de reessayer`() = runTest {
        catalog.linesError = IOException("x")
        val vm = vm()
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.form!!.linesFailed)
        catalog.linesError = null
        vm.retryLines()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(l1, l2), vm.state.value.form!!.lines)
    }

    @Test
    fun `les arrets en echec proposent de reessayer`() = runTest {
        val vm = vm()
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        catalog.lineStopsError = IOException("x")
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.form!!.stopsFailed)
        catalog.lineStopsError = null
        vm.retryStops()
        testScheduler.advanceUntilIdle()
        assertEquals(3, vm.state.value.form!!.stops!!.size)
    }

    @Test
    fun `les itineraires sont limites a trois et le dernier ne peut pas etre supprime`() = runTest {
        val vm = vm()
        repeat(5) { vm.addItinerary() }
        assertEquals(3, vm.state.value.itineraries.size)
        vm.removeItinerary(0)
        vm.removeItinerary(0)
        vm.removeItinerary(0)
        assertEquals(1, vm.state.value.itineraries.size)
    }

    @Test
    fun `supprimer un itineraire decale ou ferme le formulaire ouvert`() = runTest {
        val vm = vm()
        vm.addItinerary()
        vm.addItinerary()
        vm.openStepForm(2)
        vm.removeItinerary(0)
        assertEquals(1, vm.state.value.form?.itineraryIndex)
        vm.removeItinerary(1)
        assertNull(vm.state.value.form)
    }

    @Test
    fun `supprimer une etape la retire`() = runTest {
        repo.save(existing().copy(id = 0))
        val vm2 = vm(1)
        testScheduler.advanceUntilIdle()
        assertEquals(2, vm2.state.value.itineraries[0].size)
        vm2.removeStep(0, 0)
        assertEquals(1, vm2.state.value.itineraries[0].size)
        vm2.removeStep(0, 9)
        assertEquals(1, vm2.state.value.itineraries[0].size)
    }

    @Test
    fun `les raccourcis fixent les heures et gardent les jours choisis`() = runTest {
        val vm = vm()
        vm.toggleDay(DayOfWeek.SATURDAY)
        vm.applyShortcut(RangeShortcut.Morning)
        assertEquals(setOf(DayOfWeek.SATURDAY), vm.state.value.days)
        assertEquals(LocalTime.of(6, 30), vm.state.value.start)
        assertEquals(LocalTime.of(12, 0), vm.state.value.end)
        vm.applyShortcut(RangeShortcut.Evening)
        assertEquals(LocalTime.of(16, 30), vm.state.value.start)
        assertEquals(LocalTime.of(20, 0), vm.state.value.end)
        vm.applyShortcut(RangeShortcut.AllDay)
        assertEquals(LocalTime.MIN, vm.state.value.start)
    }

    @Test
    fun `un raccourci sans jour choisi prend les jours par defaut`() = runTest {
        val vm = vm()
        vm.applyShortcut(RangeShortcut.Morning)
        assertEquals(5, vm.state.value.days.size)
        assertFalse(DayOfWeek.SUNDAY in vm.state.value.days)
    }

    @Test
    fun `enregistrer un trajet invalide affiche les erreurs sans ecrire`() = runTest {
        val vm = vm()
        vm.save()
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.showErrors)
        assertTrue(repo.saved.isEmpty())
    }

    @Test
    fun `enregistrer un trajet valide l'ecrit et emet Saved`() = runTest {
        val vm = vm()
        vm.onNameChange("Aller travail")
        fill(vm, 0, l1, manege, quinconces)
        vm.applyShortcut(RangeShortcut.Morning)
        vm.save()
        testScheduler.advanceUntilIdle()
        assertEquals(1, repo.saved.size)
        assertEquals("Aller travail", repo.saved[0].name)
        assertEquals(TripEditEvent.Saved, vm.events.first())
        assertEquals("Manège", repo.get(1)?.itineraries?.single()?.steps?.single()?.boardStopName)
    }

    @Test
    fun `une erreur d'ecriture est signalee sans fermer l'ecran`() = runTest {
        repo.failSave = true
        val vm = vm()
        vm.onNameChange("A")
        fill(vm, 0, l1, manege, quinconces)
        vm.applyShortcut(RangeShortcut.Morning)
        vm.save()
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.saveFailed)
        assertFalse(vm.state.value.saving)
    }

    @Test
    fun `modifier un trajet existant le recharge puis conserve son identifiant et sa position`() = runTest {
        repo.save(existing().copy(id = 0))
        val vm = vm(1)
        testScheduler.advanceUntilIdle()
        assertEquals("Aller travail", vm.state.value.name)
        assertEquals(setOf(DayOfWeek.MONDAY), vm.state.value.days)
        vm.onNameChange("Retour")
        vm.save()
        testScheduler.advanceUntilIdle()
        assertEquals(1, repo.saved.last().id)
        assertEquals("Retour", repo.get(1)?.name)
    }

    @Test
    fun `un trajet absent est signale`() = runTest {
        val vm = vm(99)
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.missing)
    }

    @Test
    fun `supprimer un trajet existant emet Deleted et le retire`() = runTest {
        repo.save(existing().copy(id = 0))
        val vm = vm(1)
        testScheduler.advanceUntilIdle()
        vm.delete()
        testScheduler.advanceUntilIdle()
        assertEquals(TripEditEvent.Deleted, vm.events.first())
        assertNull(repo.get(1))
    }

    @Test
    fun `un double appel a delete n'emet qu'un seul Deleted`() = runTest {
        repo.save(existing().copy(id = 0))
        val vm = vm(1)
        testScheduler.advanceUntilIdle()
        vm.delete()
        vm.delete()
        testScheduler.advanceUntilIdle()
        assertEquals(1, repo.deleteCalls)
        assertTrue(vm.state.value.saving)
        vm.events.test {
            assertEquals(TripEditEvent.Deleted, awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `delete pendant un enregistrement et save pendant une suppression sont ignores`() = runTest {
        repo.save(existing().copy(id = 0))
        val vm = vm(1)
        testScheduler.advanceUntilIdle()
        vm.save()
        vm.delete()
        testScheduler.advanceUntilIdle()
        assertEquals(0, repo.deleteCalls)
        assertEquals(TripEditEvent.Saved, vm.events.first())

        val other = TripEditViewModel(1, repo, catalog, resolver)
        testScheduler.advanceUntilIdle()
        val savesBefore = repo.saved.size
        other.delete()
        other.save()
        testScheduler.advanceUntilIdle()
        assertEquals(savesBefore, repo.saved.size)
    }

    @Test
    fun `un echec de suppression est signale et permet de reessayer`() = runTest {
        repo.save(existing().copy(id = 0))
        repo.failDelete = true
        val vm = vm(1)
        testScheduler.advanceUntilIdle()
        vm.delete()
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.saveFailed)
        assertFalse(vm.state.value.saving)
        repo.failDelete = false
        vm.delete()
        testScheduler.advanceUntilIdle()
        assertEquals(TripEditEvent.Deleted, vm.events.first())
    }

    @Test
    fun `un double appel a save n'ecrit qu'une fois`() = runTest {
        val vm = vm()
        vm.onNameChange("A")
        fill(vm, 0, l1, manege, quinconces)
        vm.applyShortcut(RangeShortcut.Morning)
        vm.save()
        vm.save()
        testScheduler.advanceUntilIdle()
        assertEquals(1, repo.saved.size)
    }

    @Test
    fun `une lecture en echec n'est pas un trajet inexistant et se reessaie`() = runTest {
        repo.save(existing().copy(id = 0))
        repo.failGet = true
        val vm = vm(1)
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.loadFailed)
        assertFalse(vm.state.value.missing)
        assertFalse(vm.state.value.loading)
        // Pas d'enregistrement ni de suppression tant que le trajet n'est pas lu.
        vm.save()
        vm.delete()
        testScheduler.advanceUntilIdle()
        assertTrue(repo.saved.size == 1 && repo.deleteCalls == 0)
        repo.failGet = false
        vm.retryLoad()
        assertTrue(vm.state.value.loading)
        testScheduler.advanceUntilIdle()
        assertFalse(vm.state.value.loadFailed)
        assertEquals("Aller travail", vm.state.value.name)
    }

    // --- Entrée préremplie depuis la carte (C3) ---------------------------------------------------------------------

    private fun prefilled(line: String = "L1", direction: String = "1", board: String = "S2") =
        TripEditViewModel(null, repo, catalog, resolver, prefill = dev.karmakat.tbmieux.domain.TripPrefill(board, line, direction))

    @Test
    fun `entree preremplie - formulaire ouvert, ligne, sens et montee deja remplis, il ne reste que la descente`() = runTest {
        val vm = prefilled()
        testScheduler.advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state.isNew)
        assertEquals(1, state.itineraries.size)
        val form = checkNotNull(state.form)
        assertEquals(0, form.itineraryIndex)
        assertEquals(l1, form.line)
        assertEquals("1", form.direction?.directionRef)
        assertEquals(quinconces, form.board)
        assertNull(form.alight)
        // L'utilisateur choisit la descente puis valide : l'étape est celle de la carte.
        vm.selectAlight(manege)
        vm.confirmStep()
        val step = vm.state.value.itineraries.single().single()
        assertEquals("L1", step.lineRef)
        assertEquals("1", step.directionRef)
        assertEquals("S2", step.boardStopRef)
        assertEquals("Quinconces", step.boardStopName)
        assertEquals("S1", step.alightStopRef)
        assertNull(vm.state.value.form)
    }

    @Test
    fun `entree preremplie - le sens 0 est choisi comme le sens 1 (jamais le premier par defaut)`() = runTest {
        val vm = prefilled(direction = "0", board = "S3")
        testScheduler.advanceUntilIdle()
        assertEquals("0", vm.state.value.form?.direction?.directionRef)
        assertEquals(gambetta, vm.state.value.form?.board)
    }

    @Test
    fun `entree preremplie - ligne disparue ou arret hors ligne - formulaire ouvert sans valeur incoherente`() = runTest {
        val unknownLine = prefilled(line = "L9")
        testScheduler.advanceUntilIdle()
        assertNull(unknownLine.state.value.form?.line)
        assertNull(unknownLine.state.value.form?.board)
        val strayStop = prefilled(board = "S404")
        testScheduler.advanceUntilIdle()
        assertEquals(l1, strayStop.state.value.form?.line)
        assertNull(strayStop.state.value.form?.board)
    }

    @Test
    fun `entree preremplie - choisir une autre ligne abandonne le prefill, un retour a la premiere ligne ne le rejoue pas`() = runTest {
        val vm = prefilled()
        testScheduler.advanceUntilIdle()
        vm.selectLine(l2)
        testScheduler.advanceUntilIdle()
        assertEquals(l2, vm.state.value.form?.line)
        assertNull(vm.state.value.form?.direction)
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        assertNull("le prefill n'est appliqué qu'une fois", vm.state.value.form?.direction)
    }

    @Test
    fun `entree preremplie - lignes illisibles puis Reessayer - le prefill s'applique a la reprise`() = runTest {
        catalog.linesError = IOException("réseau")
        val vm = prefilled()
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.form?.linesFailed == true)
        catalog.linesError = null
        vm.retryLines()
        testScheduler.advanceUntilIdle()
        assertEquals(l1, vm.state.value.form?.line)
        assertEquals("1", vm.state.value.form?.direction?.directionRef)
        assertEquals(quinconces, vm.state.value.form?.board)
    }

    private fun known(ref: String, name: String) = dev.karmakat.tbmieux.domain.MapStop(ref, null, name, 44.84, -0.64, listOf(l1))

    @Test
    fun `entree preremplie - arrets de la ligne illisibles - la montee porte le nom du catalogue, jamais un nom vide`() = runTest {
        catalog.mapStopList = listOf(known("S2", "Quinconces"))
        catalog.lineStopsError = IOException("base")
        val vm = prefilled()
        testScheduler.advanceUntilIdle()
        val form = checkNotNull(vm.state.value.form)
        assertTrue(form.stopsFailed)
        assertEquals(LineStop("S2", "Quinconces"), form.board)
        // Réessayer : les arrêts reviennent, la montée est celle de la ligne (même arrêt).
        catalog.lineStopsError = null
        vm.retryStops()
        testScheduler.advanceUntilIdle()
        assertEquals(quinconces, vm.state.value.form?.board)
        assertFalse(vm.state.value.form?.stopsFailed == true)
    }

    @Test
    fun `entree preremplie - arrets illisibles et nom inconnu - pas de montee plutot qu'une montee sans nom`() = runTest {
        catalog.lineStopsError = IOException("base")
        val vm = prefilled()
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.form?.board)
        catalog.lineStopsError = null
        vm.retryStops()
        testScheduler.advanceUntilIdle()
        assertEquals("la montée de la fiche est retrouvée parmi les arrêts de la ligne", quinconces, vm.state.value.form?.board)
    }

    @Test
    fun `entree preremplie - annuler puis rouvrir donne un formulaire vide, sans montee sans nom`() = runTest {
        catalog.lineStopsError = IOException("base")
        val vm = prefilled()
        testScheduler.advanceUntilIdle()
        vm.cancelStepForm()
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        val form = checkNotNull(vm.state.value.form)
        assertNull(form.board)
        assertNull(form.line)
        assertTrue(form.board?.name.isNullOrBlank())
        // Même quand les arrêts se chargent : le préremplissage abandonné n'est pas rejoué.
        catalog.lineStopsError = null
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.form?.board)
        assertNull(vm.state.value.form?.direction)
    }

    @Test
    fun `entree preremplie - Reessayer les arrets conserve le sens choisi entre-temps`() = runTest {
        catalog.lineStopsError = IOException("base")
        val vm = prefilled(direction = "1")
        testScheduler.advanceUntilIdle()
        assertEquals("1", vm.state.value.form?.direction?.directionRef)
        // L'utilisateur choisit l'autre sens pendant que les arrêts sont en échec.
        vm.selectDirection(vm.state.value.form!!.directions.first { it.directionRef == "0" })
        catalog.lineStopsError = null
        vm.retryStops()
        testScheduler.advanceUntilIdle()
        val form = checkNotNull(vm.state.value.form)
        assertEquals("0", form.direction?.directionRef)
        assertEquals(quinconces, form.board)
        assertTrue(form.stops?.isNotEmpty() == true)
    }

    @Test
    fun `le prefill est ignore pour la modification d'un trajet existant et sans prefill rien ne change`() = runTest {
        repo.save(existing().copy(id = 0))
        val edited = TripEditViewModel(1, repo, catalog, resolver, prefill = dev.karmakat.tbmieux.domain.TripPrefill("S2", "L1", "1"))
        testScheduler.advanceUntilIdle()
        assertNull(edited.state.value.form)
        assertFalse(edited.state.value.isNew)
        val plain = vm()
        testScheduler.advanceUntilIdle()
        assertNull(plain.state.value.form)
    }

    @Test
    fun `arret renvoye par la carte - pose dans le champ, ignore si le formulaire est ferme ou l'arret hors ligne`() = runTest {
        val vm = vm()
        testScheduler.advanceUntilIdle()
        // Formulaire fermé : ignoré.
        vm.onStopPicked(StepStopRole.Board, manege.stopPointRef)
        assertNull(vm.state.value.form)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        // Arrêt hors ligne : ignoré.
        vm.onStopPicked(StepStopRole.Board, "HORS_LIGNE")
        assertNull(vm.state.value.form!!.board)
        // Arrêt de la ligne : posé dans le bon champ.
        vm.onStopPicked(StepStopRole.Board, manege.stopPointRef)
        vm.onStopPicked(StepStopRole.Alight, quinconces.stopPointRef)
        assertEquals(manege, vm.state.value.form!!.board)
        assertEquals(quinconces, vm.state.value.form!!.alight)
    }

    // --- Sélection automatique du quai d'après la ligne et le sens (GTFS) ---

    private val manegeRetour = LineStop("S1R", "Manège")
    private val homonymCatalog = FakeStopCatalog(
        directions = mapOf("L1" to listOf(LineDirection("L1", "0", "MERIGNAC"), LineDirection("L1", "1", "ARTIGUES"))),
    ).apply {
        lineSummaries = listOf(l1)
        lineStops = mapOf("L1" to listOf(gambetta, manege, manegeRetour, quinconces))
    }
    private val homonymResolver = DirectionResolver(
        departureSource = DepartureSource { stop, _ -> DepartureBatch(stop, null, emptyList()) },
        catalog = homonymCatalog,
        genericLabel = { ref -> if (ref == "0") "Aller" else "Retour" },
    )
    private val gtfs = object : dev.karmakat.tbmieux.domain.ScheduleSource by dev.karmakat.tbmieux.domain.NoSchedule {
        override suspend fun stopSequences(lineRef: String, directionRef: String) =
            if (directionRef == "0") listOf(listOf("S3", "S1", "S2")) else listOf(listOf("S2", "S1R", "S3"))
    }

    private fun TestScopeAlias.openWithDirection(direction: String): TripEditViewModel {
        val vm = TripEditViewModel(null, repo, homonymCatalog, homonymResolver, schedule = gtfs)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        vm.selectDirection(vm.state.value.form!!.directions.first { it.directionRef == direction })
        testScheduler.advanceUntilIdle()
        return vm
    }

    @Test
    fun `le sens choisi ne propose qu un quai par nom`() = runTest {
        val aller = openWithDirection("0")
        assertEquals(listOf(gambetta, manege, quinconces), aller.state.value.form!!.boardChoices)
        val retour = openWithDirection("1")
        assertEquals(listOf(manegeRetour, quinconces, gambetta).sortedBy { it.stopPointRef }, retour.state.value.form!!.boardChoices.sortedBy { it.stopPointRef })
    }

    @Test
    fun `la descente ne propose que les arrets apres la montee dans le sens`() = runTest {
        val vm = openWithDirection("0")
        vm.selectBoard(manege)
        assertEquals(listOf(quinconces), vm.state.value.form!!.alightChoices)
    }

    @Test
    fun `montee et descente suivent l ordre du parcours et non l ordre alphabetique`() = runTest {
        val vm = openWithDirection("1")
        // Sens retour : Quinconces, Manège, Gambetta (alphabétique : Gambetta, Manège, Quinconces).
        assertEquals(listOf(quinconces, manegeRetour, gambetta), vm.state.value.form!!.boardChoices)
        vm.selectBoard(quinconces)
        assertEquals(listOf(manegeRetour, gambetta), vm.state.value.form!!.alightChoices)
    }

    @Test
    fun `changer de sens remplace automatiquement le quai de montee par celui de meme nom`() = runTest {
        val vm = openWithDirection("0")
        vm.selectBoard(manege)
        vm.selectDirection(vm.state.value.form!!.directions.first { it.directionRef == "1" })
        testScheduler.advanceUntilIdle()
        assertEquals(manegeRetour, vm.state.value.form!!.board)
    }

    @Test
    fun `sans horaires on garde tous les arrets de la ligne`() = runTest {
        val vm = TripEditViewModel(null, repo, homonymCatalog, homonymResolver)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        vm.selectDirection(vm.state.value.form!!.directions.first())
        testScheduler.advanceUntilIdle()
        assertEquals(4, vm.state.value.form!!.boardChoices.size)
    }

    // --- Grille de lignes (specs/10) : couleurs officielles et lignes de l'arrêt ---

    private class FakeGtfs(var colors: Map<String, dev.karmakat.tbmieux.domain.RouteColors> = emptyMap(), var error: Exception? = null) :
        dev.karmakat.tbmieux.domain.GtfsLookup by dev.karmakat.tbmieux.domain.NoGtfs {
        var calls = 0
        override suspend fun routeColors(): Map<String, dev.karmakat.tbmieux.domain.RouteColors> {
            calls++
            error?.let { throw it }
            return colors
        }
    }

    @Test
    fun `les couleurs officielles du GTFS sont lues avec les lignes et mises en cache`() = runTest {
        val colors = mapOf("L1" to dev.karmakat.tbmieux.domain.RouteColors("00B1EB", "FFFFFF"))
        val gtfs = FakeGtfs(colors)
        val vm = TripEditViewModel(null, repo, catalog, resolver, gtfs = gtfs)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        assertEquals(colors, vm.state.value.form!!.routeColors)
        vm.cancelStepForm()
        vm.openStepForm(0)
        assertEquals(colors, vm.state.value.form!!.routeColors)
        assertEquals(1, gtfs.calls)
    }

    @Test
    fun `des couleurs illisibles ne bloquent pas les lignes`() = runTest {
        val vm = TripEditViewModel(null, repo, catalog, resolver, gtfs = FakeGtfs(error = IllegalStateException("base illisible")))
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(l1, l2), vm.state.value.form!!.lines)
        assertTrue(vm.state.value.form!!.routeColors.isEmpty())
        assertFalse(vm.state.value.form!!.linesFailed)
    }

    @Test
    fun `refreshServedLines lit les lignes de l'arret de montee deja choisi`() = runTest {
        catalog.servingLines = mapOf("S2" to setOf("L1"))
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        // 2e étape : la montée est la descente précédente (Quinconces).
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        assertEquals(dev.karmakat.tbmieux.domain.ServedLines(quinconces, setOf("L1")), vm.state.value.form!!.served)
    }

    @Test
    fun `sans arret de montee, pas de lignes de l'arret`() = runTest {
        val vm = vm()
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.form!!.served)
    }

    @Test
    fun `lecture des lignes de l'arret en echec ou vide - pas de filtre`() = runTest {
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        catalog.servingError = IllegalStateException("base illisible")
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.form!!.served)
        catalog.servingError = null
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.form!!.served)
    }

    @Test
    fun `une annulation pendant la lecture n'ecrase pas les lignes de l'arret deja lues`() = runTest {
        catalog.servingLines = mapOf("S2" to setOf("L1"))
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        val read = dev.karmakat.tbmieux.domain.ServedLines(quinconces, setOf("L1"))
        assertEquals(read, vm.state.value.form!!.served)
        // Lecture suivante annulée : elle n'est pas transformée en « aucune ligne » (ce qui effacerait `served`) ni en échec.
        catalog.servingError = kotlinx.coroutines.CancellationException("annulé")
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        assertEquals(read, vm.state.value.form!!.served)
        assertFalse(vm.state.value.form!!.servedLoading)
    }

    @Test
    fun `la lecture des lignes de l'arret se signale en cours puis terminee`() = runTest {
        catalog.servingLines = mapOf("S2" to setOf("L1"))
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.refreshServedLines()
        assertTrue(vm.state.value.form!!.servedLoading)
        testScheduler.advanceUntilIdle()
        assertFalse(vm.state.value.form!!.servedLoading)
    }

    @Test
    fun `les lignes d'un autre arret sont effacees des que la montee change`() = runTest {
        catalog.servingLines = mapOf("S2" to setOf("L1"))
        val vm = vm()
        fill(vm, 0, l1, manege, quinconces)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        assertNotNull(vm.state.value.form!!.served)
        // Autre montée : les lignes de Quinconces sont périmées, effacées aussitôt (avant toute relecture).
        vm.selectLine(l1)
        testScheduler.advanceUntilIdle()
        vm.selectBoard(manege)
        assertNull(vm.state.value.form!!.served)
        // Et une relecture pour une montée sans lecture précédente repart de zéro, sans reprendre les anciennes lignes.
        catalog.servingError = kotlinx.coroutines.CancellationException("annulé")
        vm.refreshServedLines()
        testScheduler.advanceUntilIdle()
        assertNull(vm.state.value.form!!.served)
    }

    @Test
    fun `des couleurs en echec ne sont pas mises en cache - nouvelle tentative a l'ouverture suivante`() = runTest {
        val colors = mapOf("L1" to dev.karmakat.tbmieux.domain.RouteColors("00B1EB", "FFFFFF"))
        val gtfs = FakeGtfs(error = IllegalStateException("base illisible"))
        val vm = TripEditViewModel(null, repo, catalog, resolver, gtfs = gtfs)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        assertTrue(vm.state.value.form!!.routeColors.isEmpty())
        assertEquals(1, gtfs.calls)
        vm.cancelStepForm()
        gtfs.error = null
        gtfs.colors = colors
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        assertEquals(2, gtfs.calls)
        assertEquals(colors, vm.state.value.form!!.routeColors)
        // Réussies, elles sont mises en cache.
        vm.cancelStepForm()
        vm.openStepForm(0)
        assertEquals(colors, vm.state.value.form!!.routeColors)
        assertEquals(2, gtfs.calls)
    }

    @Test
    fun `une annulation de la lecture des couleurs n'est pas avalee ni mise en cache`() = runTest {
        val gtfs = FakeGtfs(colors = mapOf("L1" to dev.karmakat.tbmieux.domain.RouteColors("00B1EB", "FFFFFF")))
        val vm = TripEditViewModel(null, repo, catalog, resolver, gtfs = gtfs)
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        val read = vm.state.value.form!!.routeColors
        assertEquals(1, read.size)
        // Couleurs déjà lues en cache : une lecture ultérieure annulée ne les écrase pas.
        gtfs.error = kotlinx.coroutines.CancellationException("annulé")
        vm.cancelStepForm()
        vm.openStepForm(0)
        testScheduler.advanceUntilIdle()
        assertEquals(read, vm.state.value.form!!.routeColors)
        assertEquals(1, gtfs.calls)
    }
}

private typealias TestScopeAlias = kotlinx.coroutines.test.TestScope
