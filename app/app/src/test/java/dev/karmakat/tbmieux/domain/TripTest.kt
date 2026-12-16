package dev.karmakat.tbmieux.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripTest {
    private fun step(board: String = "A", alight: String = "B", margin: Int = 2) =
        Step("L1", "1", board, "Arrêt $board", "0", "Aller", alight, "Arrêt $alight", margin)

    private fun range(days: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY), start: String = "16:30", end: String = "20:00") =
        ActivationRange(days, LocalTime.parse(start), LocalTime.parse(end))

    private fun trip(range: ActivationRange? = range(), name: String = "Retour", itineraries: List<Itinerary> = listOf(Itinerary(listOf(step())))) =
        Trip(1, name, 0, itineraries, range)

    /** Instant correspondant à une date locale Europe/Paris. */
    private fun paris(date: String, time: String): Instant = java.time.LocalDateTime.parse("${date}T$time").atZone(ParisZone).toInstant()

    // 2026-12-14 est un lundi.
    @Test
    fun `actif dans la plage le bon jour`() {
        assertTrue(isActive(trip(), paris("2026-12-14", "17:00")))
    }

    @Test
    fun `debut inclus et fin exclue`() {
        assertTrue(isActive(trip(), paris("2026-12-14", "16:30")))
        assertFalse(isActive(trip(), paris("2026-12-14", "16:29")))
        assertTrue(isActive(trip(), paris("2026-12-14", "19:59")))
        assertFalse(isActive(trip(), paris("2026-12-14", "20:00")))
    }

    @Test
    fun `toute la journee couvre aussi la derniere minute jusqu'a 24h00`() {
        val allDay = trip(ActivationRange.allDay(setOf(DayOfWeek.MONDAY)))
        assertTrue(isActive(allDay, paris("2026-12-14", "00:00")))
        assertTrue(isActive(allDay, paris("2026-12-14", "23:59:30")))
        assertTrue(isActive(allDay, paris("2026-12-14", "23:59:59.999")))
        // Minuit passé, c'est le mardi : hors plage.
        assertFalse(isActive(allDay, paris("2026-12-15", "00:00")))
        // Une fin explicite à 23:59 reste exclue : 23:59:30 est hors plage.
        assertFalse(isActive(trip(range(start = "00:00", end = "23:59")), paris("2026-12-14", "23:59:30")))
    }

    @Test
    fun `une fin a 24h00 est une plage valide`() {
        assertTrue(ActivationRange(setOf(DayOfWeek.MONDAY), LocalTime.of(22, 0), END_OF_DAY).isValid)
        assertEquals(RangeError.StartNotBeforeEnd, ActivationRange(setOf(DayOfWeek.MONDAY), END_OF_DAY, END_OF_DAY).error)
        assertEquals(END_OF_DAY, ActivationRange.allDay().end)
    }

    @Test
    fun `inactif un autre jour`() {
        assertFalse(isActive(trip(), paris("2026-12-15", "17:00")))
    }

    @Test
    fun `le jour et l'heure sont lus en Europe Paris et non en UTC`() {
        // 23:30 UTC le dimanche = 00:30 lundi a Paris en hiver : lundi 00:30 n'est pas dans 16:30-20:00 mais l'est dans une plage de nuit.
        val night = trip(range(start = "00:00", end = "01:00"))
        assertTrue(isActive(night, Instant.parse("2026-12-13T23:30:00Z")))
        // En ete (UTC+2) : 15:00 UTC = 17:00 a Paris, donc actif ; en UTC naïf ce serait 15:00, inactif.
        assertTrue(isActive(trip(range(days = setOf(DayOfWeek.MONDAY))), Instant.parse("2026-06-15T15:00:00Z")))
    }

    @Test
    fun `sans plage le trajet est toujours actif`() {
        assertTrue(isActive(trip(range = null), paris("2026-12-19", "03:00")))
    }

    @Test
    fun `l'horloge injectable est utilisee`() {
        val clock = java.time.Clock.fixed(paris("2026-12-14", "17:00"), ParisZone)
        assertTrue(isActive(trip(), clock))
        assertFalse(isActive(trip(), java.time.Clock.fixed(paris("2026-12-14", "21:00"), ParisZone)))
    }

    @Test
    fun `deux plages qui se chevauchent sont toutes deux actives`() {
        val now = paris("2026-12-14", "18:00")
        assertTrue(isActive(trip(range(start = "16:30", end = "20:00")), now))
        assertTrue(isActive(trip(range(start = "17:00", end = "19:00")), now))
    }

    @Test
    fun `plage sans jour refusee`() {
        assertEquals(RangeError.NoDay, range(days = emptySet()).error)
        assertEquals(listOf(TripError.BadRange(RangeError.NoDay)), validateTrip(trip(range(days = emptySet()))))
    }

    @Test
    fun `plage qui passe minuit ou vide refusee`() {
        assertEquals(RangeError.StartNotBeforeEnd, range(start = "22:00", end = "02:00").error)
        assertEquals(RangeError.StartNotBeforeEnd, range(start = "10:00", end = "10:00").error)
        assertTrue(range(start = "00:00", end = "23:59").isValid)
    }

    @Test
    fun `raccourcis matin soir et toute la journee`() {
        assertEquals(LocalTime.of(6, 30) to LocalTime.of(12, 0), ActivationRange.morning().let { it.start to it.end })
        assertEquals(LocalTime.of(16, 30) to LocalTime.of(20, 0), ActivationRange.evening().let { it.start to it.end })
        assertEquals(7, ActivationRange.allDay().days.size)
        assertTrue(ActivationRange.allDay().isValid)
        // Les jours déjà choisis sont conservés.
        assertEquals(setOf(DayOfWeek.SATURDAY), ActivationRange.morning(setOf(DayOfWeek.SATURDAY)).days)
    }

    @Test
    fun `trajet valide sans erreur`() {
        assertEquals(emptyList<TripError>(), validateTrip(trip()))
    }

    @Test
    fun `nom vide ou blanc refuse`() {
        assertEquals(listOf(TripError.NameBlank), validateTrip(trip(name = "   ")))
    }

    @Test
    fun `un a trois itineraires`() {
        assertEquals(listOf(TripError.NoItinerary), validateTrip(trip(itineraries = emptyList())))
        val one = Itinerary(listOf(step()))
        assertEquals(emptyList<TripError>(), validateTrip(trip(itineraries = listOf(one, one, one))))
        assertEquals(listOf(TripError.TooManyItineraries), validateTrip(trip(itineraries = listOf(one, one, one, one))))
    }

    @Test
    fun `itineraire sans etape refuse`() {
        assertEquals(listOf(TripError.ItineraryEmpty(1)), validateTrip(trip(itineraries = listOf(Itinerary(listOf(step())), Itinerary(emptyList())))))
    }

    @Test
    fun `arret de descente identique a la montee refuse`() {
        assertEquals(listOf(TripError.SameStop(0, 1)), validateTrip(trip(itineraries = listOf(Itinerary(listOf(step(), step("C", "C")))))))
    }

    @Test
    fun `marge hors des choix refusee`() {
        assertEquals(listOf(TripError.BadMargin(0, 1)), validateTrip(trip(itineraries = listOf(Itinerary(listOf(step(), step("B", "C", margin = 4)))))))
        WALK_MARGIN_CHOICES.forEach { m ->
            assertEquals(emptyList<TripError>(), validateTrip(trip(itineraries = listOf(Itinerary(listOf(step(), step("B", "C", margin = m)))))))
        }
        assertEquals(DEFAULT_WALK_MARGIN_MINUTES, 2)
    }

    @Test
    fun `la marge de la premiere etape est ignoree`() {
        val itinerary = Itinerary(listOf(step(margin = 10), step("B", "C", margin = 5)))
        assertEquals(0, itinerary.marginBefore(0))
        assertEquals(5, itinerary.marginBefore(1))
        val normalized = trip(itineraries = listOf(itinerary)).normalized()
        assertEquals(0, normalized.itineraries[0].steps[0].walkMarginMinutes)
        assertEquals(5, normalized.itineraries[0].steps[1].walkMarginMinutes)
    }

    // --- Prochaine borne de plage -------------------------------------------------------------------------------------

    @Test
    fun `prochaine borne - debut puis fin le meme jour, heure de Paris`() {
        val t = trip(range(setOf(DayOfWeek.MONDAY), "16:30", "20:00"))
        assertEquals(paris("2026-12-14", "16:30"), nextRangeBoundary(listOf(t), paris("2026-12-14", "10:00")))
        assertEquals(paris("2026-12-14", "20:00"), nextRangeBoundary(listOf(t), paris("2026-12-14", "17:00")))
        // Strictement apres : a la borne elle-meme, la suivante.
        assertEquals(paris("2026-12-14", "20:00"), nextRangeBoundary(listOf(t), paris("2026-12-14", "16:30")))
    }

    @Test
    fun `prochaine borne - apres la fin, le meme jour de la semaine suivante`() {
        val t = trip(range(setOf(DayOfWeek.MONDAY), "16:30", "20:00"))
        assertEquals(paris("2026-12-21", "16:30"), nextRangeBoundary(listOf(t), paris("2026-12-14", "21:00")))
    }

    @Test
    fun `prochaine borne - plus proche de plusieurs trajets, sans plage ignore, aucune plage donne null`() {
        val morning = trip(range(setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), "06:30", "12:00"))
        val evening = trip(range(setOf(DayOfWeek.MONDAY), "16:30", "20:00"))
        val none = trip(range = null)
        assertEquals(paris("2026-12-14", "12:00"), nextRangeBoundary(listOf(evening, none, morning), paris("2026-12-14", "09:00")))
        assertEquals(paris("2026-12-14", "16:30"), nextRangeBoundary(listOf(evening, none, morning), paris("2026-12-14", "13:00")))
        assertEquals(null, nextRangeBoundary(listOf(none), paris("2026-12-14", "09:00")))
        assertEquals(null, nextRangeBoundary(emptyList(), paris("2026-12-14", "09:00")))
    }

    @Test
    fun `prochaine borne - une fin a 24h00 tombe a minuit et le changement d'heure reste en heure de Paris`() {
        val allDay = trip(ActivationRange(setOf(DayOfWeek.SUNDAY), LocalTime.MIN, END_OF_DAY))
        // Dimanche 2026-03-29 : passage a l'heure d'ete ; minuit local = 22:00Z la veille.
        assertEquals(paris("2026-03-30", "00:00"), nextRangeBoundary(listOf(allDay), paris("2026-03-29", "10:00")))
        assertEquals(Instant.parse("2026-03-29T22:00:00Z"), nextRangeBoundary(listOf(allDay), paris("2026-03-29", "10:00")))
    }

    @Test
    fun `prochaine borne - plage invalide ignoree`() {
        val bad = trip(ActivationRange(emptySet(), LocalTime.of(8, 0), LocalTime.of(9, 0)))
        assertEquals(null, nextRangeBoundary(listOf(bad), paris("2026-12-14", "07:00")))
    }
}
