package dev.karmakat.tbmieux.data.mapper

import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmJson
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import dev.karmakat.tbmieux.domain.DeparturePresenter
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** Extrait d'une réponse réelle (quai 3756) : courses sans référence ni destination, heure prévue loin de l'heure théorique. */
class RealStopMonitoringMapperTest {
    @Test
    fun `aucun passage attendu n est perdu`() {
        val text = TestResources.example("stop-monitoring-musee-3756.json")
        val batch = TbmJson.decodeFromString<StopMonitoringResponse>(text).toDomain("bordeaux:StopPoint:BP:3756:LOC")
        assertEquals(6, batch.departures.size)
        assertEquals(6, batch.departures.toEntities(batch.stopPointRef).size)
        assertEquals(6, DeparturePresenter().presentAll(batch.departures, Instant.parse("2026-12-22T18:08:05Z")).size)
    }
}
