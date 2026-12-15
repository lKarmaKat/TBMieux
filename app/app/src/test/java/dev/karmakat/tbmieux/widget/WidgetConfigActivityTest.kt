package dev.karmakat.tbmieux.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import dev.karmakat.tbmieux.testutil.WidgetTestApplication
import dev.karmakat.tbmieux.work.WidgetScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Activité de configuration : contrat du lanceur (CANCELED par défaut = aucun widget posé, OK + id après validation),
 * mappage widget / favori, redessin et planification déclenchés à la validation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = WidgetTestApplication::class)
class WidgetConfigActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = context as WidgetTestApplication
    private lateinit var deps: TestWidgetDependencies

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        deps = TestWidgetDependencies(clock = TestClock(), widgetScheduler = WidgetScheduler(WorkManager.getInstance(context)))
        deps.live = setOf(7)
        app.deps = deps
    }

    private fun addFavorite(stop: String) = runBlocking {
        deps.favoriteRepository.add(NewFavorite(stop, "L1", "0", "Arrêt $stop", "1", "Direction $stop"))
    }

    private fun launch(appWidgetId: Int?): ActivityScenario<WidgetConfigActivity> {
        val intent = Intent(context, WidgetConfigActivity::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
        if (appWidgetId != null) intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        return ActivityScenario.launchActivityForResult(intent)
    }

    @Test
    fun `annuler - RESULT_CANCELED et aucune configuration`() {
        addFavorite("S1")
        val scenario = launch(7)
        compose.waitForIdle()
        compose.onNodeWithText("Annuler").performClick()
        compose.waitForIdle()
        assertEquals(Activity.RESULT_CANCELED, scenario.result.resultCode)
        assertEquals(7, scenario.result.resultData.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
        assertTrue(deps.widgetConfig.current.isEmpty())
        assertEquals(0, deps.widgetUpdater.count)
    }

    @Test
    fun `retour sans valider - RESULT_CANCELED par defaut`() {
        addFavorite("S1")
        val scenario = launch(7)
        compose.waitForIdle()
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(Activity.RESULT_CANCELED, scenario.result.resultCode)
        assertTrue(deps.widgetConfig.current.isEmpty())
    }

    @Test
    fun `valider un favori - enregistre pour ce widget, RESULT_OK avec l'identifiant, widget redessine`() {
        addFavorite("S1")
        addFavorite("S2")
        val scenario = launch(7)
        compose.waitForIdle()
        compose.onNode(row("S2")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Valider").performClick()
        awaitFinished(scenario)

        assertEquals(Activity.RESULT_OK, scenario.result.resultCode)
        assertEquals(7, scenario.result.resultData.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))
        assertEquals(mapOf(7 to listOf(2L)), deps.widgetConfig.current)
        assertTrue("widget redessiné", deps.widgetUpdater.count >= 1)
        val infos = WorkManager.getInstance(context).getWorkInfosForUniqueWork(WidgetScheduler.PERIODIC_NAME).get()
        assertEquals("périodique planifiée", 1, infos.count { !it.state.isFinished })
    }

    @Test
    fun `valider est impossible sans choix`() {
        addFavorite("S1")
        val scenario = launch(7)
        compose.waitForIdle()
        compose.onNodeWithText("Valider").assertIsNotEnabledCompat()
        scenario.close()
    }

    @Test
    fun `aucun favori - message explicatif et bouton d'ajout, pas de validation`() {
        val scenario = launch(7)
        compose.waitForIdle()
        compose.onNodeWithText("Aucun favori à afficher").assertExistsCompat()
        compose.onNodeWithText("Ajouter un favori").assertExistsCompat()
        compose.onNodeWithText("Valider").assertDoesNotExistCompat()
        scenario.close()
    }

    @Test
    fun `bouton Ajouter un favori - lance E2 pour resultat dans la meme pile, pour revenir a la configuration`() {
        val scenario = launch(7)
        compose.waitForIdle()
        compose.onNodeWithText("Ajouter un favori").performClick()
        compose.waitForIdle()
        lateinit var started: org.robolectric.shadows.ShadowActivity.IntentForResult
        scenario.onActivity { activity ->
            started = shadowOf(activity).nextStartedActivityForResult
        }
        assertEquals(WidgetIntents.ACTION_ADD_FAVORITE, started.intent.action)
        assertEquals(dev.karmakat.tbmieux.MainActivity::class.java.name, started.intent.component!!.className)
        assertEquals(
            "pas de nouvelle pile : sinon le résultat serait renvoyé tout de suite",
            0, started.intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK,
        )
        // La configuration reste ouverte derrière E2 : rien n'est enregistré, aucun résultat n'est posé.
        assertTrue(deps.widgetConfig.current.isEmpty())
        scenario.close()
    }

    @Test
    fun `retour de E2 avec un nouveau favori - il apparait dans la liste et peut etre choisi`() {
        val scenario = launch(7)
        compose.waitForIdle()
        compose.onNodeWithText("Ajouter un favori").performClick()
        compose.waitForIdle()
        // L'utilisateur ajoute un favori dans E2 (dépôt partagé), puis revient.
        addFavorite("S1")
        compose.waitForIdle()
        compose.onNode(row("S1")).assertExistsCompat()
        compose.onNodeWithText("Valider").assertExistsCompat()
        scenario.close()
    }

    @Test
    fun `identifiant de widget invalide - ferme avec RESULT_CANCELED`() {
        val scenario = launch(null)
        assertEquals(Activity.RESULT_CANCELED, scenario.result.resultCode)
    }

    @Test
    fun `identifiant absent des widgets vivants - ferme avec RESULT_CANCELED, rien n'est enregistre`() {
        addFavorite("S1")
        deps.live = setOf(7)
        val scenario = launch(99)
        compose.waitForIdle()
        assertEquals(Activity.RESULT_CANCELED, scenario.result.resultCode)
        assertTrue(deps.widgetConfig.current.isEmpty())
        compose.onNodeWithText("Valider").assertDoesNotExistCompat()
    }

    @Test
    fun `reconfiguration - le favori actuel est coche et peut etre change`() {
        addFavorite("S1")
        addFavorite("S2")
        deps.widgetConfig.put(7, listOf(1))
        val scenario = launch(7)
        compose.waitForIdle()
        compose.onNode(row("S1")).assertIsSelected()
        compose.onNode(row("S2")).assertIsNotSelected()
        // Pas de suffixe « sélectionné » dans la description : l'état est annoncé par `selectable`, une seule fois.
        compose.onNode(hasContentDescription("sélectionné", substring = true)).assertDoesNotExist()
        compose.onNode(row("S2")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Valider").performClick()
        awaitFinished(scenario)
        assertEquals(mapOf(7 to listOf(2L)), deps.widgetConfig.current)
        assertEquals(Activity.RESULT_OK, scenario.result.resultCode)
    }

    /** Ligne de favori : une seule cible TalkBack (`clearAndSetSemantics`), repérée par sa description. */
    private fun row(stop: String) = hasContentDescription("Arrêt $stop", substring = true)

    private fun awaitFinished(scenario: ActivityScenario<*>) {
        dev.karmakat.tbmieux.testutil.awaitUntil("configuration enregistrée et activité terminée") {
            compose.waitForIdle()
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            scenario.result.resultCode == Activity.RESULT_OK
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() = assertExists()
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() = assertDoesNotExist()
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertIsNotEnabledCompat() = assertIsNotEnabled()
}
