package dev.karmakat.tbmieux.widget

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.MAX_WIDGET_FAVORITES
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

    private var preselectionCalls = 0

    private fun viewModel(appWidgetId: Int = 7, preselected: Long? = null) = WidgetConfigViewModel(
        appWidgetId, favorites, config,
        preselection = {
            preselectionCalls++
            preselected
        },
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

    /** Coche [id] (ou le décoche) et attend que l'état reflète le nouvel ordre. */
    private suspend fun ReceiveTurbine<WidgetConfigUiState>.toggle(vm: WidgetConfigViewModel, id: Long) {
        val before = vm.uiState.value.selectedIds
        vm.toggle(id)
        var state = awaitItem()
        while (state.selectedIds == before) state = awaitItem()
    }

    private suspend fun ReceiveTurbine<WidgetConfigUiState>.choose(vm: WidgetConfigViewModel, vararg ids: Long) {
        ids.forEach { toggle(vm, it) }
    }

    @Test
    fun `chargement puis liste des favoris, aucun choix par defaut`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(listOf(1L, 2L), state.favorites.map { it.id })
            assertTrue(state.selectedIds.isEmpty())
            assertFalse(state.canConfirm)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `valider enregistre les favoris coches dans l'ordre de cochage pour CE widget, redessine et signale la fin`() = runTest {
        val vm = viewModel(appWidgetId = 7)
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 2, 1)
            vm.confirm()
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(mapOf(7 to listOf(2L, 1L)), config.current)
        assertEquals(1, afterSaveCalls)
        assertEquals(WidgetConfigEvent.Saved, vm.events.first())
    }

    @Test
    fun `monter et descendre changent l'ordre enregistre, sans effet aux extremites`() = runTest {
        favorites.add(newFavorite("S3")) // id 3
        val vm = viewModel()
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1, 2, 3)
            vm.move(1, -1) // déjà premier : sans effet
            vm.move(3, 1) // déjà dernier : sans effet
            advanceUntilIdle()
            assertEquals(listOf(1L, 2L, 3L), vm.uiState.value.selectedIds)
            vm.move(3, -1)
            advanceUntilIdle()
            assertEquals(listOf(1L, 3L, 2L), vm.uiState.value.selectedIds)
            vm.move(1, 1)
            advanceUntilIdle()
            assertEquals(listOf(3L, 1L, 2L), vm.uiState.value.selectedIds)
            vm.confirm()
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(mapOf(7 to listOf(3L, 1L, 2L)), config.current)
    }

    @Test
    fun `decocher retire le favori, recocher le remet a la fin`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1, 2)
            toggle(vm, 1)
            assertEquals(listOf(2L), vm.uiState.value.selectedIds)
            toggle(vm, 1)
            assertEquals(listOf(2L, 1L), vm.uiState.value.selectedIds)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `limite - le septieme favori est refuse avec un message, decocher un favori leve le message`() = runTest {
        repeat(MAX_WIDGET_FAVORITES) { favorites.add(newFavorite("X$it")) } // ids 3..8 : 8 favoris au total
        val vm = viewModel()
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1, 2, 3, 4, 5, 6)
            vm.toggle(7)
            advanceUntilIdle()
            val refused = vm.uiState.value
            assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), refused.selectedIds)
            assertTrue(refused.limitReached)
            vm.toggle(6)
            advanceUntilIdle()
            val released = vm.uiState.value
            assertFalse(released.limitReached)
            assertEquals(listOf(1L, 2L, 3L, 4L, 5L), released.selectedIds)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `deux widgets restent independants`() = runTest {
        val a = viewModel(appWidgetId = 1)
        val b = viewModel(appWidgetId = 2)
        a.uiState.test { awaitLoaded(); choose(a, 1, 2); a.confirm(); advanceUntilIdle(); cancelAndIgnoreRemainingEvents() }
        b.uiState.test { awaitLoaded(); choose(b, 2); b.confirm(); advanceUntilIdle(); cancelAndIgnoreRemainingEvents() }
        assertEquals(mapOf(1 to listOf(1L, 2L), 2 to listOf(2L)), config.current)
    }

    @Test
    fun `reconfiguration - les favoris actuels du widget sont coches dans leur ordre, la preselection est ignoree`() = runTest {
        config.put(7, listOf(2, 1))
        val vm = viewModel(appWidgetId = 7, preselected = 1)
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(listOf(2L, 1L), state.selectedIds)
            assertTrue(state.canConfirm)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(0, preselectionCalls)
    }

    @Test
    fun `le favori d'ou vient l'action Ajouter un widget est preselectionne`() = runTest {
        val vm = viewModel(preselected = 1)
        vm.uiState.test {
            var state = awaitItem()
            while (state.loading) state = awaitItem()
            assertEquals(listOf(1L), state.selectedIds)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(1, preselectionCalls)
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
            choose(vm, 1, 2)
            favorites.remove(1)
            advanceUntilIdle()
            val state = vm.uiState.value
            assertEquals(listOf(2L), state.selectedIds)
            assertTrue(state.canConfirm)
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
            val state = vm.uiState.value
            assertTrue(state.error)
            assertFalse(state.saving)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(0, afterSaveCalls)
        assertTrue(config.current.isEmpty())
    }

    @Test
    fun `favori disparu entre le choix et l'enregistrement - validation sans objet`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1)
            favorites.remove(1)
            advanceUntilIdle()
            vm.confirm() // plus rien de sélectionné : sans effet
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
        val vm = WidgetConfigViewModel(7, favorites, racing, afterSave = { afterSaveCalls++ })
        vm.uiState.test {
            awaitLoaded()
            choose(vm, 1)
            vm.confirm()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.error)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(0, afterSaveCalls)
        assertTrue(racing.current.isEmpty())
    }
}
