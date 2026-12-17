package dev.karmakat.tbmieux.domain

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DelayedDeparturesTest {
    private val now = Instant.parse("2026-12-17T08:00:00Z")
    private val stop = "bordeaux:StopPoint:BP:279:LOC"
    private val line = "bordeaux:Line:01:LOC"

    private fun journey(ref: String, aimedMin: Long, expectedMin: Long?, cancelled: Boolean = false, at: String = stop): EstimatedJourney {
        val time = CallTime(now.plusSeconds(aimedMin * 60), expectedMin?.let { now.plusSeconds(it * 60) })
        return EstimatedJourney("$ref:LOC", line, "1", cancelled, listOf(JourneyCall(at, time, time)))
    }

    private fun table(vararg j: EstimatedJourney) = EstimatedTimetable(line, "1", now, j.toList())

    @Test
    fun `un bus en retard de 30 minutes a l'approche est retenu`() {
        val late = delayedDepartures(table(journey("A", -30, 1)), stop, emptySet(), now, mapOf("1" to "Artigues"))
        assertEquals(1, late.size)
        assertEquals(now.plusSeconds(60), late[0].expectedAt)
        assertEquals(now.minusSeconds(1800), late[0].aimedAt)
        assertEquals("A", late[0].journeyRef)
        assertEquals("Artigues", late[0].directionName)
    }

    @Test
    fun `ignore connus annules theoriques a venir sans temps reel passes et autres arrets`() {
        val t = table(
            journey("KNOWN", -30, 1),
            journey("CANCEL", -30, 1, cancelled = true),
            journey("FUTURE", 5, 6),
            journey("THEORETICAL", -30, null),
            journey("GONE", -30, -2),
            journey("OTHERSTOP", -30, 1, at = "autre"),
        )
        assertTrue(delayedDepartures(t, stop, setOf("KNOWN"), now).isEmpty())
    }

    @Test
    fun `le bus en retard passe avant le bus suivant`() {
        val presenter = DeparturePresenter()
        val late = delayedDepartures(table(journey("A", -30, 1)), stop, emptySet(), now).single().copy(expectedAt = now.plusSeconds(30))
        val next = Departure(line, "1", null, "B", now.plusSeconds(17 * 60), now.plusSeconds(17 * 60))
        val shown = presenter.presentAll(listOf(next, late), now, limit = 2)
        assertEquals(TimeLabel.Approaching, shown[0].label)
        assertEquals(TimeLabel.Minutes(17), shown[1].label)
        assertEquals(30, shown[0].deviationMinutes)
    }

    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private fun batch(vararg d: Departure) = DepartureBatch(stop, now, d.toList())

    @Test
    fun `la source complete stop-monitoring et trie sur l'heure prevue`() = runBlocking {
        val next = Departure(line, "1", "Artigues", "B", now.plusSeconds(17 * 60), now.plusSeconds(17 * 60))
        val source = DelayedDepartureSource(
            delegate = { _, _ -> batch(next) },
            timetables = TimetableSource { _, d -> if (d == "1") table(journey("A", -30, 1)) else EstimatedTimetable(line, d, now, emptyList()) },
            clock = clock,
        )
        val result = source.fetch(stop, line)
        assertEquals(listOf("A", "B"), result.departures.map { it.journeyRef })
        assertEquals("Artigues", result.departures[0].directionName)
    }

    @Test
    fun `l'echec d'estimated-timetable laisse stop-monitoring intact mais l'annulation se propage`() = runBlocking {
        val next = Departure(line, "1", null, "B", now.plusSeconds(60), now.plusSeconds(60))
        val failing = DelayedDepartureSource({ _, _ -> batch(next) }, { _, _ -> throw java.io.IOException("réseau") }, clock)
        assertEquals(listOf(next), failing.fetch(stop, line).departures)
        val cancelled = DelayedDepartureSource({ _, _ -> batch(next) }, { _, _ -> throw CancellationException("stop") }, clock)
        val outcome = runCatching { cancelled.fetch(stop, line) }
        assertTrue(outcome.exceptionOrNull() is CancellationException)
    }
}
