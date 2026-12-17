package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.isIndeterminateCircularProgressIndicator
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import org.junit.Assert.assertFalse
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
}
