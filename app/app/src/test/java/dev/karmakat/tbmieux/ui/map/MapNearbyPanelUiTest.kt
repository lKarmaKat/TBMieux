package dev.karmakat.tbmieux.ui.map

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.karmakat.tbmieux.domain.CameraPadding
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.NearbyGroup
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.UserFix
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Volet des arrêts proches (C6) : l'écran de la carte seul, l'état vit dans le test (les rappels le modifient comme le fait le modèle
 * de vue). Câblage complet avec la vraie activité : `MapNearbyPanelWiringTest`.
 */
@RunWith(RobolectricTestRunner::class)
class MapNearbyPanelUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val surface = FakeMapSurface()
    private val here = UserFix(GeoPoint(44.8401, -0.6402), 25f)
    private val covers = mutableListOf<CameraPadding>()
    private val tapped = mutableListOf<String>()
    private val locates = mutableListOf<String>()
    private val clears = mutableListOf<String>()
    private val refreshTaps = mutableListOf<String>()
    private val passageTaps = mutableListOf<Triple<String, dev.karmakat.tbmieux.domain.CoupleKey, String?>>()
    private var state by mutableStateOf(MapUiState(ready = true, stops = MapScenario.stops, now = MapScenario.now))

    private fun group(name: String, ref: String, meters: Int) = NearbyGroup(name, ref, meters, listOf(l1), 1)

    private fun show(initial: MapUiState = state, fontScale: Float = 1f) {
        state = initial
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale)) {
            MapScreen(
                state = state,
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
                locateActions = LocateActions(onLocate = { locates += "locate" }),
                nearbyActions = NearbyActions(
                    onSetDetent = { state = state.copy(nearbyDetent = it) },
                    onToggle = { state = state.copy(nearbyDetent = state.nearbyDetent.cycle()) },
                    onCoverChanged = { covers += it },
                    onClearLocation = { clears += "clear" },
                    onOpenPassage = { g, k, j -> passageTaps += Triple(g, k, j) },
                    onRefreshGroup = { refreshTaps += it },
                ),
            )
            }
        }
        compose.waitForIdle()
    }

    private fun withNearby(n: Int) = state.copy(
        userFix = here,
        userNearby = (1..n).map { group("Arrêt $it", "ref$it", it * 50) },
    )

    private fun node(tag: String) = compose.onNode(hasTestTag(tag))

    private fun bounds(tag: String) = node(tag).fetchSemanticsNode().boundsInRoot

    private fun density() = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density

    private fun screenDp() = node(MAP_SCREEN_TAG).fetchSemanticsNode().size.height / density()

    private fun panelDp() = bounds(MAP_PANEL_TAG).height / density()

    private fun description(tag: String) = node(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.joinToString(" ")

    private fun stateDescription(tag: String) = node(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun `ouverture au cran reduit - 88 dp, pastille et bouton, pas de liste`() {
        show(withNearby(3))
        assertEquals(88f, panelDp(), 0.5f)
        node(MAP_PANEL_PILL_TAG).assertExists()
        node(MAP_PANEL_TOGGLE_TAG).assertExists()
        node(MAP_USER_NEARBY_TAG).assertDoesNotExist()
        node(MAP_NEARBY_TAG).assertDoesNotExist()
    }

    @Test
    fun `pastille - pluriel, singulier et zero, texte et description`() {
        show(withNearby(3))
        compose.onNodeWithText("3 arrêts proches ▲", useUnmergedTree = true).assertExists()
        assertEquals("3 arrêts à moins de 600 m.", description(MAP_PANEL_PILL_TAG))
        state = withNearby(1)
        compose.waitForIdle()
        compose.onNodeWithText("1 arrêt proche ▲", useUnmergedTree = true).assertExists()
        state = withNearby(0)
        compose.waitForIdle()
        compose.onNodeWithText("Aucun arrêt proche ▲", useUnmergedTree = true).assertExists()
        assertEquals("Aucun arrêt à moins de 600 m de votre position.", description(MAP_PANEL_PILL_TAG))
        // Arrêts pas encore lus : jamais « Aucun arrêt proche ».
        state = state.copy(ready = false, stops = emptyList(), userNearby = emptyList())
        compose.waitForIdle()
        compose.onNodeWithText("Arrêts proches ▲", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `sans position - la pastille compte les arrets autour du centre de la carte`() {
        show(state.copy(nearby = dev.karmakat.tbmieux.domain.nearbyCenterGroups(MapScenario.stops, GeoPoint(44.8401, -0.6402), 2)))
        compose.onNodeWithText("2 arrêts proches ▲", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `ouvrir le volet a mi-hauteur - la liste apparait`() {
        show(withNearby(3))
        node(MAP_PANEL_TOGGLE_TAG).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(SheetDetent.Half, state.nearbyDetent)
        assertEquals(screenDp() * 0.45f, panelDp(), 1f)
        node(MAP_USER_NEARBY_TAG).assertExists()
        node(MAP_PANEL_PILL_TAG).assertDoesNotExist()
        compose.onNodeWithText("Arrêts proches de vous").assertExists()
    }

    @Test
    fun `bouton haut-bas - enchaine les crans, TalkBack annonce l'action et l'etat`() {
        show(withNearby(3))
        assertEquals("Agrandir le volet des arrêts proches", description(MAP_PANEL_TOGGLE_TAG))
        assertEquals("Volet réduit", stateDescription(MAP_PANEL_TOGGLE_TAG))
        node(MAP_PANEL_TOGGLE_TAG).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(SheetDetent.Half, state.nearbyDetent)
        assertEquals("Volet à mi-hauteur", stateDescription(MAP_PANEL_TOGGLE_TAG))
        node(MAP_PANEL_TOGGLE_TAG).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(SheetDetent.Full, state.nearbyDetent)
        assertEquals("Réduire le volet des arrêts proches", description(MAP_PANEL_TOGGLE_TAG))
        assertEquals("Volet en plein écran", stateDescription(MAP_PANEL_TOGGLE_TAG))
        assertTrue(panelDp() > screenDp() * 0.45f)
        node(MAP_PANEL_TOGGLE_TAG).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(SheetDetent.Collapsed, state.nearbyDetent)
        assertEquals(88f, panelDp(), 0.5f)
        // Jamais fermé : le volet est toujours là.
        node(MAP_PANEL_TAG).assertExists()
    }

    @Test
    fun `le bouton et la pastille sont des cibles d'au moins 48 dp`() {
        show(withNearby(3))
        val d = density()
        assertTrue(bounds(MAP_PANEL_TOGGLE_TAG).height / d >= 47.5f && bounds(MAP_PANEL_TOGGLE_TAG).width / d >= 47.5f)
        assertTrue(bounds(MAP_PANEL_PILL_TAG).height / d >= 47.5f)
    }

    @Test
    fun `Ma position flotte au-dessus du volet et suit sa hauteur`() {
        show(withNearby(3))
        val collapsedTop = bounds(MAP_PANEL_TAG).top
        assertTrue("bouton au-dessus du volet", bounds(MAP_LOCATE_TAG).bottom <= collapsedTop + 0.5f)
        val locateCollapsed = bounds(MAP_LOCATE_TAG).top
        state = state.copy(nearbyDetent = SheetDetent.Half)
        compose.waitForIdle()
        assertTrue("monte avec le volet", bounds(MAP_LOCATE_TAG).top < locateCollapsed)
        assertTrue(bounds(MAP_LOCATE_TAG).bottom <= bounds(MAP_PANEL_TAG).top + 0.5f)
        // Toujours utilisable à chaque cran.
        node(MAP_LOCATE_TAG).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("locate"), locates)
    }

    @Test
    fun `la marge de camera rapportee est la zone masquee - hauteur du volet, cran par cran`() {
        show(withNearby(3))
        val heights = PanelHeights.of(screenDp(), 0f)
        assertEquals(heights.collapsed, covers.last().bottomDp, 0.5f)
        assertEquals(NEARBY_TOP_COVER.value, covers.last().topDp, 0.5f)
        state = state.copy(nearbyDetent = SheetDetent.Half)
        compose.waitForIdle()
        assertEquals(heights.half, covers.last().bottomDp, 0.5f)
        assertEquals(panelDp(), covers.last().bottomDp, 1f)
        state = state.copy(nearbyDetent = SheetDetent.Full)
        compose.waitForIdle()
        assertEquals(heights.full, covers.last().bottomDp, 0.5f)
        assertEquals(panelDp(), covers.last().bottomDp, 1f)
        // Une seule valeur par cran : pas de rafale pendant l'animation.
        assertEquals(listOf(heights.collapsed, heights.half, heights.full), covers.map { it.bottomDp }.distinct().map { Math.round(it * 10) / 10f })
    }

    @Test
    fun `liste toucher un arret ouvre sa fiche et le bouton Effacer reste atteignable`() {
        show(withNearby(2).copy(nearbyDetent = SheetDetent.Half, userNearby = listOf(group("Manège", manege.stopPointRef, 12))))
        node(mapUserNearbyTag(manege.stopPointRef)).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(manege.stopPointRef), tapped)
        node(MAP_CLEAR_LOCATION_TAG).assertExists()
        assertFalse(node(MAP_CLEAR_LOCATION_TAG).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))
    }

    @Test
    fun `Ma position actif - le bouton annonce l'etat, sinon pas d'etat`() {
        show(withNearby(3))
        assertEquals(null, stateDescription(MAP_LOCATE_TAG))
        state = state.copy(following = true)
        compose.waitForIdle()
        assertEquals("Position centrée dans la zone visible", stateDescription(MAP_LOCATE_TAG))
    }

    @Test
    fun `pastille - sans position, description du nombre d'arrets proches du centre de la carte`() {
        show(state.copy(nearby = dev.karmakat.tbmieux.domain.nearbyCenterGroups(MapScenario.stops, GeoPoint(44.8401, -0.6402), 2)))
        assertEquals("2 arrêts proches.", description(MAP_PANEL_PILL_TAG))
        assertEquals(null, node(MAP_PANEL_PILL_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `TalkBack au cran reduit apres Ma position - zone vive sur la pastille et Effacer ma position accessible`() {
        show(withNearby(3))
        val config = node(MAP_PANEL_PILL_TAG).fetchSemanticsNode().config
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, config.getOrNull(SemanticsProperties.LiveRegion))
        assertEquals("3 arrêts à moins de 600 m.", description(MAP_PANEL_PILL_TAG))
        assertEquals("Effacer ma position", description(MAP_CLEAR_LOCATION_TAG))
        assertTrue(bounds(MAP_CLEAR_LOCATION_TAG).height / density() >= 47.5f)
        node(MAP_CLEAR_LOCATION_TAG).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("clear"), clears)
    }

    @Test
    fun `sans position, pas de bouton Effacer au cran reduit`() {
        show()
        node(MAP_CLEAR_LOCATION_TAG).assertDoesNotExist()
    }

    @Test
    fun `une seule cible TalkBack pour agrandir le volet - la pastille informe, le bouton agit`() {
        show(withNearby(3))
        assertFalse(node(MAP_PANEL_PILL_TAG).fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
        assertTrue(node(MAP_PANEL_TOGGLE_TAG).fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
    }

    @Test
    fun `le titre annonce le changement de cran (zone vive et etat)`() {
        show(withNearby(3).copy(nearbyDetent = SheetDetent.Half))
        val title = compose.onNodeWithText("Arrêts proches de vous").fetchSemanticsNode().config
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, title.getOrNull(SemanticsProperties.LiveRegion))
        assertEquals("Volet à mi-hauteur", title.getOrNull(SemanticsProperties.StateDescription))
        state = state.copy(nearbyDetent = SheetDetent.Full)
        compose.waitForIdle()
        assertEquals("Volet en plein écran", compose.onNodeWithText("Arrêts proches de vous").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
    }

    @Test
    fun `police a 200 pour cent - le cran reduit grandit avec son contenu, rien n'est tronque`() {
        show(withNearby(3), fontScale = 2f)
        val panel = bounds(MAP_PANEL_TAG)
        assertTrue("cran réduit ${panelDp()} dp", panelDp() >= 87.5f)
        // Pastille, bouton Effacer et ▲ restent entiers dans le volet.
        for (tag in listOf(MAP_PANEL_PILL_TAG, MAP_CLEAR_LOCATION_TAG, MAP_PANEL_TOGGLE_TAG)) {
            assertTrue("$tag dépasse du volet", bounds(tag).bottom <= panel.bottom + 0.5f && bounds(tag).top >= panel.top - 0.5f)
        }
        // La zone masquée rapportée est la hauteur réelle du volet (le recentrage de la caméra en tient compte).
        assertEquals(panelDp(), covers.last().bottomDp, 1f)
    }

    // --- Cartes d'arret du volet « Proches » (C7 T5) ---

    private val chut = NearbyGroup("Avenue du Chut", "Q-CHUT", 120, listOf(MapScenario.l34), 2, listOf("Q-CHUT", "Q-CHUT2"))
    private val c34a = dev.karmakat.tbmieux.domain.Couple(dev.karmakat.tbmieux.domain.CoupleKey(MapScenario.l34.lineRef, "0"), MapScenario.l34, "Mérignac Les Pins")
    private val c34b = dev.karmakat.tbmieux.domain.Couple(dev.karmakat.tbmieux.domain.CoupleKey(MapScenario.l34.lineRef, "1"), MapScenario.l34, "Talence Peixotto")

    private fun shown(minutes: Long, lateMinutes: Long = 0, realTime: Boolean = true) = dev.karmakat.tbmieux.domain.DeparturePresenter().present(
        dev.karmakat.tbmieux.domain.Departure(
            MapScenario.l34.lineRef, "0", null, "J$minutes",
            if (realTime) MapScenario.now.plusSeconds((minutes + lateMinutes) * 60) else null,
            MapScenario.now.plusSeconds(minutes * 60),
        ),
        MapScenario.now,
    )!!

    private fun row(
        couple: dev.karmakat.tbmieux.domain.Couple,
        vararg minutes: Long,
        late: Long = 0,
        empty: dev.karmakat.tbmieux.domain.EmptyReason? = null,
        unavailable: Boolean = false,
        perturbation: Boolean = false,
        missingQuays: Boolean = false,
        dimmed: Boolean = false,
        updatedAt: java.time.LocalTime? = null,
    ) = dev.karmakat.tbmieux.domain.StopRow(
        couple = couple,
        departures = minutes.map { dev.karmakat.tbmieux.domain.StopRowDeparture(shown(it, late), late > 0) },
        emptyReason = empty,
        unavailable = unavailable,
        missingQuays = missingQuays,
        perturbation = perturbation,
        dimmed = dimmed,
        updatedAt = updatedAt,
    )

    private fun showCards(rows: Map<String, List<dev.karmakat.tbmieux.domain.StopRow>>, vararg groups: NearbyGroup, pending: Set<String> = emptySet()) =
        show(state.copy(nearbyDetent = SheetDetent.Half, nearby = groups.toList(), nearbyRows = rows, nearbyPending = pending))

    @Test
    fun `une carte par groupe, une ligne par direction, trois passages, description TalkBack exacte`() {
        showCards(
            mapOf(chut.stopPointRef to listOf(row(c34a, 4, 11, 80), row(c34b, empty = dev.karmakat.tbmieux.domain.EmptyReason.NoDeparture))),
            chut,
        )
        node(mapNearbyTag("Q-CHUT")).assertExists()
        compose.onAllNodes(hasTestTag(mapNearbyTag("Q-CHUT"))).assertCountEquals(1)
        compose.onNode(hasTestTag(mapNearbyRowTag("Q-CHUT", c34a.key)), useUnmergedTree = true).assertExists()
        compose.onNode(hasTestTag(mapNearbyRowTag("Q-CHUT", c34b.key)), useUnmergedTree = true).assertExists()
        compose.onNodeWithText("→ Mérignac Les Pins", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Aucun passage prévu", useUnmergedTree = true).assertExists()
        assertEquals(
            "Avenue du Chut, à 120 mètres. Ligne 34 vers Mérignac Les Pins : dans 4 minutes, puis 11 minutes, puis à 14:20. " +
                "Ligne 34 vers Talence Peixotto : aucun passage prévu.",
            description(mapNearbyTag("Q-CHUT")),
        )
    }

    @Test
    fun `groupe sans ligne lue - nom, distance et lignes, aucun texte d'erreur`() {
        showCards(emptyMap(), group("Manège", "Q-MAN", 300))
        assertEquals("Manège, à 300 mètres, lignes 1", description(mapNearbyTag("Q-MAN")))
        compose.onNodeWithText("Manège", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Passages indisponibles", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Aucun passage prévu", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `etats des lignes - indisponible, donnees anciennes, perturbation, retard, mise a jour`() {
        showCards(
            mapOf(
                chut.stopPointRef to listOf(
                    row(c34a, unavailable = true),
                    row(c34b, empty = dev.karmakat.tbmieux.domain.EmptyReason.OutOfDate, dimmed = true, updatedAt = java.time.LocalTime.of(10, 53)),
                ),
            ),
            chut,
        )
        compose.onNodeWithText("Passages indisponibles", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Données anciennes", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("màj 10:53", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Aucun passage prévu", useUnmergedTree = true).assertDoesNotExist()
        val d = description(mapNearbyTag("Q-CHUT"))
        assertTrue(d, "passages indisponibles" in d && "données anciennes" in d && "Mis à jour à 10:53." in d)
    }

    @Test
    fun `perturbation et retard - dits dans la description`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 6, late = 3, perturbation = true))), chut)
        val d = description(mapNearbyTag("Q-CHUT"))
        assertTrue(d, "Perturbation en cours." in d)
        assertTrue(d, "retard" in d)
    }

    @Test
    fun `toucher une carte - ouvre la fiche du quai le plus proche`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 4))), chut)
        node(mapNearbyTag("Q-CHUT")).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf("Q-CHUT"), tapped)
    }

    @Test
    fun `perturbation - point rouge sur la pastille et description`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 6, perturbation = true), row(c34b, 9))), chut)
        compose.onNode(hasTestTag(mapNearbyRowTag("Q-CHUT", c34a.key) + "_perturbation"), useUnmergedTree = true).assertExists()
        compose.onNode(hasTestTag(mapNearbyRowTag("Q-CHUT", c34b.key) + "_perturbation"), useUnmergedTree = true).assertDoesNotExist()
        assertTrue("Perturbation en cours." in description(mapNearbyTag("Q-CHUT")))
    }

    @Test
    fun `quai manquant - mention visuelle et vocale`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 6, missingQuays = true))), chut)
        compose.onNodeWithText("Un quai n'a pas pu être lu", useUnmergedTree = true).assertExists()
        assertTrue("Un quai n'a pas pu être lu." in description(mapNearbyTag("Q-CHUT")))
    }

    @Test
    fun `premier chargement - Chargement et jamais Passages indisponibles, un vrai echec dit indisponible`() {
        val unavailable = mapOf(chut.stopPointRef to listOf(row(c34a, unavailable = true), row(c34b, unavailable = true)))
        showCards(unavailable, chut, pending = setOf("Q-CHUT"))
        compose.onAllNodesWithText("Chargement…", useUnmergedTree = true).assertCountEquals(2)
        compose.onNodeWithText("Passages indisponibles", useUnmergedTree = true).assertDoesNotExist()
        val waiting = description(mapNearbyTag("Q-CHUT"))
        assertTrue(waiting, "chargement en cours" in waiting && "indisponibles" !in waiting)
        // Chargement terminé en échec : le vrai état.
        state = state.copy(nearbyPending = emptySet())
        compose.waitForIdle()
        compose.onAllNodesWithText("Passages indisponibles", useUnmergedTree = true).assertCountEquals(2)
        compose.onNodeWithText("Chargement…", useUnmergedTree = true).assertDoesNotExist()
        assertTrue("passages indisponibles" in description(mapNearbyTag("Q-CHUT")))
    }

    @Test
    fun `chaque passage est un bouton Ouvrir la course, de 48 dp au moins, et son toucher est rapporte`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 4, 11, 80))), chut)
        for (i in 0..2) {
            val tag = mapNearbyPassageTag("Q-CHUT", c34a.key, i)
            val node = compose.onNode(hasTestTag(tag), useUnmergedTree = true)
            node.assertExists()
            val config = node.fetchSemanticsNode().config
            assertEquals(androidx.compose.ui.semantics.Role.Button, config.getOrNull(SemanticsProperties.Role))
            assertEquals("Ouvrir la course", config.getOrNull(SemanticsActions.OnClick)?.label)
            val size = node.fetchSemanticsNode().size
            assertTrue("cible >= 48 dp", size.width >= 48 * density() - 1 && size.height >= 48 * density() - 1)
        }
        val first = compose.onNode(hasTestTag(mapNearbyPassageTag("Q-CHUT", c34a.key, 0)), useUnmergedTree = true)
        assertEquals(
            "Ouvrir le détail de la course, ligne 34 vers Mérignac Les Pins, dans 4 minutes",
            first.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.joinToString(" "),
        )
        first.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf(Triple("Q-CHUT", c34a.key, "J4")), passageTaps)
        assertTrue("le toucher d'un passage n'ouvre pas la fiche directement", tapped.isEmpty())
    }

    @Test
    fun `bouton de rafraichissement du groupe - porte le libelle et rapporte le groupe`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 4, 11, 80))), chut)
        val button = compose.onNode(hasTestTag(mapNearbyRefreshTag("Q-CHUT")), useUnmergedTree = true)
        assertEquals(
            "Actualiser les passages d'Avenue du Chut",
            button.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.joinToString(" "),
        )
        button.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf("Q-CHUT"), refreshTaps)
        assertTrue(tapped.isEmpty())
    }

    @Test
    fun `TalkBack - la carte expose chaque passage comme action et le toucher de la carte ouvre toujours la fiche`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 4, 11), row(c34b, 9))), chut)
        val actions = node(mapNearbyTag("Q-CHUT")).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)!!
        // Adapte en T7 : le ↻ du groupe est la dernière action de la carte, les passages restent les trois premières.
        assertEquals("Actualiser les passages d'Avenue du Chut", actions.last().label)
        assertEquals(3, actions.size - 1)
        assertEquals("Ouvrir le détail de la course, ligne 34 vers Mérignac Les Pins, dans 4 minutes", actions[0].label)
        actions[2].action()
        compose.waitForIdle()
        assertEquals(listOf(Triple("Q-CHUT", c34b.key, "J9")), passageTaps)
        node(mapNearbyTag("Q-CHUT")).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf("Q-CHUT"), tapped)
    }
}
