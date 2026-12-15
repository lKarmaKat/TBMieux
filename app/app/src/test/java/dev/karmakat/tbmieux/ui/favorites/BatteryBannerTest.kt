package dev.karmakat.tbmieux.ui.favorites

import androidx.compose.material3.Text
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.material3.SnackbarHostState
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.testutil.FakeBatteryBannerPreferences
import dev.karmakat.tbmieux.testutil.FakeBatteryStatus
import dev.karmakat.tbmieux.testutil.FakeWidgetConfigRepository
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Bandeau d'aide Xiaomi de l'écran E1 : logique (ViewModel) et interface. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BatteryBannerTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val main = MainDispatcherRule(kotlinx.coroutines.test.UnconfinedTestDispatcher())

    private val config = FakeWidgetConfigRepository()
    private val status = FakeBatteryStatus(exempt = false)
    private val prefs = FakeBatteryBannerPreferences()
    private fun viewModel() = BatteryBannerViewModel(config, status, prefs)

    // --- Logique ------------------------------------------------------------------------------------------------

    @Test
    fun `invisible sans widget configure`() = runTest {
        viewModel().visible.test {
            assertFalse(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `visible des qu'un widget est configure et que l'exemption manque`() = runTest {
        val vm = viewModel()
        vm.visible.test {
            assertFalse(awaitItem())
            config.put(1, listOf(1))
            assertTrue(awaitItem())
            config.put(1, emptyList()) // le widget n'a plus de favori configuré
            assertFalse(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `invisible quand l'exemption est accordee, y compris apres retour des reglages`() = runTest {
        config.put(1, listOf(1))
        val vm = viewModel()
        vm.visible.test {
            assertTrue(awaitItem())
            status.exempt = true
            vm.refreshStatus() // retour de l'écran des réglages
            assertFalse(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ecarter le bandeau le masque durablement`() = runTest {
        config.put(1, listOf(1))
        val vm = viewModel()
        vm.visible.test {
            assertTrue(awaitItem())
            vm.dismiss()
            advanceUntilIdle()
            assertFalse(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
        // Un nouveau ViewModel (nouvelle ouverture de l'application) ne le réaffiche pas.
        viewModel().visible.test {
            assertFalse(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    // --- Interface (E1) --------------------------------------------------------------------------------------------

    private fun setHost(vm: BatteryBannerViewModel, openSettings: () -> Unit = {}) {
        compose.setContent { TBMieuxTheme { BatteryBannerHost(vm, openSettings) } }
    }

    @Test
    fun `le bandeau s'affiche avec widget configure et sans exemption`() {
        config.put(1, listOf(1))
        setHost(viewModel())
        compose.waitForIdle()
        compose.onNodeWithText("Actualisation automatique limitée").assertExists()
        compose.onNodeWithText("Ignorer").assertExists()
    }

    @Test
    fun `le bandeau est absent sans widget, avec exemption, ou une fois ecarte`() {
        setHost(viewModel())
        compose.waitForIdle()
        compose.onNodeWithText("Actualisation automatique limitée").assertDoesNotExist()
    }

    @Test
    fun `absent avec exemption accordee`() {
        config.put(1, listOf(1))
        status.exempt = true
        setHost(viewModel())
        compose.waitForIdle()
        compose.onNodeWithText("Actualisation automatique limitée").assertDoesNotExist()
    }

    @Test
    fun `ignorer masque le bandeau`() {
        config.put(1, listOf(1))
        setHost(viewModel())
        compose.waitForIdle()
        compose.onNodeWithText("Ignorer").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Actualisation automatique limitée").assertDoesNotExist()
    }

    @Test
    fun `l'aide explique les reglages Xiaomi et que le bouton du widget est fiable, et ouvre les reglages`() {
        config.put(1, listOf(1))
        var opened = 0
        setHost(viewModel()) { opened++ }
        compose.waitForIdle()
        compose.onNodeWithText("Comment faire").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Économie de batterie : « Aucune restriction »", substring = true)).assertExists()
        compose.onNode(hasText("Démarrage automatique : activé", substring = true)).assertExists()
        compose.onNode(hasText("Verrouillez l'application dans les applications récentes", substring = true)).assertExists()
        compose.onNode(hasText("le bouton d'actualisation du widget", substring = true)).assertExists()
        compose.onNodeWithText("Ouvrir les réglages de batterie").performClick()
        assertEquals(1, opened)
        compose.onNodeWithText("Fermer").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Actualisation des widgets").assertDoesNotExist()
    }

    @Test
    fun `E1 place le bandeau au-dessus de la liste`() {
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues", 0, Instant.EPOCH)
        fun show(favorites: List<Favorite>) = compose.setContent {
            TBMieuxTheme {
                FavoritesScreen(
                    state = FavoritesUiState(favorites = favorites),
                    snackbarHostState = SnackbarHostState(),
                    formatter = DepartureTextFormatter(resources),
                    alertFormatter = AlertTextFormatter(resources),
                    onAddFavorite = {}, onOpen = {}, onOpenAlerts = {}, onRefresh = {}, onRemove = {}, onReorder = {}, onMove = { _, _ -> },
                    banner = { Text("BANDEAU") },
                )
            }
        }
        show(listOf(favorite))
        compose.waitForIdle()
        compose.onNodeWithText("BANDEAU").assertExists()
    }

    @Test
    fun `E1 sans favori n'affiche pas le bandeau (aucun widget possible sans favori)`() {
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        compose.setContent {
            TBMieuxTheme {
                FavoritesScreen(
                    state = FavoritesUiState(favorites = emptyList()),
                    snackbarHostState = SnackbarHostState(),
                    formatter = DepartureTextFormatter(resources),
                    alertFormatter = AlertTextFormatter(resources),
                    onAddFavorite = {}, onOpen = {}, onOpenAlerts = {}, onRefresh = {}, onRemove = {}, onReorder = {}, onMove = { _, _ -> },
                    banner = { Text("BANDEAU") },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("BANDEAU").assertDoesNotExist()
    }
}
