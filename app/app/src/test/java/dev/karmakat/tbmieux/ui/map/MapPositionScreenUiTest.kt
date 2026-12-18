package dev.karmakat.tbmieux.ui.map

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.LocateFailure
import dev.karmakat.tbmieux.domain.LocateStatus
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.NearbyGroup
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.UserFix
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Écran de la carte isolé (état fourni, effets enregistrés) : boutons de position, liste « proches de vous », « + Trajet ». */
@RunWith(RobolectricTestRunner::class)
class MapPositionScreenUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val surface = FakeMapSurface()
    private val calls = mutableListOf<String>()
    private val tapped = mutableListOf<String>()

    private var busy = false
    private val actions get() = LocateActions(
        busy = busy,
        onLocate = { calls += "locate" },
        onOpenAppSettings = { calls += "app-settings" },
        onOpenLocationSettings = { calls += "location-settings" },
        onDismiss = { calls += "dismiss" },
        onClear = { calls += "clear" },
    )

    private fun show(state: MapUiState, pick: Boolean = false) {
        compose.setContent {
            MapScreen(
                state = state.copy(pickMode = pick, nearbyDetent = SheetDetent.Full),
                surface = surface,
                snackbarHostState = SnackbarHostState(),
                onBack = {},
                onQueryChange = {},
                onClearSearch = {},
                onSelectGroup = {},
                onStopTapped = { tapped += it },
                onCameraIdle = { _, _, _ -> },
                onCloseSheet = {},
                onSelectCouple = {},
                onToggleExpanded = {},
                onStar = {},
                onConfirmRemove = {},
                onDismissRemove = {},
                onRefresh = {},
                onChoose = {},
                onRetryLoad = {},
                onSetDetent = {},
                onDetentUp = {},
                onDetentDown = {},
                onToggleDetent = {},
                onCloseCourse = {},
                fullActions = FullSheetActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
                locateActions = actions,
                onAddToTrip = { calls += "add-trip" },
            )
        }
        compose.waitForIdle()
    }

    private val base = MapUiState(ready = true, stops = MapScenario.stops, now = MapScenario.now)
    private val here = UserFix(GeoPoint(44.8401, -0.6402), 25f)

    private fun nearby(name: String, ref: String, meters: Int) = NearbyGroup(name, ref, meters, listOf(l1), 1)

    @Test
    fun `le bouton Ma position appelle l'effet de localisation, decrit pour TalkBack, cible de 48 dp`() {
        show(base)
        compose.onNode(hasTestTag(MAP_LOCATE_TAG)).assertHasClickAction().assertIsEnabled().performClick()
        assertEquals(listOf("locate"), calls)
        val node = compose.onNode(hasTestTag(MAP_LOCATE_TAG)).fetchSemanticsNode()
        assertTrue(node.config.getOrNull(SemanticsProperties.ContentDescription)!!.first().startsWith("Ma position"))
        assertTrue(node.size.width >= with(androidx.compose.ui.unit.Density(1f)) { 48.dp.roundToPx() } - 1)
    }

    @Test
    fun `recherche en cours - bouton desactive mais decrit`() {
        show(base.copy(locate = LocateStatus.Locating))
        compose.onNode(hasTestTag(MAP_LOCATE_TAG)).assertIsNotEnabled()
        val description = compose.onNode(hasTestTag(MAP_LOCATE_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.first()
        assertEquals("Recherche de votre position en cours", description)
    }

    @Test
    fun `demande de permission en cours - bouton desactive, aucun second toucher`() {
        busy = true
        show(base)
        compose.onNode(hasTestTag(MAP_LOCATE_TAG)).assertIsNotEnabled()
        compose.onNode(hasTestTag(MAP_LOCATE_TAG)).performClick()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `resultat de permission - vide = interrompu (pas un refus), aucune accordee = refus, une accordee = acceptee`() {
        assertEquals(PermissionOutcome.Interrupted, permissionOutcome(emptyMap()))
        assertEquals(PermissionOutcome.Denied, permissionOutcome(mapOf("fine" to false, "coarse" to false)))
        assertEquals(PermissionOutcome.Granted, permissionOutcome(mapOf("fine" to false, "coarse" to true)))
    }

    @Test
    fun `messages d'echec - texte, actions adaptees (reglages, reessayer, fermer)`() {
        show(base.copy(locate = LocateStatus.Failed(LocateFailure.DeniedPermanently)))
        compose.onNodeWithText("réglages de l'application", substring = true).assertExists()
        compose.onNode(hasTestTag(MAP_LOCATE_RETRY_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(MAP_LOCATE_SETTINGS_TAG)).performClick()
        assertEquals(listOf("app-settings"), calls)
    }

    @Test
    fun `refus simple et position introuvable - Reessayer redemande, pas de lien vers les reglages`() {
        show(base.copy(locate = LocateStatus.Failed(LocateFailure.Denied)))
        compose.onNode(hasTestTag(MAP_LOCATE_SETTINGS_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(MAP_LOCATE_RETRY_TAG)).performClick()
        assertEquals(listOf("locate"), calls)
    }

    @Test
    fun `localisation desactivee - lien vers les reglages de localisation et Reessayer`() {
        show(base.copy(locate = LocateStatus.Failed(LocateFailure.Disabled)))
        compose.onNode(hasTestTag(MAP_LOCATE_SETTINGS_TAG)).performClick()
        compose.onNode(hasTestTag(MAP_LOCATE_RETRY_TAG)).performClick()
        assertEquals(listOf("location-settings", "locate"), calls)
    }

    @Test
    fun `liste proches de vous - une cible par nom d'arret, description TalkBack, toucher ouvre le bon arret`() {
        show(base.copy(userFix = here, userNearby = listOf(nearby("Manège", manege.stopPointRef, 12), nearby("Quinconces", MapScenario.quinconces.stopPointRef, 340))))
        compose.onNodeWithText("Arrêts proches de vous").assertExists()
        val description = compose.onNode(hasTestTag(mapUserNearbyTag(manege.stopPointRef))).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.ContentDescription)!!.joinToString(" ")
        assertEquals("Manège, à 12 mètres, lignes 1", description)
        compose.onNode(hasTestTag(mapUserNearbyTag(MapScenario.quinconces.stopPointRef))).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(MapScenario.quinconces.stopPointRef), tapped)
        // La liste du centre de la carte n'est pas affichée en même temps.
        compose.onNode(hasTestTag(MAP_NEARBY_TAG)).assertDoesNotExist()
    }

    @Test
    fun `Effacer ma position - bouton dans la liste proches de vous, absent sans position`() {
        show(base.copy(userFix = here, userNearby = listOf(nearby("Manège", manege.stopPointRef, 12))))
        compose.onNode(hasTestTag(MAP_CLEAR_LOCATION_TAG)).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("clear"), calls)
        compose.onNodeWithText("Effacer ma position").assertExists()
    }

    @Test
    fun `sans position - pas de bouton Effacer ma position`() {
        show(base)
        compose.onNode(hasTestTag(MAP_CLEAR_LOCATION_TAG)).assertDoesNotExist()
    }

    @Test
    fun `aucun arret proche - message avec le rayon et la recherche par nom en alternative`() {
        show(base.copy(userFix = here, userNearby = emptyList()))
        compose.onNode(hasTestTag(MAP_USER_NEARBY_EMPTY_TAG)).assertExists()
        compose.onNodeWithText("Aucun arrêt à moins de 300 m", substring = true).assertExists()
    }

    @Test
    fun `arrets pas encore lus ou en echec - jamais Aucun arret a moins de 300 m`() {
        show(base.copy(ready = false, stops = emptyList(), userFix = here))
        compose.onNodeWithText("Chargement des arrêts", substring = true).assertExists()
        compose.onNode(hasTestTag(MAP_USER_NEARBY_EMPTY_TAG)).assertDoesNotExist()
    }

    @Test
    fun `chargement des arrets en echec - message d'indisponibilite et pas de faux aucun arret`() {
        show(base.copy(stops = emptyList(), loadFailed = true, userFix = here))
        compose.onNode(hasTestTag(MAP_USER_NEARBY_UNAVAILABLE_TAG)).assertExists()
        compose.onNodeWithText("Aucun arrêt à moins de", substring = true).assertDoesNotExist()
    }

    @Test
    fun `fiche ouverte - la liste proches de vous est remplacee par la fiche`() {
        show(base.copy(userFix = here, userNearby = listOf(nearby("Manège", manege.stopPointRef, 12)), sheet = StopSheet(manege)))
        compose.onNode(hasTestTag(MAP_USER_NEARBY_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(MAP_SHEET_TAG)).assertExists()
    }

    /** Texte visible d'un bouton (ce que l'utilisateur voit et peut dire à Voice Access). */
    private fun visibleLabel(tag: String): String =
        compose.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode().let { node ->
            fun texts(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
                n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() + n.children.flatMap(::texts)
            texts(node).joinToString(" ")
        }

    @Test
    fun `position trouvee - annoncee a TalkBack par une zone vive polie, avec le nombre d'arrets`() {
        show(base.copy(userFix = here, userNearby = listOf(nearby("Manège", manege.stopPointRef, 12), nearby("Quinconces", MapScenario.quinconces.stopPointRef, 340))))
        val node = compose.onNode(hasTestTag(MAP_USER_FOUND_TAG)).fetchSemanticsNode()
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, node.config.getOrNull(SemanticsProperties.LiveRegion))
        assertEquals("Position trouvée : 2 arrêts à moins de 300 m.", node.config.getOrNull(SemanticsProperties.Text)!!.joinToString("") { it.text })
    }

    private fun sheetWithCouple() = StopSheet(
        stop = manege,
        couples = listOf(dev.karmakat.tbmieux.domain.Couple(dev.karmakat.tbmieux.domain.CoupleKey(l1.lineRef, "0"), l1, "Beaudésert")),
        selected = dev.karmakat.tbmieux.domain.CoupleKey(l1.lineRef, "0"),
        couplesReady = true,
    )

    @Test
    fun `+ Trajet - actif avec un couple, appelle l'effet, decrit avec la ligne et le sens`() {
        show(base.copy(sheet = sheetWithCouple()))
        compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("add-trip"), calls)
        val description = compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.first()
        assertEquals("+ Trajet : ajouter cet arrêt à un nouveau trajet, ligne 1, direction Beaudésert", description)
        // Voice Access : le nom accessible contient le libellé visible.
        assertTrue(description.contains(visibleLabel(MAP_ADD_TRIP_TAG)))
    }

    @Test
    fun `+ Trajet - sans couple (aucun sens choisi), desactive avec une explication accessible`() {
        show(base.copy(sheet = StopSheet(manege, couplesReady = true)))
        compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).assertIsNotEnabled()
        compose.onNodeWithText("Choisissez d'abord un sens", substring = true).assertExists()
        val description = compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.first()
        assertEquals("+ Trajet : ajouter cet arrêt à un nouveau trajet", description)
        assertTrue(description.contains(visibleLabel(MAP_ADD_TRIP_TAG)))
        assertTrue(calls.isEmpty())
    }

    private fun courseState() = base.copy(
        sheet = sheetWithCouple().copy(course = dev.karmakat.tbmieux.domain.CourseView(dev.karmakat.tbmieux.domain.ScheduledPassage(1, 0, 8 * 3600, "Beaudésert"), loading = false, unavailable = true)),
    )

    @Test
    fun `Ajouter a un trajet - dans le detail d'une course, nom accessible commencant par le libelle visible`() {
        show(courseState())
        compose.onNode(hasTestTag(COURSE_ADD_TRIP_TAG)).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("add-trip"), calls)
        val description = compose.onNode(hasTestTag(COURSE_ADD_TRIP_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.first()
        assertEquals("Ajouter à un trajet : cet arrêt, ligne 1, direction Beaudésert", description)
        assertTrue(description.contains(visibleLabel(COURSE_ADD_TRIP_TAG)))
    }

    @Test
    fun `Ajouter a un trajet - absent du detail d'une course en mode choisir un arret`() {
        show(courseState(), pick = true)
        compose.onNode(hasTestTag(COURSE_PANEL_TAG)).assertExists()
        compose.onNode(hasTestTag(COURSE_ADD_TRIP_TAG)).assertDoesNotExist()
    }

    @Test
    fun `+ Trajet - absent en mode choisir un arret`() {
        show(base.copy(sheet = sheetWithCouple()), pick = true)
        compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).assertDoesNotExist()
    }
}
