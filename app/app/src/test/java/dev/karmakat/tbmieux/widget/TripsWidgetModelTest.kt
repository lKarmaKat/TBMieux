package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.ComputeTripResults
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import dev.karmakat.tbmieux.domain.TripResultsSnapshot
import dev.karmakat.tbmieux.testutil.FakeTripSources
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TripScenario
import dev.karmakat.tbmieux.testutil.at
import java.time.DayOfWeek
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Modèle d'affichage du widget des trajets. 15/12/2026 est un mardi ; « maintenant » = 08:00Z = 09:00 à Paris, donc la plage
 * [active] (mardi 08:00-12:00) est active et [inactive] (samedi) ne l'est pas.
 */
@RunWith(RobolectricTestRunner::class)
class TripsWidgetModelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val factory = TripsWidgetModelFactory(context.resources)
    private val now = TripScenario.now

    private val active = ActivationRange(setOf(DayOfWeek.TUESDAY), java.time.LocalTime.of(8, 0), java.time.LocalTime.of(12, 0))
    private val inactive = ActivationRange(setOf(DayOfWeek.SATURDAY), java.time.LocalTime.of(8, 0), java.time.LocalTime.of(10, 0))

    private fun trip(id: Long, name: String, range: ActivationRange?) = TripScenario.trip(id, name, range).copy(position = id.toInt())

    private fun snapshot(vararg trips: Trip, sources: FakeTripSources = TripScenario.sources(), at: Instant = now): TripResultsSnapshot {
        val results = runBlocking { ComputeTripResults(sources, sources, TestClock(at))(trips.toList()) }
        return TripResultsSnapshot(results.associateBy { it.trip.id })
    }

    private fun create(trips: List<Trip>, snapshot: TripResultsSnapshot, at: Instant = now, refreshing: Boolean = false) =
        factory.create(trips, snapshot, at, refreshing)

    @Test
    fun `ordre fixe - l'heure ne reordonne jamais, seul l'etat change`() {
        val trips = listOf(trip(1, "Retour maison", inactive), trip(2, "Aller travail", active), trip(3, "Samedi", inactive))
        val model = create(trips, snapshot(trips[1]))
        assertEquals(listOf("Retour maison", "Aller travail", "Samedi"), model.rows.map { it.name })
        assertEquals(listOf(false, true, false), model.rows.map { it.active })
        assertEquals(listOf(true, false, true), model.rows.map { it.dimmed })
    }

    @Test
    fun `trajet actif - itineraires avec depart, dans N min, duree, arrivee et le plus rapide`() {
        val t = trip(1, "Aller travail", active)
        val row = create(listOf(t), snapshot(t)).rows.single()
        assertEquals(2, row.itineraries.size)
        val first = row.itineraries[0]
        assertEquals(listOf("L1", "L2"), first.lineCodes)
        assertEquals("09:10", first.departureText)
        assertEquals("dans 10 min", first.inText)
        assertEquals("35 min", first.durationText)
        assertEquals("→ 09:45", first.arrivalText)
        assertFalse(first.fastest)
        assertTrue(row.itineraries[1].fastest)
        assertEquals("→ 09:25", row.itineraries[1].arrivalText)
        assertEquals(
            "Aller travail, itinéraire 1, ligne L1 puis ligne L2, départ à 9 h 10 dans 10 minutes, arrivée à 9 h 45, 35 minutes de trajet.",
            first.description,
        )
        assertTrue(row.itineraries[1].description.endsWith("le plus rapide."))
    }

    @Test
    fun `trajet inactif - compact, sans heures, avec pastilles et description`() {
        val t = trip(1, "Retour maison", inactive)
        val row = create(listOf(t), snapshot(t)).rows.single()
        assertTrue(row.dimmed)
        assertFalse(row.active)
        assertTrue(row.itineraries.isEmpty())
        assertNull(row.message)
        assertEquals(listOf("L1", "L2"), row.lineCodes)
        assertEquals("Retour maison, trajet inactif, lignes L1, L2. Touchez pour voir le détail.", row.description)
    }

    @Test
    fun `aucun trajet actif - tous attenues et plage absente = toujours actif`() {
        val trips = listOf(trip(1, "A", inactive), trip(2, "B", inactive))
        assertTrue(create(trips, TripResultsSnapshot()).rows.all { it.dimmed })
        val always = trip(3, "Toujours", null)
        assertTrue(create(listOf(always), snapshot(always)).rows.single().active)
    }

    @Test
    fun `trajet actif sans depart - grise a sa place avec Aucun depart`() {
        val t = trip(1, "Aller travail", active)
        val row = create(listOf(t), snapshot(t, sources = TripScenario.sources().also { it.byStop = emptyMap() })).rows.single()
        assertTrue(row.dimmed)
        assertTrue(row.active)
        assertEquals("Aucun départ", row.message)
        assertTrue(row.itineraries.isEmpty())
        assertEquals("Aller travail, Aucun départ. Touchez pour voir le détail.", row.description)
    }

    @Test
    fun `un itineraire sans depart reste dans le trajet actif avec son message`() {
        val t = trip(1, "Aller travail", active)
        val sources = TripScenario.sources()
        sources.timetables = listOf(TripScenario.tt1, dev.karmakat.tbmieux.testutil.timetable("L2", "0"))
        val row = create(listOf(t), snapshot(t, sources = sources)).rows.single()
        assertEquals("Aucun départ", row.itineraries[0].message)
        assertNull(row.itineraries[0].departureText)
        assertEquals("Aller travail, itinéraire 1, aucun départ", row.itineraries[0].description)
        assertTrue(row.itineraries[1].fastest)
    }

    @Test
    fun `pas encore charge, puis donnees indisponibles apres un echec sans cache`() {
        val t = trip(1, "Aller travail", active)
        assertEquals("Non chargé", create(listOf(t), TripResultsSnapshot()).rows.single().message)
        assertEquals("Données indisponibles", create(listOf(t), TripResultsSnapshot(failedTripIds = setOf(t.id))).rows.single().message)
        val offline = snapshot(t, sources = TripScenario.sources().also { it.failDepartures = true })
        assertEquals("Données indisponibles", create(listOf(t), offline).rows.single().message)
    }

    @Test
    fun `les departs deja partis ne sont plus affiches et dans N min suit l'horloge`() {
        val t = trip(1, "Aller travail", active)
        val snap = snapshot(t)
        val later = create(listOf(t), snap, at = at("08:20")).rows.single()
        assertEquals("09:30", later.itineraries[0].departureText)
        assertEquals("dans 10 min", later.itineraries[0].inText)
        val end = create(listOf(t), snap, at = at("09:30")).rows.single()
        assertEquals("Aucun départ", end.message)
    }

    @Test
    fun `heure theorique - signalee, et favori converti sans arrivee ni duree`() {
        val step = Step("L1", "1", "A", "Manège", "0", "Mérignac", "", "", 0)
        val converted = Trip(1, "Ligne 1 · Manège", 0, listOf(Itinerary(listOf(step))), null)
        val row = create(listOf(converted), snapshot(converted)).rows.single()
        val line = row.itineraries.single()
        assertEquals("09:10", line.departureText)
        assertNull(line.durationText)
        assertNull(line.arrivalText)
        assertFalse(line.fastest)
        assertFalse(line.description.contains("arrivée"))

        val theoretical = FakeTripSources(
            byStop = mapOf("A" to listOf(dev.karmakat.tbmieux.testutil.boarding("L1", "0", "j1", expected = null, aimed = at("08:10")))),
        )
        val t2 = Trip(2, "T", 1, listOf(Itinerary(listOf(step))), null)
        val line2 = create(listOf(t2), snapshot(t2, sources = theoretical)).rows.single().itineraries.single()
        assertTrue(line2.theoretical)
        assertTrue(line2.description.contains("sans temps réel"))
    }

    @Test
    fun `aucun trajet - message et description, en-tete et indicateur`() {
        val empty = create(emptyList(), TripResultsSnapshot(), refreshing = true)
        assertEquals("Aucun trajet — touchez pour en créer", empty.emptyText)
        assertTrue(empty.rows.isEmpty())
        assertTrue(empty.refreshing)
        assertEquals("Actualisation en cours", empty.refreshDescription)
        assertEquals("Ouvrir TBMieux, trajets non encore chargés", empty.headerDescription)
        val t = trip(1, "Aller travail", active)
        val loaded = create(listOf(t), snapshot(t))
        assertEquals("màj 09:00", loaded.updatedText)
        assertEquals("Ouvrir TBMieux, trajets mis à jour à 9 h 00", loaded.headerDescription)
    }

    @Test
    fun `arret non desservi et horaire incomplet - messages courts distincts de Aucun depart`() {
        val t = trip(1, "Aller travail", active)
        val notServed = TripScenario.sources().also {
            it.timetables = listOf(dev.karmakat.tbmieux.testutil.timetable("L1", "0", dev.karmakat.tbmieux.testutil.journey("j1", "L1", "0", dev.karmakat.tbmieux.testutil.jc("A", dev.karmakat.tbmieux.testutil.at("08:10")))), TripScenario.tt2)
        }
        val row = create(listOf(t), snapshot(t, sources = notServed)).rows.single()
        assertEquals("Arrêt non desservi", row.message)
        assertEquals("Aller travail, Arrêt non desservi. Touchez pour voir le détail.", row.description)

        val incomplete = TripScenario.sources().also {
            it.timetables = listOf(dev.karmakat.tbmieux.testutil.timetable("L1", "0", dev.karmakat.tbmieux.testutil.journey("autre", "L1", "0", dev.karmakat.tbmieux.testutil.jc("A", dev.karmakat.tbmieux.testutil.at("07:00")), dev.karmakat.tbmieux.testutil.jc("C", dev.karmakat.tbmieux.testutil.at("07:20")))), TripScenario.tt2)
        }
        assertEquals("Horaire incomplet", create(listOf(t), snapshot(t, sources = incomplete)).rows.single().message)
    }

    @Test
    fun `echec par trajet - Donnees indisponibles seulement pour le trajet en echec`() {
        val a = trip(1, "Aller travail", active)
        val b = trip(2, "Retour maison", active)
        val snap = TripResultsSnapshot(failedTripIds = setOf(a.id))
        val rows = create(listOf(a, b), snap).rows
        assertEquals("Données indisponibles", rows[0].message)
        assertEquals("Non chargé", rows[1].message)
    }
}
