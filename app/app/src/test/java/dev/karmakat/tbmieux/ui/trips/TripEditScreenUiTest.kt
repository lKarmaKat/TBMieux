package dev.karmakat.tbmieux.ui.trips

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.domain.END_OF_DAY
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import java.time.DayOfWeek
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Câblage des rappels de l'écran d'édition (Compose sous Robolectric : actions sémantiques, `assertExists` plutôt que `assertIsDisplayed`). */
@RunWith(RobolectricTestRunner::class)
class TripEditScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    private class Calls {
        val toggled = mutableListOf<DayOfWeek>()
        val starts = mutableListOf<LocalTime>()
        val ends = mutableListOf<LocalTime>()
        val shortcuts = mutableListOf<RangeShortcut>()
        val margins = mutableListOf<Int>()
        var retryLines = 0
        var retryStops = 0
        var retryLoad = 0
        var cancelForm = 0
    }

    private val step = Step("L1", "1", "S1", "Manège", "0", "MERIGNAC", "S2", "Quinconces", 0)

    private fun show(state: TripEditUiState, calls: Calls) {
        val actions = TripEditActions(
            toggleDay = { calls.toggled += it },
            setStart = { calls.starts += it },
            setEnd = { calls.ends += it },
            applyShortcut = { calls.shortcuts += it },
            selectMargin = { calls.margins += it },
            retryLines = { calls.retryLines++ },
            retryStops = { calls.retryStops++ },
            retryLoad = { calls.retryLoad++ },
            cancelStepForm = { calls.cancelForm++ },
        )
        compose.setContent { TBMieuxTheme { TripEditScreen(state, actions) } }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    private fun clickTag(tag: String) = compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun `toucher un jour appelle toggleDay et son etat est annonce`() {
        val calls = Calls()
        show(TripEditUiState(days = setOf(DayOfWeek.TUESDAY)), calls)
        compose.onNodeWithContentDescription("lundi").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("mardi").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), calls.toggled)
        compose.onNodeWithContentDescription("lundi")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "non sélectionné"))
        compose.onNodeWithContentDescription("mardi")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "sélectionné"))
    }

    @Test
    fun `valider le selecteur de debut appelle setStart avec l'heure affichee`() {
        val calls = Calls()
        show(TripEditUiState(start = LocalTime.of(7, 15), end = LocalTime.of(9, 45)), calls)
        clickTag("range_start")
        compose.onNodeWithText("Heure de début").assertExists()
        click("Valider")
        assertEquals(listOf(LocalTime.of(7, 15)), calls.starts)
        assertEquals(emptyList<LocalTime>(), calls.ends)
    }

    @Test
    fun `valider le selecteur de fin appelle setEnd et Annuler n'appelle rien`() {
        val calls = Calls()
        show(TripEditUiState(start = LocalTime.of(7, 15), end = LocalTime.of(9, 45)), calls)
        clickTag("range_end")
        click("Annuler")
        assertEquals(emptyList<LocalTime>(), calls.ends)
        clickTag("range_end")
        click("Valider")
        assertEquals(listOf(LocalTime.of(9, 45)), calls.ends)
    }

    @Test
    fun `une fin a 24h00 inchangee reste a 24h00 apres le selecteur`() {
        val calls = Calls()
        show(TripEditUiState(start = LocalTime.MIN, end = END_OF_DAY), calls)
        compose.onNodeWithText("24:00").assertExists()
        clickTag("range_end")
        click("Valider")
        assertEquals(listOf(END_OF_DAY), calls.ends)
    }

    @Test
    fun `les raccourcis Matin, Soir et Toute la journee appellent applyShortcut`() {
        val calls = Calls()
        show(TripEditUiState(), calls)
        click("Matin")
        click("Soir")
        click("Toute la journée")
        assertEquals(listOf(RangeShortcut.Morning, RangeShortcut.Evening, RangeShortcut.AllDay), calls.shortcuts)
    }

    @Test
    fun `un champ d'heure porte sa description une seule fois, sur le champ cliquable lui-meme`() {
        show(TripEditUiState(start = LocalTime.of(6, 30), end = LocalTime.of(12, 0)), Calls())
        compose.onAllNodes(hasContentDescription("Heure de début : 06:30")).assertCountEquals(1)
        compose.onAllNodes(hasContentDescription("Heure de fin : 12:00")).assertCountEquals(1)
        compose.onNode(hasTestTag("range_start")).assert(hasContentDescription("Heure de début : 06:30"))
        compose.onNode(hasTestTag("range_start")).assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
    }

    @Test
    fun `la marge est masquee a la premiere etape et choisie par la liste ensuite`() {
        val calls = Calls()
        // 1re étape : pas de champ de marge.
        show(TripEditUiState(itineraries = listOf(emptyList()), form = StepForm(itineraryIndex = 0)), calls)
        compose.onNodeWithText("Marge de marche avant cette étape").assertDoesNotExist()
    }

    @Test
    fun `a partir de la deuxieme etape la marge se choisit et appelle selectMargin`() {
        val calls = Calls()
        show(TripEditUiState(itineraries = listOf(listOf(step)), form = StepForm(itineraryIndex = 0)), calls)
        click("Marge de marche avant cette étape")
        compose.onNodeWithText("Choisir la marge de marche").assertExists()
        click("5 min")
        assertEquals(listOf(5), calls.margins)
    }

    @Test
    fun `Reessayer des lignes appelle retryLines`() {
        val calls = Calls()
        show(TripEditUiState(form = StepForm(itineraryIndex = 0, linesFailed = true)), calls)
        compose.onNodeWithText("Impossible de lire les lignes du référentiel.").assertExists()
        compose.onNodeWithText("Réessayer").assertHeightIsAtLeast(48.dp)
        click("Réessayer")
        assertEquals(1, calls.retryLines)
        assertEquals(0, calls.retryStops)
    }

    @Test
    fun `Reessayer des arrets appelle retryStops`() {
        val calls = Calls()
        show(TripEditUiState(form = StepForm(itineraryIndex = 0, stopsFailed = true)), calls)
        compose.onNodeWithText("Impossible de lire les arrêts de cette ligne.").assertExists()
        compose.onNodeWithText("Réessayer").assertHeightIsAtLeast(48.dp)
        click("Réessayer")
        assertEquals(1, calls.retryStops)
        assertEquals(0, calls.retryLines)
    }

    @Test
    fun `Annuler dans le formulaire d'etape appelle cancelStepForm`() {
        val calls = Calls()
        show(TripEditUiState(form = StepForm(itineraryIndex = 0)), calls)
        compose.onNodeWithText("Annuler").assertHeightIsAtLeast(48.dp)
        click("Annuler")
        assertEquals(1, calls.cancelForm)
    }

    @Test
    fun `lecture du trajet en echec - message distinct de trajet inexistant et Reessayer appelle retryLoad`() {
        val calls = Calls()
        show(TripEditUiState(isNew = false, loadFailed = true), calls)
        compose.onNodeWithText("Impossible de lire ce trajet.").assertExists()
        compose.onNodeWithText("Ce trajet n'existe plus.").assertDoesNotExist()
        compose.onNodeWithText("Réessayer").assertHeightIsAtLeast(48.dp)
        click("Réessayer")
        assertEquals(1, calls.retryLoad)
    }

    @Test
    fun `les boutons des dialogues font au moins 48 dp`() {
        show(TripEditUiState(isNew = false), Calls())
        clickTag("range_start")
        compose.onNodeWithText("Valider").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Annuler").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `les puces des erreurs viennent de strings xml`() {
        show(TripEditUiState(showErrors = true), Calls())
        compose.onNodeWithText("• Donnez un nom au trajet.").assertExists()
    }
}
