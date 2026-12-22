package dev.karmakat.tbmieux.data.api

import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.dto.GeneralMessageResponse
import dev.karmakat.tbmieux.data.api.dto.LinesDiscoveryResponse
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import dev.karmakat.tbmieux.data.api.dto.StopPointsDiscoveryResponse
import dev.karmakat.tbmieux.data.mapper.toAlertBatch
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.domain.AlertChannel
import dev.karmakat.tbmieux.domain.LineDirection
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiParsingTest {

    @Test
    fun `lines-discovery - ligne 1 avec deux directions`() {
        val lines = TbmJson.decodeFromString<LinesDiscoveryResponse>(TestResources.example("lines-discovery.json")).toDomain()
        val line1 = lines.first { it.lineRef == "bordeaux:Line:01:LOC" }
        assertEquals("1", line1.code)
        assertEquals("Lianes 1", line1.name)
        assertEquals(
            listOf(
                LineDirection("bordeaux:Line:01:LOC", "0", "MERIGNAC BEAUDESERT"),
                LineDirection("bordeaux:Line:01:LOC", "1", "ARTIGUES BLANCHERIE"),
            ),
            line1.directions,
        )
    }

    @Test
    fun `lines-discovery - ligne sans destination conservee avec liste vide`() {
        val lines = TbmJson.decodeFromString<LinesDiscoveryResponse>(TestResources.example("lines-discovery.json")).toDomain()
        assertEquals(2, lines.size)
        val navette = lines.first { it.lineRef == "bordeaux:Line:18:LOC" }
        assertEquals("18", navette.code)
        assertEquals("Navette Stade Atlantique", navette.name)
        assertTrue(navette.directions.isEmpty())
    }

    @Test
    fun `lines-discovery - champs manquants et inconnus toleres`() {
        val json = """{"Siri":{"LinesDelivery":{"Inconnu":1,"AnnotatedLineRef":[
            {"LineRef":{"value":"bordeaux:Line:99:LOC"}},
            {"LineName":[{"value":"sans ref"}]}
        ]}}}"""
        val lines = TbmJson.decodeFromString<LinesDiscoveryResponse>(json).toDomain()
        assertEquals(1, lines.size)
        assertEquals("99", lines[0].code)
        assertEquals("99", lines[0].name)
        assertTrue(TbmJson.decodeFromString<LinesDiscoveryResponse>("{}").toDomain().isEmpty())
    }

    @Test
    fun `stoppoints-discovery - arrets zones et lignes`() {
        val stops = TbmJson.decodeFromString<StopPointsDiscoveryResponse>(TestResources.example("stoppoints-discovery.json")).toDomain()
        assertEquals(3, stops.stopPoints.size)
        assertEquals(2, stops.areas.size)
        val epis = stops.stopPoints.first { it.stopPointRef == "bordeaux:StopPoint:BP:4970:LOC" }
        assertEquals("bordeaux:StopPoint:BP:BEPIS66:LOC", epis.areaRef)
        assertEquals("Epis", epis.name)
        assertEquals(44.87317, epis.latitude, 1e-9)
        assertEquals(-0.502133, epis.longitude, 1e-9)
        assertEquals(
            listOf("bordeaux:Line:66:LOC", "bordeaux:Line:568:LOC", "bordeaux:Line:803:LOC"),
            epis.lineRefs,
        )
        assertEquals("Epis", stops.areas.first { it.areaRef == "bordeaux:StopPoint:BP:BEPIS66:LOC" }.name)
    }

    @Test
    fun `stoppoints-discovery - decodage en flux`() {
        val body = okhttp3.ResponseBody.create(null, TestResources.example("stoppoints-discovery.json").toByteArray())
        assertEquals(3, decodeStopPointsDiscovery(body).siri.stopPointsDelivery.stopPoints.size)
    }

    @Test
    fun `stoppoints-discovery - arrets sans zone`() {
        val json = """{"Siri":{"StopPointsDelivery":{"AnnotatedStopPointRef":[
          {"StopPointRef":{"value":"a"},"StopAreaRef":{"value":"Z1"},"StopName":{"value":"Cracovie"},"Lines":[{"value":"L1"}],"Location":{"latitude":1.0,"longitude":2.0}},
          {"StopPointRef":{"value":"b"},"StopName":{"value":"Cracovie"},"Lines":[{"value":"L2"}],"Location":{"latitude":1.0,"longitude":2.0}},
          {"StopPointRef":{"value":"c"},"StopName":{"value":"Orphelin"},"Lines":[{"value":"L3"}],"Location":{"latitude":1.0,"longitude":2.0}},
          {"StopPointRef":{"value":"d"},"StopName":{"value":"Inactif"},"Lines":[],"Location":{"latitude":1.0,"longitude":2.0}}
        ]}}}"""
        val stops = TbmJson.decodeFromString<StopPointsDiscoveryResponse>(json).toDomain()
        val byRef = stops.stopPoints.associateBy { it.stopPointRef }
        assertEquals("Z1", byRef.getValue("b").areaRef)           // rattaché à l'unique zone de même nom
        assertEquals("tbmieux:area:orphelin", byRef.getValue("c").areaRef) // zone synthétique
        assertNull(byRef.getValue("d").areaRef)                   // inactif : non cherchable
        assertEquals(setOf("Z1", "tbmieux:area:orphelin"), stops.areas.map { it.areaRef }.toSet())
    }

    @Test
    fun `stop-monitoring - visite en avance de 50 secondes`() {
        val batch = TbmJson.decodeFromString<StopMonitoringResponse>(TestResources.example("stop-monitoring.json"))
            .toDomain("bordeaux:StopPoint:BP:279:LOC")
        assertEquals(Instant.parse("2026-12-15T12:04:55Z"), batch.responseAt)
        assertEquals(4, batch.departures.size)
        val first = batch.departures.first()
        assertEquals("bordeaux:Line:01:LOC", first.lineRef)
        assertEquals("1", first.directionRef)
        assertEquals("ARTIGUES BLANCHERIE", first.directionName)
        assertEquals("ARTIGUES BLANCHERIE", first.destinationName)
        assertEquals("bordeaux:ServiceJourney:b_268435588_15", first.journeyRef)
        assertEquals(Instant.parse("2026-12-15T12:05:46Z"), first.expectedAt)
        assertEquals(Instant.parse("2026-12-15T12:06:36Z"), first.aimedAt)
        assertEquals(-50L, ChronoUnit.SECONDS.between(first.aimedAt, first.expectedAt))
        // Triés par heure prévue croissante.
        assertEquals(batch.departures.sortedBy { it.expectedAt }, batch.departures)
    }

    @Test
    fun `stop-monitoring - heure temps reel absente`() {
        val json = """{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"ResponseTimestamp":"2026-12-15T13:00:00Z","MonitoredStopVisit":[
          {"MonitoredVehicleJourney":{"LineRef":{"value":"L"},"DirectionRef":{"value":"0"},
           "DestinationName":[{"value":"Dest"}],
           "MonitoredCall":{"AimedArrivalTime":"2026-12-15T13:30:36Z"}}},
          {"MonitoredVehicleJourney":{"DirectionRef":{"value":"0"}}}
        ]}]}}}"""
        val batch = TbmJson.decodeFromString<StopMonitoringResponse>(json).toDomain("s")
        assertEquals(1, batch.departures.size)
        val d = batch.departures.single()
        assertNull(d.expectedAt)
        assertEquals(Instant.parse("2026-12-15T13:30:36Z"), d.aimedAt)
        assertNull(d.directionName)
        assertEquals(Instant.parse("2026-12-15T13:00:00Z"), batch.responseAt)
    }

    private fun stopMonitoring(json: String) = TbmJson.decodeFromString<StopMonitoringResponse>(json).toDomain("s")

    private fun assertInvalid(json: String) {
        val e = assertThrows(TbmApiException::class.java) { stopMonitoring(json) }
        assertFalse(e.isNetworkError) // classée « serveur »
    }

    @Test
    fun `stop-monitoring - reponses 200 cassees levent une erreur au lieu d'un aucun passage`() {
        assertInvalid("{}")
        assertInvalid("""{"Siri":{}}""")
        assertInvalid("""{"Siri":{"ServiceDelivery":{"ResponseTimestamp":"2026-12-15T13:00:00Z"}}}""") // pas de livraison
        assertInvalid("""{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[]}}}""")
        // Aucun ResponseTimestamp ni sur la livraison ni sur le service.
        assertInvalid("""{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"Status":true,"MonitoredStopVisit":[]}]}}}""")
        // Status false.
        assertInvalid("""{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"ResponseTimestamp":"2026-12-15T13:00:00Z","Status":false}]}}}""")
        // Des visites, mais aucune exploitable (sans ligne, sans direction ou sans heure).
        assertInvalid(
            """{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"ResponseTimestamp":"2026-12-15T13:00:00Z","Status":true,"MonitoredStopVisit":[
              {"MonitoredVehicleJourney":{"DirectionRef":{"value":"0"}}},
              {"MonitoredVehicleJourney":{"LineRef":{"value":"L"},"DirectionRef":{"value":"0"},"MonitoredCall":{}}}]}]}}}""",
        )
    }

    @Test
    fun `stop-monitoring - arret de nuit valide, horodatage du service accepte, visite invalide ignoree si une autre est bonne`() {
        val night = stopMonitoring(
            """{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"ResponseTimestamp":"2026-12-15T23:00:00Z","Status":true,"MonitoredStopVisit":[]}]}}}""",
        )
        assertTrue(night.departures.isEmpty())
        assertEquals(Instant.parse("2026-12-15T23:00:00Z"), night.responseAt)
        val serviceStamp = stopMonitoring(
            """{"Siri":{"ServiceDelivery":{"ResponseTimestamp":"2026-12-15T22:00:00Z","StopMonitoringDelivery":[{}]}}}""",
        )
        assertEquals(Instant.parse("2026-12-15T22:00:00Z"), serviceStamp.responseAt)
        val mixed = stopMonitoring(
            """{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"ResponseTimestamp":"2026-12-15T13:00:00Z","MonitoredStopVisit":[
              {"MonitoredVehicleJourney":{"DirectionRef":{"value":"0"}}},
              {"MonitoredVehicleJourney":{"LineRef":{"value":"L"},"DirectionRef":{"value":"0"},"MonitoredCall":{"AimedArrivalTime":"2026-12-15T13:30:00Z"}}}]}]}}}""",
        )
        assertEquals(1, mixed.departures.size)
    }

    @Test
    fun `general-message - un message sur deux lignes donne deux alertes, aucun arret`() {
        val batch = TbmJson.decodeFromString<GeneralMessageResponse>(TestResources.example("general-message.json")).toAlertBatch()
        assertEquals(Instant.parse("2026-12-15T12:04:46Z"), batch.responseAt)
        assertEquals(3, batch.alerts.size)
        val perturbation = batch.alerts.filter { it.channel == AlertChannel.Perturbation }
        assertEquals(listOf("bordeaux:Line:460:LOC", "bordeaux:Line:07:LOC"), perturbation.map { it.lineRef })
        assertEquals(setOf("bordeaux:InfoMessage:19916:LOC"), perturbation.map { it.id }.toSet())
        assertEquals(1768379954L, perturbation[0].version)
        assertEquals("Dimanche matin : Marché de Bassens", perturbation[0].shortText)
        assertEquals("Le dimanche matin", perturbation[0].longText)
        assertEquals(Instant.parse("2026-12-31T22:59:00Z"), perturbation[0].validUntil)
        val info = batch.alerts.single { it.channel == AlertChannel.Information }
        assertEquals("bordeaux:Line:05:LOC", info.lineRef)
        assertTrue(info.longText!!.startsWith("Lors de l'ouverture du Pont du Pertuis"))
    }

    @Test
    fun `general-message - sans date de fin ni contenu`() {
        val json = """{"Siri":{"ServiceDelivery":{"GeneralMessageDelivery":[{"ResponseTimestamp":"2026-12-15T12:00:00Z","GeneralMessage":[
          {"InfoMessageIdentifier":{"value":"m1"},"InfoChannelRef":{"value":"Perturbation"},"Content":{"LineRef":[{"value":"L1"}]}},
          {"InfoChannelRef":{"value":"Perturbation"}}
        ]}]}}}"""
        val alerts = TbmJson.decodeFromString<GeneralMessageResponse>(json).toAlertBatch().alerts
        assertEquals(1, alerts.size)
        assertNull(alerts[0].validUntil)
        assertNull(alerts[0].shortText)
        assertEquals("L1", alerts[0].lineRef)
        assertEquals("m1", alerts[0].id)
        assertEquals(AlertChannel.Perturbation, alerts[0].channel)
        assertEquals(0L, alerts[0].version)
    }

    @Test
    fun `stop-monitoring - sans DirectionName pas de repli sur DestinationName`() {
        val json = """{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"ResponseTimestamp":"2026-12-15T13:00:00Z","MonitoredStopVisit":[
          {"MonitoredVehicleJourney":{"LineRef":{"value":"L"},"DirectionRef":{"value":"1"},
           "DestinationName":[{"value":"Dest"}],"MonitoredCall":{"AimedArrivalTime":"2026-12-15T13:30:36Z"}}}
        ]}]}}}"""
        val d = TbmJson.decodeFromString<StopMonitoringResponse>(json).toDomain("s").departures.single()
        assertNull(d.directionName)
        assertEquals("1", d.directionRef)
    }

    @Test
    fun `valeurs inattendues sur champs inutiles ou facultatifs ne cassent pas la reponse`() {
        val lines = """{"Siri":{"LinesDelivery":{"AnnotatedLineRef":[
          {"LineRef":{"value":"L1"},"LineCode":{"value":"1"},"Destinations":null,"LineName":null}]}}}"""
        val line = TbmJson.decodeFromString<LinesDiscoveryResponse>(lines).toDomain().single()
        assertTrue(line.directions.isEmpty())
        assertEquals("1", line.name)

        val monitoring = """{"Siri":{"ServiceDelivery":{"StopMonitoringDelivery":[{"ResponseTimestamp":"2026-12-15T13:00:00Z","MonitoredStopVisit":[
          {"RecordedAtTime":12345,"MonitoringRef":["x"],"MonitoredVehicleJourney":{"LineRef":{"value":"L"},
           "DirectionRef":{"value":"0"},"MonitoredCall":{"Order":"28","AimedArrivalTime":"2026-12-15T13:30:36Z"}}}
        ]}]}}}"""
        assertEquals(1, TbmJson.decodeFromString<StopMonitoringResponse>(monitoring).toDomain("s").departures.size)
    }

    @Test
    fun `stoppoints-discovery - arret sans coordonnees ecarte`() {
        val json = """{"Siri":{"StopPointsDelivery":{"AnnotatedStopPointRef":[
          {"StopPointRef":{"value":"a"},"StopAreaRef":{"value":"Z1"},"StopName":{"value":"A"},"Lines":[{"value":"L1"}],"Location":{"latitude":1.0,"longitude":2.0}},
          {"StopPointRef":{"value":"b"},"StopAreaRef":{"value":"Z1"},"StopName":{"value":"A"},"Lines":[{"value":"L1"}]},
          {"StopPointRef":{"value":"c"},"StopAreaRef":{"value":"Z1"},"StopName":{"value":"A"},"Lines":[{"value":"L1"}],"Location":{"latitude":1.0}}
        ]}}}"""
        val stops = TbmJson.decodeFromString<StopPointsDiscoveryResponse>(json).toDomain()
        assertEquals(listOf("a"), stops.stopPoints.map { it.stopPointRef })
    }
}
