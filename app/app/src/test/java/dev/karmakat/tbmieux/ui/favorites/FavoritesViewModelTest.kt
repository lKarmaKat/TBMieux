package dev.karmakat.tbmieux.ui.favorites

import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class FavoritesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class FakeReferentiel : ReferentielInfoSource {
        override val lineCount = MutableStateFlow(202)
        override val stopPointCount = MutableStateFlow(3_926)
        override val lastUpdated = MutableStateFlow<Instant?>(Instant.parse("2026-12-15T10:00:00Z"))
    }

    private val repo = FakeFavoriteRepository()
    private lateinit var viewModel: FavoritesViewModel

    // Créé après la mise en place de Dispatchers.Main par la règle (viewModelScope l'utilise).
    @Before
    fun setUp() {
        viewModel = FavoritesViewModel(repo, FakeReferentiel())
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
            advanceUntilIdle()
            assertEquals(listOf("S3", "S2", "S1"), repo.current.map { it.stopPointRef })
            assertEquals(listOf(0, 1, 2), repo.current.map { it.position })
            cancelAndIgnoreRemainingEvents()
        }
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

    @Test
    fun `le dao rejette un doublon via le depot`() = runTest(main.dispatcher) {
        assertTrue(add("S1") is AddFavoriteResult.Added)
        assertEquals(AddFavoriteResult.AlreadyPresent, add("S1"))
    }
}
