package dev.karmakat.tbmieux.ui.favorites

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** La version s'affiche en bas de l'accueil quand elle est fournie, et pas sinon. */
@RunWith(RobolectricTestRunner::class)
class HomeVersionUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private fun show(version: String?) {
        compose.setContent {
            TBMieuxTheme {
                FavoritesScreen(
                    state = FavoritesUiState(favorites = emptyList()), snackbarHostState = SnackbarHostState(),
                    formatter = DepartureTextFormatter(resources), alertFormatter = AlertTextFormatter(resources),
                    onAddFavorite = {}, onOpen = {}, onOpenAlerts = {}, onRefresh = {}, onRemove = {},
                    onReorder = {}, onMove = { _, _ -> }, versionName = version,
                )
            }
        }
    }

    @Test
    fun `la version fournie s'affiche en bas de l'accueil`() {
        show("1.2.3")
        compose.onNode(hasTestTag("home_version")).assertIsDisplayed().assertTextEquals("Version 1.2.3")
    }

    @Test
    fun `sans version rien n'est affiche`() {
        show(null)
        compose.onAllNodes(hasTestTag("home_version")).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
    }

    @Test
    fun `le drapeau de bascule est actif`() {
        assertTrue(SHOW_VERSION_ON_HOME)
    }
}
