package dev.karmakat.tbmieux.ui.add

import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.DirectionResolver
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeStopCatalog
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.MapScenario
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Retour de « Choisir sur la carte » : l'arrêt renvoyé mène à l'étape des lignes de cet arrêt. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddFavoritePickedStopTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val catalog: FakeStopCatalog = MapScenario.catalog()
    private fun viewModel() = AddFavoriteViewModel(
        catalog = catalog,
        directionResolver = DirectionResolver(
            departureSource = DepartureSource { stop, _ -> DepartureBatch(stop, null, emptyList()) },
            catalog = catalog,
            genericLabel = { "Sens $it" },
        ),
        favorites = FakeFavoriteRepository(),
        requestReferentielDownload = {},
    )

    @Test
    fun `arret renvoye par la carte - etape des lignes de cet arret, retour possible a la recherche`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onStopPicked(MapScenario.manege.stopPointRef)
        advanceUntilIdle()
        val step = vm.uiState.value.step as AddStep.Lines
        assertEquals(MapScenario.manege.stopPointRef, step.stopPoint.stopPointRef)
        assertEquals(listOf("1", "34"), step.stopPoint.lines.map { it.code })
        assertEquals(AddMode.ByStop, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.canGoBack)
        assertTrue(vm.back())
        assertEquals(AddStep.Search, vm.uiState.value.step)
    }

    @Test
    fun `arret renvoye depuis la voie par ligne - repasse en mode par arret`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.setMode(AddMode.ByLine)
        advanceUntilIdle()
        vm.onStopPicked(MapScenario.manege.stopPointRef)
        advanceUntilIdle()
        assertEquals(AddMode.ByStop, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.step is AddStep.Lines)
    }

    @Test
    fun `arret inconnu - message adapte, mode par arret, on reste sur la recherche`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.setMode(AddMode.ByLine)
        advanceUntilIdle()
        vm.onStopPicked("bordeaux:StopPoint:BP:inconnu:LOC")
        advanceUntilIdle()
        assertEquals(AddStep.Search, vm.uiState.value.step)
        assertEquals(AddMode.ByStop, vm.uiState.value.mode)
        // Pas « La recherche a échoué » : l'arrêt n'existe simplement pas dans les données.
        assertEquals(SearchState.PickedStopUnknown, vm.uiState.value.search)
    }

    @Test
    fun `panne de lecture du referentiel - erreur de recherche, pas message d'arret inconnu`() = runTest(main.dispatcher) {
        val failing = object : dev.karmakat.tbmieux.domain.StopCatalog by catalog {
            override suspend fun stopPoint(stopPointRef: String): dev.karmakat.tbmieux.domain.StopPointChoice? = throw java.io.IOException("base illisible")
        }
        val vm = AddFavoriteViewModel(
            catalog = failing,
            directionResolver = DirectionResolver(
                departureSource = DepartureSource { stop, _ -> DepartureBatch(stop, null, emptyList()) },
                catalog = failing,
                genericLabel = { "Sens $it" },
            ),
            favorites = FakeFavoriteRepository(),
            requestReferentielDownload = {},
        )
        advanceUntilIdle() // laisse passer l'émission initiale (vide) de la recherche
        vm.onStopPicked(MapScenario.manege.stopPointRef)
        advanceUntilIdle()
        assertEquals(SearchState.Error, vm.uiState.value.search)
        assertEquals(AddStep.Search, vm.uiState.value.step)
    }

    @Test
    fun `arret renvoye alors qu'une autre etape est ouverte - la pile repart de la recherche`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onStopPicked(MapScenario.manege.stopPointRef)
        advanceUntilIdle()
        vm.selectLine(MapScenario.l1)
        advanceUntilIdle()
        // Une autre étape (choix du sens) est réellement ouverte avant le nouvel arrêt.
        assertTrue(vm.uiState.value.step is AddStep.Directions)
        assertEquals(3, vm.uiState.value.stack.size)
        vm.onStopPicked(MapScenario.quinconces.stopPointRef)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.stack.size)
        assertEquals(AddStep.Search, vm.uiState.value.stack.first())
        assertEquals(MapScenario.quinconces.stopPointRef, (vm.uiState.value.step as AddStep.Lines).stopPoint.stopPointRef)
    }
}
