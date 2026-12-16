package dev.karmakat.tbmieux.ui.add

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.karmakat.tbmieux.domain.DirectionOption
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Câblage de la voie « par ligne » de E2 : chaque élément cliqué appelle son rappel (Compose sous Robolectric). */
@RunWith(RobolectricTestRunner::class)
class AddByLineUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val l1 = LineSummary("L1", "1")
    private val east = DirectionOption("1", "ARTIGUES BLANCHERIE")
    private val stops = listOf(LineStop("S1", "Manège"), LineStop("S2", "Manège"), LineStop("S3", "Quinconces"))

    private class Calls {
        val modes = mutableListOf<AddMode>()
        val lines = mutableListOf<LineSummary>()
        val directions = mutableListOf<DirectionOption>()
        val stops = mutableListOf<LineStop>()
        var filter = ""
        var retry = 0
    }

    private fun show(state: AddFavoriteUiState, calls: Calls) {
        compose.setContent {
            TBMieuxTheme {
                AddFavoriteScreen(
                    state = state, snackbarHostState = SnackbarHostState(), onBack = {}, onQueryChange = {}, onSelectGroup = {},
                    onSelectStopPoint = {}, onSelectLine = {}, onSelectDirection = {}, onConfirm = {}, onRetryDirections = {},
                    onAcknowledgeChange = {}, onRetryDownload = {},
                    onSetMode = { calls.modes += it },
                    onRetryLines = { calls.retry++ },
                    onSelectListLine = { calls.lines += it },
                    onSelectLineDirection = { calls.directions += it },
                    onLineStopFilter = { calls.filter = it },
                    onSelectLineStop = { calls.stops += it },
                )
            }
        }
    }

    @Test
    fun `le choix de la voie - Par ligne puis Par arret appellent le rappel`() {
        val calls = Calls()
        show(AddFavoriteUiState(referentielEmpty = false), calls)
        compose.onNodeWithText("Par arrêt").assertIsDisplayed()
        // Action d'accessibilité OnClick : les deux boutons se chevauchent d'un pixel sur l'écran de 320 px de Robolectric.
        compose.onNodeWithText("Par ligne").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Par arrêt").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(AddMode.ByLine, AddMode.ByStop), calls.modes)
    }

    @Test
    fun `liste des lignes - un appui sur une ligne appelle le rappel`() {
        val calls = Calls()
        show(AddFavoriteUiState(referentielEmpty = false, mode = AddMode.ByLine, lines = LinesListState.Loaded(listOf(l1, LineSummary("L10", "10")))), calls)
        compose.onNodeWithText("Ligne 10").assertIsDisplayed()
        compose.onNodeWithText("Ligne 1").performClick()
        assertEquals(listOf(l1), calls.lines)
    }

    @Test
    fun `liste des lignes en erreur - le bouton Reessayer relance`() {
        val calls = Calls()
        show(AddFavoriteUiState(referentielEmpty = false, mode = AddMode.ByLine, lines = LinesListState.Error), calls)
        compose.onNodeWithText("Impossible de lire la liste des lignes.").assertIsDisplayed()
        compose.onNodeWithText("Réessayer").performClick()
        assertEquals(1, calls.retry)
    }

    @Test
    fun `directions - libelles lisibles et appui qui appelle le rappel`() {
        val calls = Calls()
        val step = AddStep.LineDirections(l1, listOf(DirectionOption("0", "MERIGNAC BEAUDESERT"), east))
        show(AddFavoriteUiState(referentielEmpty = false, mode = AddMode.ByLine, stack = listOf(AddStep.Search, step)), calls)
        compose.onNodeWithText("Direction MERIGNAC BEAUDESERT").assertIsDisplayed()
        compose.onNodeWithText("Direction ARTIGUES BLANCHERIE").performClick()
        assertEquals(listOf(east), calls.directions)
    }

    @Test
    fun `arrets - note sur l'ordre, jamais de numerotation, appui qui appelle le rappel`() {
        val calls = Calls()
        val step = AddStep.LineStops(l1, east, stops, ordered = true, hints = mapOf("S1" to "Quinconces", "S2" to "Mériadeck"))
        show(AddFavoriteUiState(referentielEmpty = false, mode = AddMode.ByLine, stack = listOf(AddStep.Search, AddStep.LineDirections(l1, listOf(east)), step)), calls)
        compose.onNodeWithText("dans l'ordre du parcours", substring = true).assertIsDisplayed()
        compose.onNodeWithText("sur 2", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Vers Quinconces").assertIsDisplayed()
        compose.onNodeWithText("Vers Mériadeck").assertIsDisplayed()
        compose.onNodeWithText("Quinconces").performClick()
        assertEquals(listOf(stops[2]), calls.stops)
    }

    @Test
    fun `arrets - la saisie du filtre appelle le rappel et la liste filtree est affichee`() {
        val calls = Calls()
        val step = AddStep.LineStops(l1, east, stops, filter = "quin")
        show(AddFavoriteUiState(referentielEmpty = false, mode = AddMode.ByLine, stack = listOf(AddStep.Search, step)), calls)
        compose.onNodeWithText("Manège").assertDoesNotExist()
        compose.onNodeWithText("Quinconces").assertIsDisplayed()
        compose.onNodeWithText("Filtrer les arrêts").performTextInput("x")
        assertEquals("xquin", calls.filter)
    }

    @Test
    fun `arrets - la description TalkBack des homonymes dit vers quel arret ils vont`() {
        val calls = Calls()
        val step = AddStep.LineStops(l1, east, stops, ordered = true, hints = mapOf("S1" to "Quinconces", "S2" to "Mériadeck"))
        show(AddFavoriteUiState(referentielEmpty = false, mode = AddMode.ByLine, stack = listOf(AddStep.Search, step)), calls)
        compose.onNodeWithContentDescription("Manège, ligne 1, vers Quinconces").assertIsDisplayed()
        compose.onNodeWithContentDescription("Manège, ligne 1, vers Mériadeck").assertIsDisplayed()
        compose.onNodeWithContentDescription("Quinconces, ligne 1").assertIsDisplayed()
    }
}
