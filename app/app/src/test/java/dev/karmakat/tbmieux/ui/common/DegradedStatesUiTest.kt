package dev.karmakat.tbmieux.ui.common

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.RefreshProblem
import dev.karmakat.tbmieux.ui.alerts.AlertsScreen
import dev.karmakat.tbmieux.ui.alerts.AlertsUiState
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailScreen
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailUiState
import dev.karmakat.tbmieux.ui.favorites.FavoriteRow
import dev.karmakat.tbmieux.ui.favorites.FavoritesScreen
import dev.karmakat.tbmieux.ui.favorites.FavoritesUiState
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Câblage des états dégradés (S7) : « Données indisponibles » + « Réessayer » sur E1, E3 et E4, favori obsolète sur E1 et E3
 * (message + suppression). Chaque bouton est cliqué : un lien mort ferait échouer le test.
 */
@RunWith(RobolectricTestRunner::class)
class DegradedStatesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val alertFormatter = AlertTextFormatter(resources)
    private val formatter = DepartureTextFormatter(resources)
    private val now = Instant.parse("2026-12-15T12:00:00Z")
    private val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues Blancherie", 0, Instant.EPOCH)
    private val obsolete = favorite.copy(obsolete = true)
    private val network = RefreshProblem(RefreshFailure.Network, partial = false)

    private fun showHome(state: FavoritesUiState, onRefresh: () -> Unit = {}, onRemove: (Long) -> Unit = {}) {
        compose.setContent {
            TBMieuxTheme {
                FavoritesScreen(
                    state = state, snackbarHostState = SnackbarHostState(), formatter = formatter, alertFormatter = alertFormatter,
                    onAddFavorite = {}, onOpen = {}, onOpenAlerts = {}, onRefresh = onRefresh, onRemove = onRemove,
                    onReorder = {}, onMove = { _, _ -> },
                )
            }
        }
    }

    // --- E1 ---------------------------------------------------------------------------------------------------------

    @Test
    fun `E1 - rien en cache et reseau en echec - Donnees indisponibles, pas Aucun passage prevu, bouton Reessayer`() {
        var retries = 0
        showHome(FavoritesUiState(favorites = listOf(favorite), problem = network), onRefresh = { retries++ })
        compose.onNode(hasTestTag("unavailable")).assertIsDisplayed()
        compose.onNodeWithText("Pas de connexion : les données n'ont pas pu être chargées.").assertIsDisplayed()
        compose.onAllNodesWithText("Aucun passage prévu").assertCountEquals(0)
        compose.onNodeWithText("Réessayer").assertIsEnabled().performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `E1 - erreur serveur - message serveur`() {
        showHome(FavoritesUiState(favorites = listOf(favorite), problem = RefreshProblem(RefreshFailure.Server, false)))
        compose.onNodeWithText("Le serveur TBM ne répond pas correctement pour le moment.").assertIsDisplayed()
    }

    @Test
    fun `E1 - actualisation en cours - Reessayer desactive`() {
        showHome(FavoritesUiState(favorites = listOf(favorite), problem = network, refreshing = true))
        compose.onNodeWithText("Réessayer").assertIsNotEnabled()
    }

    @Test
    fun `E1 - avec un cache, aucun message bloquant ni bouton Reessayer`() {
        val cached = FavoriteDepartures(hasData = true, departures = emptyList(), age = DataAge.of(now.minusSeconds(60), now), directionSuspect = false, emptyReason = null)
        showHome(FavoritesUiState(favorites = listOf(favorite), departures = mapOf(1L to cached), problem = network))
        compose.onNode(hasTestTag("unavailable")).assertDoesNotExist()
        compose.onAllNodesWithText("Réessayer").assertCountEquals(0)
        compose.onNodeWithText("Pas de connexion : actualisation impossible.", substring = true).assertIsDisplayed()
    }

    @Test
    fun `E1 - favori obsolete - message dedie et bouton Supprimer qui appelle la suppression`() {
        val removed = mutableListOf<Long>()
        showHome(FavoritesUiState(favorites = listOf(obsolete)), onRemove = { removed += it })
        compose.onNodeWithText("Arrêt ou ligne supprimé du réseau", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText("Passages non chargés").assertCountEquals(0)
        compose.onNode(hasTestTag("obsolete-delete")).performClick()
        assertEquals(listOf(1L), removed)
    }

    @Test
    fun `E1 - un favori obsolete n'est pas Donnees indisponibles meme apres un echec`() {
        showHome(FavoritesUiState(favorites = listOf(obsolete), problem = network))
        compose.onNode(hasTestTag("unavailable")).assertDoesNotExist()
    }

    @Test
    fun `E1 - ligne obsolete decrite en entier a TalkBack`() {
        val description = formatter.favoriteDescription(obsolete, FavoriteDepartures.NoData)
        assertEquals("Ligne 1, Manège, direction Artigues Blancherie, arrêt ou ligne supprimé du réseau", description)
    }

    @Test
    fun `E1 - ligne sans donnee apres echec - description Donnees indisponibles`() {
        compose.setContent {
            TBMieuxTheme {
                FavoriteRow(
                    favorite = favorite, departures = FavoriteDepartures.NoData, alertLevel = dev.karmakat.tbmieux.domain.AlertLevel.None,
                    formatter = formatter, onOpen = {}, isFirst = true, isLast = true, isDragging = false, onRemove = {}, onMove = {},
                    handleModifier = Modifier, unavailable = true,
                )
            }
        }
        compose.onNodeWithText("Données indisponibles", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(
            "Ligne 1, Manège, direction Artigues Blancherie, données indisponibles",
            formatter.favoriteDescription(favorite, FavoriteDepartures.NoData, unavailable = true),
        )
    }

    @Test
    fun `E1 - Donnees indisponibles annonce une seule fois a TalkBack (en-tete, pas les lignes)`() {
        showHome(FavoritesUiState(favorites = listOf(favorite, obsolete.copy(id = 2, obsolete = false)), problem = network))
        compose.onNode(hasTestTag("unavailable")).assertExists()
        // Aucune ligne ne répète la phrase : l'en-tête (région vive) la porte.
        compose.onAllNodes(hasContentDescription("données indisponibles", substring = true, ignoreCase = true)).assertCountEquals(0)
        assertEquals(
            "Ligne 1, Manège, direction Artigues Blancherie",
            formatter.favoriteDescription(favorite, FavoriteDepartures.NoData, unavailable = true, announceUnavailable = false),
        )
    }

    // --- E3 ---------------------------------------------------------------------------------------------------------

    private fun detail(favorite: Favorite, problem: RefreshProblem? = null, departures: FavoriteDepartures = FavoriteDepartures.NoData) =
        FavoriteDetailUiState.Content(favorite, departures, refreshing = false, problem = problem, now = now)

    @Test
    fun `E3 - rien en cache et echec - Donnees indisponibles avec Reessayer qui relance`() {
        var retries = 0
        compose.setContent {
            TBMieuxTheme {
                FavoriteDetailScreen(detail(favorite, network), formatter, alertFormatter, onBack = {}, onRefresh = { retries++ }, onDelete = {})
            }
        }
        compose.onNode(hasTestTag("detail-unavailable")).assertIsDisplayed()
        compose.onAllNodesWithText("Aucun passage prévu").assertCountEquals(0)
        compose.onAllNodesWithText("Passages non chargés").assertCountEquals(0)
        compose.onNodeWithText("Réessayer").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `E3 - favori obsolete - message, pas de passages ni d'ajout de widget, suppression avec confirmation`() {
        var deleted = 0
        compose.setContent {
            TBMieuxTheme {
                FavoriteDetailScreen(detail(obsolete, network), formatter, alertFormatter, onBack = {}, onRefresh = {}, onDelete = { deleted++ })
            }
        }
        compose.onNodeWithText("Arrêt ou ligne supprimé du réseau").assertIsDisplayed()
        compose.onAllNodesWithText("Prochains passages").assertCountEquals(0)
        compose.onAllNodesWithText("Ajouter un widget").assertCountEquals(0)
        compose.onNode(hasTestTag("detail-unavailable")).assertDoesNotExist()
        // Deux boutons « Supprimer ce favori » (carte et bas de page) : le premier ouvre la confirmation, qui supprime.
        compose.onAllNodesWithText("Supprimer ce favori")[0].performClick()
        compose.onNodeWithText("Supprimer ce favori ?").assertIsDisplayed()
        compose.onNodeWithText("Supprimer", useUnmergedTree = true).performClick()
        assertEquals(1, deleted)
    }

    // --- E4 ---------------------------------------------------------------------------------------------------------

    @Test
    fun `E4 - jamais charge et echec - Donnees indisponibles avec Reessayer, pas Aucune perturbation`() {
        var retries = 0
        compose.setContent {
            TBMieuxTheme {
                AlertsScreen(
                    AlertsUiState(loaded = true, problem = RefreshFailure.Server), formatter, alertFormatter,
                    onBack = {}, onRefresh = { retries++ }, onShowAllLines = {},
                )
            }
        }
        compose.onNode(hasTestTag("alerts-unavailable")).assertIsDisplayed()
        compose.onAllNodesWithText("Aucune perturbation sur vos lignes").assertCountEquals(0)
        compose.onNodeWithText("Réessayer").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `E4 - jamais charge sans echec - Perturbations non chargees (inchange)`() {
        compose.setContent {
            TBMieuxTheme {
                AlertsScreen(AlertsUiState(loaded = true), formatter, alertFormatter, onBack = {}, onRefresh = {}, onShowAllLines = {})
            }
        }
        compose.onNodeWithText("Perturbations non chargées").assertIsDisplayed()
        compose.onNode(hasTestTag("alerts-unavailable")).assertDoesNotExist()
    }
}
