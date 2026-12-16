package dev.karmakat.tbmieux.ui.settings

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import dev.karmakat.tbmieux.domain.ReferentielDownloadState
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
import dev.karmakat.tbmieux.testutil.FakeBatteryBannerPreferences
import dev.karmakat.tbmieux.testutil.FakeBatteryStatus
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Réglages E5 : logique (ViewModel) et câblage de chaque bouton (interface Compose sous Robolectric). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val main = MainDispatcherRule(UnconfinedTestDispatcher())

    private class FakeReferentiel : ReferentielInfoSource {
        override val lineCount = MutableStateFlow(202)
        override val stopPointCount = MutableStateFlow(3_926)
        override val lastUpdated = MutableStateFlow<Instant?>(Instant.parse("2026-12-15T10:00:00Z"))
    }

    private val referentiel = FakeReferentiel()
    private val battery = FakeBatteryStatus(exempt = false)
    private val prefs = FakeBatteryBannerPreferences()
    private val download = MutableStateFlow(ReferentielDownloadState.Unknown)
    private var updates = 0

    private fun viewModel() = SettingsViewModel(referentiel, battery, prefs, requestUpdate = { updates++ }, downloadState = download)

    // --- Logique ------------------------------------------------------------------------------------------------

    @Test
    fun `etat - compteurs, date, exemption, bandeau masque`() = runTest {
        prefs.setDismissed()
        viewModel().uiState.test {
            val state = expectMostRecentItem()
            assertEquals(202, state.lineCount)
            assertEquals(3_926, state.stopPointCount)
            assertEquals(Instant.parse("2026-12-15T10:00:00Z"), state.referentielUpdated)
            assertFalse(state.batteryExempt)
            assertTrue(state.bannerDismissed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `diagnostic des widgets - derniere actualisation relue au retour sur l'ecran`() = runTest {
        val run = dev.karmakat.tbmieux.widget.WidgetRunInfo(Instant.parse("2026-12-15T11:00:00Z"), forced = false, succeeded = true)
        val vm = SettingsViewModel(referentiel, battery, prefs, requestUpdate = {}, downloadState = download, lastWidgetRun = { run })
        vm.uiState.test {
            assertEquals(null, expectMostRecentItem().widgetRun)
            vm.refreshBatteryStatus()
            assertEquals(run, expectMostRecentItem().widgetRun)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `mettre a jour maintenant demande une mise a jour, ignore pendant une mise a jour ou l'attente du reseau`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            vm.updateNow()
            assertEquals(1, updates)
            download.value = ReferentielDownloadState.Downloading
            vm.updateNow()
            assertEquals(1, updates)
            download.value = ReferentielDownloadState.WaitingForNetwork
            vm.updateNow()
            assertEquals(1, updates)
            // Après un échec (nouvelle tentative en attente), l'utilisateur peut relancer tout de suite.
            download.value = ReferentielDownloadState.Failed
            vm.updateNow()
            assertEquals(2, updates)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `revoquer le masquage du bandeau le remet a faux`() = runTest {
        prefs.setDismissed()
        val vm = viewModel()
        vm.uiState.test {
            assertTrue(expectMostRecentItem().bannerDismissed)
            vm.restoreBanner()
            assertFalse(expectMostRecentItem().bannerDismissed)
            cancelAndIgnoreRemainingEvents()
        }
        assertFalse(prefs.dismissed.first())
    }

    @Test
    fun `retour des reglages systeme - l'exemption est relue`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            assertFalse(expectMostRecentItem().batteryExempt)
            battery.exempt = true
            vm.refreshBatteryStatus()
            assertTrue(expectMostRecentItem().batteryExempt)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // --- Interface ----------------------------------------------------------------------------------------------

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private class Clicks {
        var back = 0
        var update = 0
        var battery = 0
        var restore = 0
    }

    private fun show(state: SettingsUiState, clicks: Clicks) {
        compose.setContent {
            TBMieuxTheme {
                SettingsScreen(
                    state = state,
                    versionName = "9.9.9",
                    snackbarHostState = SnackbarHostState(),
                    onBack = { clicks.back++ },
                    onUpdateNow = { clicks.update++ },
                    onOpenBatterySettings = { clicks.battery++ },
                    onRestoreBanner = { clicks.restore++ },
                )
            }
        }
    }

    private val base = SettingsUiState(
        lineCount = 202, stopPointCount = 3_926, referentielUpdated = Instant.parse("2026-12-15T10:00:00Z"),
        batteryExempt = false, bannerDismissed = false,
    )

    @Test
    fun `chaque bouton appelle son rappel`() {
        val clicks = Clicks()
        show(base.copy(bannerDismissed = true), clicks)
        compose.onNodeWithText("Mettre à jour maintenant").assertIsEnabled().performScrollTo().performClick()
        compose.onNodeWithText("Ouvrir les réglages de batterie").performScrollTo().performClick()
        compose.onNodeWithText("Réafficher le bandeau d'aide").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Retour").performClick()
        assertEquals(1, clicks.update)
        assertEquals(1, clicks.battery)
        assertEquals(1, clicks.restore)
        assertEquals(1, clicks.back)
    }

    @Test
    fun `le bouton de revocation n'existe que si le bandeau a ete masque`() {
        show(base.copy(bannerDismissed = false), Clicks())
        compose.onAllNodesWithText("Réafficher le bandeau d'aide").assertCountEquals(0)
    }

    @Test
    fun `mise a jour en cours - bouton desactive et message`() {
        show(base.copy(download = ReferentielDownloadState.Downloading), Clicks())
        compose.onNodeWithText("Mettre à jour maintenant").assertIsNotEnabled()
        compose.onNodeWithText("Mise à jour en cours…").assertIsDisplayed()
    }

    @Test
    fun `contenu - date, aide Xiaomi, frequence des widgets, a propos et non-affiliation`() {
        show(base, Clicks())
        compose.onNodeWithText("202 lignes, 3926 arrêts en mémoire", substring = true).assertExists()
        compose.onNodeWithText("Dernière mise à jour", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Exemption de batterie : non accordée", substring = true).assertExists()
        compose.onNodeWithText("« Aucune restriction »", substring = true).assertExists()
        compose.onNodeWithText("Démarrage automatique", substring = true).assertExists()
        compose.onNodeWithText("15 minutes", substring = true).assertExists()
        compose.onNodeWithText("version 9.9.9", substring = true).assertExists()
        compose.onNodeWithText("non affiliée à TBM", substring = true).assertExists()
        compose.onNodeWithText("Licence : celle du jeu de données ouvert TBM", substring = true).assertExists()
        compose.onNodeWithText("Réseau urbain et scolaire TBM", substring = true).assertExists()
    }

    @Test
    fun `jamais mis a jour - message dedie`() {
        show(base.copy(referentielUpdated = null), Clicks())
        compose.onNodeWithText("Aucune mise à jour réussie pour le moment.").assertExists()
    }
}
