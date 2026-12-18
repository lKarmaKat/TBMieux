package dev.karmakat.tbmieux.app

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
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
import dev.karmakat.tbmieux.ui.map.MAP_LOCATE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_NEARBY_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PANEL_PILL_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PANEL_TAG
import dev.karmakat.tbmieux.ui.map.MAP_PANEL_TOGGLE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SHEET_CLOSE_TAG
import dev.karmakat.tbmieux.ui.map.NEARBY_TOP_COVER
import dev.karmakat.tbmieux.ui.map.PanelHeights
import dev.karmakat.tbmieux.ui.map.mapNearbyTag
import dev.karmakat.tbmieux.ui.map.mapUserNearbyTag
import java.util.concurrent.TimeUnit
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLooper

/**
 * Câblage du volet des arrêts proches (C6) avec la vraie `MainActivity`, le vrai `TbmNavHost`, la vraie base : seuls la vue de carte
 * et la position sont remplacées. Liens vérifiés : ouverture au cran réduit ; pastille -> mi-hauteur ; ▲/▼ -> cran suivant ; Retour
 * -> cran inférieur ; volet jamais fermé (fiche ouverte puis fermée) ; « Ma position » -> marge de caméra = zone masquée ; changement
 * de cran -> recentrage avec la nouvelle marge ; geste sur la carte -> fin du suivi (le glisser est testé à part : `PanelDragTest`, le geste tactile n'atteint pas le panneau dans l'écran complet sous Robolectric, comme pour la fiche).
 */
@RunWith(RobolectricTestRunner::class)
class MapNearbyPanelWiringTest {
    @get:Rule(order = 0)
    val leak = dev.karmakat.tbmieux.testutil.UncaughtLeakRule()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val application: Application get() = context as Application
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val surface = FakeMapSurface()
    private val location = FakeLocationProvider()
    private val here = UserFix(GeoPoint(44.8401, -0.6402), 30f)

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(MapScenario.now))
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        container.mapScheduleOverride = MapScenario.schedule()
        container.mapDepartureSourceOverride = DepartureSource { stop, _ -> MapScenario.batch(stop) }
        container.locationProviderOverride = location
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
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

    private val activity get() = controllers.single().get()

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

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
        controllers += Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup()
        waitFor("Mes favoris") { compose.onNodeWithText("Mes favoris").assertExists() }
        click("map_entry")
        waitForTag("fake_map_stop_${manege.stopPointRef}")
    }

    private fun bounds(tag: String) = compose.onNode(hasTestTag(tag)).fetchSemanticsNode().boundsInRoot

    private val density get() = activity.resources.displayMetrics.density

    private fun screenDp() = compose.onNode(hasTestTag(MAP_SCREEN_TAG)).fetchSemanticsNode().size.height / density

    private fun panelDp() = bounds(MAP_PANEL_TAG).height / density

    /** Marge de caméra reçue par la vue de carte : (haut, bas) en dp. */
    private fun padding(): Pair<Float, Float> = textOf("fake_map_padding").removePrefix("padding=").split(":").let { it[0].toFloat() to it[1].toFloat() }

    private fun cameraId(): Long = textOf("fake_map_camera").removePrefix("camera=").substringBefore(":").toLong()

    private fun settle(expectedDetentHeight: Float) = waitFor("volet à ${expectedDetentHeight} dp") { assertEquals(expectedDetentHeight, panelDp(), 1f) }

    private val heights get() = PanelHeights.of(screenDp(), 0f)

    @Test
    fun `ouverture de la carte - volet au cran reduit de 88 dp avec la pastille, aucune liste`() {
        openMap()
        waitForTag(MAP_PANEL_PILL_TAG)
        assertEquals(88f, panelDp(), 0.5f)
        compose.onNode(hasTestTag(MAP_NEARBY_TAG)).assertDoesNotExist()
        // Pastille décrite pour TalkBack : sans position, aucun nombre (« Proches » est vide sans géolocalisation).
        val description = compose.onNode(hasTestTag(MAP_PANEL_PILL_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.joinToString(" ")
        assertEquals("Arrêts proches.", description)
    }

    @Test
    fun `toucher la pastille ouvre le volet a mi-hauteur avec la liste`() {
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(MAP_NEARBY_TAG)
        settle(heights.half)
        assertEquals(screenDp() * 0.45f, panelDp(), 1.5f)
        compose.onNode(hasTestTag(MAP_PANEL_PILL_TAG)).assertDoesNotExist()
        // Le bouton « Ma position » est toujours au-dessus du volet.
        assertTrue(bounds(MAP_LOCATE_TAG).bottom <= bounds(MAP_PANEL_TAG).top + 0.5f)
    }

    @Test
    fun `bouton haut-bas - reduit, mi-hauteur, plein ecran, retour au reduit, le volet ne se ferme jamais`() {
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(MAP_NEARBY_TAG)
        settle(heights.half)
        click(MAP_PANEL_TOGGLE_TAG)
        settle(heights.full)
        compose.onNode(hasTestTag(MAP_PANEL_TAG)).assertExists()
        click(MAP_PANEL_TOGGLE_TAG)
        settle(heights.collapsed)
        compose.onNode(hasTestTag(MAP_PANEL_TAG)).assertExists()
        compose.onNode(hasTestTag(MAP_PANEL_PILL_TAG)).assertExists()
    }

    @Test
    fun `Retour descend d'un cran puis quitte la carte au cran reduit`() {
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        click(MAP_PANEL_TOGGLE_TAG)
        settle(heights.full)
        (activity as OnBackPressedDispatcherOwner).onBackPressedDispatcher.onBackPressed()
        settle(heights.half)
        (activity as OnBackPressedDispatcherOwner).onBackPressedDispatcher.onBackPressed()
        settle(heights.collapsed)
        compose.onNode(hasTestTag(MAP_PANEL_TAG)).assertExists()
        (activity as OnBackPressedDispatcherOwner).onBackPressedDispatcher.onBackPressed()
        waitFor("retour aux favoris") { compose.onNodeWithText("Mes favoris").assertExists() }
    }

    @Test
    fun `une fiche ouverte puis fermee - le volet est de retour au meme cran`() {
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(mapNearbyTag(manege2.stopPointRef))
        click(mapNearbyTag(manege2.stopPointRef))
        waitForTag(MAP_SHEET_CLOSE_TAG)
        compose.onNode(hasTestTag(MAP_PANEL_TAG)).assertDoesNotExist()
        click(MAP_SHEET_CLOSE_TAG)
        waitForTag(MAP_PANEL_TAG)
        settle(heights.half)
        waitForTag(MAP_NEARBY_TAG)
    }

    @Test
    fun `Ma position au cran reduit - la marge de camera est la hauteur du volet, le point bleu est centre dans la zone visible`() {
        location.result = LocationResult.Found(here)
        openMap()
        val before = cameraId()
        click(MAP_LOCATE_TAG)
        waitFor("point bleu") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
        waitFor("caméra recentrée") { assertTrue(cameraId() > before) }
        val (top, bottom) = padding()
        assertEquals("marge basse = hauteur du volet", panelDp(), bottom, 1f)
        assertEquals(88f, bottom, 0.5f)
        assertEquals(NEARBY_TOP_COVER.value, top, 0.5f)
        assertTrue(textOf("fake_map_camera").contains("44.8401,-0.6402"))
    }

    @Test
    fun `Ma position - changer de cran recentre avec la nouvelle marge, un geste sur la carte arrete le suivi`() {
        location.result = LocationResult.Found(here)
        openMap()
        click(MAP_LOCATE_TAG)
        waitFor("point bleu") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
        waitFor("marge au cran réduit") { assertEquals(88f, padding().second, 0.5f) }
        val afterLocate = cameraId()

        click(MAP_PANEL_TOGGLE_TAG)
        waitFor("marge à mi-hauteur") { assertEquals(heights.half, padding().second, 0.5f) }
        assertEquals(panelDp(), padding().second, 1f)
        val afterHalf = cameraId()
        assertTrue("recentrage au changement de cran", afterHalf > afterLocate)
        assertTrue(textOf("fake_map_camera").contains("44.8401,-0.6402"))

        click(MAP_PANEL_TOGGLE_TAG)
        waitFor("marge en plein écran") { assertEquals(heights.full, padding().second, 0.5f) }
        assertTrue(cameraId() > afterHalf)

        // L'utilisateur déplace la carte à la main : le suivi s'arrête, plus de recentrage.
        compose.runOnUiThread { surface.callbacks!!.onUserMovedMap() }
        compose.waitForIdle()
        val stopped = cameraId()
        click(MAP_PANEL_TOGGLE_TAG)
        settle(heights.collapsed)
        assertEquals("pas de recentrage sans suivi", stopped, cameraId())
        assertEquals("la marge n'est plus mise à jour", heights.full, padding().second, 0.5f)
    }

    @Test
    fun `Ma position - ouvrir une fiche arrete le suivi, la camera n'est plus recentree`() {
        location.result = LocationResult.Found(here)
        openMap()
        click(MAP_LOCATE_TAG)
        waitFor("point bleu") { assertTrue(textOf("fake_map_user").startsWith("user=44.8401")) }
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(mapUserNearbyTag(manege2.stopPointRef))
        waitFor("marge à mi-hauteur") { assertEquals(heights.half, padding().second, 0.5f) }
        click(mapUserNearbyTag(manege2.stopPointRef))
        waitForTag(MAP_SHEET_CLOSE_TAG)
        val opened = cameraId()
        click(MAP_SHEET_CLOSE_TAG)
        waitForTag(MAP_PANEL_TAG)
        click(MAP_PANEL_TOGGLE_TAG)
        settle(heights.full)
        assertEquals(opened, cameraId())
    }

    // --- C8 : onglets « Proches » / « Dans la zone » dans l'application réelle -------------------------------------------

    @Test
    fun `onglets - Proches sans position montre le texte et le bouton, Dans la zone montre la liste, retour sans liste`() {
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        compose.onNode(hasTestTag(MAP_NEARBY_TAG)).assertDoesNotExist()
        compose.onNode(hasTestTag(mapNearbyTag(manege2.stopPointRef))).assertDoesNotExist()
        assertEquals(0, location.calls)
        showZone()
        waitForTag(MAP_NEARBY_TAG)
        waitForTag(mapNearbyTag(manege2.stopPointRef))
        compose.onNode(hasTestTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_TAG)).assertDoesNotExist()
        click(dev.karmakat.tbmieux.ui.map.MAP_TAB_NEARBY_TAG)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        gone(mapNearbyTag(manege2.stopPointRef))
    }

    @Test
    fun `Dans la zone sous le zoom 14 - le message de zoom, puis la liste revient en zoomant`() {
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        showZone()
        waitForTag(mapNearbyTag(manege2.stopPointRef))
        surface.callbacks!!.onCameraIdle(manege2.latitude, manege2.longitude, 12.0)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_ZONE_HINT_TAG)
        gone(mapNearbyTag(manege2.stopPointRef))
        surface.callbacks!!.onCameraIdle(manege2.latitude, manege2.longitude, 15.0)
        waitForTag(mapNearbyTag(manege2.stopPointRef))
    }

    @Test
    fun `Proches sans position - le bouton Activer la geolocalisation lance Ma position, la liste autour de la position apparait`() {
        location.result = LocationResult.Found(here)
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        click(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_USER_NEARBY_TAG)
        assertEquals(1, location.calls)
        compose.onNode(hasTestTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_TAG)).assertDoesNotExist()
    }

    /** Réponse du système à la demande de permission (la vraie boîte de dialogue n'existe pas sous Robolectric). */
    private fun answerPermissionRequest(granted: Boolean) {
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission) { "aucune permission demandée" }
        if (granted) shadowOf(application).grantPermissions(*request.requestedPermissions)
        val results = IntArray(request.requestedPermissions.size) { if (granted) android.content.pm.PackageManager.PERMISSION_GRANTED else android.content.pm.PackageManager.PERMISSION_DENIED }
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, results)
        org.robolectric.util.ReflectionHelpers.setField(activity, "mHasCurrentPermissionsRequest", false)
        compose.waitForIdle()
    }

    @Test
    fun `Proches - refus de la permission puis Reglages de l'application, retour avec la permission accordee - le bouton redevient Activer`() {
        shadowOf(application).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        openMap()
        click(MAP_PANEL_TOGGLE_TAG)
        waitForTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        compose.onNodeWithText("Activer la géolocalisation").assertExists()
        click(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        answerPermissionRequest(granted = false)
        // Refus définitif (aucune explication possible) : le bouton ouvre les réglages de l'application.
        waitFor("bouton Réglages") { compose.onNode(hasTestTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)).assert(androidx.compose.ui.test.hasText("Réglages de l'application")) }
        click(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)
        val intent = shadowOf(application).nextStartedActivity
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:" + context.packageName, intent.dataString)
        // Retour des réglages, permission accordée là : l'écran revient au premier plan, l'état d'échec est effacé.
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        controllers.single().pause().stop().restart().start().resume()
        waitFor("bouton Activer") { compose.onNode(hasTestTag(dev.karmakat.tbmieux.ui.map.MAP_NEARBY_LOCATE_BUTTON_TAG)).assert(androidx.compose.ui.test.hasText("Activer la géolocalisation")) }
    }
}
