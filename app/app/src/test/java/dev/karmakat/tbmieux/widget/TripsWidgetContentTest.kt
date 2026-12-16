package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.ComputeTripResults
import dev.karmakat.tbmieux.domain.TripResultsSnapshot
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Composition Glance réelle du widget des trajets : textes, descriptions TalkBack et cible de chaque clic. */
@RunWith(RobolectricTestRunner::class)
class TripsWidgetContentTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val factory = TripsWidgetModelFactory(context.resources)
    private val active = ActivationRange(setOf(DayOfWeek.TUESDAY), LocalTime.of(8, 0), LocalTime.of(12, 0))
    private val inactive = ActivationRange(setOf(DayOfWeek.SATURDAY), LocalTime.of(8, 0), LocalTime.of(12, 0))

    private val workTrip = TripScenario.trip(1, "Aller travail", active)
    private val homeTrip = TripScenario.trip(2, "Retour maison", inactive).copy(position = 1)

    private fun model(vararg trips: dev.karmakat.tbmieux.domain.Trip, refreshing: Boolean = false): TripsWidgetUiModel {
        val sources = TripScenario.sources()
        val results = runBlocking { ComputeTripResults(sources, sources, TestClock(TripScenario.now))(trips.filter { it.range == active }) }
        return factory.create(trips.toList(), TripResultsSnapshot(results.associateBy { it.trip.id }), TripScenario.now, refreshing)
    }

    private fun render(m: TripsWidgetUiModel, check: GlanceAppWidgetUnitTest.() -> Unit) = runGlanceAppWidgetUnitTest {
        setContext(context)
        setAppWidgetSize(DpSize(250.dp, 300.dp))
        provideComposable { TripsWidgetContent(m) }
        check()
    }

    @Test
    fun `trajet actif en grand et trajet inactif compact - textes et pastilles`() = render(model(workTrip, homeTrip)) {
        onNode(hasText("Aller travail")).assertExists()
        onNode(hasText("Retour maison")).assertExists()
        onAllNodes(hasText("09:10")).assertCountEquals(2)
        onAllNodes(hasText("dans 10 min")).assertCountEquals(2)
        onNode(hasText("35 min")).assertExists()
        onNode(hasText("→ 09:45")).assertExists()
        onNode(hasText("→ 09:25")).assertExists()
        onNode(hasText("Trajets")).assertExists()
    }

    @Test
    fun `toucher une ligne d'itineraire ou un trajet inactif ouvre le detail du bon trajet`() = render(model(workTrip, homeTrip)) {
        val m = model(workTrip, homeTrip)
        val itinerary = m.rows[0].itineraries[1]
        onNode(hasContentDescription(itinerary.description) and hasStartActivityClickAction(WidgetIntents.openTrip(context, 1))).assertExists()
        onNode(hasContentDescription(m.rows[0].description) and hasStartActivityClickAction(WidgetIntents.openTrip(context, 1))).assertExists()
        onNode(hasContentDescription(m.rows[1].description) and hasStartActivityClickAction(WidgetIntents.openTrip(context, 2))).assertExists()
    }

    @Test
    fun `en-tete ouvre l'application et le bouton lance l'actualisation`() = render(model(workTrip)) {
        val m = model(workTrip)
        onNode(hasContentDescription(m.headerDescription) and hasStartActivityClickAction(WidgetIntents.openApp(context))).assertExists()
        onNode(hasContentDescription("Actualiser") and hasStartActivityClickAction(WidgetActions.refresh(context))).assertExists()
    }

    @Test
    fun `aucun trajet - message touchable qui ouvre l'application`() = render(model()) {
        onNode(hasText("Aucun trajet — touchez pour en créer")).assertExists()
        onNode(hasContentDescription("Aucun trajet. Touchez pour ouvrir TBMieux et créer un trajet.") and hasStartActivityClickAction(WidgetIntents.openApp(context))).assertExists()
    }

    @Test
    fun `trajet actif sans depart - ligne grisee avec Aucun depart`() {
        val m = factory.create(listOf(workTrip), TripResultsSnapshot(), TripScenario.now, refreshing = false)
        render(m) {
            onNode(hasText("Aller travail")).assertExists()
            onNode(hasText("Non chargé")).assertExists()
        }
    }

    @Test
    fun `indicateur d'actualisation - description du bouton`() = render(model(workTrip, refreshing = true)) {
        onNode(hasContentDescription("Actualisation en cours")).assertExists()
    }
}
