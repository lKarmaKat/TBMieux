package dev.karmakat.tbmieux.app

import dev.karmakat.tbmieux.ui.map.TIMETABLE_DATE_TAG
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import dev.karmakat.tbmieux.ui.map.FULL_DIRECTION_TAG
import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.MapScenario.quinconces
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.map.MAP_ATTRIBUTION_TAG
import dev.karmakat.tbmieux.ui.map.MAP_BASE_UNAVAILABLE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_CHOOSE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_CONFIRM_REMOVE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_NEARBY_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PANEL_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PANEL_TOGGLE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SEARCH_TAG
import dev.karmakat.tbmieux.ui.map.FULL_BACK_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SHEET_TAG
import dev.karmakat.tbmieux.ui.map.coupleTag
import dev.karmakat.tbmieux.ui.map.mapNearbyTag
import dev.karmakat.tbmieux.ui.map.mapResultTag
import dev.karmakat.tbmieux.ui.map.starTag
import dev.karmakat.tbmieux.widget.WidgetIntents
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Câblage de la carte avec la vraie `MainActivity`, le vrai `TbmNavHost`, la vraie base Room et le vrai dépôt GTFS (extrait
 * embarqué) : seules la vue de carte (MapLibre natif) et les passages (stop-monitoring) sont remplacés. Chaque lien clic -> effet
 * est vérifié : « Choisir sur la carte » -> carte ; arrêt touché -> fiche du bon arrêt ; sens -> tracé et passages du bon couple ;
 * étoile -> favori créé / retiré ; retour -> arrêt renvoyé à l'ajout de favori.
 */
@RunWith(RobolectricTestRunner::class)
class MapWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val surface = FakeMapSurface()
    private var fetched = mutableListOf<String>()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(MapScenario.now))
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        container.mapDepartureSourceOverride = DepartureSource { stop, _ ->
            fetched += stop
            MapScenario.batch(stop)
        }
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
        (container.clock as SwitchableClock).reset()
        container.mapSurfaceOverride = null
        container.nearbyRadiusOverride = null
        container.mapDepartureSourceOverride = null
    }

    /** Référentiel S1 de la scène (lignes, zones, arrêts physiques) et GTFS de l'extrait embarqué. */
    private fun seed(referentiel: Boolean = true) = runBlocking {
        if (referentiel) {
            container.database.referentielDao().replaceAll(
                lines = listOf(l1, l34, MapScenario.l59).map { LineEntity(it.lineRef, it.code, "Ligne ${it.code}") },
                directions = emptyList(),
                areas = listOf("bordeaux:StopPoint:BP:BMANEGE:LOC" to "Manège", "bordeaux:StopPoint:BP:TQUINC:LOC" to "Quinconces")
                    .map { (ref, name) -> StopAreaEntity(ref, name, normalizeForSearch(name)) },
                stopPoints = MapScenario.stops.map { StopPointEntity(it.stopPointRef, it.areaRef, it.name, it.latitude, it.longitude) },
                stopPointLines = MapScenario.stops.flatMap { s -> s.lines.map { StopPointLineEntity(s.stopPointRef, it.lineRef) } },
            )
        }
        // GTFS : extrait réel (lignes 1, 34 et tram A) + l'accessibilité du Manège, qui n'est pas un quai de l'extrait.
        val data = dev.karmakat.tbmieux.data.gtfs.GtfsParser().parse(dev.karmakat.tbmieux.testutil.GtfsSample.files())
        container.database.gtfsDao().replaceAll(
            routes = data.routes.map { dev.karmakat.tbmieux.data.db.GtfsRouteEntity(it.lineRef, it.routeId, it.shortName, it.colorHex, it.textColorHex, it.routeType) },
            stops = data.stops.map {
                dev.karmakat.tbmieux.data.db.GtfsStopEntity(it.stopRef, it.parentRef, it.name, it.latitude, it.longitude, it.locationType, it.wheelchair.code)
            } + dev.karmakat.tbmieux.data.db.GtfsStopEntity(manege.stopPointRef, manege.areaRef, "Manège", manege.latitude, manege.longitude, 0, 1),
            shapes = data.shapes.map { dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity(it.lineRef, it.directionRef, it.headsign, it.pointCount, it.polyline) },
        )
    }

    private fun launch(intent: Intent = Intent(context, MainActivity::class.java)) {
        controllers += Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        // Avance aussi les temporisations (recherche avec debounce de 250 ms).
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun waitForText(text: String) = waitFor("« $text » affiché") { compose.onNodeWithText(text).assertExists() }

    /** Onglet « Dans la zone » (C8) : la liste d'arrêts avec passages vit là ; la carte factice rapporte le centre et la zone visible. */
    private fun showZone() {
        waitFor("carte affichée") { assertTrue(surface.callbacks != null) }
        click(dev.karmakat.tbmieux.ui.map.MAP_TAB_ZONE_TAG)
        surface.callbacks!!.onVisibleBounds(dev.karmakat.tbmieux.domain.GeoBounds(south = -80.0, west = -179.0, north = 80.0, east = 179.0))
        compose.waitForIdle()
    }

    private fun click(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun description(node: SemanticsNode): String =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    @Test
    fun `resultat de recherche choisi - le champ perd le focus, le clavier ne reste pas sur la page`() {
        seed()
        openMapFromHome()
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).performTextInput("quinc")
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).assertIsFocused()
        waitForTag(mapResultTag(0))
        click(mapResultTag(0))
        waitForTag(MAP_SHEET_TAG)
        click(FULL_BACK_TAG)
        waitForTag(MAP_SEARCH_TAG)
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).assertIsNotFocused()
    }

    @Test
    fun `arret touche pendant la saisie - le champ perd le focus`() {
        seed()
        openMapFromHome()
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).assertIsFocused()
        tapStop(quinconces.stopPointRef)
        click(FULL_BACK_TAG)
        waitForTag(MAP_SEARCH_TAG)
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).assertIsNotFocused()
    }

    @Test
    fun `page d'arret - ouverte directement, sans bouton rafraichir ni fermer`() {
        seed()
        openMapFromHome()
        tapStop(quinconces.stopPointRef)
        waitForTag(TIMETABLE_DATE_TAG)
        compose.onNode(hasContentDescription("Actualiser", substring = true)).assertDoesNotExist()
        compose.onNode(hasContentDescription("Fermer la fiche", substring = true)).assertDoesNotExist()
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).assertDoesNotExist()
    }

    private fun textOf(tag: String): String =
        compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun descriptionHas(tag: String, vararg parts: String) = waitFor("$tag contenant ${parts.toList()}") {
        compose.onNode(hasTestTag(tag)).assert(SemanticsMatcher("description contient ${parts.toList()}") { n -> description(n).let { d -> parts.all { it in d } } })
    }

    private fun assertSelected(tag: String, expected: Boolean) {
        compose.onNode(hasTestTag(tag)).assert(
            SemanticsMatcher("sélectionné = $expected") { it.config.getOrNull(SemanticsProperties.Selected) == expected },
        )
    }

    private fun assertToggle(tag: String, expected: ToggleableState) {
        compose.onNode(hasTestTag(tag)).assert(
            SemanticsMatcher("état de l'étoile = $expected") { it.config.getOrNull(SemanticsProperties.ToggleableState) == expected },
        )
    }

    private fun assertNoSelectedProperty(tag: String) {
        compose.onNode(hasTestTag(tag)).assert(SemanticsMatcher("pas de propriété selected") { SemanticsProperties.Selected !in it.config })
    }

    private fun descriptionLacks(tag: String, part: String) {
        compose.onNode(hasTestTag(tag)).assert(SemanticsMatcher("description sans $part") { n -> part !in description(n) })
    }

    private fun openMapFromHome(waitForStops: Boolean = true) {
        launch()
        waitForText("Mes favoris")
        click("map_entry")
        waitForTag(MAP_SCREEN_TAG)
        if (waitForStops) waitForTag("fake_map_stop_${manege.stopPointRef}")
    }

    private fun tapStop(ref: String) {
        click("fake_map_stop_$ref")
        waitFor("fiche de $ref") { compose.onNode(hasTestTag(MAP_SHEET_TAG)).assertExists(); assertTrue(textOf("fake_map_selected").endsWith(ref)) }
    }

    private val favorites get() = runBlocking { container.favoriteRepository.favorites.first() }

    @Test
    fun `Choisir sur la carte - le bouton de l'ajout de favori ouvre la carte en mode choix`() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitForText("Par ligne")
        click("add_choose_on_map")
        waitForTag(MAP_SCREEN_TAG)
        waitForText("Choisir un arrêt")
        // Mode choix : pas de liste d'étoiles tant qu'aucun arrêt n'est touché ; les arrêts sont ceux du référentiel.
        waitForTag("fake_map_stop_${quinconces.stopPointRef}")
    }

    @Test
    fun `entree de la liste des favoris - la carte d'exploration s'ouvre sans localisation, avec la mention OSM`() {
        seed()
        openMapFromHome()
        compose.onNode(hasTestTag(MAP_ATTRIBUTION_TAG)).assertExists()
        compose.onNodeWithText("© OpenStreetMap contributors", substring = true).assertExists()
        // Aucun bouton « choisir » en exploration ; le volet « Arrêts proches » s'ouvre au cran réduit (C6), la liste est à mi-hauteur.
        compose.onNode(hasTestTag(MAP_PANEL_TAG)).assertExists()
        compose.onNode(hasTestTag(MAP_NEARBY_TAG)).assertDoesNotExist()
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(MAP_NEARBY_TAG)
        compose.onNodeWithText("Dans la zone").assertExists()
        // Centrée sur Mérignac faute de dernier arrêt vu.
        assertTrue(textOf("fake_map_camera").contains("44.8386,-0.6465"))
    }

    @Test
    fun `toucher un arret sur la carte - la fiche du bon arret s'ouvre et change avec l'arret touche`() {
        seed()
        openMapFromHome()
        tapStop(quinconces.stopPointRef)
        compose.onNode(hasContentDescription("Arrêt Quinconces")).assertExists() // pas d'information d'accessibilité
        waitFor("requête de Quinconces") { assertEquals(listOf(quinconces.stopPointRef), fetched) }
        tapStop(manege.stopPointRef)
        waitFor("arrêt accessible") { compose.onNode(hasContentDescription("Arrêt Manège, accessible")).assertExists() }
        waitFor("requête du Manège") { assertEquals(listOf(quinconces.stopPointRef, manege.stopPointRef), fetched) }
        // Les couples du Manège : ligne 1 (deux sens), ligne 34 (sens 1 observé seulement).
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
        waitForTag(coupleTag(CoupleKey(l34.lineRef, "1")))
        compose.onNode(hasTestTag(coupleTag(CoupleKey(l34.lineRef, "0")))).assertDoesNotExist()
    }

    @Test
    fun `toucher un anneau de la ligne selectionnee ouvre cet arret sur la meme ligne et le meme sens`() {
        seed()
        openMapFromHome()
        waitFor("traces des trams") { assertTrue(surface.lastModel!!.tramTraces.isNotEmpty() && surface.lastModel!!.markers.isNotEmpty()) }
        tapStop(manege.stopPointRef)
        val couple = CoupleKey(l1.lineRef, "1")
        waitForTag(coupleTag(couple))
        click(coupleTag(couple))
        // Ligne sélectionnée : ni autres marqueurs ni tracés des trams, seulement les arrêts de la ligne.
        waitFor("anneaux de la 1") {
            val model = surface.lastModel!!
            assertEquals(setOf(manege.stopPointRef, manege2.stopPointRef), model.line!!.rings.map { it.ref }.toSet())
            assertEquals(manege.stopPointRef, model.line!!.current!!.ref)
            assertTrue(model.markers.isEmpty() && model.tramTraces.isEmpty())
        }
        click("fake_map_ring_${manege2.stopPointRef}")
        waitFor("fiche du second quai sur la 1 sens 1") {
            assertEquals(manege2.stopPointRef, surface.lastModel!!.line!!.current!!.ref)
            compose.onNode(hasTestTag(coupleTag(couple))).assertExists()
        }
    }

    @Test
    fun `arret de la liste des arrets proches - meme fiche que depuis la carte`() {
        seed()
        openMapFromHome()
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(mapNearbyTag(manege2.stopPointRef))
        click(mapNearbyTag(manege2.stopPointRef))
        waitFor("fiche du second quai") { assertTrue(textOf("fake_map_selected").endsWith(manege2.stopPointRef)) }
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
    }

    @Test
    fun `liste des arrets proches - un seul element pour deux quais de meme nom`() {
        seed()
        openMapFromHome()
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(mapNearbyTag(manege2.stopPointRef))
        compose.onNode(hasTestTag(mapNearbyTag(manege.stopPointRef))).assertDoesNotExist()
        click(mapNearbyTag(manege2.stopPointRef))
        waitFor("fiche du quai le plus proche") { assertTrue(textOf("fake_map_selected").endsWith(manege2.stopPointRef)) }
    }

    @Test
    fun `selecteur de sens - le trace et les passages sont ceux du couple choisi`() {
        seed()
        openMapFromHome()
        tapStop(manege.stopPointRef)
        // Liste : une rangée par passage, chaque ligne et sens avec les siens.
        val l1West = CoupleKey(l1.lineRef, "0")
        val l34Key = CoupleKey(l34.lineRef, "1")
        waitForTag(coupleTag(l1West))
        descriptionHas(coupleTag(l1West), "Ligne 1", "MERIGNAC BEAUDESERT", "dans 4 minutes")
        descriptionHas(coupleTag(l34Key), "Ligne 34", "PESSAC FRANCE ALOUETTE", "dans 9 minutes")
        descriptionLacks(coupleTag(l34Key), "4 minutes")

        click(coupleTag(l1West))
        waitFor("tracé de la ligne 1") { assertTrue(textOf("fake_map_route").startsWith("route=${l1.lineRef}/0/")) }
        assertTrue("tracé simplifié d'au moins 2 points", textOf("fake_map_route").substringAfterLast('/').toInt() >= 2)

        // Autre sens par le menu « → terminus » : un vrai tracé (extrait GTFS).
        click(FULL_DIRECTION_TAG)
        waitForTag("full_couple_${l1.lineRef}_1")
        click("full_couple_${l1.lineRef}_1")
        waitFor("tracé de la ligne 1 sens 1") { assertTrue(textOf("fake_map_route").startsWith("route=${l1.lineRef}/1/")) }
        compose.onNode(hasTestTag(coupleTag(CoupleKey(l1.lineRef, "1")))).assertExists()

        click(FULL_BACK_TAG)
        waitForTag(coupleTag(l34Key))
        click(coupleTag(l34Key))
        waitFor("tracé de la ligne 34 sens 1") { assertTrue(textOf("fake_map_route").startsWith("route=${l34.lineRef}/1/")) }
    }

    @Test
    fun `etoile - cree le favori du bon couple, visible dans la liste, retire apres confirmation seulement`() {
        seed()
        openMapFromHome()
        tapStop(manege.stopPointRef)
        val key = CoupleKey(l34.lineRef, "1")
        waitForTag(coupleTag(key))
        click(coupleTag(key))
        waitForTag(starTag(key))
        descriptionHas(starTag(key), "Favori", "ligne 34", "arrêt Manège")
        assertToggle(starTag(key), ToggleableState.Off)
        assertNoSelectedProperty(starTag(key))
        click(starTag(key))
        waitFor("favori créé") { assertEquals(1, favorites.size) }
        favorites.single().let {
            assertEquals(manege.stopPointRef, it.stopPointRef)
            assertEquals(l34.lineRef, it.lineRef)
            assertEquals("1", it.directionRef)
            assertEquals("34", it.lineCode)
        }
        waitFor("étoile cochée") { assertToggle(starTag(key), ToggleableState.On) }
        waitForText("Favori ajouté")

        // Visible dans la liste des favoris (retour : ferme la fiche, puis quitte la carte).
        click(FULL_BACK_TAG)
        click(FULL_BACK_TAG)
        compose.onNode(hasContentDescription("Retour")).performSemanticsAction(SemanticsActions.OnClick)
        waitForText("Mes favoris")
        waitFor("favori dans la liste") { compose.onNode(hasContentDescription("Manège", substring = true)).assertExists() }

        // Retrait : confirmation exigée.
        click("map_entry")
        waitForTag("fake_map_stop_${manege.stopPointRef}")
        tapStop(manege.stopPointRef)
        waitForTag(coupleTag(key))
        click(coupleTag(key))
        waitForTag(starTag(key))
        click(starTag(key))
        waitForText("Retirer ce favori ?")
        assertEquals("rien n'est retiré avant confirmation", 1, favorites.size)
        compose.onNodeWithText("Annuler").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(1, favorites.size)
        click(starTag(key))
        waitForText("Retirer ce favori ?")
        click(MAP_CONFIRM_REMOVE_TAG)
        waitFor("favori retiré") { assertEquals(0, favorites.size) }
        waitFor("étoile décochée") { assertToggle(starTag(key), ToggleableState.Off) }
    }

    @Test
    fun `retour avec l'arret choisi - l'ajout de favori continue sur les lignes de cet arret`() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitForText("Par ligne")
        click("add_choose_on_map")
        waitForTag("fake_map_stop_${quinconces.stopPointRef}")
        tapStop(manege.stopPointRef)
        click(MAP_CHOOSE_TAG)
        // De retour sur l'écran d'ajout, à l'étape « ligne » de CET arrêt.
        waitForText("Choisissez la ligne")
        compose.onNodeWithText("Manège", substring = true).assertExists()
        compose.onNodeWithText("Ligne 1", substring = true).assertExists()
        compose.onNodeWithText("Ligne 34", substring = true).assertExists()
        compose.onNode(hasTestTag(MAP_SCREEN_TAG)).assertDoesNotExist()
        assertEquals(0, favorites.size)
        // L'arrêt n'est consommé qu'une fois : retour à la recherche, puis la carte rouverte et refermée sans choix ne le rejoue pas.
        val activity = controllers.single().get()
        activity.onBackPressedDispatcher.onBackPressed()
        waitFor("retour à la recherche") { compose.onNodeWithText("Choisissez la ligne").assertDoesNotExist(); compose.onNodeWithText("Par ligne").assertExists() }
        click("add_choose_on_map")
        waitForTag(MAP_SCREEN_TAG)
        activity.onBackPressedDispatcher.onBackPressed()
        waitFor("de retour sur l'ajout") { compose.onNode(hasTestTag(MAP_SCREEN_TAG)).assertDoesNotExist(); compose.onNodeWithText("Par ligne").assertExists() }
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        compose.onNodeWithText("Choisissez la ligne").assertDoesNotExist()
    }

    @Test
    fun `bouton Choisir cet arret - le libelle accessible commence par le libelle visible`() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitForText("Par ligne")
        descriptionHas("add_choose_on_map", "Choisir sur la carte")
        assertTrue(description(compose.onNode(hasTestTag("add_choose_on_map")).fetchSemanticsNode()).startsWith("Choisir sur la carte"))
        click("add_choose_on_map")
        waitForTag("fake_map_stop_${manege.stopPointRef}")
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(MAP_CHOOSE_TAG)
        assertTrue(description(compose.onNode(hasTestTag(MAP_CHOOSE_TAG)).fetchSemanticsNode()).startsWith("Choisir cet arrêt"))
    }

    @Test
    fun `camera du modele - centre et zoom courants, pas la derniere demande`() {
        seed()
        openMapFromHome()
        surface.callbacks!!.onCameraIdle(44.90, -0.50, 14.5)
        waitFor("centre et zoom relayés à la vue") {
            val model = surface.lastModel!!
            assertEquals(44.90, model.center.latitude, 1e-9)
            assertEquals(-0.50, model.center.longitude, 1e-9)
            assertEquals(14.5, model.zoom, 1e-9)
        }
    }

    @Test
    fun `recherche - sans la carte, par le moteur de E2, le resultat ouvre la fiche et centre la carte`() {
        seed()
        openMapFromHome()
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).performTextInput("quinc")
        waitForTag(mapResultTag(0))
        descriptionHas(mapResultTag(0), "Quinconces", "A")
        click(mapResultTag(0))
        waitFor("fiche de Quinconces") { assertTrue(textOf("fake_map_selected").endsWith(quinconces.stopPointRef)) }
        assertTrue(textOf("fake_map_camera").contains("@17.0"))
        compose.onNode(hasTestTag(mapResultTag(0))).assertDoesNotExist()
    }

    @Test
    fun `recherche sans resultat - message, la carte reste utilisable`() {
        seed()
        openMapFromHome()
        compose.onNode(hasTestTag(MAP_SEARCH_TAG)).performTextInput("zzzz")
        waitForText("Aucun arrêt pour « zzzz »")
        tapStop(manege.stopPointRef)
    }

    @Test
    // Garde-fou faible : rien n'attend ici un état observable lié au zoom (la carte factice n'en expose pas) ; la logique du seuil est
    // couverte par MapViewModelTest (showZoomHint, zoom 12 puis MIN_STOP_ZOOM).
    fun `sous le seuil de zoom - aucune pastille de message sur la carte`() {
        seed()
        openMapFromHome()
        surface.callbacks!!.onCameraIdle(44.84, -0.64, 12.0)
        waitFor("carte au zoom bas") { compose.onNode(hasTestTag(MAP_SEARCH_TAG)).assertExists() }
        compose.onNodeWithText("Zoomez pour voir les arrêts de la zone").assertDoesNotExist()
        compose.onNodeWithText("Zoomez pour voir plus d'arrêts").assertDoesNotExist()
    }

    @Test
    fun `fond de carte inaccessible - message, arrets et mention OSM restent affiches`() {
        seed()
        openMapFromHome()
        surface.callbacks!!.onBaseMapAvailable(false)
        waitForTag(MAP_BASE_UNAVAILABLE_TAG)
        compose.onNode(hasTestTag(MAP_ATTRIBUTION_TAG)).assertExists()
        tapStop(manege.stopPointRef)
        compose.onNode(hasTestTag(MAP_ATTRIBUTION_TAG)).assertExists()
    }

    @Test
    fun `referentiel vide - message d'attente, aucun plantage`() {
        seed(referentiel = false)
        openMapFromHome(waitForStops = false)
        waitForText("Les arrêts sont en cours de téléchargement…")
        compose.onNode(hasTestTag(MAP_ATTRIBUTION_TAG)).assertExists()
    }

    @Test
    fun `passages indisponibles - la fiche et le trace restent utilisables`() {
        seed()
        container.mapDepartureSourceOverride = DepartureSource { _, _ -> throw java.io.IOException("hors ligne") }
        openMapFromHome()
        tapStop(manege.stopPointRef)
        waitForText("Passages indisponibles pour le moment.")
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
        click(coupleTag(CoupleKey(l1.lineRef, "0")))
        waitForTag(starTag(CoupleKey(l1.lineRef, "0")))
        waitFor("tracé") { assertTrue(textOf("fake_map_route").startsWith("route=")) }
    }

    @Test
    fun `dernier arret vu - memorise a l'ouverture de la fiche et centre la carte a la reouverture`() {
        seed()
        openMapFromHome()
        tapStop(quinconces.stopPointRef)
        waitFor("dernier arrêt mémorisé") { assertEquals(quinconces.stopPointRef, runBlocking { container.lastStopStore.get() }) }
        controllers.forEach { it.pause().stop().destroy() }
        controllers.clear()
        openMapFromHome()
        waitFor("carte centrée sur Quinconces") { assertTrue(textOf("fake_map_camera").contains("${quinconces.latitude},${quinconces.longitude}@17.0")) }
    }

    @Test
    @Config(qualifiers = "night")
    fun `theme sombre - la carte recoit le style sombre et la fiche s'affiche`() {
        seed()
        openMapFromHome()
        assertEquals("dark=true", textOf("fake_map_dark"))
        tapStop(manege.stopPointRef)
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
    }

    @Test
    fun `theme clair - la carte recoit le style clair`() {
        seed()
        openMapFromHome()
        assertEquals("dark=false", textOf("fake_map_dark"))
    }

    @Test
    fun `retour - ferme d'abord la fiche puis quitte la carte`() {
        seed()
        openMapFromHome()
        tapStop(manege.stopPointRef)
        controllers.single().get().onBackPressedDispatcher.onBackPressed()
        waitFor("fiche fermée") { compose.onNode(hasTestTag(MAP_SHEET_TAG)).assertDoesNotExist() }
        compose.onNode(hasTestTag(MAP_SCREEN_TAG)).assertExists()
        controllers.single().get().onBackPressedDispatcher.onBackPressed()
        waitForText("Mes favoris")
    }

    @Test
    fun `l'extrait GTFS embarque est present dans les assets de l'application`() {
        val names = listOf("stops.txt", "routes.txt", "shapes.txt", "trips.txt", "calendar.txt", "calendar_dates.txt", "stop_times.txt")
        names.forEach { name -> context.assets.open("gtfs/$name").use { assertTrue(it.read() >= 0) } }
        // Le démarrage l'a déjà importé (base vide, sans réseau) ; sinon ce repli l'importe : jamais deux fois par-dessus.
        awaitUntil("extrait importé") { runBlocking { container.gtfsRepository.loadEmbeddedIfEmpty(); !container.gtfsRepository.isEmpty() } }
        assertTrue(runBlocking { container.gtfsRepository.shape(l1.lineRef, "0") }.size >= 2)
    }
}
