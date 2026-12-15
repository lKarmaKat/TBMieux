package dev.karmakat.tbmieux.widget

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeWidgetConfigRepository
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetConfigViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val favorites = FakeFavoriteRepository()
    private val config = FakeWidgetConfigRepository { favorites.current.map { it.id }.toSet() }
    private var afterSaveCalls = 0
    private var afterSaveError: Exception? = null

    private fun newFavorite(stop: String) = NewFavorite(stop, "L1", "0", "Arrêt $stop", "1", "Direction")

    @Before
    fun setUp() = kotlinx.coroutines.runBlocking {
        favorites.add(newFavorite("S1")) // id 1
        favorites.add(newFavorite("S2")) // id 2
        Unit
    }

    private fun viewModel(appWidgetId: Int = 7, preselected: Long? = null) = WidgetConfigViewModel(
        appWidgetId, favorites, config, preselected,
        afterSave = {
            afterSaveCalls++
            afterSaveError?.let { throw it }
        },
    )

    private suspend fun ReceiveTurbine<WidgetConfigUiState>.awaitLoaded(): WidgetConfigUiState {
        var state = awaitItem()
        while (state.loading || state.favorites.isEmpty() && favorites.current.isNotEmpty()) state = awaitItem()
        return state
    }

    /** Choisit [id] et attend que l'état le reflète (la sélection passe par un flux combiné). */
    private suspend fun ReceiveTurbine<WidgetConfigUiState>.choose(vm: WidgetConfigViewModel, id: Long) {
        vm.select(id)
        var state = awaitItem()
        while (state.selectedId != id) state = awaitItem()
    }

    @Test
    fun `chargement puis liste des favoris, aucun choix par defaut`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(listOf(1L, 2L), state.favorites.map { it.id })
            assertNull(state.selectedId)
            assertFalse(state.canConfirm)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `valider enregistre le favori choisi pour CE widget, redessine et signale la fin`() = runTest {
        val vm = viewModel(appWidgetId = 7)
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 2)
            vm.confirm()
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(mapOf(7 to listOf(2L)), config.current)
        assertEquals(1, afterSaveCalls)
        assertEquals(WidgetConfigEvent.Saved, vm.events.first())
    }

    @Test
    fun `deux widgets restent independants`() = runTest {
        val a = viewModel(appWidgetId = 1)
        val b = viewModel(appWidgetId = 2)
        a.uiState.test { awaitLoaded(); choose(a, 1); a.confirm(); advanceUntilIdle(); cancelAndIgnoreRemainingEvents() }
        b.uiState.test { awaitLoaded(); choose(b, 2); b.confirm(); advanceUntilIdle(); cancelAndIgnoreRemainingEvents() }
        assertEquals(mapOf(1 to listOf(1L), 2 to listOf(2L)), config.current)
    }

    @Test
    fun `reconfiguration - le favori actuel du widget est preselectionne`() = runTest {
        config.put(7, listOf(2))
        val vm = viewModel(appWidgetId = 7)
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(2L, state.selectedId)
            assertTrue(state.canConfirm)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `le favori d'ou vient l'action Ajouter un widget est preselectionne`() = runTest {
        val vm = viewModel(preselected = 1)
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(1L, state.selectedId)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sans choix valider ne fait rien`() = runTest {
        val vm = viewModel()
        vm.uiState.test { awaitLoaded(); vm.confirm(); advanceUntilIdle(); cancelAndIgnoreRemainingEvents() }
        assertTrue(config.current.isEmpty())
        assertEquals(0, afterSaveCalls)
    }

    @Test
    fun `annuler (aucune validation) n'ecrit rien`() = runTest {
        val vm = viewModel()
        vm.uiState.test { awaitLoaded(); choose(vm, 1); cancelAndIgnoreRemainingEvents() }
        assertTrue(config.current.isEmpty())
    }

    @Test
    fun `aucun favori - etat vide explicite et validation impossible`() = runTest {
        favorites.remove(1)
        favorites.remove(2)
        val vm = viewModel()
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertTrue(state.noFavorites)
            assertFalse(state.canConfirm)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `un favori ajoute pendant la configuration apparait (retour de l'ajout)`() = runTest {
        favorites.remove(1)
        favorites.remove(2)
        val vm = viewModel()
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertTrue(state.noFavorites)
            favorites.add(newFavorite("S9"))
            advanceUntilIdle()
            state = awaitItem()
            assertEquals(1, state.favorites.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `un favori supprime pendant la configuration n'est plus selectionne`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1)
            favorites.remove(1)
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertNull(state.selectedId)
            assertFalse(state.canConfirm)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `echec d'enregistrement - erreur affichee, widget inchange, pas d'evenement de fin`() = runTest {
        config.setError = IllegalStateException("disque plein")
        val vm = viewModel()
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1)
            vm.confirm()
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertTrue(state.error)
            assertFalse(state.saving)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(0, afterSaveCalls)
        assertTrue(config.current.isEmpty())
    }

    @Test
    fun `favori disparu entre le choix et l'enregistrement - erreur`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1)
            favorites.remove(1)
            advanceUntilIdle()
            vm.confirm() // plus sélectionné : sans effet
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(config.current.isEmpty())
    }

    @Test
    fun `l'echec du redessin n'annule pas la configuration`() = runTest {
        afterSaveError = IllegalStateException("glance")
        val vm = viewModel()
        vm.uiState.test { awaitLoaded(); choose(vm, 1); vm.confirm(); advanceUntilIdle(); cancelAndIgnoreRemainingEvents() }
        assertEquals(mapOf(7 to listOf(1L)), config.current)
        assertEquals(WidgetConfigEvent.Saved, vm.events.first())
    }

    @Test
    fun `le depot refuse un favori disparu entre le choix et l'ecriture - erreur, aucun redessin`() = runTest {
        val racing = FakeWidgetConfigRepository { emptySet() } // plus aucun favori côté base au moment d'écrire
        val vm = WidgetConfigViewModel(7, favorites, racing, null, afterSave = { afterSaveCalls++ })
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1)
            vm.confirm()
            advanceUntilIdle()
            assertTrue(expectMostRecentItem().error)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(0, afterSaveCalls)
        assertTrue(racing.current.isEmpty())
    }
}
