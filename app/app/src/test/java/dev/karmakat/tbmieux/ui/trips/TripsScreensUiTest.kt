package dev.karmakat.tbmieux.ui.trips

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Câblage des rappels de la liste « Mes trajets » (Compose sous Robolectric, écran de 320 px : actions sémantiques). */
@RunWith(RobolectricTestRunner::class)
class TripsScreensUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun trip(id: Long, name: String) = Trip(
        id, name, 0,
        listOf(Itinerary(listOf(Step("L1", "1", "A", "Manège", "0", "MERIGNAC", "B", "Quinconces", 0)))),
        ActivationRange.morning(),
    )

    private class Calls {
        var back = 0
        var create = 0
        val opened = mutableListOf<Long>()
        val details = mutableListOf<Long>()
        val moves = mutableListOf<Pair<Long, Int>>()
    }

    private fun show(state: TripsUiState, calls: Calls) {
        compose.setContent {
            TBMieuxTheme {
                TripsScreen(
                    state, onBack = { calls.back++ }, onCreate = { calls.create++ },
                    onOpenTrip = { calls.opened += it }, onOpenDetail = { calls.details += it }, onMove = { id, d -> calls.moves += id to d },
                )
            }
        }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun `liste vide - message d'etat vide et bouton Creer`() {
        val calls = Calls()
        show(TripsUiState(loading = false), calls)
        compose.onNodeWithText("Aucun trajet pour l'instant").assertExists()
        click("+ Créer un trajet")
        assertEquals(1, calls.create)
    }

    @Test
    fun `toucher un trajet appelle l'ouverture avec son identifiant`() {
        val calls = Calls()
        show(TripsUiState(loading = false, trips = listOf(trip(7, "Aller travail"), trip(8, "Retour"))), calls)
        compose.onNode(hasTestTag(tripCardTag(8))).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(8L), calls.opened)
    }

    @Test
    fun `Monter et Descendre appellent le rappel avec le sens du deplacement`() {
        val calls = Calls()
        show(TripsUiState(loading = false, trips = listOf(trip(7, "Aller travail"), trip(8, "Retour"))), calls)
        compose.onNodeWithContentDescription("Descendre le trajet Aller travail").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("Monter le trajet Retour").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(7L to 1, 8L to -1), calls.moves)
    }

    @Test
    fun `la description de la carte porte nom, itineraires, plage et lignes`() {
        show(TripsUiState(loading = false, trips = listOf(trip(7, "Aller travail"))), Calls())
        compose.onNodeWithContentDescription(
            "Aller travail, 1 itinéraire, du lundi au vendredi, de 06:30 à 12:00, lignes 1. Appuyez pour modifier.",
        ).assertExists()
    }

    @Test
    fun `la description sans etape est grammaticale et plusieurs itineraires sont separes par un point-virgule`() {
        val empty = Trip(3, "Vide", 0, listOf(Itinerary(emptyList())), ActivationRange.morning())
        val two = trip(4, "Double").copy(
            itineraries = listOf(
                Itinerary(listOf(Step("L1", "1", "A", "Manège", "0", "X", "B", "Quinconces", 0), Step("L2", "2", "B", "Quinconces", "0", "X", "C", "Gambetta", 0))),
                Itinerary(listOf(Step("L3", "3", "A", "Manège", "0", "X", "C", "Gambetta", 0))),
            ),
        )
        show(TripsUiState(loading = false, trips = listOf(empty, two)), Calls())
        compose.onNodeWithContentDescription(
            "Vide, 1 itinéraire, du lundi au vendredi, de 06:30 à 12:00, aucune étape. Appuyez pour modifier.",
        ).assertExists()
        compose.onNodeWithContentDescription(
            "Double, 2 itinéraires, du lundi au vendredi, de 06:30 à 12:00, lignes 1, 2; 3. Appuyez pour modifier.",
        ).assertExists()
    }

    @Test
    fun `le bouton Creer un trajet fait au moins 48 dp`() {
        show(TripsUiState(loading = false), Calls())
        compose.onNodeWithText("+ Créer un trajet").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `un deplacement en echec affiche un message`() {
        show(TripsUiState(loading = false, trips = listOf(trip(7, "Aller travail")), moveFailed = true), Calls())
        compose.onNodeWithText("Le trajet n'a pas pu être déplacé. Réessayez.").assertExists()
    }

    @Test
    fun `lecture en echec - message a la place de la liste`() {
        show(TripsUiState(loading = false, failed = true), Calls())
        compose.onNodeWithText("Impossible de lire vos trajets.").assertExists()
    }
}
