package dev.karmakat.tbmieux.data.gtfs

import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.distanceMeters
import java.io.ByteArrayInputStream
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GtfsCodecsTest {

    @Test
    fun `l'encodage de polyligne fait l'aller-retour a 1 m pres`() {
        val points = listOf(GeoPoint(44.84856, -0.49928), GeoPoint(44.8484726, -0.49969909), GeoPoint(-33.8688, 151.2093), GeoPoint(0.00001, -0.00001))
        val decoded = PolylineCodec.decode(PolylineCodec.encode(points))
        assertEquals(points.size, decoded.size)
        points.zip(decoded).forEach { (a, b) -> assertTrue(distanceMeters(a, b) < 1.5) }
    }

    @Test
    fun `l'exemple de reference de l'algorithme Google est reproduit`() {
        val points = listOf(GeoPoint(38.5, -120.2), GeoPoint(40.7, -120.95), GeoPoint(43.252, -126.453))
        assertEquals("_p~iF~ps|U_ulLnnqC_mqNvxq`@", String(PolylineCodec.encode(points), Charsets.US_ASCII))
    }

    @Test
    fun `un blob vide ou corrompu ne leve jamais d'exception`() {
        assertEquals(emptyList<GeoPoint>(), PolylineCodec.decode(ByteArray(0)))
        val good = PolylineCodec.encode(listOf(GeoPoint(44.8, -0.6), GeoPoint(44.9, -0.5)))
        assertEquals(1, PolylineCodec.decode(good.copyOf(good.size - 2)).size.coerceAtMost(1))
        PolylineCodec.decode(ByteArray(10) { 0x7f })
        PolylineCodec.decode(byteArrayOf(0x01, 0x02))
    }

    @Test
    fun `Douglas-Peucker garde les extremites et retire les points alignes`() {
        val line = (0..100).map { GeoPoint(44.8 + it * 0.0001, -0.6) }
        val simplified = DouglasPeucker.simplify(line, 10.0)
        assertEquals(listOf(line.first(), line.last()), simplified)
    }

    @Test
    fun `Douglas-Peucker conserve un coude plus grand que la tolerance et ignore un ecart plus petit`() {
        val metre = 1.0 / 111_320.0
        val bend = listOf(GeoPoint(44.8, -0.6), GeoPoint(44.8 + 50 * metre, -0.6 + 50 * metre / cos(44.8 * Math.PI / 180)), GeoPoint(44.8, -0.6 + 100 * metre / cos(44.8 * Math.PI / 180)))
        assertEquals(3, DouglasPeucker.simplify(bend, 10.0).size)
        val flat = listOf(GeoPoint(44.8, -0.6), GeoPoint(44.8 + 3 * metre, -0.6 + 50 * metre / cos(44.8 * Math.PI / 180)), GeoPoint(44.8, -0.6 + 100 * metre / cos(44.8 * Math.PI / 180)))
        assertEquals(2, DouglasPeucker.simplify(flat, 10.0).size)
    }

    @Test
    fun `Douglas-Peucker ne deborde pas sur un trace de 50 000 points`() {
        val line = (0..50_000).map { GeoPoint(44.8 + Math.sin(it / 50.0) * 0.001, -0.6 + it * 0.00001) }
        val simplified = DouglasPeucker.simplify(line, 10.0)
        assertTrue(simplified.size in 3 until line.size)
        assertEquals(line.first(), simplified.first())
        assertEquals(line.last(), simplified.last())
    }

    @Test
    fun `Douglas-Peucker sur 0, 1 et 2 points renvoie l'entree`() {
        assertEquals(emptyList<GeoPoint>(), DouglasPeucker.simplify(emptyList(), 10.0))
        val two = listOf(GeoPoint(1.0, 1.0), GeoPoint(2.0, 2.0))
        assertEquals(two, DouglasPeucker.simplify(two, 10.0))
    }

    @Test
    fun `le lecteur CSV gere guillemets, BOM, CRLF, lignes vides et champ sur plusieurs lignes`() {
        val text = "﻿a,b,c\r\n1,\"x, y\",\"z \"\"q\"\"\"\r\n\r\n2,\"ligne1\nligne2\",\r\n3\r\n"
        val table = CsvTable.open(ByteArrayInputStream(text.toByteArray()))!!
        val rows = mutableListOf<Triple<String?, String?, String?>>()
        table.forEachRow { rows += Triple(it["a"], it["b"], it["c"]) }
        assertEquals(
            listOf(Triple("1", "x, y", "z \"q\""), Triple("2", "ligne1\nligne2", null), Triple("3", null, null)),
            rows,
        )
        assertTrue(table.hasColumn("b"))
    }

    @Test
    fun `un flux vide n'a pas de table`() {
        assertEquals(null, CsvTable.open(ByteArrayInputStream(ByteArray(0))))
    }
}
