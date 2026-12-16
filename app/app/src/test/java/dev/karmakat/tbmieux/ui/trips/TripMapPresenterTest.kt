package dev.karmakat.tbmieux.ui.trips

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.ComputeTripResults
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.domain.upcoming
import dev.karmakat.tbmieux.testutil.FakeTripSources
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Feuille de la carte d'un trajet : étapes, prochains bus de chaque étape (le bus utilisé repéré), correspondance, étape choisie. */
@RunWith(RobolectricTestRunner::class)
class TripMapPresenterTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val presenter = TripMapPresenter(resources)
    private val now = TripScenario.now

    private fun compute(sources: FakeTripSources = TripScenario.sources()): TripResult =
        runBlocking { ComputeTripResults(sources, sources, TestClock(now))(TripScenario.trip()) }.upcoming(now)

    private fun present(result: TripResult?, tab: Int = 0, selected: Map<Int, Instant> = emptyMap(), step: Int? = null) =
        presenter.present(TripScenario.trip(), result, tab, selected, step, now)

    private fun steps(model: TripMapSheetModel) = model.rows.filterIsInstance<MapRow.Step>().map { it.row }

    @Test
    fun `chaque etape liste ses prochains bus et repere celui de l'itineraire`() {
        val rows = steps(present(compute()))
        assertEquals(2, rows.size)
        assertEquals(listOf("09:10", "09:30", "10:10"), rows[0].buses.map { it.text })
        assertEquals(listOf(true, false, false), rows[0].buses.map { it.used })
        assertEquals(listOf("09:30", "09:50", "10:30"), rows[1].buses.map { it.text })
        assertEquals(listOf(true, false, false), rows[1].buses.map { it.used })
    }

    @Test
    fun `le bus repere suit le depart choisi avec Precedent et Suivant`() {
        val rows = steps(present(compute(), selected = mapOf(0 to at("08:30"))))
        assertEquals(listOf(false, true, false), rows[0].buses.map { it.used })
        assertEquals(listOf(false, true, false), rows[1].buses.map { it.used })
        assertTrue(rows[0].buses[1].description.contains("bus de cet itinéraire"))
        assertFalse(rows[0].buses[0].description.contains("bus de cet itinéraire"))
    }

    @Test
    fun `correspondance avec marge entre les deux etapes comme dans le detail`() {
        val model = present(compute())
        assertEquals(
            listOf("etape", "correspondance", "etape"),
            model.rows.map { if (it is MapRow.Step) "etape" else "correspondance" },
        )
        val transfer = model.rows.filterIsInstance<MapRow.Transfer>().single()
        assertTrue(transfer.text.contains("marge 2 min"))
    }

    @Test
    fun `heures de montee et de descente de l'etape reprises du detail, en heure de Paris`() {
        val first = steps(present(compute())).first()
        assertEquals("09:10", first.detail!!.boardTime)
        assertEquals("09:25", first.detail!!.alightTime)
        assertEquals("A", first.boardStop)
        assertEquals("C", first.alightStop)
        assertTrue(first.description.contains("Étape 1, ligne L1, monter à A à 9 h 10"))
        assertTrue(first.description.contains("départ à 9 h 10, bus de cet itinéraire"))
    }

    @Test
    fun `onglet 2 - une seule etape et ses bus`() {
        val model = present(compute(), tab = 1)
        assertEquals(2, model.base.tabs.size)
        assertTrue(model.base.tabs[1].selected)
        assertEquals(1, steps(model).size)
        assertEquals(listOf("09:10", "09:30", "10:10"), steps(model).single().buses.map { it.text })
    }

    @Test
    fun `l'etape choisie est marquee, les autres non`() {
        val rows = steps(present(compute(), step = 1))
        assertEquals(listOf(false, true), rows.map { it.selected })
        assertEquals(listOf(false, false), steps(present(compute())).map { it.selected })
    }

    @Test
    fun `fin de service - les etapes restent listees avec leurs arrets, sans heure ni bus`() {
        val sources = TripScenario.sources().also { it.byStop = emptyMap() }
        val model = present(compute(sources))
        val rows = steps(model)
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.detail == null && it.buses.isEmpty() })
        assertEquals("Étape 1, ligne L1, de A à C", rows[0].description)
        assertTrue(model.base.content is DetailContent.NoDeparture)
    }

    @Test
    fun `pas encore de resultat - etapes listees, rien d'autre`() {
        val model = present(null)
        assertEquals(2, steps(model).size)
        assertNull(model.base.footer)
        assertNotNull(model.base.previous)
    }

    @Test
    fun `horaire theorique - le bus est signale sans temps reel`() {
        val sources = TripScenario.sources()
        // Passages sans heure prévue exploitable en temps réel : course non suivie dans l'horaire.
        sources.timetables = sources.timetables.map { t ->
            t.copy(journeys = t.journeys.map { j -> j.copy(calls = j.calls.map { c -> c.copy(arrival = c.arrival?.copy(expected = null), departure = c.departure?.copy(expected = null)) }) })
        }
        val second = steps(present(compute(sources)))[1]
        assertTrue(second.buses.isNotEmpty() && second.buses.all { it.theoretical })
        assertTrue(second.description.contains("horaire théorique"))
    }
}
