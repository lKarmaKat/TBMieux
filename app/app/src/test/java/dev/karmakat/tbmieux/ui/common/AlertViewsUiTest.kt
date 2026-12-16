package dev.karmakat.tbmieux.ui.common

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.Favorite
import dev.karmakat.tbmieux.domain.FavoriteDepartures
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailScreen
import dev.karmakat.tbmieux.ui.detail.FavoriteDetailUiState
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Interface Compose sous Robolectric : carte de message (dépliage, accessibilité) et ordre des sections d'E3. */
@RunWith(RobolectricTestRunner::class)
class AlertViewsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val alertFormatter = AlertTextFormatter(resources)
    private val departureFormatter = DepartureTextFormatter(resources)
    private val now = Instant.parse("2026-12-15T12:00:00Z")
    private val favorite = Favorite(1, "S1", "L1", "0", "Manège", "1", "Artigues Blancherie", 0, Instant.EPOCH)

    private fun alert(channel: AlertChannel = AlertChannel.Perturbation, long: String? = "Le détail complet du message") =
        Alert("m", 1, channel, "L1", "Déviation Paludate", long, Instant.parse("2026-12-31T22:59:00Z"))

    @Test
    fun `la carte se deplie par un appui, le bouton porte le titre et l'etat replie ou deplie`() {
        compose.setContent { TBMieuxTheme { AlertCard(alert(), now, alertFormatter) } }
        compose.onNodeWithText("Le détail complet du message").assertDoesNotExist()
        val collapsed = compose.onNode(hasContentDescription("Voir le détail : Déviation Paludate"))
        collapsed.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "replié"))
        collapsed.performClick()
        compose.onNodeWithText("Le détail complet du message").assertIsDisplayed()
        compose.onNode(hasContentDescription("Masquer le détail : Déviation Paludate"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "déplié"))
    }

    @Test
    fun `un message sans texte long n'a pas de bouton de detail`() {
        compose.setContent { TBMieuxTheme { AlertCard(alert(long = null), now, alertFormatter) } }
        compose.onNode(hasContentDescription("Voir le détail : Déviation Paludate")).assertDoesNotExist()
        compose.onNode(hasContentDescription("Perturbation, Déviation Paludate, jusqu'au 31/12")).assertIsDisplayed()
    }

    private fun content(alerts: List<Alert>, age: DataAge?) = FavoriteDetailUiState.Content(
        favorite = favorite,
        departures = FavoriteDepartures.NoData,
        refreshing = false,
        problem = null,
        alerts = alerts,
        alertsLoaded = age != null,
        alertAge = age,
        now = now,
    )

    private fun showDetail(state: FavoriteDetailUiState) {
        compose.setContent {
            TBMieuxTheme {
                FavoriteDetailScreen(state, departureFormatter, alertFormatter, onBack = {}, onRefresh = {}, onDelete = {})
            }
        }
    }

    private fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `E3 - le bouton Ajouter un widget declenche la demande d'epinglage`() {
        var requests = 0
        compose.setContent {
            TBMieuxTheme {
                FavoriteDetailScreen(
                    content(emptyList(), null), departureFormatter, alertFormatter,
                    onBack = {}, onRefresh = {}, onDelete = {}, onAddWidget = { requests++ },
                )
            }
        }
        compose.onNodeWithText("Ajouter un widget").performClick()
        org.junit.Assert.assertEquals(1, requests)
    }

    @Test
    fun `E3 - lanceur incompatible - message explicatif sous le bouton`() {
        compose.setContent {
            TBMieuxTheme {
                FavoriteDetailScreen(
                    content(emptyList(), null).copy(widgetPinProblem = dev.karmakat.tbmieux.widget.PinResult.Unsupported),
                    departureFormatter, alertFormatter, onBack = {}, onRefresh = {}, onDelete = {},
                )
            }
        }
        // Le bouton « Voir sur la carte » (C4) allonge la page : on fait défiler jusqu'au message.
        compose.onNodeWithText("sélecteur de widgets", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `E3 - une perturbation active place la section des messages avant les passages`() {
        showDetail(content(listOf(alert(AlertChannel.Perturbation)), DataAge.of(now, now)))
        assertTrue(top("Perturbations et informations") < top("Prochains passages"))
    }

    @Test
    fun `E3 - information seule ou rien, la section vient apres les passages`() {
        showDetail(content(listOf(alert(AlertChannel.Information)), DataAge.of(now, now)))
        assertTrue(top("Perturbations et informations") > top("Prochains passages"))
    }

    @Test
    fun `E3 - donnees de plus de 15 min - age grise et rien-a-signaler non presente comme a jour`() {
        showDetail(content(emptyList(), DataAge.of(now.minusSeconds(20 * 60), now)))
        compose.onNodeWithText("Aucune perturbation connue (dernière mise à jour il y a 20 min).").assertIsDisplayed()
        compose.onNodeWithText("Aucune perturbation ni information en cours sur cette ligne.").assertDoesNotExist()
    }

    @Test
    fun `E3 - donnees fraiches - rien a signaler affirme`() {
        showDetail(content(emptyList(), DataAge.of(now.minusSeconds(60), now)))
        compose.onNodeWithText("Aucune perturbation ni information en cours sur cette ligne.").assertIsDisplayed()
    }

    @Test
    fun `E3 - messages presents et anciens - age des messages affiche`() {
        showDetail(content(listOf(alert()), DataAge.of(now.minusSeconds(30 * 60), now)))
        compose.onNodeWithText("Messages mis à jour il y a 30 min").assertIsDisplayed()
    }
}
