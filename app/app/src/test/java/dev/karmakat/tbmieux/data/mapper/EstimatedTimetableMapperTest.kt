package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.TbmJson
import dev.karmakat.tbmieux.data.api.dto.EstimatedTimetableResponse
import dev.karmakat.tbmieux.domain.EstimatedTimetable
import java.time.Instant
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimatedTimetableMapperTest {

    private val line = "bordeaux:Line:01:LOC"

    private fun parse(json: String, lineRef: String = line, direction: String = "0"): EstimatedTimetable =
        TbmJson.decodeFromString<EstimatedTimetableResponse>(json).toDomain(lineRef, direction)

    private val real: EstimatedTimetable by lazy { parse(TestResources.example("estimated-timetable.json")) }

    @Test
    fun `vrai fixture - deux courses de 47 appels dans l'ordre`() {
        assertEquals(Instant.parse("2026-12-15T23:30:23Z"), real.responseAt)
        assertEquals(2, real.journeys.size)
        assertEquals(listOf("bordeaux:ServiceJourney:b_268435503_15:LOC", "bordeaux:ServiceJourney:b_268435503_16:LOC"), real.journeys.map { it.vehicleJourneyRef })
        assertTrue(real.journeys.all { it.calls.size == 47 && !it.cancelled && it.lineRef == line && it.directionRef == "0" })
        val calls = real.journeys[0].calls
        assertEquals("bordeaux:StopPoint:BP:9829:LOC", calls.first().stopPointRef)
        assertEquals("bordeaux:StopPoint:BP:2239:LOC", calls.last().stopPointRef)
        // Ordre croissant des heures théoriques.
        val aimed = calls.map { it.boardTime.aimed!! }
        assertEquals(aimed.sorted(), aimed)
    }

    @Test
    fun `status false est normal pour estimated-timetable`() {
        // Le vrai fixture porte Status:false et est accepté.
        assertTrue(TestResources.example("estimated-timetable.json").contains("\"Status\": false") || TestResources.example("estimated-timetable.json").contains("\"Status\":false"))
        assertEquals(2, real.journeys.size)
    }

    @Test
    fun `vrai fixture - arrivee prevue aberrante retombe sur l'heure theorique`() {
        val first = real.journeys[0].calls.first()
        assertEquals(Instant.parse("2026-12-15T22:13:45Z"), first.arrival!!.expected)
        assertEquals(Instant.parse("2026-12-15T22:33:00Z"), first.arrival!!.at)
        assertFalse(first.arrival!!.isRealtime)
        // Le départ de ce même arrêt est plausible : temps réel.
        assertEquals(Instant.parse("2026-12-15T22:32:55Z"), first.departure!!.at)
        assertTrue(first.departure!!.isRealtime)
        assertEquals(Instant.parse("2026-12-15T22:32:55Z"), first.boardTime.at)
    }

    @Test
    fun `vrai fixture - avance plausible conservee et course sans temps reel signalee theorique`() {
        val last = real.journeys[0].calls.last()
        assertEquals(Instant.parse("2026-12-15T23:28:29Z"), last.arrival!!.at) // 2 min 31 s d'avance : plausible
        assertTrue(last.arrival!!.isRealtime)
        val untracked = real.journeys[1].calls
        assertTrue(untracked.all { !it.alightTime.isRealtime && !it.boardTime.isRealtime })
        assertEquals(Instant.parse("2026-12-15T23:31:00Z"), untracked.last().alightTime.at)
    }

    @Test
    fun `vrai fixture - liaison avec le DatedVehicleJourneyRef de stop-monitoring`() {
        assertNotNull(real.findForDeparture("bordeaux:ServiceJourney:b_268435503_15"))
        assertNotNull(real.findForDeparture("bordeaux:ServiceJourney:b_268435503_16:LOC"))
        assertNull(real.findForDeparture("bordeaux:ServiceJourney:inconnu"))
    }

    @Test
    fun `courses d'une autre ligne ou d'un autre sens ignorees`() {
        assertTrue(parse(TestResources.example("estimated-timetable.json"), direction = "1").journeys.isEmpty())
        assertTrue(parse(TestResources.example("estimated-timetable.json"), lineRef = "bordeaux:Line:02:LOC").journeys.isEmpty())
    }

    private fun response(frame: String, status: String = "false", extra: String = "") =
        """{"Siri":{"ServiceDelivery":{"ResponseTimestamp":"2026-12-15T12:00:00Z","EstimatedTimetableDelivery":[
            {"ResponseTimestamp":"2026-12-15T12:00:00Z","Status":$status$extra$frame}]}}}"""

    private fun journeyJson(ref: String?, cancellation: String = "false", calls: String) =
        """{"LineRef":{"value":"L"},"DirectionRef":{"value":"0"},${ref?.let { """"VehicleJourneyRef":{"value":"$it"},""" } ?: ""}
            "Cancellation":$cancellation,"EstimatedCalls":{"EstimatedCall":[$calls]}}"""

    private val oneCall = """{"StopPointRef":{"value":"S1"},"AimedArrivalTime":"2026-12-15T12:10:00Z"}"""

    @Test
    fun `course annulee conservee avec son indicateur`() {
        val t = parse(response(""","EstimatedJourneyVersionFrame":[{"EstimatedVehicleJourney":[${journeyJson("v:LOC", "true", oneCall)}]}]"""), "L", "0")
        assertTrue(t.journeys.single().cancelled)
    }

    @Test
    fun `champs inconnus appels sans reference ou sans heure et course sans reference tolere`() {
        val calls = """{"StopPointRef":{"value":"S1"},"Inconnu":3,"ExpectedDepartureTime":"2026-12-15T12:10:00Z"},
            {"AimedArrivalTime":"2026-12-15T12:11:00Z"},
            {"StopPointRef":{"value":"S2"}},
            {"StopPointRef":{"value":"S3"},"AimedArrivalTime":"pas une date","AimedDepartureTime":"2026-12-15T12:12:00Z"}"""
        val frame = ""","EstimatedJourneyVersionFrame":[{"EstimatedVehicleJourney":[${journeyJson("v:LOC", calls = calls)},${journeyJson(null, calls = oneCall)}]}]"""
        val t = parse(response(frame), "L", "0")
        assertEquals(1, t.journeys.size)
        assertEquals(listOf("S1", "S3"), t.journeys[0].calls.map { it.stopPointRef })
        assertNull(t.journeys[0].calls[0].arrival)
        assertEquals(Instant.parse("2026-12-15T12:10:00Z"), t.journeys[0].calls[0].boardTime.at)
        assertNull(t.journeys[0].calls[1].arrival)
    }

    @Test
    fun `fin de service - aucune course est valide`() {
        val t = parse(response(""","EstimatedJourneyVersionFrame":[{"EstimatedVehicleJourney":[]}]"""), "L", "0")
        assertTrue(t.journeys.isEmpty())
    }

    @Test
    fun `reponses invalides - exception et jamais un horaire vide`() {
        val invalids = listOf(
            "{}",
            """{"Siri":{"ServiceDelivery":{"ResponseTimestamp":"2026-12-15T12:00:00Z","EstimatedTimetableDelivery":[]}}}""",
            // livraison sans cadre
            response(""),
            // ErrorCondition
            response(""","EstimatedJourneyVersionFrame":[{"EstimatedVehicleJourney":[${journeyJson("v:LOC", calls = oneCall)}]}]""", extra = ""","ErrorCondition":{"Description":"x"}"""),
            // sans horodatage
            """{"Siri":{"ServiceDelivery":{"EstimatedTimetableDelivery":[{"EstimatedJourneyVersionFrame":[{"EstimatedVehicleJourney":[${journeyJson("v:LOC", calls = oneCall)}]}]}]}}}""",
            // courses toutes inexploitables
            response(""","EstimatedJourneyVersionFrame":[{"EstimatedVehicleJourney":[${journeyJson(null, calls = oneCall)},${journeyJson("v:LOC", calls = "")}]}]"""),
        )
        invalids.forEachIndexed { i, json ->
            assertThrows("cas $i", TbmApiException::class.java) { parse(json, "L", "0") }
        }
    }
}
