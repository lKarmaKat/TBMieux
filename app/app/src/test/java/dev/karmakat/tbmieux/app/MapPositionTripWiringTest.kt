package dev.karmakat.tbmieux.app

import dev.karmakat.tbmieux.ui.map.TIMETABLE_DATE_TAG
import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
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
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.LocationResult
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.domain.UserFix
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.testutil.FakeLocationProvider
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.MapScenario.manege2
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.map.COURSE_ADD_TRIP_TAG
import dev.karmakat.tbmieux.ui.map.COURSE_PANEL_TAG
import dev.karmakat.tbmieux.ui.map.MAP_ADD_TRIP_TAG
import dev.karmakat.tbmieux.ui.map.MAP_CHOOSE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_CLEAR_LOCATION_TAG
import dev.karmakat.tbmieux.ui.map.MAP_USER_FOUND_TAG
import dev.karmakat.tbmieux.ui.map.MAP_LOCATE_MESSAGE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_LOCATE_RETRY_TAG
import dev.karmakat.tbmieux.ui.map.MAP_LOCATE_SETTINGS_TAG
import dev.karmakat.tbmieux.ui.map.MAP_LOCATE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_NEARBY_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PANEL_TOGGLE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.FULL_BACK_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SHEET_TAG
import dev.karmakat.tbmieux.ui.map.MAP_USER_NEARBY_TAG
import dev.karmakat.tbmieux.ui.map.coupleTag
import dev.karmakat.tbmieux.ui.trips.LINE_GRID_CONFIRM_TAG
import dev.karmakat.tbmieux.ui.trips.LINE_GRID_FILTER_ALL_TAG
import dev.karmakat.tbmieux.ui.trips.LINE_GRID_FILTER_SERVED_TAG
import dev.karmakat.tbmieux.ui.trips.LINE_GRID_TAG
import dev.karmakat.tbmieux.ui.trips.LINE_GRID_WARNING_TAG
import dev.karmakat.tbmieux.ui.trips.lineGridCellTag
import dev.karmakat.tbmieux.ui.map.mapUserNearbyTag
import dev.karmakat.tbmieux.ui.map.timetableRowTag
import dev.karmakat.tbmieux.widget.WidgetIntents
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

/**
 * Câblage de C3 avec la vraie `MainActivity`, le vrai `TbmNavHost`, la vraie base : seuls la vue de carte, stop-monitoring, les
 * horaires du GTFS et la position (`FakeLocationProvider`) sont remplacés. Chaque lien clic -> effet est vérifié :
 * « Ma position » -> demande de permission (seulement à ce moment), accordée -> point bleu et arrêts proches, refusée -> message et
 * carte utilisable, arrêt proche touché -> bonne fiche ; « + Trajet » et « Ajouter à un trajet » -> édition préremplie ; retour.
 */
@RunWith(RobolectricTestRunner::class)
class MapPositionTripWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val application: Application get() = context as Application
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val surface = FakeMapSurface()
    private val location = FakeLocationProvider()
    private val here = UserFix(GeoPoint(44.8401, -0.6402), 30f)

    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private val fine = Manifest.permission.ACCESS_FINE_LOCATION

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(MapScenario.now))
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        container.mapScheduleOverride = MapScenario.schedule()
        container.mapDepartureSourceOverride = DepartureSource { stop, _ -> MapScenario.batch(stop) }
        container.locationProviderOverride = location
        shadowOf(application).denyPermissions(coarse, fine)
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
        (container.clock as SwitchableClock).reset()
        container.mapSurfaceOverride = null
        container.nearbyRadiusOverride = null
        container.mapScheduleOverride = null
        container.mapDepartureSourceOverride = null
        container.locationProviderOverride = null
    }

    private fun seed() = runBlocking {
        container.database.referentielDao().replaceAll(
            lines = listOf(l1, l34, MapScenario.l59).map { LineEntity(it.lineRef, it.code, "Ligne ${it.code}") },
            directions = emptyList(),
            areas = listOf("bordeaux:StopPoint:BP:BMANEGE:LOC" to "Manège", "bordeaux:StopPoint:BP:TQUINC:LOC" to "Quinconces")
                .map { (ref, name) -> StopAreaEntity(ref, name, normalizeForSearch(name)) },
            stopPoints = MapScenario.stops.map { StopPointEntity(it.stopPointRef, it.areaRef, it.name, it.latitude, it.longitude) },
            stopPointLines = MapScenario.stops.flatMap { s -> s.lines.map { StopPointLineEntity(s.stopPointRef, it.lineRef) } },
        )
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

    private val activity get() = controllers.single().get()

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun waitForText(text: String, substring: Boolean = false) = waitFor("« $text » affiché") { compose.onNodeWithText(text, substring = substring).assertExists() }

    private fun gone(tag: String) = waitFor("« $tag » absent") { compose.onNode(hasTestTag(tag)).assertDoesNotExist() }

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

    private fun textOf(tag: String): String =
        compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun openMap() {
        seed()
        launch()
        waitForText("Mes favoris")
        click("map_entry")
        waitForTag("fake_map_stop_${manege.stopPointRef}")
    }

    /** Réponse du système à la demande de permission (la vraie boîte de dialogue n'existe pas sous Robolectric). */
    private fun answerPermissionRequest(granted: Boolean) {
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission) { "aucune permission demandée" }
        if (granted) shadowOf(application).grantPermissions(*request.requestedPermissions)
        val results = IntArray(request.requestedPermissions.size) { if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED }
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, results)
        // Le système lève lui-même ce drapeau en livrant la réponse ; sans cela, une seconde demande serait annulée d'office (résultat vide).
        org.robolectric.util.ReflectionHelpers.setField(activity, "mHasCurrentPermissionsRequest", false)
        compose.waitForIdle()
    }

    // --- Ma position -------------------------------------------------------------------------------------------------

    @Test
    fun `ouvrir la carte ne demande ni permission ni position`() {
        openMap()
        compose.onNode(hasTestTag(MAP_LOCATE_TAG)).assertExists()
        assertNull("aucune permission demandée à l'ouverture", shadowOf(activity).lastRequestedPermission)
        assertEquals(0, location.calls)
        assertEquals("user=none", textOf("fake_map_user"))
        compose.onNode(hasTestTag(MAP_USER_NEARBY_TAG)).assertDoesNotExist()
        // Le volet s'ouvre au cran réduit (C6) ; « Proches » sans position : texte et bouton, aucune liste, toujours aucune permission demandée (C8).
        compose.onNode(hasTestTag(MAP_NEARBY_TAG)).assertDoesNotExist()
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        compose.onNode(hasTestTag(MAP_NEARBY_TAG)).assertDoesNotExist()
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(0, location.calls)
    }

    @Test
    fun `Ma position - la permission est demandee au toucher, accordee on voit le point bleu et les arrets proches`() {
        location.result = LocationResult.Found(here)
        openMap()
        click(MAP_LOCATE_TAG)
        // Les deux permissions sont demandées, rien n'est lu avant la réponse.
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(setOf(coarse, fine), request.requestedPermissions.toSet())
        assertEquals(0, location.calls)
        answerPermissionRequest(granted = true)
        waitFor("point bleu") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401,-0.6402")) }
        assertEquals(1, location.calls)
        // Caméra recentrée sur la position, liste des arrêts proches de l'utilisateur.
        waitFor("caméra recentrée") { assertTrue(textOf("fake_map_camera").contains("44.8401,-0.6402@16.0")) }
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(MAP_USER_NEARBY_TAG)
        waitForTag(mapUserNearbyTag(manege2.stopPointRef))
        compose.onNode(hasTestTag(MAP_NEARBY_TAG)).assertDoesNotExist()
    }

    @Test
    fun `position approximative seulement - accordee, la recherche se fait quand meme`() {
        location.result = LocationResult.Found(here)
        openMap()
        click(MAP_LOCATE_TAG)
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
        shadowOf(application).grantPermissions(coarse)
        val results = IntArray(request.requestedPermissions.size) { i ->
            if (request.requestedPermissions[i] == coarse) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        }
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, results)
        waitFor("point bleu") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
    }

    @Test
    fun `permission deja accordee - pas de nouvelle demande, la position est lue directement`() {
        location.result = LocationResult.Found(here)
        shadowOf(application).grantPermissions(coarse)
        openMap()
        click(MAP_LOCATE_TAG)
        waitFor("point bleu") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
        assertNull(shadowOf(activity).lastRequestedPermission)
    }

    @Test
    fun `arret proche touche - la fiche du bon arret s'ouvre, la liste revient a sa fermeture`() {
        location.result = LocationResult.Found(here)
        shadowOf(application).grantPermissions(fine)
        openMap()
        click(MAP_LOCATE_TAG)
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(mapUserNearbyTag(manege2.stopPointRef))
        click(mapUserNearbyTag(manege2.stopPointRef))
        waitFor("fiche du quai le plus proche") {
            compose.onNode(hasTestTag(MAP_SHEET_TAG)).assertExists()
            assertTrue(textOf("fake_map_selected").endsWith(manege2.stopPointRef))
        }
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
        compose.onNode(hasTestTag(MAP_USER_NEARBY_TAG)).assertDoesNotExist()
        click(FULL_BACK_TAG)
        waitForTag(MAP_USER_NEARBY_TAG)
        // Le point bleu reste affiché.
        assertTrue(textOf("fake_map_user").startsWith("user=44.8401"))
    }

    @Test
    fun `permission refusee - message, la carte reste utilisable, lien vers les reglages de l'application`() {
        openMap()
        click(MAP_LOCATE_TAG)
        answerPermissionRequest(granted = false)
        waitForTag(MAP_LOCATE_MESSAGE_TAG)
        waitForText("Position refusée", substring = true)
        assertEquals(0, location.calls)
        assertEquals("user=none", textOf("fake_map_user"))
        // Sous Robolectric le système ne propose plus d'explication : refus définitif, lien vers les réglages de l'application.
        click(MAP_LOCATE_SETTINGS_TAG)
        val settings = shadowOf(application).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.action)
        assertEquals("package:${context.packageName}", settings.dataString)
        // La carte est toujours utilisable : toucher un arrêt ouvre sa fiche.
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(MAP_SHEET_TAG)
        assertTrue(textOf("fake_map_selected").endsWith(manege.stopPointRef))
    }

    @Test
    fun `refus simple - le systeme propose encore d'expliquer - message Position non autorisee, Reessayer, pas de lien vers les reglages`() {
        shadowOf(application.packageManager).setShouldShowRequestPermissionRationale(fine, true)
        openMap()
        click(MAP_LOCATE_TAG)
        answerPermissionRequest(granted = false)
        waitForTag(MAP_LOCATE_MESSAGE_TAG)
        waitForText("Position non autorisée", substring = true)
        compose.onNode(hasTestTag(MAP_LOCATE_SETTINGS_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(MAP_LOCATE_RETRY_TAG)).assertExists()
        assertEquals(0, location.calls)
        // Réessayer redemande la permission.
        click(MAP_LOCATE_RETRY_TAG)
        checkNotNull(shadowOf(activity).lastRequestedPermission)
        location.result = LocationResult.Found(here)
        answerPermissionRequest(granted = true)
        waitFor("point bleu après réessai") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
    }

    @Test
    fun `demande interrompue (resultat vide) - ce n'est pas un refus, aucun message, le bouton reste utilisable`() {
        openMap()
        click(MAP_LOCATE_TAG)
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
        // Pendant la demande : bouton désactivé.
        compose.onNode(hasTestTag(MAP_LOCATE_TAG)).assertIsNotEnabled()
        activity.onRequestPermissionsResult(request.requestCode, emptyArray(), IntArray(0))
        compose.waitForIdle()
        compose.onNode(hasTestTag(MAP_LOCATE_MESSAGE_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(MAP_LOCATE_TAG)).assertIsEnabled()
        assertEquals(0, location.calls)
    }

    @Test
    fun `position trouvee - annoncee, Effacer ma position revient a la liste du centre de la carte`() {
        location.result = LocationResult.Found(here)
        shadowOf(application).grantPermissions(coarse)
        openMap()
        click(MAP_LOCATE_TAG)
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(MAP_USER_FOUND_TAG)
        assertEquals(androidx.compose.ui.semantics.LiveRegionMode.Polite, compose.onNode(hasTestTag(MAP_USER_FOUND_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.LiveRegion))
        click(MAP_CLEAR_LOCATION_TAG)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        compose.onNode(hasTestTag(MAP_USER_NEARBY_TAG)).assertDoesNotExist()
        assertEquals("user=none", textOf("fake_map_user"))
    }

    // --- Mode « choisir un arrêt » -------------------------------------------------------------------------------------

    private fun openPickMap() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitForText("Par ligne")
        click("add_choose_on_map")
        waitForTag(MAP_SCREEN_TAG)
        waitForTag("fake_map_stop_${manege.stopPointRef}")
    }

    @Test
    fun `mode choisir - Ma position fonctionne, l'arret proche touche ouvre sa fiche et Choisir reste proposé`() {
        location.result = LocationResult.Found(here)
        openPickMap()
        click(MAP_LOCATE_TAG)
        answerPermissionRequest(granted = true)
        waitFor("point bleu") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(mapUserNearbyTag(manege2.stopPointRef))
        click(mapUserNearbyTag(manege2.stopPointRef))
        waitForTag(MAP_SHEET_TAG)
        assertTrue(textOf("fake_map_selected").endsWith(manege2.stopPointRef))
        compose.onNode(hasTestTag(MAP_CHOOSE_TAG)).assertExists()
        compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).assertDoesNotExist()
    }

    @Test
    fun `mode choisir - pas d'acces aux horaires complets, donc jamais de detail de course ni d'Ajouter a un trajet`() {
        openPickMap()
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
        compose.onNode(hasTestTag(TIMETABLE_DATE_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(COURSE_ADD_TRIP_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).assertDoesNotExist()
    }

    @Test
    fun `localisation desactivee - message, reglages de localisation, Reessayer relance la recherche`() {
        location.result = LocationResult.Disabled
        shadowOf(application).grantPermissions(coarse, fine)
        openMap()
        click(MAP_LOCATE_TAG)
        waitForTag(MAP_LOCATE_MESSAGE_TAG)
        waitForText("La localisation est désactivée", substring = true)
        assertEquals(1, location.calls)
        click(MAP_LOCATE_SETTINGS_TAG)
        assertEquals(Settings.ACTION_LOCATION_SOURCE_SETTINGS, shadowOf(application).nextStartedActivity.action)
        location.result = LocationResult.Found(here)
        click(MAP_LOCATE_RETRY_TAG)
        waitFor("point bleu après réessai") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
        assertEquals(2, location.calls)
        compose.onNode(hasTestTag(MAP_LOCATE_MESSAGE_TAG)).assertDoesNotExist()
    }

    // --- « + Trajet » et « Ajouter à un trajet » -------------------------------------------------------------------------

    private fun openSheet() {
        openMap()
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
        click(coupleTag(CoupleKey(l1.lineRef, "0")))
        waitForTag("map_add_trip")
    }

    private fun fieldValues() = compose.onNode(hasTestTag("step_form")).fetchSemanticsNode().let { node ->
        // Texte de tous les enfants (libellés et valeurs des champs) dans l'ordre d'affichage.
        fun collect(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
            n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() + n.children.flatMap(::collect)
        collect(node)
    }

    private fun assertFormValue(label: String, value: String) = waitFor("« $label » = « $value »") {
        val texts = fieldValues()
        val index = texts.indexOf(label)
        assertTrue("champ $label absent : $texts", index >= 0)
        assertEquals(value, texts[index + 1])
    }

    @Test
    fun `+ Trajet - l'edition d'un nouveau trajet s'ouvre avec la ligne, le sens et la montee de la fiche`() {
        openSheet()
        // Couple sélectionné par défaut : ligne 1, sens 0.
        click("map_add_trip")
        waitForTag("step_form")
        waitForText("Créer un trajet")
        assertFormValue("Ligne", "Ligne 1 · Bus")
        assertFormValue("Monter à", "Manège")
        assertFormValue("Sens", "Aller")
        assertFormValue("Descendre à", "Choisir")
    }

    @Test
    fun `Changer de ligne avec la montee deja choisie - grille filtree sur les lignes de l'arret, avertissement si on en choisit une autre`() {
        openSheet()
        click("map_add_trip")
        waitForTag("step_form")
        assertFormValue("Monter à", "Manège")
        waitForText("Ligne 1 · Bus")
        compose.onNodeWithText("Ligne 1 · Bus").performSemanticsAction(SemanticsActions.OnClick)
        // Lignes de l'arrêt (1 et 34) d'office ; la ligne A (Quinconces) n'y est pas.
        waitForTag(lineGridCellTag(l1.lineRef))
        waitFor("filtre « Lignes de l'arrêt » choisi d'office") {
            compose.onNode(hasTestTag(LINE_GRID_FILTER_SERVED_TAG)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        }
        compose.onNode(hasTestTag(lineGridCellTag(l34.lineRef))).assertExists()
        compose.onNode(hasTestTag(lineGridCellTag(MapScenario.l59.lineRef))).assertDoesNotExist()
        // Toutes les lignes : A revient, estompée ; la choisir avertit mais reste permis.
        click(LINE_GRID_FILTER_ALL_TAG)
        waitForTag(lineGridCellTag(MapScenario.l59.lineRef))
        click(lineGridCellTag(MapScenario.l59.lineRef))
        waitForTag(LINE_GRID_WARNING_TAG)
        assertEquals("La ligne A ne dessert pas l'arrêt « Manège ».", textOf(LINE_GRID_WARNING_TAG))
        click(LINE_GRID_CONFIRM_TAG)
        gone(LINE_GRID_TAG)
        assertFormValue("Ligne", "Ligne A · Tram")
    }

    @Test
    fun `+ Trajet - un autre couple donne une autre ligne et un autre sens, retour a la carte avec la fiche conservee`() {
        openSheet()
        // Retour à la liste de l'arrêt pour choisir une autre ligne.
        click("full_back")
        waitForTag(coupleTag(CoupleKey(l34.lineRef, "1")))
        click(coupleTag(CoupleKey(l34.lineRef, "1")))
        waitFor("couple 34 sélectionné") { assertTrue(textOf("fake_map_route").startsWith("route=${l34.lineRef}/1/")) }
        click(MAP_ADD_TRIP_TAG)
        waitForTag("step_form")
        assertFormValue("Ligne", "Ligne 34 · Bus")
        assertFormValue("Sens", "Retour")
        assertFormValue("Monter à", "Manège")
        // Retour : la carte retrouve sa fiche, au même couple.
        compose.onNode(hasContentDescription("Retour")).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(MAP_SHEET_TAG)
        compose.onNode(hasTestTag("step_form")).assertDoesNotExist()
        assertTrue(textOf("fake_map_route").startsWith("route=${l34.lineRef}/1/"))
    }

    @Test
    fun `Ajouter a un trajet depuis le detail d'une course - meme preremplissage, retour au detail`() {
        openSheet()
        waitForTag(MAP_SHEET_TAG)
        waitForTag(timetableRowTag(3))
        click(timetableRowTag(3))
        waitForTag(COURSE_PANEL_TAG)
        // Voice Access : le nom accessible commence par le libellé visible.
        val description = compose.onNode(hasTestTag(COURSE_ADD_TRIP_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.first()
        assertTrue(description, description.startsWith("Ajouter à un trajet"))
        click(COURSE_ADD_TRIP_TAG)
        waitForTag("step_form")
        assertFormValue("Ligne", "Ligne 1 · Bus")
        assertFormValue("Monter à", "Manège")
        assertFormValue("Sens", "Aller")
        compose.onNode(hasContentDescription("Retour")).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(COURSE_PANEL_TAG)
    }

    @Test
    fun `mode choisir un arret - ni + Trajet ni Ajouter a un trajet`() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitForText("Par ligne")
        click("add_choose_on_map")
        waitForTag(MAP_SCREEN_TAG)
        waitForTag("fake_map_stop_${manege.stopPointRef}")
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(MAP_SHEET_TAG)
        compose.onNode(hasTestTag(MAP_ADD_TRIP_TAG)).assertDoesNotExist()
    }
}
