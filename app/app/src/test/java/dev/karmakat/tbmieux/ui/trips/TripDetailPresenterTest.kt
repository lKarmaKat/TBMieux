package dev.karmakat.tbmieux.ui.trips

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.ComputeTripResults
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.TripResult
import dev.karmakat.tbmieux.domain.upcoming
import dev.karmakat.tbmieux.testutil.FakeTripSources
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import dev.karmakat.tbmieux.testutil.boarding
import dev.karmakat.tbmieux.testutil.jc
import dev.karmakat.tbmieux.testutil.journey
import dev.karmakat.tbmieux.testutil.timetable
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

/** Modèle d'affichage du détail : textes d'heures (Europe/Paris), « dans N min », attente, état de fin de service. */
@RunWith(RobolectricTestRunner::class)
class TripDetailPresenterTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val presenter = TripDetailPresenter(resources)
    private val now = TripScenario.now

    private fun compute(sources: FakeTripSources = TripScenario.sources(), at: Instant = now): TripResult =
        runBlocking { ComputeTripResults(sources, sources, TestClock(at))(TripScenario.trip()) }.upcoming(at)

    private fun present(result: TripResult?, tab: Int = 0, selected: Map<Int, Instant> = emptyMap(), at: Instant = now) =
        presenter.present(TripScenario.trip(), result, tab, selected, at)

    @Test
    fun `onglets - numero, heure d'arrivee a Paris et etoile sur le plus rapide`() {
        val model = present(compute())
        assertEquals(listOf(1, 2), model.tabs.map { it.number })
        assertEquals(listOf("09:45", "09:25"), model.tabs.map { it.arrivalText })
        assertEquals(listOf(false, true), model.tabs.map { it.fastest })
        assertEquals(listOf(true, false), model.tabs.map { it.selected })
        assertEquals("Itinéraire 2, arrivée à 9 h 25, le plus rapide", model.tabs[1].description)
        assertEquals("Itinéraire 1, arrivée à 9 h 45", model.tabs[0].description)
    }

    @Test
    fun `etapes - montee, descente, duree et correspondance avec marge comprise`() {
        val content = present(compute()).content as DetailContent.Steps
        assertEquals(3, content.rows.size)
        val first = (content.rows[0] as DetailRow.Step).row
        assertEquals("A", first.boardStop)
        assertEquals("09:10", first.boardTime)
        assertEquals("C", first.alightStop)
        assertEquals("09:25", first.alightTime)
        assertEquals("15 min", first.rideText)
        assertEquals("Correspondance : attente 5 min (marge 2 min comprise)", (content.rows[1] as DetailRow.Transfer).text)
        val second = (content.rows[2] as DetailRow.Step).row
        assertEquals("L2", second.lineCode)
        assertEquals("09:30", second.boardTime)
        assertEquals("09:45", second.alightTime)
    }

    @Test
    fun `correspondance sans marge - pas de parenthese`() {
        val noMargin = Itinerary(listOf(TripScenario.stepA, TripScenario.stepC.copy(walkMarginMinutes = 0)))
        val trip = TripScenario.trip().copy(itineraries = listOf(noMargin))
        val sources = TripScenario.sources()
        val result = runBlocking { ComputeTripResults(sources, sources, TestClock(now))(trip) }.upcoming(now)
        val content = presenter.present(trip, result, 0, emptyMap(), now).content as DetailContent.Steps
        assertEquals("Correspondance : attente 5 min", (content.rows[1] as DetailRow.Transfer).text)
    }

    @Test
    fun `pied - depart dans N min, duree totale et arrivee`() {
        val footer = present(compute()).footer!!
        assertEquals("Départ 09:10 (dans 10 min) · trajet 35 min", footer.departureText)
        assertEquals("Arrivée 09:45", footer.arrivalText)
        assertFalse(footer.fastest)
        assertEquals(
            "Aller travail, itinéraire 1, ligne L1 puis ligne L2, départ à 9 h 10 dans 10 minutes, arrivée à 9 h 45, 35 minutes de trajet.",
            footer.description,
        )
        val fastest = present(compute(), tab = 1).footer!!
        assertTrue(fastest.fastest)
        assertTrue(fastest.description.endsWith("15 minutes de trajet, le plus rapide."))
    }

    @Test
    fun `dans N min se recalcule avec l'heure et devient a l'approche sous la minute`() {
        val result = compute()
        assertTrue(present(result, at = at("08:07")).footer!!.departureText.contains("dans 3 min"))
        assertTrue(present(result, at = at("08:09", seconds = "30")).footer!!.departureText.contains("à l'approche"))
    }

    @Test
    fun `precedent et suivant - premier depart, depart du milieu et dernier depart`() {
        val result = compute()
        val first = present(result)
        assertFalse(first.previous.enabled)
        assertEquals("Départ précédent, indisponible : premier départ", first.previous.description)
        assertTrue(first.next.enabled)
        assertEquals("Suivant › 09:30", first.next.label)
        assertEquals("Départ suivant à 9 h 30", first.next.description)

        val middle = present(result, selected = mapOf(0 to at("08:30")))
        assertTrue(middle.previous.enabled)
        assertEquals("Départ précédent à 9 h 10", middle.previous.description)
        assertEquals("Départ 09:30 (dans 30 min) · trajet 35 min", middle.footer!!.departureText)

        val last = present(result, tab = 1, selected = mapOf(1 to at("09:10")))
        assertFalse(last.next.enabled)
        assertEquals("Plus de départ", last.next.label)
        assertEquals("Départ suivant, indisponible : plus de départ", last.next.description)
        assertTrue(last.previous.enabled)
    }

    @Test
    fun `fin de service - ligne grisee Aucun depart, boutons desactives, mise en page intacte`() {
        val sources = TripScenario.sources().also { it.byStop = emptyMap() }
        val model = present(compute(sources))
        assertEquals(2, model.tabs.size)
        assertTrue(model.tabs.all { it.dimmed && it.arrivalText == null && !it.fastest })
        assertEquals("Itinéraire 1, aucun départ", model.tabs[0].description)
        val content = model.content as DetailContent.NoDeparture
        assertEquals("Aucun départ", content.text)
        assertNull(model.footer)
        assertFalse(model.previous.enabled)
        assertFalse(model.next.enabled)
        assertEquals("Plus de départ", model.next.label)
    }

    @Test
    fun `un itineraire sans course n'empeche pas l'autre`() {
        val only1 = TripScenario.sources().also { it.byStop = TripScenario.departuresAtA("08:10") }
        val tt1NoC = timetable("L1", "0", journey("j1", "L1", "0", jc("A", at("08:10")), jc("C", at("08:25"))))
        val tt2End = timetable("L2", "0", journey("k0", "L2", "0", jc("C", at("07:00")), jc("E", at("07:15"))))
        only1.timetables = listOf(tt1NoC, tt2End)
        val model = present(compute(only1))
        assertTrue(model.tabs[0].dimmed)
        assertFalse(model.tabs[1].dimmed)
        assertEquals(1, model.tabs.count { it.fastest })
        assertTrue(model.tabs[1].fastest)
        val itinerary1 = present(compute(only1), tab = 0)
        assertTrue(itinerary1.content is DetailContent.NoDeparture)
    }

    @Test
    fun `heure theorique - signalee dans la ligne, le pied et la description`() {
        val sources = FakeTripSources(
            byStop = mapOf("A" to listOf(boarding("L1", "0", "j1", expected = null, aimed = at("08:10")))),
            timetables = listOf(TripScenario.tt1),
        )
        val trip = TripScenario.trip().copy(itineraries = listOf(TripScenario.itinerary2))
        val result = runBlocking { ComputeTripResults(sources, sources, TestClock(now))(trip) }.upcoming(now)
        val model = presenter.present(trip, result, 0, emptyMap(), now)
        val row = ((model.content as DetailContent.Steps).rows.single() as DetailRow.Step).row
        assertTrue(row.boardTheoretical)
        assertTrue(model.footer!!.theoretical)
        assertTrue(row.description.contains("horaire théorique, sans temps réel"))
        assertTrue(model.footer!!.description.contains("sans temps réel"))
    }

    @Test
    fun `etape sans descente - seulement le depart, ni arrivee ni duree`() {
        val step = Step("L1", "1", "A", "Manège", "0", "Mérignac", "", "", 0)
        val trip = TripScenario.trip().copy(name = "Ligne 1 · Manège", itineraries = listOf(Itinerary(listOf(step))))
        val sources = TripScenario.sources()
        val result = runBlocking { ComputeTripResults(sources, sources, TestClock(now))(trip) }.upcoming(now)
        val model = presenter.present(trip, result, 0, emptyMap(), now)
        val row = ((model.content as DetailContent.Steps).rows.single() as DetailRow.Step).row
        assertEquals("Manège", row.boardStop)
        assertNull(row.alightStop)
        assertNull(row.alightTime)
        assertNull(row.rideText)
        assertEquals("Départ 09:10 (dans 10 min)", model.footer!!.departureText)
        assertNull(model.footer!!.arrivalText)
        assertNull(model.tabs.single().arrivalText)
        assertFalse(model.tabs.single().fastest)
        assertEquals("Itinéraire 1, départ à 9 h 10", model.tabs.single().description)
    }

    @Test
    fun `sans resultat - onglets presents et zone Aucun depart`() {
        val model = present(null)
        assertEquals(2, model.tabs.size)
        assertNotNull(model.content)
        assertNull(model.footer)
    }

    @Test
    fun `arret non desservi - libelle dedie, distinct de la fin de service, mise en page intacte`() {
        val sources = TripScenario.sources()
        sources.timetables = listOf(timetable("L1", "0", journey("j1", "L1", "0", jc("A", at("08:10")), jc("B", at("08:14")))), TripScenario.tt2)
        val model = present(compute(sources), tab = 1)
        val content = model.content as DetailContent.StopNotServed
        assertEquals("Arrêt non desservi", content.text)
        assertTrue(content.hint.isNotBlank())
        assertEquals("Itinéraire 2, arrêt non desservi", model.tabs[1].description)
        assertTrue(model.tabs[1].dimmed)
        assertNull(model.footer)
        assertFalse(model.next.enabled)
    }

    @Test
    fun `horaire incomplet - libelle dedie, distinct de la fin de service`() {
        val sources = TripScenario.sources()
        sources.timetables = listOf(timetable("L1", "0", journey("autre", "L1", "0", jc("A", at("07:00")), jc("C", at("07:20")))), TripScenario.tt2)
        val model = present(compute(sources), tab = 1)
        val content = model.content as DetailContent.IncompleteTimetable
        assertEquals("Horaire incomplet", content.text)
        assertEquals("Itinéraire 2, horaire incomplet", model.tabs[1].description)
        assertFalse(model.content is DetailContent.NoDeparture)
    }

    @Test
    fun `durees coherentes avec les heures HH mm affichees malgre les secondes`() {
        // Montee 08:10:50Z (Paris 09:10), descente 08:25:10Z (09:25) : les heures affichees donnent 15 min, pas 14.
        val sources = FakeTripSources(
            byStop = mapOf("A" to listOf(boarding("L1", "0", "j1", expected = at("08:10", seconds = "50")))),
            timetables = listOf(
                timetable("L1", "0", journey("j1", "L1", "0", jc("A", at("08:10", seconds = "50")), jc("C", at("08:25", seconds = "10"), at("08:25", seconds = "10")))),
            ),
        )
        val trip = TripScenario.trip().copy(itineraries = listOf(TripScenario.itinerary2))
        val result = runBlocking { ComputeTripResults(sources, sources, TestClock(at("08:00")))(trip) }.upcoming(at("08:00"))
        val model = presenter.present(trip, result, 0, emptyMap(), at("08:00"))
        val step = ((model.content as DetailContent.Steps).rows.single() as DetailRow.Step).row
        assertEquals("09:10", step.boardTime)
        assertEquals("09:25", step.alightTime)
        assertEquals("15 min", step.rideText)
        assertTrue(model.footer!!.departureText.contains("trajet 15 min"))
        assertTrue(model.footer!!.description.contains("15 minutes de trajet"))
    }
}
