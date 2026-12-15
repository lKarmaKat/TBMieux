package dev.karmakat.tbmieux.ui.favorites

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Accès à « Mes trajets » depuis E1, dans l'état vide comme dans l'état chargé. */
@RunWith(RobolectricTestRunner::class)
class TripsEntryUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private fun show(state: FavoritesUiState, onOpenTrips: () -> Unit) {
        compose.setContent {
            TBMieuxTheme {
                FavoritesScreen(
                    state = state, snackbarHostState = SnackbarHostState(), formatter = DepartureTextFormatter(resources),
                    alertFormatter = AlertTextFormatter(resources), onAddFavorite = {}, onOpen = {}, onOpenAlerts = {},
                    onRefresh = {}, onRemove = {}, onReorder = {}, onMove = { _, _ -> }, onOpenTrips = onOpenTrips,
                )
            }
        }
    }

    @Test
    fun `E1 sans favori - l'entree Mes trajets appelle le rappel`() {
        var opened = 0
        show(FavoritesUiState(favorites = emptyList()), { opened++ })
        compose.onNode(hasTestTag("trips_entry")).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, opened)
    }

    @Test
    fun `E1 pendant le chargement - l'entree Mes trajets reste disponible`() {
        var opened = 0
        show(FavoritesUiState(), { opened++ })
        compose.onNode(hasTestTag("trips_entry")).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, opened)
    }
}
