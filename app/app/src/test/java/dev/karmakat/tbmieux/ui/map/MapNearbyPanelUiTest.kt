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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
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
    private val chosenTabs = mutableListOf<dev.karmakat.tbmieux.domain.NearbyTab>()
    private val passageTaps = mutableListOf<Triple<String, dev.karmakat.tbmieux.domain.CoupleKey, String?>>()
    private var state by mutableStateOf(MapUiState(ready = true, stops = MapScenario.stops, now = MapScenario.now))

    private fun group(name: String, ref: String, meters: Int) = NearbyGroup(name, ref, meters, listOf(l1), 1)

    private fun show(initial: MapUiState = state, fontScale: Float = 1f) {
        // C8 : les cartes d'arrêts (avec passages) vivent dans l'onglet « Dans la zone » ; les fixtures `nearby` de ces tests y sont listées.
        state = if (initial.nearby.isNotEmpty() && initial.userFix == null) initial.copy(nearbyTab = dev.karmakat.tbmieux.domain.NearbyTab.Zone, zone = initial.nearby) else initial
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
                locateActions = LocateActions(onLocate = { locates += "locate" }, onOpenAppSettings = { locates += "settings" }),
                nearbyActions = NearbyActions(
                    onSetDetent = { state = state.copy(nearbyDetent = it) },
                    onToggle = { state = state.copy(nearbyDetent = state.nearbyDetent.cycle()) },
                    onCoverChanged = { covers += it },
                    onClearLocation = { clears += "clear" },
                    onOpenPassage = { g, k, j -> passageTaps += Triple(g, k, j) },
                    onSelectTab = { chosenTabs += it; state = state.copy(nearbyTab = it) },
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
        assertEquals("3 arrêts à moins de 300 m.", description(MAP_PANEL_PILL_TAG))
        state = withNearby(1)
        compose.waitForIdle()
        compose.onNodeWithText("1 arrêt proche ▲", useUnmergedTree = true).assertExists()
        state = withNearby(0)
        compose.waitForIdle()
        compose.onNodeWithText("Aucun arrêt proche ▲", useUnmergedTree = true).assertExists()
        assertEquals("Aucun arrêt à moins de 300 m de votre position.", description(MAP_PANEL_PILL_TAG))
        // Arrêts pas encore lus : jamais « Aucun arrêt proche ».
        state = state.copy(ready = false, stops = emptyList(), userNearby = emptyList())
        compose.waitForIdle()
        compose.onNodeWithText("Arrêts proches ▲", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `sans position - la pastille ne donne aucun nombre (Proches est vide sans position)`() {
        show(state.copy(nearby = dev.karmakat.tbmieux.domain.nearbyCenterGroups(MapScenario.stops, GeoPoint(44.8401, -0.6402), 2, radiusMeters = Int.MAX_VALUE)))
        compose.onNodeWithText("Arrêts proches ▲", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `rien dans le rayon - le volet ouvert dit Aucun arret a afficher`() {
        show(state.copy(nearbyDetent = SheetDetent.Half, nearbyTab = dev.karmakat.tbmieux.domain.NearbyTab.Zone, zone = emptyList(), visibleBounds = dev.karmakat.tbmieux.domain.GeoBounds(0.0, 0.0, 1.0, 1.0)))
        compose.onNodeWithText("Aucun arrêt dans la zone visible.", useUnmergedTree = true).assertExists()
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
        node(MAP_TAB_NEARBY_TAG).assertExists()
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
    fun `pastille - sans position, description sans nombre`() {
        show(state.copy(nearby = dev.karmakat.tbmieux.domain.nearbyCenterGroups(MapScenario.stops, GeoPoint(44.8401, -0.6402), 2, radiusMeters = Int.MAX_VALUE)))
        assertEquals("Arrêts proches.", description(MAP_PANEL_PILL_TAG))
        assertEquals(null, node(MAP_PANEL_PILL_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `TalkBack au cran reduit apres Ma position - zone vive sur la pastille et Effacer ma position accessible`() {
        show(withNearby(3))
        val config = node(MAP_PANEL_PILL_TAG).fetchSemanticsNode().config
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, config.getOrNull(SemanticsProperties.LiveRegion))
        assertEquals("3 arrêts à moins de 300 m.", description(MAP_PANEL_PILL_TAG))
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
    fun `les onglets annoncent le changement de cran (zone vive et etat)`() {
        show(withNearby(3).copy(nearbyDetent = SheetDetent.Half))
        val title = node(MAP_TABS_TAG).fetchSemanticsNode().config
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, title.getOrNull(SemanticsProperties.LiveRegion))
        assertEquals("Volet à mi-hauteur", title.getOrNull(SemanticsProperties.StateDescription))
        state = state.copy(nearbyDetent = SheetDetent.Full)
        compose.waitForIdle()
        assertEquals("Volet en plein écran", node(MAP_TABS_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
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
    ) = dev.karmakat.tbmieux.domain.StopRow(
        couple = couple,
        departures = minutes.map { dev.karmakat.tbmieux.domain.StopRowDeparture(shown(it, late), late > 0) },
        emptyReason = empty,
        unavailable = unavailable,
        missingQuays = missingQuays,
        perturbation = perturbation,
        dimmed = dimmed,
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
        compose.onNodeWithText("Données indisponibles", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Aucun passage prévu", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `etats des lignes - indisponible, donnees anciennes, perturbation, retard, mise a jour`() {
        showCards(
            mapOf(
                chut.stopPointRef to listOf(
                    row(c34a, unavailable = true),
                    row(c34b, empty = dev.karmakat.tbmieux.domain.EmptyReason.OutOfDate, dimmed = true),
                ),
            ),
            chut,
        )
        compose.onNodeWithText("Données indisponibles", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Données anciennes", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("màj", substring = true, useUnmergedTree = true).assertDoesNotExist() // la mise à jour n'est jamais écrite sur le volet
        compose.onNodeWithText("Aucun passage prévu", useUnmergedTree = true).assertDoesNotExist()
        val d = description(mapNearbyTag("Q-CHUT"))
        assertTrue(d, "données indisponibles" in d && "données anciennes" in d && "Mis à jour" !in d)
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
    fun `premier chargement - Chargement et jamais Donnees indisponibles, un vrai echec dit indisponible`() {
        val unavailable = mapOf(chut.stopPointRef to listOf(row(c34a, unavailable = true), row(c34b, unavailable = true)))
        showCards(unavailable, chut, pending = setOf("Q-CHUT"))
        compose.onAllNodesWithText("Chargement…", useUnmergedTree = true).assertCountEquals(2)
        compose.onNodeWithText("Données indisponibles", useUnmergedTree = true).assertDoesNotExist()
        val waiting = description(mapNearbyTag("Q-CHUT"))
        assertTrue(waiting, "chargement en cours" in waiting && "indisponibles" !in waiting)
        // Chargement terminé en échec : le vrai état.
        state = state.copy(nearbyPending = emptySet())
        compose.waitForIdle()
        compose.onAllNodesWithText("Données indisponibles", useUnmergedTree = true).assertCountEquals(2)
        compose.onNodeWithText("Chargement…", useUnmergedTree = true).assertDoesNotExist()
        assertTrue("données indisponibles" in description(mapNearbyTag("Q-CHUT")))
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
    fun `TalkBack - la carte expose chaque passage comme action et le toucher de la carte ouvre toujours la fiche`() {
        showCards(mapOf(chut.stopPointRef to listOf(row(c34a, 4, 11), row(c34b, 9))), chut)
        val actions = node(mapNearbyTag("Q-CHUT")).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)!!
        assertEquals(3, actions.size)
        assertEquals("Ouvrir le détail de la course, ligne 34 vers Mérignac Les Pins, dans 4 minutes", actions[0].label)
        actions[2].action()
        compose.waitForIdle()
        assertEquals(listOf(Triple("Q-CHUT", c34b.key, "J9")), passageTaps)
        node(mapNearbyTag("Q-CHUT")).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf("Q-CHUT"), tapped)
    }

    // --- C8 : onglets « Proches » / « Dans la zone » ---------------------------------------------------------------------

    private fun half(base: MapUiState = state) = base.copy(nearbyDetent = SheetDetent.Half)

    @Test
    fun `deux onglets - Proches et Dans la zone, role Tab, l'onglet choisi est selectionne`() {
        show(half())
        assertEquals(androidx.compose.ui.semantics.Role.Tab, node(MAP_TAB_NEARBY_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        assertEquals(androidx.compose.ui.semantics.Role.Tab, node(MAP_TAB_ZONE_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        assertEquals(true, node(MAP_TAB_NEARBY_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
        assertEquals(false, node(MAP_TAB_ZONE_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
        compose.onNodeWithText("Proches").assertExists()
        compose.onNodeWithText("Dans la zone").assertExists()
        assertTrue(bounds(MAP_TAB_NEARBY_TAG).height / density() >= 48f)
    }

    @Test
    fun `toucher un onglet le rapporte, la selection suit`() {
        show(half())
        node(MAP_TAB_ZONE_TAG).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(listOf(dev.karmakat.tbmieux.domain.NearbyTab.Zone), chosenTabs)
        assertEquals(true, node(MAP_TAB_ZONE_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
        assertEquals(false, node(MAP_TAB_NEARBY_TAG).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
    }

    @Test
    fun `Proches sans position - pas de liste, message et bouton presents`() {
        show(half(state.copy(zone = listOf(group("Arrêt X", "x", 40)))))
        node(MAP_NEARBY_LOCATE_TAG).assertExists()
        compose.onNodeWithText("Activez la géolocalisation pour voir les arrêts proches de vous.").assertExists()
        node(MAP_NEARBY_LOCATE_BUTTON_TAG).assertExists().assertIsEnabled()
        compose.onNodeWithText("Activer la géolocalisation").assertExists()
        node(MAP_NEARBY_TAG).assertDoesNotExist()
        node(MAP_USER_NEARBY_TAG).assertDoesNotExist()
        node(mapNearbyTag("x")).assertDoesNotExist()
    }

    @Test
    fun `Proches sans position - le bouton lance le flux de Ma position`() {
        show(half())
        node(MAP_NEARBY_LOCATE_BUTTON_TAG).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("locate"), locates)
    }

    @Test
    fun `Proches sans position, refus definitif - le bouton ouvre les reglages de l'application`() {
        show(half().copy(locate = dev.karmakat.tbmieux.domain.LocateStatus.Failed(dev.karmakat.tbmieux.domain.LocateFailure.DeniedPermanently)))
        node(MAP_NEARBY_LOCATE_BUTTON_TAG).assert(androidx.compose.ui.test.hasText("Réglages de l'application"))
        node(MAP_NEARBY_LOCATE_BUTTON_TAG).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("settings"), locates)
    }

    @Test
    fun `Proches avec position - la liste autour de la position, plus de message d'activation`() {
        show(half(withNearby(2)))
        node(MAP_USER_NEARBY_TAG).assertExists()
        node(MAP_NEARBY_LOCATE_TAG).assertDoesNotExist()
    }

    @Test
    fun `Dans la zone - une carte par groupe, au-dela de huit invite a toucher l'arret, mention du plafond`() {
        val groups = (1..10).map { group("Arrêt $it", "z$it", it * 10) }
        show(state.copy(nearbyDetent = SheetDetent.Full, nearbyTab = dev.karmakat.tbmieux.domain.NearbyTab.Zone, zone = groups, zoneTruncated = true))
        node(mapNearbyTag("z1")).assertExists()
        compose.onNode(androidx.compose.ui.test.hasScrollAction()).performScrollToNode(hasTestTag(mapNearbyTag("z10")))
        node(mapNearbyTag("z10")).assertExists()
        compose.onNodeWithText("30 premiers arrêts : zoomez pour resserrer la zone").assertExists()
        // Huit premiers : aucune invitation (leurs passages se chargent) ; les suivants : « Touchez l'arrêt pour les passages ».
        compose.onAllNodesWithText("Touchez l'arrêt pour les passages", useUnmergedTree = true).assertCountEquals(2)
        node(mapNearbyTag("z1")).assertDoesNotExist() // défilé hors écran : seules les dernières cartes sont composées
        node(MAP_NEARBY_LOCATE_TAG).assertDoesNotExist()
    }

    @Test
    fun `Dans la zone sous le zoom 14 - le message de zoom, pas de liste`() {
        show(half().copy(nearbyTab = dev.karmakat.tbmieux.domain.NearbyTab.Zone, zoom = 13.0, zone = emptyList()))
        node(MAP_ZONE_HINT_TAG).assertExists()
        compose.onNodeWithText("Zoomez pour voir les arrêts de la zone").assertExists()
        node(MAP_ZONE_EMPTY_TAG).assertDoesNotExist()
    }

    @Test
    fun `Dans la zone avec position - la liste de la zone reste affichee`() {
        show(half(withNearby(2)).copy(nearbyTab = dev.karmakat.tbmieux.domain.NearbyTab.Zone, zone = listOf(group("Zone A", "za", 10))))
        node(mapNearbyTag("za")).assertExists()
        node(MAP_USER_NEARBY_TAG).assertDoesNotExist()
    }
}
