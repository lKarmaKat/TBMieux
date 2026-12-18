package dev.karmakat.tbmieux.ui.map

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DeparturePresenter
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.NearbyGroup
import dev.karmakat.tbmieux.domain.StopRow
import dev.karmakat.tbmieux.domain.StopRowDeparture
import dev.karmakat.tbmieux.testutil.MapScenario
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Vrai toucher (pas `performSemanticsAction`) sur `NearbyStopCard` seule, hors `MapScreen` : dans l'écran complet sous Robolectric
 * le toucher réel n'atteint pas la carte (voir fiche C7, T6).
 */
@RunWith(RobolectricTestRunner::class)
class NearbyStopCardTouchTest {
    @get:Rule
    val compose = createComposeRule()

    private val group = NearbyGroup("Avenue du Chut", "Q-CHUT", 120, listOf(MapScenario.l34), 2, listOf("Q-CHUT"))
    private val couple = Couple(CoupleKey(MapScenario.l34.lineRef, "0"), MapScenario.l34, "Mérignac Les Pins")
    private val opened = mutableListOf<String>()
    private val passages = mutableListOf<String?>()
    private val refreshes = mutableListOf<String>()
    private var refreshing = false

    private fun shown(minutes: Long) = DeparturePresenter().present(
        Departure(MapScenario.l34.lineRef, "0", null, "J$minutes", MapScenario.now.plusSeconds(minutes * 60), MapScenario.now.plusSeconds(minutes * 60)),
        MapScenario.now,
    )!!

    private fun show(isRefreshing: Boolean = false) {
        refreshing = isRefreshing
        val row = StopRow(
            couple = couple,
            departures = listOf(4L, 11L).map { StopRowDeparture(shown(it), false) },
            emptyReason = null, unavailable = false, missingQuays = false, perturbation = false, dimmed = false, updatedAt = null,
        )
        compose.setContent {
            MaterialTheme {
                NearbyStopCard(
                    group, listOf(row), emptyMap(),
                    onOpen = { opened += "fiche" },
                    onOpenPassage = { _, d -> passages += d.display.journeyRef },
                    onRefresh = { refreshes += "groupe" },
                    refreshing = refreshing,
                )
            }
        }
    }

    @Test
    fun `toucher un passage appelle onOpenPassage avec ce passage et pas onOpen`() {
        show()
        compose.onNode(hasTestTag(mapNearbyPassageTag("Q-CHUT", couple.key, 1)), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals(listOf<String?>("J11"), passages)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `toucher le haut de la carte appelle onOpen et pas onOpenPassage`() {
        show()
        compose.onNode(hasTestTag(mapNearbyTag("Q-CHUT"))).performTouchInput { click(Offset(20f, 8f)) }
        compose.waitForIdle()
        assertEquals(listOf("fiche"), opened)
        assertEquals(emptyList<String?>(), passages)
    }

    private fun refreshButton() = compose.onNode(hasTestTag(mapNearbyRefreshTag("Q-CHUT")), useUnmergedTree = true)

    @Test
    fun `bouton de rafraichissement - 32 dp, libelle, vrai toucher appelle onRefresh seul`() {
        show()
        val node = refreshButton().fetchSemanticsNode()
        val density = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density
        assertEquals(32f * density, node.size.width.toFloat(), 1f)
        assertEquals(32f * density, node.size.height.toFloat(), 1f)
        assertEquals(
            listOf("Actualiser les passages d'Avenue du Chut"),
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription),
        )
        refreshButton().performClick()
        compose.waitForIdle()
        assertEquals(listOf("groupe"), refreshes)
        assertEquals(emptyList<String>(), opened)
        assertEquals(emptyList<String?>(), passages)
    }

    @Test
    fun `actualisation en cours - le bouton est inactif et le toucher ne fait rien`() {
        show(isRefreshing = true)
        refreshButton().performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), refreshes)
        assertEquals(true, refreshButton().fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled))
    }
}
