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

    private fun shown(minutes: Long) = DeparturePresenter().present(
        Departure(MapScenario.l34.lineRef, "0", null, "J$minutes", MapScenario.now.plusSeconds(minutes * 60), MapScenario.now.plusSeconds(minutes * 60)),
        MapScenario.now,
    )!!

    private fun show() {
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
}
