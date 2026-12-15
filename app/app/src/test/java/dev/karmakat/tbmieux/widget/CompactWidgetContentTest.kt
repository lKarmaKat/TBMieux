package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.isIndeterminateCircularProgressIndicator
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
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
    fun `donnee fraiche - ligne, arret, minutes - sans maj sur la petite taille`() = render(model(data(ageSeconds = 30, inMinutes = 4))) {
        onNode(hasText("1")).assertExists()
        onNode(hasText("Manège")).assertExists()
        onNode(hasText("4 min")).assertExists()
        onNode(hasText("màj 12:59")).assertDoesNotExist()
    }

    @Test
    fun `donnee fraiche - maj affichee quand la place le permet`() = render(model(data(ageSeconds = 30, inMinutes = 4)), WidgetSizes.CompactWide) {
        onNode(hasText("màj 12:59")).assertExists()
    }

    @Test
    fun `donnee de plus de 5 min - heure et maj meme sur la petite taille`() = render(model(data(ageSeconds = 360, inMinutes = 8))) {
        onNode(hasText("13:08")).assertExists()
        onNode(hasText("4 min")).assertDoesNotExist()
        onNode(hasText("màj 12:54")).assertExists()
    }

    @Test
    fun `donnee grisee - heure et maj`() = render(model(data(ageSeconds = 1000, inMinutes = 8))) {
        onNode(hasText("13:08")).assertExists()
        onNode(hasText("màj 12:43")).assertExists()
    }

    @Test
    fun `perturbation - icone d'avertissement libellee - information - icone neutre - sinon rien`() {
        render(model(data(alert = AlertLevel.Perturbation))) { onNode(hasContentDescription("Perturbation")).assertExists() }
        render(model(data(alert = AlertLevel.Information))) {
            onNode(hasContentDescription("Information")).assertExists()
            onNode(hasContentDescription("Perturbation")).assertDoesNotExist()
        }
        render(model(data())) {
            onNode(hasContentDescription("Perturbation")).assertDoesNotExist()
            onNode(hasContentDescription("Information")).assertDoesNotExist()
        }
    }

    @Test
    fun `aucun favori - message et clic vers la configuration du bon widget`() = render(model(WidgetState.Empty)) {
        onNode(hasText("Aucun favori — touchez pour configurer")).assertExists()
        onNode(hasStartActivityClickAction(WidgetIntents.configure(context, 7))).assertExists()
        onNode(hasStartActivityClickAction(WidgetIntents.configure(context, 8))).assertDoesNotExist()
    }

    @Test
    fun `clic sur le corps - detail du favori cible, pas un autre`() = render(model(data())) {
        onNode(hasStartActivityClickAction(WidgetIntents.openFavorite(context, 42))).assertExists()
        onNode(hasStartActivityClickAction(WidgetIntents.openFavorite(context, 43))).assertDoesNotExist()
    }

    @Test
    fun `etats sans passage - le corps ouvre aussi le favori`() {
        listOf(
            WidgetState.NoDeparture(favorite(), LocalTime.of(12, 59), DataAge.of(WidgetTestData.now.minusSeconds(60), WidgetTestData.now)),
            WidgetState.OutOfDate(favorite(), LocalTime.of(12, 30)),
            WidgetState.NotLoaded(favorite()),
        ).forEach { state ->
            render(model(state)) { onNode(hasStartActivityClickAction(WidgetIntents.openFavorite(context, 42))).assertExists() }
        }
    }

    @Test
    fun `bouton d'actualisation - callback, description accessible`() = render(model(data())) {
        onNode(hasRunCallbackClickAction<RefreshWidgetCallback>() and hasContentDescription("Actualiser")).assertExists()
    }

    @Test
    fun `pendant l'actualisation - indicateur de chargement et description`() = render(model(data(), refreshing = true)) {
        onNode(isIndeterminateCircularProgressIndicator()).assertExists()
        onNode(hasRunCallbackClickAction<RefreshWidgetCallback>() and hasContentDescription("Actualisation en cours")).assertExists()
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
