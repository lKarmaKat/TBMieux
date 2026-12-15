package dev.karmakat.tbmieux.ui.favorites

import android.content.Context
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.Role
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.ui.common.AlertTextFormatter
import dev.karmakat.tbmieux.ui.common.DepartureTextFormatter
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Tests d'interface (Compose sous Robolectric) : un appui TOUCHE réel (`performClick`, pas l'action d'accessibilité)
 * sur la ligne de favori, sur l'indicateur d'alerte et sur l'action « Perturbations » doit appeler le rappel.
 * Détecte la régression S3 où seule l'action TalkBack ouvrait E3.
 */
@RunWith(RobolectricTestRunner::class)
class FavoriteRowUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues Blancherie", 0, Instant.EPOCH)

    private fun setRow(level: AlertLevel, onOpen: () -> Unit) {
        val formatter = DepartureTextFormatter(resources)
        compose.setContent {
            TBMieuxTheme {
                FavoriteRow(
                    favorite = favorite,
                    departures = FavoriteDepartures.NoData,
                    alertLevel = level,
                    formatter = formatter,
                    onOpen = onOpen,
                    isFirst = true,
                    isLast = true,
                    isDragging = false,
                    onRemove = {},
                    onMove = {},
                    handleModifier = Modifier,
                )
            }
        }
    }

    private fun rowMatcher(description: String) = hasContentDescription(description)

    @Test
    fun `un appui tactile sur la ligne de favori ouvre le detail`() {
        var opened = 0
        setRow(AlertLevel.None) { opened++ }
        val description = DepartureTextFormatter(resources).favoriteDescription(favorite, FavoriteDepartures.NoData)
        compose.onNode(rowMatcher(description)).performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `la ligne garde sa description unique, le role bouton et l'action d'ouverture TalkBack`() {
        setRow(AlertLevel.Perturbation) {}
        val description = DepartureTextFormatter(resources).favoriteDescription(favorite, FavoriteDepartures.NoData, AlertLevel.Perturbation)
        compose.onNode(rowMatcher(description))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
        assertEquals(true, description.contains("perturbation en cours"))
    }

    @Test
    fun `un appui sur l'indicateur de perturbation ouvre le detail`() {
        var opened = 0
        setRow(AlertLevel.Perturbation) { opened++ }
        compose.onNode(hasTestTag(ALERT_INDICATOR_TAG)).performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `un appui sur l'indicateur d'information ouvre le detail`() {
        var opened = 0
        setRow(AlertLevel.Information) { opened++ }
        compose.onNodeWithTag(ALERT_INDICATOR_TAG).performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `pas d'indicateur sans message`() {
        setRow(AlertLevel.None) {}
        compose.onNodeWithTag(ALERT_INDICATOR_TAG).assertDoesNotExist()
    }

    @Test
    fun `l'action Perturbations de la barre superieure appelle son rappel et porte le compteur`() {
        var opened = 0
        val formatter = AlertTextFormatter(resources)
        compose.setContent { TBMieuxTheme { AlertsAction(perturbationCount = 3, formatter = formatter, onClick = { opened++ }) } }
        compose.onNode(hasContentDescription("Perturbations, 3 en cours sur vos lignes")).performClick()
        assertEquals(1, opened)
    }
}


