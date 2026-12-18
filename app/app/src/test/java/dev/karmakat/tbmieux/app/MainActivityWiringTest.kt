package dev.karmakat.tbmieux.app

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.karmakat.tbmieux.MainActivity
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.testutil.awaitUntil
import dev.karmakat.tbmieux.widget.WidgetIntents
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

/**
 * Câblage « clic sur le widget → détail du favori » avec la vraie `MainActivity`, le vrai graphe de navigation et la vraie base
 * (Robolectric) : intent `OPEN_FAVORITE` à la création, puis `onNewIntent` quand l'appli est déjà ouverte.
 */
@RunWith(RobolectricTestRunner::class)
class MainActivityWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var favoriteId = 0L
    private val controllers = mutableListOf<ActivityController<MainActivity>>()

    /** Construit une activité à la main ; elle est détruite en fin de test (sinon ses requêtes Room survivent au test et font échouer le suivant). */
    private fun build(intent: Intent): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java, intent).also { controllers += it }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        ShadowLooper.idleMainLooper()
    }

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val container = (context as TbmieuxApplication).container
        runBlocking {
            container.favoriteRepository.add(NewFavorite("S1", "L1", "0", "Manège", "1", "Artigues"))
            container.favoriteRepository.add(NewFavorite("S2", "L2", "0", "Quinconces", "2", "Mérignac"))
            favoriteId = container.favoriteRepository.favorites.first().first { it.stopName == "Quinconces" }.id
        }
    }

    private fun detailShown() {
        awaitUntil("détail du favori affiché") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            // Présent dans l'arbre (défilant) : sous le pli quand « Données indisponibles » s'affiche après l'échec hermétique du réseau.
            runCatching { compose.onNodeWithText("Supprimer ce favori").assertExists() }.isSuccess
        }
    }

    @Test
    fun `lancement par le widget - le detail du favori demande s'ouvre`() {
        val intent = WidgetIntents.openFavorite(context, favoriteId)
        ActivityScenario.launch<MainActivity>(intent).use {
            detailShown()
            compose.onNodeWithText("Quinconces", substring = true).assertIsDisplayed()
        }
    }

    @Test
    fun `appli deja ouverte - onNewIntent ouvre le detail du favori demande`() {
        val controller = build(Intent(context, MainActivity::class.java)).setup()
        awaitUntil("liste affichée") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runCatching { compose.onNodeWithText("Mes favoris").assertIsDisplayed() }.isSuccess
        }
        controller.newIntent(WidgetIntents.openFavorite(context, favoriteId))
        detailShown()
        compose.onNodeWithText("Quinconces", substring = true).assertIsDisplayed()
    }

    @Test
    fun `en-tete du widget moyen ou grand - onNewIntent ramene a la liste des favoris depuis le detail`() {
        val controller = build(WidgetIntents.openFavorite(context, favoriteId)).setup()
        detailShown()
        controller.newIntent(WidgetIntents.openApp(context))
        awaitUntil("retour à la liste") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runCatching { compose.onNodeWithText("Mes favoris").assertIsDisplayed() }.isSuccess
        }
        compose.onNodeWithText("Supprimer ce favori").assertDoesNotExist()
    }

    @Test
    fun `favori supprime entre-temps - l'ecran se referme sur la liste`() {
        val container = (context as TbmieuxApplication).container
        ActivityScenario.launch<MainActivity>(WidgetIntents.openFavorite(context, favoriteId)).use {
            detailShown()
            runBlocking { container.favoriteRepository.remove(favoriteId) }
            awaitUntil("retour à la liste") {
                compose.waitForIdle()
                ShadowLooper.idleMainLooper()
                runCatching { compose.onNodeWithText("Mes favoris").assertIsDisplayed() }.isSuccess
            }
        }
    }

    @Test
    fun `ajout lance pour resultat par la configuration - la fermeture de E2 ramene a l'appelant avec RESULT_OK`() {
        val controller = build(WidgetIntents.addFavorite(context))
        shadowOf(controller.get()).setCallingActivity(ComponentName(context, "dev.karmakat.tbmieux.widget.WidgetConfigActivity"))
        controller.setup()
        awaitUntil("E2 affiché") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runCatching { compose.onNodeWithText("Ajouter un favori", substring = true).assertIsDisplayed() }.isSuccess
        }
        compose.onNode(hasContentDescription("Retour")).performClick()
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        val activity = controller.get()
        assertTrue("l'activité se ferme pour rendre la main à la configuration", activity.isFinishing)
        assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
    }

    @Test
    fun `ajout lance seul (sans appelant) - E2 se ferme sur la liste, l'appli reste ouverte`() {
        val controller = build(Intent(WidgetIntents.ACTION_ADD_FAVORITE).setClass(context, MainActivity::class.java))
        controller.setup()
        awaitUntil("E2 affiché") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runCatching { compose.onNodeWithText("Ajouter un favori", substring = true).assertIsDisplayed() }.isSuccess
        }
        compose.onNode(hasContentDescription("Retour")).performClick()
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        assertTrue(!controller.get().isFinishing)
    }

    /** Texte présent dans l'arbre (les écrans de réglages défilent : un bouton sous le pli n'est pas « affiché »). */
    private fun waitForText(text: String, message: String) = awaitUntil(message) {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        runCatching { compose.onNodeWithText(text).assertExists() }.isSuccess
    }

    private fun openSettings() {
        build(Intent(context, MainActivity::class.java)).setup()
        waitForText("Mes favoris", "liste affichée")
        compose.onNode(hasContentDescription("Réglages")).performClick()
        waitForText("Mettre à jour maintenant", "réglages affichés")
    }

    @Test
    fun `E1 - l'action Reglages ouvre E5, Retour ramene a la liste`() {
        openSettings()
        compose.onNodeWithText("À propos").assertExists()
        compose.onNode(hasContentDescription("Retour")).performClick()
        waitForText("Mes favoris", "retour à la liste")
    }

    @Test
    fun `E5 - Mettre a jour maintenant planifie la mise a jour des referentiels`() {
        openSettings()
        val workManager = androidx.work.WorkManager.getInstance(context)
        // Purge le travail éventuellement planifié au démarrage : sans le clic, il ne doit rien rester.
        workManager.cancelUniqueWork(dev.karmakat.tbmieux.work.ReferentielScheduler.INITIAL_NAME).result.get()
        workManager.pruneWork().result.get()
        assertTrue(workManager.getWorkInfosForUniqueWork(dev.karmakat.tbmieux.work.ReferentielScheduler.INITIAL_NAME).get().isEmpty())
        compose.onNodeWithText("Mettre à jour maintenant").performClick()
        awaitUntil("mise à jour planifiée") {
            ShadowLooper.idleMainLooper()
            workManager.getWorkInfosForUniqueWork(dev.karmakat.tbmieux.work.ReferentielScheduler.INITIAL_NAME).get().isNotEmpty()
        }
    }

    @Test
    fun `E5 - cocher 1 minute pour l'actualisation a l'ecran la memorise dans les preferences et l'affiche coche`() {
        val container = (context as TbmieuxApplication).container
        openSettings()
        compose.onNodeWithText("30 secondes").performScrollTo().assertIsSelected() // défaut : valeur absente
        compose.onNodeWithText("1 minute").performScrollTo().performClick()
        awaitUntil("délai mémorisé") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runBlocking { container.liveRefreshPreferences.seconds.first() } == 60
        }
        // Relu par le ViewModel réel : le choix affiché suit la préférence.
        awaitUntil("1 minute coché") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runCatching { compose.onNodeWithText("1 minute").assertIsSelected() }.isSuccess
        }
        compose.onNodeWithText("30 secondes").assertIsNotSelected()
    }

    @Test
    fun `E5 - revoquer le masquage du bandeau le remet dans les preferences et dans E1`() {
        val container = (context as TbmieuxApplication).container
        runBlocking {
            container.widgetConfig.setFavorites(7, listOf(favoriteId))
            container.batteryBannerPreferences.setDismissed()
        }
        // Robolectric : aucune exemption de batterie accordée, un widget configuré, bandeau masqué.
        build(Intent(context, MainActivity::class.java)).setup()
        waitForText("Mes favoris", "liste affichée")
        compose.onNodeWithText("Actualisation automatique limitée").assertDoesNotExist()
        compose.onNode(hasContentDescription("Réglages")).performClick()
        waitForText("Réafficher le bandeau d'aide", "bouton de révocation affiché")
        compose.onNodeWithText("Réafficher le bandeau d'aide").performScrollTo().performClick()
        awaitUntil("masquage révoqué") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            !runBlocking { container.batteryBannerPreferences.dismissed.first() }
        }
        compose.onNode(hasContentDescription("Retour")).performClick()
        waitForText("Actualisation automatique limitée", "bandeau de nouveau visible sur E1")
    }

    @Test
    fun `E2 par ligne - de la liste des lignes jusqu'a l'ajout du favori, avec la vraie base et sans reseau`() {
        val container = (context as TbmieuxApplication).container
        runBlocking {
            container.database.referentielDao().replaceAll(
                lines = listOf(
                    dev.karmakat.tbmieux.data.db.LineEntity("LX", "7", "Bus 7"),
                    dev.karmakat.tbmieux.data.db.LineEntity("LY", "70", "Bus 70"),
                ),
                directions = listOf(
                    dev.karmakat.tbmieux.data.db.LineDirectionEntity("LX", "0", "GARE"),
                    dev.karmakat.tbmieux.data.db.LineDirectionEntity("LX", "1", "HOPITAL"),
                ),
                areas = listOf(dev.karmakat.tbmieux.data.db.StopAreaEntity("A1", "Zone", "zone")),
                stopPoints = listOf(
                    dev.karmakat.tbmieux.data.db.StopPointEntity("SX1", "A1", "Terminus Test", 0.0, 0.0),
                    dev.karmakat.tbmieux.data.db.StopPointEntity("SX2", "A1", "Abbaye Test", 0.0, 0.0),
                ),
                stopPointLines = listOf(
                    dev.karmakat.tbmieux.data.db.StopPointLineEntity("SX1", "LX"),
                    dev.karmakat.tbmieux.data.db.StopPointLineEntity("SX2", "LX"),
                    dev.karmakat.tbmieux.data.db.StopPointLineEntity("SX2", "LY"),
                ),
            )
        }
        build(WidgetIntents.addFavorite(context)).setup()
        waitForText("Par ligne", "E2 affiché")
        compose.onNodeWithText("Par ligne").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        waitForText("Ligne 70", "liste des lignes")
        compose.onNodeWithText("Ligne 7").performClick()
        waitForText("Direction HOPITAL", "directions lisibles")
        compose.onNodeWithText("Direction GARE").assertExists()
        compose.onNodeWithText("Direction HOPITAL").performClick()
        waitForText("Abbaye Test", "arrêts de la ligne")
        // Ordre alphabétique : « Abbaye » avant « Terminus ».
        val abbayeTop = compose.onNodeWithText("Abbaye Test").fetchSemanticsNode().boundsInRoot.top
        val terminusTop = compose.onNodeWithText("Terminus Test").fetchSemanticsNode().boundsInRoot.top
        assertTrue(abbayeTop < terminusTop)
        compose.onNodeWithText("Abbaye Test").performClick()
        // Réseau hors ligne (client hermétique) : sens non vérifié, case à cocher exigée, sens choisi présélectionné.
        waitForText("Ajouter aux favoris", "étape de validation")
        compose.onNodeWithText("J'ajoute ce favori sans avoir pu vérifier le sens").performClick()
        compose.onNodeWithText("Ajouter aux favoris").performClick()
        awaitUntil("favori ajouté") {
            compose.waitForIdle()
            ShadowLooper.idleMainLooper()
            runBlocking { container.favoriteRepository.favorites.first() }.any { it.stopPointRef == "SX2" }
        }
        val added = runBlocking { container.favoriteRepository.favorites.first() }.first { it.stopPointRef == "SX2" }
        assertEquals("LX", added.lineRef)
        assertEquals("1", added.directionRef)
        assertEquals("HOPITAL", added.directionLabel)
        assertEquals("Abbaye Test", added.stopName)
    }
}
