package dev.karmakat.tbmieux.ui.trips

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.domain.LineStop
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.ServedLines
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Grille de lignes (specs/10) : ouverture depuis le champ, sélection, bouton, filtre, avertissement, fermeture. */
@RunWith(RobolectricTestRunner::class)
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class TripLineGridUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val tramA = LineSummary("ref:A", "A", "Tram A")
    private val l1 = LineSummary("ref:1", "1", "Lianes 1")
    private val l34 = LineSummary("ref:34", "34", "Locale 34")
    private val n1 = LineSummary("ref:N1", "N1", "TBNight N1")
    private val arena = LineSummary("ref:Arena", "Arena", "Navette Arena")
    private val navette = LineSummary("ref:100", "100")
    private val lines = listOf(tramA, l1, l34, n1, arena, navette)
    private val colors = (lines - navette).associate { it.lineRef to RouteColors("00B1EB", "FFFFFF") } + (navette.lineRef to RouteColors(null, null))
    private val manege = LineStop("S1", "Manège")

    private class Calls {
        val lines = mutableListOf<LineSummary>()
        var refreshServed = 0
    }

    private fun show(form: StepForm, calls: Calls) {
        val actions = TripEditActions(selectLine = { calls.lines += it }, refreshServedLines = { calls.refreshServed++ })
        compose.setContent { TBMieuxTheme { TripEditScreen(TripEditUiState(form = form), actions) } }
    }

    private fun baseForm(served: ServedLines? = null, line: LineSummary? = null) =
        StepForm(itineraryIndex = 0, lines = lines, routeColors = colors, served = served, line = line, board = if (served != null) manege else null)

    private fun click(text: String) = compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    private fun cell(line: LineSummary) = compose.onNode(hasTestTag(lineGridCellTag(line.lineRef)))
    private fun clickCell(line: LineSummary) = cell(line).performSemanticsAction(SemanticsActions.OnClick)
    private fun clickTag(tag: String) = compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
    private fun scrollTo(tag: String) = compose.onNode(hasTestTag(LINE_GRID_TAG)).performScrollToNode(hasTestTag(tag))
    private fun open() { click("Ligne"); compose.waitForIdle() }

    @Test
    fun `toucher le champ Ligne ouvre la grille et lit les lignes de l'arret`() {
        val calls = Calls()
        show(baseForm(), calls)
        compose.onNode(hasTestTag(LINE_GRID_TAG)).assertDoesNotExist()
        open()
        compose.onNode(hasTestTag(LINE_GRID_TAG)).assertExists()
        compose.onNodeWithText("Choisir la ligne").assertExists()
        assertEquals(1, calls.refreshServed)
    }

    @Test
    fun `clic sur une pastille puis sur le bouton appelle selectLine avec la ligne`() {
        val calls = Calls()
        show(baseForm(), calls)
        open()
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assert(hasText("Choisir une ligne"))
        clickCell(l34)
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assertIsEnabled().assert(hasText("Choisir la ligne 34"))
        // Toucher la pastille ne choisit pas encore.
        assertTrue(calls.lines.isEmpty())
        clickTag(LINE_GRID_CONFIRM_TAG)
        assertEquals(listOf(l34), calls.lines)
        compose.onNode(hasTestTag(LINE_GRID_TAG)).assertDoesNotExist()
    }

    @Test
    fun `changer de pastille deplace la selection et le bouton suit`() {
        val calls = Calls()
        show(baseForm(), calls)
        open()
        clickCell(l34)
        clickCell(tramA)
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assert(hasText("Choisir la ligne A"))
        cell(tramA).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "sélectionnée"))
        cell(l34).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        clickTag(LINE_GRID_CONFIRM_TAG)
        assertEquals(listOf(tramA), calls.lines)
    }

    @Test
    fun `TalkBack - Ligne 34, bus, selectionnee, bouton`() {
        show(baseForm(), Calls())
        open()
        cell(l34).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Ligne 34, bus")))
        cell(l34).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button))
        cell(tramA).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Ligne A, tram")))
        scrollTo(lineGridCellTag(n1.lineRef))
        cell(n1).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Ligne N1, bus de nuit")))
        clickCell(l34)
        cell(l34).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "sélectionnée"))
        // Annonce complète « Ligne 34, bus, sélectionnée, bouton » : description + état + rôle, une seule cible.
        val node = cell(l34).fetchSemanticsNode().config
        val spoken = listOf(
            node[SemanticsProperties.ContentDescription].joinToString(),
            node[SemanticsProperties.StateDescription],
            if (node[SemanticsProperties.Role] == androidx.compose.ui.semantics.Role.Button) "bouton" else "?",
        ).joinToString(", ")
        assertEquals("Ligne 34, bus, sélectionnée, bouton", spoken)
    }

    @Test
    fun `la pastille choisie porte une coche et son anneau ne change pas sa taille`() {
        show(baseForm(), Calls())
        open()
        val before = cell(l34).fetchSemanticsNode().size
        assertEquals(0, compose.onAllNodes(hasTestTag(LINE_GRID_CHECK_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
        clickCell(l34)
        // Coche visible sur la pastille choisie seulement (pas la couleur seule).
        assertEquals(1, compose.onAllNodes(hasTestTag(LINE_GRID_CHECK_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(before, cell(l34).fetchSemanticsNode().size)
        clickCell(tramA)
        assertEquals(1, compose.onAllNodes(hasTestTag(LINE_GRID_CHECK_TAG), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(before, cell(l34).fetchSemanticsNode().size)
    }

    @Test
    fun `une pastille estompee reste touchable, bouton de fermeture d'au moins 48 dp`() {
        val calls = Calls()
        show(baseForm(served = ServedLines(manege, setOf(l34.lineRef))), calls)
        open()
        clickTag(LINE_GRID_FILTER_ALL_TAG)
        // Estompée (alpha) mais ni désactivée ni bloquante : elle garde son action de clic et se sélectionne comme les autres.
        // (L'injection de toucher réel ne passe pas la fenêtre de la feuille sous Robolectric : on passe par l'action sémantique.)
        cell(l1).assertIsEnabled().assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
        clickCell(l1)
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assertIsEnabled().assert(hasText("Choisir la ligne 1"))
        compose.onNode(hasTestTag(LINE_GRID_CLOSE_TAG)).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `la sélection masquée par le filtre est abandonnée`() {
        show(baseForm(served = ServedLines(manege, setOf(l34.lineRef))), Calls())
        open()
        clickTag(LINE_GRID_FILTER_ALL_TAG)
        clickCell(l1)
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assertIsEnabled()
        clickTag(LINE_GRID_FILTER_SERVED_TAG)
        compose.waitForIdle()
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assertIsNotEnabled().assert(hasText("Choisir une ligne"))
        compose.onNode(hasTestTag(LINE_GRID_WARNING_TAG)).assertDoesNotExist()
    }

    @Test
    fun `pendant la lecture des lignes de l'arret la grille attend au lieu de montrer toutes les lignes`() {
        val form = baseForm().copy(board = manege, servedLoading = true)
        show(form, Calls())
        open()
        compose.onNode(hasTestTag(LINE_GRID_LOADING_TAG)).assertExists()
        compose.onNode(hasTestTag(LINE_GRID_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(LINE_GRID_FILTER_ALL_TAG)).assertDoesNotExist()
    }

    @Test
    fun `sections en titres, lignes sans couleur masquees, pastilles d'au moins 48 dp`() {
        show(baseForm(), Calls())
        open()
        for (title in listOf("Tram", "Bus", "Bus de nuit", "Autres")) {
            val heading = hasText(title) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
            compose.onNode(hasTestTag(LINE_GRID_TAG)).performScrollToNode(heading)
            compose.onNode(heading).assertExists()
        }
        scrollTo(lineGridCellTag(arena.lineRef))
        cell(navette).assertDoesNotExist()
        cell(l1).assertExists().assertWidthIsAtLeast(48.dp)
        cell(arena).assertExists()
    }

    @Test
    fun `avec un arret choisi - Lignes de l'arret par defaut, Toutes les lignes estompe les autres et avertit`() {
        val calls = Calls()
        show(baseForm(served = ServedLines(manege, setOf(l34.lineRef, tramA.lineRef))), calls)
        open()
        cell(l34).assertExists()
        cell(tramA).assertExists()
        cell(l1).assertDoesNotExist()
        cell(arena).assertDoesNotExist()
        compose.onNode(hasTestTag(LINE_GRID_FILTER_SERVED_TAG)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        // Toutes les lignes : les autres reviennent, estompées mais choisissables.
        clickTag(LINE_GRID_FILTER_ALL_TAG)
        cell(l1).assertExists().assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Ligne 1, bus, ne dessert pas l'arrêt")))
        compose.onNode(hasTestTag(LINE_GRID_WARNING_TAG)).assertDoesNotExist()
        clickCell(l34)
        compose.onNode(hasTestTag(LINE_GRID_WARNING_TAG)).assertDoesNotExist()
        clickCell(l1)
        compose.onNode(hasTestTag(LINE_GRID_WARNING_TAG)).assert(hasText("La ligne 1 ne dessert pas l'arrêt « Manège »."))
        // Le bouton reste actif : le choix d'une ligne non desservie est permis.
        compose.onNode(hasTestTag(LINE_GRID_CONFIRM_TAG)).assertIsEnabled()
        clickTag(LINE_GRID_CONFIRM_TAG)
        assertEquals(listOf(l1), calls.lines)
    }

    @Test
    fun `revenir a Lignes de l'arret retire les autres lignes`() {
        show(baseForm(served = ServedLines(manege, setOf(l34.lineRef))), Calls())
        open()
        clickTag(LINE_GRID_FILTER_ALL_TAG)
        cell(l1).assertExists()
        clickTag(LINE_GRID_FILTER_SERVED_TAG)
        cell(l1).assertDoesNotExist()
        cell(l34).assertExists()
    }

    @Test
    fun `sans arret choisi, pas de filtre ni d'avertissement`() {
        show(baseForm(served = null), Calls())
        open()
        compose.onNode(hasTestTag(LINE_GRID_FILTER_SERVED_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(LINE_GRID_FILTER_ALL_TAG)).assertDoesNotExist()
        clickCell(l1)
        compose.onNode(hasTestTag(LINE_GRID_WARNING_TAG)).assertDoesNotExist()
    }

    @Test
    fun `le bouton de fermeture ferme sans rien choisir`() {
        val calls = Calls()
        show(baseForm(), calls)
        open()
        clickCell(l34)
        clickTag(LINE_GRID_CLOSE_TAG)
        compose.waitForIdle()
        compose.onNode(hasTestTag(LINE_GRID_TAG)).assertDoesNotExist()
        assertTrue(calls.lines.isEmpty())
    }

    @Test
    fun `Retour ferme la grille sans rien choisir`() {
        val calls = Calls()
        show(baseForm(), calls)
        open()
        compose.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
        compose.waitForIdle()
        compose.onNode(hasTestTag(LINE_GRID_TAG)).assertDoesNotExist()
        assertTrue(calls.lines.isEmpty())
    }

    @Test
    fun `apres le choix le champ montre la pastille, Ligne 34 Bus et Changer, et rouvre la grille`() {
        val calls = Calls()
        show(baseForm(line = l34), calls)
        val field = compose.onNode(hasText("Ligne 34 · Bus") and hasClickAction())
        field.assertExists()
        // Une seule annonce : l'action « Changer de ligne » remplace le mot « Changer », qui n'est pas lu en plus.
        field.assert(SemanticsMatcher("onClickLabel") {
            (if (SemanticsActions.OnClick in it.config) it.config[SemanticsActions.OnClick].label else null) == "Changer de ligne"
        })
        compose.onNode(hasText("Changer"), useUnmergedTree = true).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.InvisibleToUser))
        field.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasTestTag(LINE_GRID_TAG)).assertExists()
        assertEquals(1, calls.refreshServed)
    }

    @Test
    fun `le champ Ligne propose Choisir tant que rien n'est choisi, et reste inactif pendant le chargement`() {
        show(StepForm(itineraryIndex = 0, lines = null), Calls())
        compose.onNodeWithText("Chargement…").assertExists()
        compose.onNode(hasText("Ligne")).assertIsNotEnabled()
    }
}
