package dev.karmakat.tbmieux.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.CoupleKey
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.testutil.FakeMapSurface
import dev.karmakat.tbmieux.testutil.FakeSchedule
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripMapScenario
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.ui.detail.DETAIL_SHOW_ON_MAP_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SCREEN_TAG
import dev.karmakat.tbmieux.ui.map.MAP_SHEET_TAG
import dev.karmakat.tbmieux.ui.map.coupleTag
import dev.karmakat.tbmieux.widget.WidgetIntents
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
import org.robolectric.shadows.ShadowLooper

/** « Voir sur la carte » dans la fiche d'un favori (C4, specs/09 §3.7) : la carte s'ouvre sur la fiche de son arrêt, couple du favori choisi. */
@RunWith(RobolectricTestRunner::class)
class FavoriteMapWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val surface = FakeMapSurface()
    private var favoriteId = 0L

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        // Le démarrage recoupe les favoris avec le référentiel : attendu ici, sinon il peut passer après l'ajout du favori
        // « fantôme », le marquer obsolète et masquer « Voir sur la carte ».
        runBlocking { (context as TbmieuxApplication).startupJob?.join() }
        (container.clock as SwitchableClock).use(TestClock(TripScenario.now))
        container.mapSurfaceOverride = surface
        container.nearbyRadiusOverride = Int.MAX_VALUE // scénario étalé sur des kilomètres
        container.mapScheduleOverride = FakeSchedule(sequences = TripMapScenario.sequences())
        container.mapDepartureSourceOverride = DepartureSource { stop, _ -> DepartureBatch(stop, TripScenario.now, emptyList()) }
        TripMapScenario.seed(container)
        // Favori : ligne L2 sens 0 à l'arrêt C (que la ligne L1 dessert aussi, et qui serait sélectionnée en premier).
        favoriteId = (runBlocking { container.favoriteRepository.add(NewFavorite("C", "L2", "0", "C", "L2", "Terminus 2")) } as AddFavoriteResult.Added).id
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

    private fun waitFor(what: String, check: () -> Unit) = awaitUntil(what) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        runCatching(check).isSuccess
    }

    private fun waitForTag(tag: String) = waitFor("« $tag » affiché") { compose.onNode(hasTestTag(tag)).assertExists() }

    private fun click(tag: String) {
        compose.onNode(hasTestTag(tag)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun textOf(tag: String): String =
        compose.onNode(hasTestTag(tag)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    @Test
    fun `fiche d'un favori - Voir sur la carte ouvre la fiche de son arret avec son couple ligne et sens`() {
        controllers += Robolectric.buildActivity(MainActivity::class.java, WidgetIntents.openFavorite(context, favoriteId)).setup()
        waitForTag(DETAIL_SHOW_ON_MAP_TAG)
        click(DETAIL_SHOW_ON_MAP_TAG)
        waitForTag(MAP_SCREEN_TAG)
        waitForTag(MAP_SHEET_TAG)
        assertEquals("selected=C", textOf("fake_map_selected"))
        waitFor("couple du favori sélectionné") { compose.onNode(hasTestTag(coupleTag(CoupleKey("L2", "0")))).assertExists() }
        assertTrue(textOf("fake_map_camera").endsWith("@17.0"))
    }

    @Test
    fun `accessibilite - le bouton a un nom qui commence par son libelle visible et dit l'arret`() {
        controllers += Robolectric.buildActivity(MainActivity::class.java, WidgetIntents.openFavorite(context, favoriteId)).setup()
        waitForTag(DETAIL_SHOW_ON_MAP_TAG)
        val name = compose.onNode(hasTestTag(DETAIL_SHOW_ON_MAP_TAG)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        assertEquals("Voir sur la carte : arrêt C", name)
    }

    @Test
    fun `fiche d'un favori - retour depuis la carte ramene a la fiche du favori`() {
        controllers += Robolectric.buildActivity(MainActivity::class.java, WidgetIntents.openFavorite(context, favoriteId)).setup()
        waitForTag(DETAIL_SHOW_ON_MAP_TAG)
        click(DETAIL_SHOW_ON_MAP_TAG)
        waitForTag(MAP_SCREEN_TAG)
        // La page de l'arrêt couvre la carte : un premier retour la ferme, le second quitte la carte.
        waitForTag(MAP_SHEET_TAG)
        click("full_back")
        waitFor("page fermée") { compose.onNode(hasTestTag(MAP_SHEET_TAG)).assertDoesNotExist() }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Retour")).performSemanticsAction(SemanticsActions.OnClick)
        waitForTag(DETAIL_SHOW_ON_MAP_TAG)
        compose.onNodeWithText("Ajouter un widget").assertExists()
    }

    @Test
    fun `favori dont l'arret a disparu du referentiel - la carte s'ouvre quand meme, sans fiche`() {
        runBlocking { container.favoriteRepository.add(NewFavorite("ZZ", "L2", "0", "Zéro", "L2", "Terminus 2")) }
        val ghost = runBlocking { container.favoriteRepository.favorites.first { l -> l.any { it.stopPointRef == "ZZ" } } }.first { it.stopPointRef == "ZZ" }
        controllers += Robolectric.buildActivity(MainActivity::class.java, WidgetIntents.openFavorite(context, ghost.id)).setup()
        waitForTag(DETAIL_SHOW_ON_MAP_TAG)
        click(DETAIL_SHOW_ON_MAP_TAG)
        waitForTag(MAP_SCREEN_TAG)
        waitForTag("fake_map_stop_A")
        compose.onNode(hasTestTag(MAP_SHEET_TAG)).assertDoesNotExist()
    }
}
