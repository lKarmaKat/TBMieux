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
        assertTrue(vm.uiState.value.canGoBack)
        assertTrue(vm.back())
        assertEquals(AddStep.Search, vm.uiState.value.step)
    }

    @Test
    fun `arret inconnu ou sans ligne - on reste sur la recherche, jamais de plantage`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onStopPicked("bordeaux:StopPoint:BP:inconnu:LOC")
        advanceUntilIdle()
        assertEquals(AddStep.Search, vm.uiState.value.step)
    }

    @Test
    fun `arret renvoye alors qu'une autre etape est ouverte - la pile repart de la recherche`() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onStopPicked(MapScenario.manege.stopPointRef)
        advanceUntilIdle()
        vm.onStopPicked(MapScenario.quinconces.stopPointRef)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.stack.size)
        assertEquals(MapScenario.quinconces.stopPointRef, (vm.uiState.value.step as AddStep.Lines).stopPoint.stopPointRef)
    }
}
