package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.isIndeterminateCircularProgressIndicator
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.EmittableImage
import androidx.glance.testing.GlanceNodeMatcher
import androidx.glance.testing.unit.MappedNode
import androidx.glance.testing.unit.hasAnyDescendant
import androidx.glance.testing.unit.hasContentDescription
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.DataAge
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.widget.WidgetTestData.data
import dev.karmakat.tbmieux.widget.WidgetTestData.favorite
import java.time.LocalTime
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Composition réelle de la mise en page Glance (`runGlanceAppWidgetUnitTest`, sans appareil) : textes affichés, icône d'alerte,
 * cibles des clics (E3 du bon favori, configuration, bouton d'actualisation). Ce que Glance rend visuellement (couleurs,
 * tailles, découpe) n'est PAS vérifié ici : il faut un appareil.
 */
@RunWith(RobolectricTestRunner::class)
class CompactWidgetContentTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val factory = WidgetUiModelFactory(context.resources)

    private fun model(state: WidgetState, refreshing: Boolean = false) = factory.create(7, state, refreshing)

    private fun render(model: WidgetUiModel, size: DpSize = WidgetSizes.CompactNarrow, check: androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest.() -> Unit) =
        runGlanceAppWidgetUnitTest {
            setContext(context)
            setAppWidgetSize(size)
            provideComposable { CompactWidgetContent(model) }
            check()
        }

    @Test
    fun `donnee fraiche - ligne, arret, minutes - sans maj`() = render(model(data(ageSeconds = 30, inMinutes = 4))) {
        onNode(hasText("1")).assertExists()
        onNode(hasText("Manège")).assertExists()
        // L'unité est écrite une seule fois, à part, après le dernier passage en minutes.
        onNode(hasText("4")).assertExists()
        onNode(hasText(" min")).assertExists()
        onNode(hasText("màj 12:59")).assertDoesNotExist()
    }

    @Test
    fun `donnee fraiche - pas de maj meme sur la grande taille`() = render(model(data(ageSeconds = 30, inMinutes = 4)), WidgetSizes.CompactWide) {
        onNode(hasText("màj 12:59")).assertDoesNotExist()
    }

    @Test
    fun `donnee de plus de 5 min - heure et maj meme sur la petite taille`() = render(model(data(ageSeconds = 360, inMinutes = 8))) {
        onNode(hasText("13:08")).assertExists()
        onNode(hasText(" min")).assertDoesNotExist()
        onNode(hasText("màj 12:54")).assertExists()
    }

    @Test
    fun `donnee grisee - heure et maj`() = render(model(data(ageSeconds = 1000, inMinutes = 8))) {
        onNode(hasText("13:08")).assertExists()
        onNode(hasText("màj 12:43")).assertExists()
    }

    @Test
    fun `alerte - l'icone n'a pas de description propre, le niveau est dit une seule fois par le corps`() {
        val perturbation = model(data(alert = AlertLevel.Perturbation))
        render(perturbation) {
            onNode(hasContentDescription("Perturbation")).assertDoesNotExist()
            onNode(hasContentDescription(perturbation.bodyDescription)).assertExists()
        }
        assertTrue(perturbation.bodyDescription.contains("perturbation en cours"))
        val information = model(data(alert = AlertLevel.Information))
        render(information) { onNode(hasContentDescription("Information")).assertDoesNotExist() }
        assertTrue(information.bodyDescription.contains("information en cours"))
        val none = model(data())
        assertFalse(none.bodyDescription.contains("en cours"))
    }

    @Test
    fun `hors actualisation - pas d'indicateur`() = render(model(data())) {
        onNode(isIndeterminateCircularProgressIndicator()).assertDoesNotExist()
    }

    @Test
    fun `le corps porte la description TalkBack complete`() {
        val m = model(data(ageSeconds = 30, inMinutes = 4))
        render(m) { onNode(hasContentDescription(m.bodyDescription)).assertExists() }
    }

    // --- Spec « Formats » : construction du compact --------------------------------------------------------------------

    @Test
    fun `pas de titre TBMieux ni d'en-tete`() = render(model(data())) {
        onNode(hasText("TBMieux")).assertDoesNotExist()
    }

    @Test
    fun `compact etroit - un seul passage, large - jusqu'a trois`() {
        val m = model(data(ageSeconds = 30, inMinutes = 4, thenInMinutes = 12))
        render(m, WidgetSizes.CompactNarrow) {
            onNode(hasText("4")).assertExists()
            onNode(hasText("12")).assertDoesNotExist()
        }
        render(m, WidgetSizes.CompactWide) {
            onNode(hasText("4")).assertExists()
            onNode(hasText("12")).assertExists()
            onAllNodes(hasText(" min")).assertCountEquals(1)
        }
    }

    @Test
    fun `ligne arret - direction presente, arret en premier`() {
        val m = model(data())
        assertTrue(m.stopName == "Manège" && m.directionLabel == "ARTIGUES BLANCHERIE")
        render(m) {
            onNode(hasText("Manège")).assertExists()
            onNode(hasText(" ➜ ARTIGUES BLANCHERIE")).assertExists()
        }
    }

    @Test
    fun `aucun passage prevu - jamais Donnees anciennes, grise avec maj au-dela de 5 min`() {
        val fresh = model(WidgetState.NoDeparture(favorite(), LocalTime.of(12, 59), data().age))
        render(fresh) {
            onNode(hasText("Aucun passage prévu")).assertExists()
            onNode(hasText("màj 12:59")).assertDoesNotExist()
        }
        val old = model(WidgetState.OutOfDate(favorite(), LocalTime.of(12, 40)))
        assertTrue(old.dimmed)
        render(old) {
            onNode(hasText("Aucun passage prévu")).assertExists()
            onNode(hasText("màj 12:40")).assertExists()
            onNode(hasText("Données anciennes")).assertDoesNotExist()
        }
    }

    @Test
    fun `echec de l'actualisation - message d'echec affiche (couleur d'erreur non testable ici), dernieres donnees conservees`() {
        val m = factory.createModels(7, listOf(data(ageSeconds = 30, inMinutes = 4)), refreshing = false, refreshFailed = true).compact
        assertTrue(m.refreshFailed)
        render(m) {
            onNode(hasText("Échec, réessayez")).assertExists()
            onNode(hasText("4")).assertExists()
        }
        assertFalse(model(data()).refreshFailed)
    }

    @Test
    fun `sans favori - message de configuration, le corps ouvre la configuration`() {
        val m = model(WidgetState.Empty)
        render(m) {
            onNode(hasText("Aucun favori — touchez pour configurer")).assertExists()
            onNode(hasContentDescription(m.bodyDescription) and hasStartActivityClickAction(WidgetIntents.configure(context, 7))).assertExists()
        }
    }

    // --- Câblage des clics ---------------------------------------------------------------------------------------------

    @Test
    fun `le corps ouvre E3 du favori affiche, le bouton lance l'actualisation`() {
        val m = model(data())
        render(m) {
            onNode(hasContentDescription(m.bodyDescription) and hasStartActivityClickAction(WidgetIntents.openFavorite(context, 42))).assertExists()
            onNode(hasContentDescription("Actualiser") and hasStartActivityClickAction(WidgetActions.refresh(context))).assertExists()
        }
    }

    @Test
    fun `pendant l'actualisation - fleche grisee fixe, pas d'indicateur tournant`() = render(model(data(), refreshing = true)) {
        onNode(isIndeterminateCircularProgressIndicator()).assertDoesNotExist()
        onNode(hasContentDescription("Actualisation en cours") and hasStartActivityClickAction(WidgetActions.refresh(context)) and hasAnyDescendant(isImage)).assertExists()
    }

    private val isImage = GlanceNodeMatcher<MappedNode>("image") { it.value.emittable is EmittableImage }


    // --- Tailles : identiques au moyen, quelle que soit la hauteur ----------------------------------------------------------

    @Test
    fun `le meme favori affiche les memes passages a 48 dp et a 200 dp de haut`() {
        val m = model(data(ageSeconds = 30, inMinutes = 4, thenInMinutes = 12))
        listOf(DpSize(180.dp, 48.dp), DpSize(180.dp, 200.dp)).forEach { size ->
            render(m, size) {
                onNode(hasText("4")).assertExists()
                onNode(hasText("12")).assertExists()
                onNode(hasText(" min")).assertExists()
            }
        }
        // largeur limite : le nombre de passages ne dépend pas de la hauteur
        val tight = model(data(ageSeconds = 30, inMinutes = 4, thenInMinutes = 12, alert = AlertLevel.Information))
        listOf(48.dp, 200.dp).forEach { h ->
            render(tight, DpSize(175.dp, h)) { onNode(hasText("12")).assertDoesNotExist() }
        }
    }

    @Test
    fun `valeurs des tailles communes`() {
        assertEquals(20f, WidgetTextSizes.first.value)
        assertEquals(15f, WidgetTextSizes.next.value)
        assertEquals(12f, WidgetTextSizes.unit.value)
        assertEquals(14f, WidgetTextSizes.stop.value)
        assertEquals(15f, WidgetTextSizes.badge.value)
        assertEquals(11f, WidgetTextSizes.updated.value)
    }
}
