package dev.karmakat.tbmieux.ui.trips

import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TripsViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private fun trip(id: Long, name: String) = Trip(
        id, name, 0,
        listOf(Itinerary(listOf(Step("L1", "1", "A", "A", "0", "X", "B", "B", 0)))),
        ActivationRange.morning(),
    )

    private val repo = FakeTripRepository(listOf(trip(1, "A"), trip(2, "B"), trip(3, "C")))

    private suspend fun names() = repo.trips.first().map { it.name }

    @Test
    fun `l'etat initial charge puis liste les trajets dans l'ordre`() = runTest {
        val vm = TripsViewModel(repo)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        assertTrue(vm.uiState.value.loading)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.loading)
        assertEquals(listOf("A", "B", "C"), vm.uiState.value.trips.map { it.name })
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `descendre puis monter reordonne sans trou et les extremites sont sans effet`() = runTest {
        val vm = TripsViewModel(repo)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        vm.move(1, 1)
        advanceUntilIdle()
        assertEquals(listOf("B", "A", "C"), names())
        vm.move(3, 1)
        vm.move(2, -1)
        advanceUntilIdle()
        assertEquals(listOf("B", "A", "C"), names())
        vm.move(3, -1)
        advanceUntilIdle()
        assertEquals(listOf("B", "C", "A"), names())
        assertEquals(listOf(0, 1, 2), repo.trips.first().map { it.position })
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `un echec de reordonnancement est signale puis efface au deplacement suivant`() = runTest {
        repo.failReorder = true
        val vm = TripsViewModel(repo)
        val scope = CoroutineScope(main.dispatcher)
        scope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        vm.move(1, 1)
        advanceUntilIdle()
        assertEquals(listOf("A", "B", "C"), names())
        assertTrue(vm.uiState.value.moveFailed)
        repo.failReorder = false
        vm.move(1, 1)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.moveFailed)
        assertEquals(listOf("B", "A", "C"), names())
        scope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `deux deplacements rapproches s'enchainent sur l'ordre a jour`() = runTest {
        val vm = TripsViewModel(repo)
        val scope = CoroutineScope(main.dispatcher)
        // Aucun collecteur : l'état affiché reste périmé, seul l'ordre de la base compte.
        vm.move(1, 1)
        vm.move(1, 1)
        advanceUntilIdle()
        assertEquals(listOf("B", "C", "A"), names())
        assertEquals(listOf(0, 1, 2), repo.trips.first().map { it.position })
        scope.coroutineContext[Job]?.cancel()
    }
}
