package dev.karmakat.tbmieux.screenshots

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import dev.karmakat.tbmieux.domain.Couple
import dev.karmakat.tbmieux.domain.DayTimetable
import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.MapUiState
import dev.karmakat.tbmieux.domain.NearbyGroup
import dev.karmakat.tbmieux.domain.SheetDetent
import dev.karmakat.tbmieux.domain.SheetPassages
import dev.karmakat.tbmieux.domain.StopSheet
import dev.karmakat.tbmieux.domain.UserFix
import dev.karmakat.tbmieux.testutil.MapScenario
import dev.karmakat.tbmieux.testutil.MapScenario.l1
import dev.karmakat.tbmieux.testutil.MapScenario.manege
import dev.karmakat.tbmieux.ui.map.FullSheetActions
import dev.karmakat.tbmieux.ui.map.LocateActions
import dev.karmakat.tbmieux.ui.map.MapScreen
import dev.karmakat.tbmieux.ui.theme.TBMieuxTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Captures de l'écran de la carte (fond remplacé par `FakeMapSurface`) : volet des arrêts proches, fiche d'arrêt à mi-hauteur,
 * fiche en plein écran. Une capture par écran et par thème ; la maquette correspondante est citée dans [ScreenshotSupport.MOCKUPS].
 */
abstract class MapScreenshotBase(private val theme: String) {
    @get:Rule
    val compose = createComposeRule()

    private val dark get() = theme == "dark"
    private val base = MapUiState(
        ready = true,
        stops = MapScenario.stops,
        now = MapScenario.now,
        // Couleur et mode (route_type) comme le GTFS les donne : la pastille de bus est carrée.
        colors = mapOf(l1.lineRef to dev.karmakat.tbmieux.domain.RouteColors("00B1EB", "FFFFFF", 3)),
    )
    private val here = UserFix(GeoPoint(44.8401, -0.6402), 25f)

    private val couple = Couple(CoupleKey(l1.lineRef, "0"), l1, "Beaudésert")
    private fun sheet(detent: SheetDetent) = StopSheet(
        stop = manege,
        couples = listOf(couple, Couple(CoupleKey(l1.lineRef, "1"), l1, "Artigues Blancherie")),
        selected = couple.key,
        couplesReady = true,
        detent = detent,
        wheelchair = Wheelchair.Accessible,
        timetable = DayTimetable(MapScenario.day, loading = false, passages = MapScenario.dayPassages, hour = 13),
        passages = SheetPassages.Loaded(MapScenario.batch(), MapScenario.now),
    )

    private fun capture(name: String, state: MapUiState) {
        compose.setContent {
            TBMieuxTheme(darkTheme = dark) {
                MapScreen(
                    state = state,
                    surface = BlankMapSurface(dark),
                    snackbarHostState = SnackbarHostState(),
                    onBack = {}, onQueryChange = {}, onClearSearch = {}, onSelectGroup = {}, onStopTapped = {},
                    onCameraIdle = { _, _, _ -> }, onCloseSheet = {}, onSelectCouple = {}, onToggleExpanded = {},
                    onStar = {}, onConfirmRemove = {}, onDismissRemove = {}, onRefresh = {}, onChoose = {}, onRetryLoad = {},
                    onSetDetent = {}, onDetentUp = {}, onDetentDown = {}, onToggleDetent = {}, onCloseCourse = {},
                    fullActions = FullSheetActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
                    locateActions = LocateActions(),
                    onAddToTrip = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(ScreenshotSupport.path("carte-$name", theme))
    }

    @Test
    fun arretsProchesReduit() = capture(
        "1-arrets-proches",
        base.copy(userFix = here, userNearby = listOf(NearbyGroup("Manège", manege.stopPointRef, 12, listOf(l1), 1)), nearbyDetent = SheetDetent.Half),
    )

    @Test
    fun ficheMiHauteur() = capture("2-fiche-mi-hauteur", base.copy(sheet = sheet(SheetDetent.Half)))

    @Test
    fun ficheUnSens() = capture("4-fiche-un-sens", base.copy(sheet = sheet(SheetDetent.Half).copy(expanded = false)))

    @Test
    fun ficheBus() = capture(
        "8-fiche-bus",
        base.copy(
            sheet = sheet(SheetDetent.Half).copy(expanded = false),
            buses = dev.karmakat.tbmieux.domain.BusLayer(listOf(dev.karmakat.tbmieux.testutil.vehicle("b1", l1.lineRef, "0", MapScenario.now)), false),
        ),
    )

    @Test
    fun fichePleinEcran() = capture("3-fiche-plein-ecran", base.copy(sheet = sheet(SheetDetent.Full)))

    // --- Onglet « Proches » en cartes (C7 T8) ---------------------------------------------------------------------

    private fun shown(minutes: Long, lateMinutes: Long = 0) = dev.karmakat.tbmieux.domain.DeparturePresenter().present(
        dev.karmakat.tbmieux.domain.Departure(
            MapScenario.l34.lineRef, "0", null, "J$minutes",
            MapScenario.now.plusSeconds((minutes + lateMinutes) * 60), MapScenario.now.plusSeconds(minutes * 60),
        ),
        MapScenario.now,
    )!!

    private fun row(
        couple: Couple,
        vararg minutes: Long,
        late: Long = 0,
        perturbation: Boolean = false,
    ) = dev.karmakat.tbmieux.domain.StopRow(
        couple = couple,
        departures = minutes.map { dev.karmakat.tbmieux.domain.StopRowDeparture(shown(it, late), late > 0) },
        emptyReason = null, unavailable = false, missingQuays = false, perturbation = perturbation, dimmed = false,
    )

    private val chut = NearbyGroup("Avenue du Chut", "Q-CHUT", 120, listOf(MapScenario.l34), 2, listOf("Q-CHUT", "Q-CHUT2"))
    private val casals = NearbyGroup("Pablo Casals", "Q-CASALS", 210, listOf(MapScenario.l34), 1, listOf("Q-CASALS"))
    private val toMerignac = Couple(CoupleKey(MapScenario.l34.lineRef, "0"), MapScenario.l34, "Mérignac Les Pins")
    private val toTalence = Couple(CoupleKey(MapScenario.l34.lineRef, "1"), MapScenario.l34, "Talence Peixotto")

    private fun proches(detent: SheetDetent) = base.copy(
        nearbyDetent = detent,
        nearbyTab = dev.karmakat.tbmieux.domain.NearbyTab.Zone,
        zone = listOf(chut, casals),
        nearbyRows = mapOf(
            chut.stopPointRef to listOf(row(toMerignac, 4, 11, 80, perturbation = true), row(toTalence, 8, 15, 30, late = 2)),
            casals.stopPointRef to listOf(row(toMerignac, 9, 17, 31)),
        ),
    )

    @Test
    fun prochesMiHauteur() = capture("5-proches-mi-hauteur", proches(SheetDetent.Half))

    @Test
    fun prochesPleinEcran() = capture("6-proches-plein-ecran", proches(SheetDetent.Full))

    /** « Proches » sans position (C8) : aucune liste, texte d'invitation et bouton « Activer la géolocalisation ». */
    @Test
    fun prochesSansPosition() = capture("7-proches-sans-position", base.copy(nearbyDetent = SheetDetent.Half))
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi")
class MapScreenshotsLight : MapScreenshotBase("light")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class MapScreenshotsDark : MapScreenshotBase("dark")
