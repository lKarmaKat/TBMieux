package dev.karmakat.tbmieux.ui.map

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DayTimetable
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** « Tous les horaires » (séparateur, heure prévue barrée) et « Réessayer » de la page d'arrêt (C11). */
@RunWith(RobolectricTestRunner::class)
class StopPageUiTest {
    @get:Rule
    val compose = createComposeRule()

    private var retries = 0
    private val couple = Couple(CoupleKey(l1.lineRef, "0"), l1, "Beaudésert")

    /** Il est 13:30 (Paris). */
    private val now = MapScenario.now.plus(Duration.ofMinutes(30))

    private fun show(passages: SheetPassages, timetable: DayTimetable? = null) {
        val sheet = StopSheet(manege, couples = listOf(couple), selected = couple.key, couplesReady = true, passages = passages, timetable = timetable)
        compose.setContent {
            MapScreen(
                state = MapUiState(ready = true, stops = MapScenario.stops, now = now, sheet = sheet),
                surface = dev.karmakat.tbmieux.testutil.FakeMapSurface(),
                snackbarHostState = SnackbarHostState(),
                onBack = {}, onQueryChange = {}, onClearSearch = {}, onSelectGroup = {}, onStopTapped = {},
                onCameraIdle = { _, _, _ -> }, onConfirmRemove = {}, onDismissRemove = {}, onRetryLoad = {}, onCloseCourse = {},
                pageActions = StopPageActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, onRetryPassages = { retries++ }),
            )
        }
        compose.waitForIdle()
    }

    private fun description(tag: String) = compose.onNode(hasTestTag(tag)).fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.ContentDescription)!!.joinToString(" ")

    @Test
    fun `retards et avances alternes - un seul separateur, l'heure prevue barree est dite`() {
        val rows = listOf(MapScenario.passage(1, 13, 5), MapScenario.passage(2, 13, 20), MapScenario.passage(3, 13, 25), MapScenario.passage(4, 13, 50))
        // La course de 13:20 (12:20 UTC) a 16 minutes de retard : elle passe encore.
        val planned = MapScenario.now.plus(Duration.ofMinutes(20))
        val late = Departure(l1.lineRef, "0", "Beaudésert", "j", planned.plus(Duration.ofMinutes(16)), planned)
        show(
            SheetPassages.Loaded(DepartureBatch(manege.stopPointRef, now, listOf(late)), now),
            DayTimetable(MapScenario.day, loading = false, passages = rows, hour = 13),
        )
        compose.onAllNodes(hasTestTag(TIMETABLE_SEPARATOR_TAG)).assertCountEquals(1)
        assertTrue(description(timetableRowTag(2)), description(timetableRowTag(2)).contains("Heure prévue 13:20, barrée"))
        assertTrue(description(timetableRowTag(1)).startsWith("Passé. "))
    }

    @Test
    fun `passages en echec - Reessayer les relit`() {
        show(SheetPassages.Failed)
        compose.onNode(hasTestTag(PASSAGES_RETRY_TAG)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, retries)
    }
}
