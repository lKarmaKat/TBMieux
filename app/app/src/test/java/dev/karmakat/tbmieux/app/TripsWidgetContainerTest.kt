package dev.karmakat.tbmieux.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TbmieuxApplication
import dev.karmakat.tbmieux.domain.SwitchableClock
import dev.karmakat.tbmieux.testutil.HermeticApplication
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.widget.TripsWidget
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Câblage du widget des trajets dans le vrai conteneur : dépendances fournies, modèle lu depuis Room, aucune requête réelle. */
@RunWith(RobolectricTestRunner::class)
class TripsWidgetContainerTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val container get() = (context as TbmieuxApplication).container

    @After
    fun tearDown() = (container.clock as SwitchableClock).reset()

    @Test
    fun `le conteneur fournit le widget des trajets et un seul cache de resultats`() {
        val tripWidget = container.tripWidget
        assertSame(tripWidget, container.tripWidget)
        assertSame(container.tripResultsStore, tripWidget.results)
        assertSame(container.tripRepository, tripWidget.tripRepository)
    }

    @Test
    fun `le modele du widget est lu dans Room avec l'horloge du conteneur et sans requete`() {
        (container.clock as SwitchableClock).use(TestClock(TripScenario.now))
        val range = dev.karmakat.tbmieux.domain.ActivationRange(setOf(DayOfWeek.TUESDAY), LocalTime.of(8, 0), LocalTime.of(12, 0))
        runBlocking {
            container.tripRepository.save(TripScenario.trip(0, "Aller travail", range))
            container.tripRepository.save(TripScenario.trip(0, "Retour maison", null).copy(id = 0))
        }
        val before = HermeticApplication.blockedRequests.get()
        val model = runBlocking { TripsWidget.loadModel(context) }
        assertEquals(listOf("Aller travail", "Retour maison"), model.rows.map { it.name })
        assertTrue(model.rows.all { it.active })
        assertEquals("Non chargé", model.rows[0].message)
        assertEquals(before, HermeticApplication.blockedRequests.get())
    }

    @Test
    fun `redessiner les widgets sans widget pose ne leve rien`() {
        runBlocking { container.widgetUpdater.updateAll() }
    }
}
