package dev.karmakat.tbmieux.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapMarkersTest {
    private val a = LineSummary("l:A", "A")
    private val b = LineSummary("l:B", "B")
    private val bus = LineSummary("l:1", "1")
    private val colors = mapOf("l:A" to RouteColors("831F82", null, 0), "l:B" to RouteColors("E50040", null, 0), "l:1" to RouteColors("00B1EB", null, 3))

    private fun stop(ref: String, lat: Double, vararg lines: LineSummary, area: String? = "zone") =
        MapStop(ref, area, ref, lat, -0.57, lines.toList())

    @Test
    fun `mode d'apres route_type, sinon lettres A a F, sinon inconnu`() {
        assertEquals(LineMode.Tram, lineModeOf(0, "59"))
        assertEquals(LineMode.Bus, lineModeOf(3, "A"))
        assertEquals(LineMode.Train, lineModeOf(2, "TER"))
        assertEquals(LineMode.Coach, lineModeOf(200, "406"))
        assertEquals(LineMode.Tram, lineModeOf(null, "F"))
        assertNull(lineModeOf(null, "34"))
        assertNull(lineModeOf(null, "G"))
    }

    @Test
    fun `quais tram d'une zone a moins de 30 m en un marqueur a plusieurs lettres`() {
        val markers = stopMarkers(listOf(stop("q2", 44.8401, b, bus), stop("q1", 44.8400, a)), colors)
        val marker = markers.single()
        assertEquals(listOf("A", "B"), marker.trams.map { it.code })
        assertEquals("q1", marker.ref)
        assertEquals(listOf("q1", "q2"), marker.refs)
        assertEquals(0xFF831F82.toInt(), marker.trams.first().color)
    }

    @Test
    fun `pas de regroupement au-dela de 30 m, entre zones, ni pour les bus`() {
        assertEquals(2, stopMarkers(listOf(stop("q1", 44.8400, a), stop("q2", 44.8405, b)), colors).size)
        assertEquals(2, stopMarkers(listOf(stop("q1", 44.8400, a), stop("q2", 44.8400, b, area = "autre")), colors).size)
        val buses = stopMarkers(listOf(stop("q1", 44.8400, bus), stop("q2", 44.8400, bus)), colors)
        assertEquals(2, buses.size)
        assertTrue(buses.all { it.trams.isEmpty() })
    }

    @Test
    fun `arrets de la ligne - ceux des courses du sens, sinon tous ceux de la ligne`() {
        val stops = listOf(stop("q1", 44.84, bus), stop("q2", 44.85, bus), stop("q3", 44.86, a))
        val key = CoupleKey("l:1", "0")
        val ordered = lineStopsOf(key, 1, stops, listOf(listOf("q1", "inconnu")))
        assertEquals(listOf("q1"), ordered.stops.map { it.stopPointRef })
        assertTrue(ordered.ordered)
        val fallback = lineStopsOf(key, 1, stops, emptyList())
        assertEquals(listOf("q1", "q2"), fallback.stops.map { it.stopPointRef })
        assertTrue(!fallback.ordered)
        // L'arrêt de la fiche figure toujours, et lui seul est courant.
        val rings = lineRingsOf(ordered, stops[1])
        assertEquals("q2", rings.current!!.ref)
        assertEquals(2, rings.rings.size)
    }

    @Test
    fun `traces permanents pour les seules lignes de tram`() {
        val stops = listOf(stop("q1", 44.84, bus, b), stop("q2", 44.85, a))
        assertEquals(listOf("A", "B"), tramLinesOf(stops, colors).map { it.code })
    }
}
