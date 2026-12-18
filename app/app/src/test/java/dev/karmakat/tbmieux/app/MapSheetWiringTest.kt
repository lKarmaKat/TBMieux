package dev.karmakat.tbmieux.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.NoSchedule
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.domain.normalizeForSearch
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.day
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.l34
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.map.COURSE_BACK_TAG
import dev.karmakat.tbmieux.ui.map.COURSE_PANEL_TAG
import dev.karmakat.tbmieux.ui.map.FULL_BACK_TAG
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.ui.map.FULL_DIRECTION_TAG
import dev.karmakat.tbmieux.ui.map.FULL_MAP_BUTTON_TAG
import dev.karmakat.tbmieux.ui.map.MAP_CHOOSE_TAG
import dev.karmakat.tbmieux.ui.map.MAP_FULL_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SHEET_CLOSE_TAG
import dev.karmakat.tbmieux.ui.map.TIMETABLE_PARTIAL_TAG
import dev.karmakat.tbmieux.ui.map.TIMETABLE_RETRY_TAG
import dev.karmakat.tbmieux.widget.WidgetIntents
import androidx.compose.ui.test.assertCountEquals
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SHEET_TAG
import dev.karmakat.tbmieux.ui.map.PRACTICAL_TAG
import dev.karmakat.tbmieux.ui.map.SHEET_ALL_TIMETABLES_TAG
import dev.karmakat.tbmieux.ui.map.SHEET_BANNER_TAG
import dev.karmakat.tbmieux.ui.map.SHEET_HANDLE_TAG
import dev.karmakat.tbmieux.ui.map.TIMETABLE_DATE_TAG
import dev.karmakat.tbmieux.ui.map.TIMETABLE_NEXT_TAG
import dev.karmakat.tbmieux.ui.map.TIMETABLE_PREV_TAG
import dev.karmakat.tbmieux.ui.map.TIMETABLE_UPDATED_TAG
import dev.karmakat.tbmieux.ui.map.TRAFFIC_TAG
import dev.karmakat.tbmieux.ui.map.courseStopTag
import dev.karmakat.tbmieux.ui.map.coupleTag
import dev.karmakat.tbmieux.ui.map.fullCoupleTag
import dev.karmakat.tbmieux.ui.map.starTag
import dev.karmakat.tbmieux.ui.map.timetableDateChoiceTag
import dev.karmakat.tbmieux.ui.map.timetableHourTag
import dev.karmakat.tbmieux.ui.map.timetableRowTag
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Câblage de la fiche à trois crans (C2) avec la vraie `MainActivity`, le vrai `TbmNavHost` et la vraie base : seuls la vue de
 * carte, stop-monitoring et les horaires du GTFS (`FakeSchedule`) sont remplacés. Chaque lien clic -> effet est vérifié : tirer ou
 * toucher -> cran changé ; pastille d'heure -> liste de l'heure ; ‹ › -> jour suivant / précédent ; heure -> détail de la course ;
 * retour du détail -> fiche conservée ; « Infos pratiques » -> intent ; « Carte » -> mi-hauteur.
 */
@RunWith(RobolectricTestRunner::class)
class MapSheetWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val surface = FakeMapSurface()
    private val schedule: FakeSchedule = MapScenario.schedule()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        (container.clock as SwitchableClock).use(TestClock(MapScenario.now))
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        container.mapScheduleOverride = schedule
        container.mapDepartureSourceOverride = DepartureSource { stop, _ -> MapScenario.batch(stop) }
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
            },
            shapes = data.shapes.map { dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity(it.lineRef, it.directionRef, it.headsign, it.pointCount, it.polyline) },
        )
    }

    private fun launch(intent: Intent = Intent(context, MainActivity::class.java)) {
        controllers += Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    }

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun hasDescribed(text: String) =
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun waitForDescribed(text: String) = waitFor("« $text » décrit") { assertTrue(hasDescribed(text)) }

    private fun waitForText(text: String) = waitFor("« $text » affiché") { compose.onNodeWithText(text).assertExists() }

    private fun gone(tag: String) = waitFor("« $tag » absent") { compose.onNode(hasTestTag(tag)).assertDoesNotExist() }

    private fun click(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun description(node: SemanticsNode): String =
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private fun descriptionOf(tag: String) = description(compose.onNode(hasTestTag(tag)).fetchSemanticsNode())

    private fun textOf(tag: String): String =
        compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    /** Actions d'accessibilité de la poignée (le geste tactile lui-même est couvert par DetentDragTest). */
    private fun handleAction(label: String) {
        val actions = compose.onNode(hasTestTag(SHEET_HANDLE_TAG)).fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
        val action = actions.first { it.label == label }
        compose.runOnUiThread { action.action() }
        compose.waitForIdle()
    }

    private fun swipeVertically(tag: String, up: Boolean) {
        check(tag == SHEET_HANDLE_TAG)
        handleAction(if (up) context.getString(R.string.sheet_handle_up) else context.getString(R.string.sheet_handle_down))
    }

    private fun assertSelected(tag: String, expected: Boolean) =
        compose.onNode(hasTestTag(tag)).assert(SemanticsMatcher("sélectionné = $expected") { it.config.getOrNull(SemanticsProperties.Selected) == expected })

    private fun assertDisabled(tag: String, expected: Boolean) =
        compose.onNode(hasTestTag(tag)).assert(SemanticsMatcher("désactivé = $expected") { (SemanticsProperties.Disabled in it.config) == expected })

    private val backDispatcher get() = controllers.single().get().onBackPressedDispatcher

    /** Ouvre la carte, touche le Manège et attend sa fiche à mi-hauteur. */
    private fun openSheet() {
        seed()
        launch()
        waitForText("Mes favoris")
        click("map_entry")
        waitForTag("fake_map_stop_${manege.stopPointRef}")
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
    }

    private fun openFull() {
        openSheet()
        click(SHEET_ALL_TIMETABLES_TAG)
        waitForTag(MAP_FULL_TAG)
        waitForTag(timetableRowTag(3))
    }

    // --- Crans ----------------------------------------------------------------------------------------------------

    @Test
    fun `toucher la poignee - la fiche passe en plein ecran puis revient a mi-hauteur`() {
        openSheet()
        compose.onNode(hasTestTag(MAP_FULL_TAG)).assertDoesNotExist()
        click(SHEET_HANDLE_TAG)
        waitForTag(MAP_FULL_TAG)
        gone(MAP_SHEET_TAG)
        click(FULL_MAP_BUTTON_TAG)
        waitForTag(MAP_SHEET_TAG)
        gone(MAP_FULL_TAG)
    }

    @Test
    fun `le bouton Tous les horaires ouvre le plein ecran et lit les horaires du bon couple et du jour`() {
        openFull()
        assertEquals(listOf<Any>(manege.stopPointRef, l1.lineRef, "0", day), schedule.requests.first())
        // Titre de l'en-tête : le couple affiché est celui de la ligne 1 vers MERIGNAC BEAUDESERT.
        waitFor("sens affiché") { assertTrue(descriptionOf(FULL_DIRECTION_TAG).contains("MERIGNAC BEAUDESERT")) }
    }

    @Test
    fun `tirer la poignee vers le haut ouvre le plein ecran, tirer vers le bas la reduit en bandeau, toucher le bandeau la rouvre`() {
        openSheet()
        swipeVertically(SHEET_HANDLE_TAG, up = true)
        waitForTag(MAP_FULL_TAG)
        click(FULL_MAP_BUTTON_TAG)
        waitForTag(SHEET_HANDLE_TAG)
        swipeVertically(SHEET_HANDLE_TAG, up = false)
        waitForTag(SHEET_BANNER_TAG)
        gone(SHEET_HANDLE_TAG)
        // Le bandeau garde le badge, l'arrêt et l'étoile (même couple).
        waitForDescribed("Manège")
        compose.onNode(hasTestTag(starTag(CoupleKey(l1.lineRef, "0")))).assertExists()
        click(SHEET_BANNER_TAG)
        waitForTag(MAP_SHEET_TAG)
        gone(SHEET_BANNER_TAG)
    }

    @Test
    fun `l'etoile du bandeau cree le favori du couple affiche`() {
        openSheet()
        swipeVertically(SHEET_HANDLE_TAG, up = false)
        waitForTag(SHEET_BANNER_TAG)
        click(starTag(CoupleKey(l1.lineRef, "0")))
        waitFor("favori créé") {
            val favorites = runBlocking { container.favoriteRepository.favorites.first() }
            assertEquals(listOf(l1.lineRef to "0"), favorites.map { it.lineRef to it.directionRef })
        }
    }

    @Test
    fun `retour systeme - le plein ecran redescend a mi-hauteur, puis la fiche se ferme, puis la carte se quitte`() {
        openFull()
        backDispatcher.onBackPressed()
        waitForTag(MAP_SHEET_TAG)
        gone(MAP_FULL_TAG)
        backDispatcher.onBackPressed()
        gone(MAP_SHEET_TAG)
        compose.onNode(hasTestTag(MAP_SCREEN_TAG)).assertExists()
        backDispatcher.onBackPressed()
        waitForText("Mes favoris")
    }

    @Test
    fun `fleche retour de l'en-tete - redescend a mi-hauteur`() {
        openFull()
        click(FULL_BACK_TAG)
        waitForTag(MAP_SHEET_TAG)
    }

    // --- Tous les horaires ----------------------------------------------------------------------------------------

    @Test
    fun `pastille d'heure - la liste devient celle de l'heure touchee`() {
        openFull()
        // 13:00 à Paris : l'heure 13 est présélectionnée (13:04 et 13:34).
        assertSelected(timetableHourTag(13), true)
        compose.onNode(hasTestTag(timetableRowTag(3))).assertExists()
        compose.onNode(hasTestTag(timetableRowTag(1))).assertDoesNotExist()
        click(timetableHourTag(12))
        waitForTag(timetableRowTag(1))
        compose.onNode(hasTestTag(timetableRowTag(2))).assertExists()
        compose.onNode(hasTestTag(timetableRowTag(3))).assertDoesNotExist()
        assertSelected(timetableHourTag(12), true)
        assertSelected(timetableHourTag(13), false)
        assertTrue(descriptionOf(timetableRowTag(1)).contains("Beaudésert"))
        assertTrue(descriptionOf(timetableRowTag(1)).contains("12:25"))
        assertTrue(descriptionOf(timetableRowTag(1)).contains("théorique"))
    }

    @Test
    fun `fleches du jour - suivant puis precedent, precedent desactive aujourd'hui`() {
        openFull()
        val today = textOf(TIMETABLE_DATE_TAG).ifEmpty { descriptionOf(TIMETABLE_DATE_TAG) }
        assertTrue(today, today.contains("mardi 15 décembre"))
        assertDisabled(TIMETABLE_PREV_TAG, true)
        assertDisabled(TIMETABLE_NEXT_TAG, false)
        click(TIMETABLE_NEXT_TAG)
        waitForTag(timetableRowTag(11))
        assertTrue(descriptionOf(TIMETABLE_DATE_TAG).contains("mercredi 16 décembre"))
        compose.onNode(hasTestTag(timetableRowTag(3))).assertDoesNotExist()
        assertDisabled(TIMETABLE_PREV_TAG, false)
        assertEquals(day.plusDays(1), schedule.requests.last()[3])
        click(TIMETABLE_PREV_TAG)
        waitForTag(timetableRowTag(3))
        assertTrue(descriptionOf(TIMETABLE_DATE_TAG).contains("mardi 15 décembre"))
        assertEquals(day, schedule.requests.last()[3])
    }

    @Test
    fun `selecteur de date - choisir un jour dans la liste charge ses horaires`() {
        openFull()
        click(TIMETABLE_DATE_TAG)
        waitForTag(timetableDateChoiceTag(day.plusDays(1)))
        click(timetableDateChoiceTag(day.plusDays(1)))
        waitForTag(timetableRowTag(11))
        assertTrue(descriptionOf(TIMETABLE_DATE_TAG).contains("mercredi 16 décembre"))
    }

    @Test
    fun `temps reel - la pastille Mis a jour et le gras avec minutes apparaissent quand l'heure mele des passages temps reel`() {
        openFull()
        waitForTag(TIMETABLE_UPDATED_TAG)
        compose.onNode(hasTestTag(TIMETABLE_UPDATED_TAG) and (hasAnyDescendant(hasText("Mis à jour : 0 s")))).assertExists()
        assertTrue(descriptionOf(timetableRowTag(3)).contains("temps réel"))
        assertTrue(descriptionOf(timetableRowTag(3)).contains("dans 4 minutes"))
        // L'autre passage de l'heure (13:34) reste théorique.
        assertTrue(descriptionOf(timetableRowTag(4)).contains("théorique"))
        // Une heure sans passage temps réel : plus de pastille.
        click(timetableHourTag(12))
        waitFor("pastille retirée") { compose.onNode(hasTestTag(TIMETABLE_UPDATED_TAG)).assertDoesNotExist() }
    }

    @Test
    fun `sens du plein ecran - le menu change de couple et recharge les horaires du nouveau sens`() {
        openFull()
        click(FULL_DIRECTION_TAG)
        val other = dev.karmakat.tbmieux.domain.CoupleKey(l1.lineRef, "1")
        waitForTag("full_couple_${other.lineRef}_${other.directionRef}")
        click("full_couple_${other.lineRef}_${other.directionRef}")
        waitForTag(timetableRowTag(21))
        assertEquals(listOf<Any>(manege.stopPointRef, l1.lineRef, "1", day), schedule.requests.last())
        waitFor("tracé du sens 1") { assertTrue(textOf("fake_map_route").startsWith("route=${l1.lineRef}/1")) }
    }

    @Test
    fun `etoile de l'en-tete du plein ecran - cree puis retire le favori du couple`() {
        openFull()
        click(starTag(CoupleKey(l1.lineRef, "0")))
        waitFor("favori créé") { assertEquals(1, runBlocking { container.favoriteRepository.favorites.first() }.size) }
        click(starTag(CoupleKey(l1.lineRef, "0")))
        waitForTag("map_confirm_remove")
        click("map_confirm_remove")
        waitFor("favori retiré") { assertEquals(0, runBlocking { container.favoriteRepository.favorites.first() }.size) }
    }

    @Test
    fun `horaires indisponibles - message d'attente sans plantage`() {
        schedule.available = false
        openSheet()
        click(SHEET_ALL_TIMETABLES_TAG)
        waitForText("Les horaires ne sont pas encore disponibles : ils doivent être téléchargés.")
    }

    @Test
    fun `horaires indisponibles - Reessayer relance l'import et affiche ensuite les horaires`() {
        schedule.available = false
        var imports = 0
        container.retryGtfsImportOverride = {
            imports++
            schedule.available = true
            true
        }
        try {
            openSheet()
            click(SHEET_ALL_TIMETABLES_TAG)
            waitForTag(TIMETABLE_RETRY_TAG)
            click(TIMETABLE_RETRY_TAG)
            waitForTag(timetableRowTag(3))
            assertEquals(1, imports)
            compose.onNode(hasTestTag(TIMETABLE_RETRY_TAG)).assertDoesNotExist()
        } finally {
            container.retryGtfsImportOverride = null
        }
    }

    @Test
    fun `extrait embarque - note d'horaires incomplets et Reessayer, un jour vide n'est pas annonce comme aucun passage`() {
        schedule.partial = true
        container.retryGtfsImportOverride = { schedule.partial = false; true }
        try {
            openFull()
            waitForTag(TIMETABLE_PARTIAL_TAG)
            waitForTag(TIMETABLE_RETRY_TAG)
            // Dimanche 20 : rien dans l'extrait, mais ce n'est pas un vrai « aucun passage ».
            click(TIMETABLE_DATE_TAG)
            click(timetableDateChoiceTag(day.plusDays(5)))
            waitForText("Aucun passage dans l'extrait d'horaires disponible. Ce n'est pas une certitude : les horaires complets ne sont pas encore téléchargés.")
            compose.onNodeWithText("Aucun passage ce jour-là.").assertDoesNotExist()
            click(TIMETABLE_RETRY_TAG)
            waitForText("Aucun passage ce jour-là.")
            compose.onNode(hasTestTag(TIMETABLE_RETRY_TAG)).assertDoesNotExist()
        } finally {
            container.retryGtfsImportOverride = null
        }
    }

    @Test
    fun `pastilles d'heure - groupe de selection, libelles au singulier et au pluriel`() {
        val extra = schedule.passages.getValue(Triple(l1.lineRef, "0", day)) + MapScenario.passage(41, 1, 5)
        schedule.passages = schedule.passages + (Triple(l1.lineRef, "0", day) to extra)
        openFull()
        assertEquals("1 heure, 1 passage", descriptionOf(timetableHourTag(1)))
        assertEquals("12 heures, 2 passages", descriptionOf(timetableHourTag(12)))
        val group = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)
        compose.onAllNodes(group and hasAnyDescendant(hasTestTag(timetableHourTag(13)))).assertCountEquals(1)
    }

    @Test
    fun `la poignee a une zone tactile d'au moins 48 dp`() {
        openSheet()
        val density = context.resources.displayMetrics.density
        val height = compose.onNode(hasTestTag(SHEET_HANDLE_TAG)).fetchSemanticsNode().size.height
        assertTrue("hauteur $height px", height >= 48 * density - 0.5f)
    }

    @Test
    fun `cran bas - le bandeau a un bouton fermer qui ferme la fiche`() {
        openSheet()
        swipeVertically(SHEET_HANDLE_TAG, up = false)
        waitForTag(SHEET_BANNER_TAG)
        click(MAP_SHEET_CLOSE_TAG)
        gone(SHEET_BANNER_TAG)
        gone(MAP_SHEET_TAG)
    }

    // --- Mode « choisir sur la carte » aux trois crans -------------------------------------------------------------------

    @Test
    fun `mode choisir - Choisir cet arret existe aux trois crans, Tous les horaires est masque, le choix est renvoye`() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitForText("Par ligne")
        click("add_choose_on_map")
        waitForTag("fake_map_stop_${manege.stopPointRef}")
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
        // Mi-hauteur.
        waitForTag(MAP_CHOOSE_TAG)
        compose.onNode(hasTestTag(SHEET_ALL_TIMETABLES_TAG)).assertDoesNotExist()
        // Bandeau.
        swipeVertically(SHEET_HANDLE_TAG, up = false)
        waitForTag(SHEET_BANNER_TAG)
        waitForTag(MAP_CHOOSE_TAG)
        assertTrue(descriptionOf(MAP_CHOOSE_TAG).startsWith("Choisir cet arrêt"))
        click(SHEET_BANNER_TAG)
        waitForTag(MAP_SHEET_TAG)
        // Plein écran.
        swipeVertically(SHEET_HANDLE_TAG, up = true)
        waitForTag(MAP_FULL_TAG)
        waitForTag(MAP_CHOOSE_TAG)
        assertTrue(descriptionOf(MAP_CHOOSE_TAG).startsWith("Choisir cet arrêt"))
        click(MAP_CHOOSE_TAG)
        waitForText("Choisissez la ligne")
    }

    @Test
    fun `mode choisir - le bouton du bandeau renvoie aussi l'arret`() {
        seed()
        launch(WidgetIntents.addFavorite(context))
        waitForText("Par ligne")
        click("add_choose_on_map")
        waitForTag("fake_map_stop_${manege.stopPointRef}")
        click("fake_map_stop_${manege.stopPointRef}")
        waitForTag(coupleTag(CoupleKey(l1.lineRef, "0")))
        swipeVertically(SHEET_HANDLE_TAG, up = false)
        waitForTag(SHEET_BANNER_TAG)
        click(MAP_CHOOSE_TAG)
        waitForText("Choisissez la ligne")
    }

    // --- Détail d'une course --------------------------------------------------------------------------------------

    @Test
    fun `heure touchee - le detail de la course s'ouvre avec l'arret de montee, le trace reste sur la carte`() {
        openFull()
        click(timetableRowTag(3))
        waitForTag(COURSE_PANEL_TAG)
        gone(MAP_FULL_TAG)
        waitForText("Course de 13:04")
        waitForText("→ Beaudésert · horaire théorique")
        assertTrue(descriptionOf(courseStopTag(1)).startsWith("Arrêt de montée, Manège"))
        assertTrue(descriptionOf(courseStopTag(1)).contains("13:04"))
        assertTrue(descriptionOf(courseStopTag(0)).startsWith("Mérignac Centre"))
        // Service de nuit : 25:10 s'affiche 01:10.
        assertTrue(descriptionOf(courseStopTag(3)).contains("01:10"))
        waitFor("tracé de la ligne 1") { assertTrue(textOf("fake_map_route").startsWith("route=${l1.lineRef}/0/")) }
    }

    @Test
    fun `retour du detail - la fiche plein ecran est conservee avec son jour et son heure`() {
        openFull()
        click(TIMETABLE_NEXT_TAG)
        waitForTag(timetableRowTag(11))
        click(timetableHourTag(6))
        waitForTag(timetableRowTag(13))
        // La course 13 n'existe pas dans le détail simulé : « n'existe plus », retour possible.
        click(timetableRowTag(13))
        waitForTag(COURSE_PANEL_TAG)
        waitForText("Cette course n'existe plus dans les horaires.")
        click(COURSE_BACK_TAG)
        waitForTag(MAP_FULL_TAG)
        gone(COURSE_PANEL_TAG)
        assertSelected(timetableHourTag(6), true)
        assertTrue(descriptionOf(TIMETABLE_DATE_TAG).contains("mercredi 16 décembre"))
    }

    @Test
    fun `retour systeme depuis le detail - revient au plein ecran, pas a la carte`() {
        openFull()
        click(timetableRowTag(3))
        waitForTag(COURSE_PANEL_TAG)
        backDispatcher.onBackPressed()
        waitForTag(MAP_FULL_TAG)
        gone(COURSE_PANEL_TAG)
        backDispatcher.onBackPressed()
        waitForTag(MAP_SHEET_TAG)
    }

    // --- Info trafic et infos pratiques -----------------------------------------------------------------------------

    @Test
    fun `info trafic - les messages de la ligne du couple, pas ceux des autres lignes`() {
        val now = MapScenario.now
        runBlocking {
            container.alertCache.replaceAll(
                now, now,
                listOf(
                    Alert("m1", 1, AlertChannel.Perturbation, l1.lineRef, "Tram bloqué à Quinconces", null, null),
                    Alert("m2", 1, AlertChannel.Perturbation, l34.lineRef, "Déviation ligne 34", null, null),
                ),
            )
        }
        openFull()
        waitForDescribed("Tram bloqué à Quinconces")
        assertFalse(hasDescribed("Déviation ligne 34"))
        // Changer de sens garde la ligne : même message ; la ligne 34 (autre couple) montre le sien.
        click(FULL_DIRECTION_TAG)
        waitForTag(fullCoupleTag(couple(l34.lineRef, "1")))
        click(fullCoupleTag(couple(l34.lineRef, "1")))
        waitForDescribed("Déviation ligne 34")
        assertFalse(hasDescribed("Tram bloqué à Quinconces"))
    }

    private fun couple(line: String, dir: String) = dev.karmakat.tbmieux.domain.Couple(
        CoupleKey(line, dir), dev.karmakat.tbmieux.domain.LineSummary(line, ""), "",
    )

    @Test
    fun `info trafic - aucun message connu sur la ligne`() {
        val now = MapScenario.now
        runBlocking { container.alertCache.replaceAll(now, now, emptyList()) }
        openFull()
        waitForTag(TRAFFIC_TAG)
        waitForText("Aucune perturbation connue sur cette ligne.")
    }

    @Test
    fun `lien Infos pratiques - ouvre le site TBM dans le navigateur par un intent VIEW`() {
        openFull()
        click(PRACTICAL_TAG)
        val started = shadowOf(controllers.single().get()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://www.infotbm.com", started.dataString)
        assertTrue(descriptionOf(PRACTICAL_TAG).contains("site TBM"))
    }

    @Test
    fun `sans horaires fournis par le GTFS - la fiche reste utilisable`() {
        container.mapScheduleOverride = NoSchedule
        openSheet()
        click(SHEET_ALL_TIMETABLES_TAG)
        waitForTag(MAP_FULL_TAG)
        waitForText("Les horaires ne sont pas encore disponibles : ils doivent être téléchargés.")
        click(FULL_MAP_BUTTON_TAG)
        waitForTag(MAP_SHEET_TAG)
    }
}
