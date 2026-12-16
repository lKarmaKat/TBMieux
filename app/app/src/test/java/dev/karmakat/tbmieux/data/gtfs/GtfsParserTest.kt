package dev.karmakat.tbmieux.data.gtfs

import dev.karmakat.tbmieux.domain.Wheelchair
import dev.karmakat.tbmieux.domain.distanceMeters
import dev.karmakat.tbmieux.testutil.GtfsSample
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GtfsParserTest {

    private val parser = GtfsParser()
    private val data by lazy { parser.parse(GtfsSample.files()) }

    @Test
    fun `l'extrait contient les lignes 1, 34 et tram A avec leurs couleurs officielles`() {
        val byRef = data.routes.associateBy { it.lineRef }
        assertEquals(setOf("bordeaux:Line:01:LOC", "bordeaux:Line:34:LOC", "bordeaux:Line:59:LOC"), byRef.keys)
        assertEquals("00B1EB", byRef.getValue("bordeaux:Line:01:LOC").colorHex)
        assertEquals("76B82A", byRef.getValue("bordeaux:Line:34:LOC").colorHex)
        assertEquals("FFFFFF", byRef.getValue("bordeaux:Line:34:LOC").textColorHex)
        assertEquals("A", byRef.getValue("bordeaux:Line:59:LOC").shortName)
        assertEquals(0, byRef.getValue("bordeaux:Line:59:LOC").routeType)
    }

    @Test
    fun `les quais portent la reference de zone du referentiel S1`() {
        val quays = data.stops.filter { it.locationType == 0 }
        assertTrue(quays.size > 100)
        assertTrue(quays.all { it.parentRef != null && it.parentRef!!.startsWith("bordeaux:StopPoint:BP:") })
        val zones = data.stops.filter { it.locationType == 1 }.map { it.stopRef }.toSet()
        assertTrue("chaque quai a sa zone dans l'extrait", quays.all { it.parentRef in zones })
        assertTrue(quays.all { it.stopRef.matches(Regex("bordeaux:StopPoint:BP:[^:]+:LOC")) })
    }

    @Test
    fun `un seul trace par couple ligne et sens, la forme la plus frequente l'emporte`() {
        val keys = data.shapes.map { it.lineRef to it.directionRef }
        assertEquals(keys.toSet().size, keys.size)
        assertEquals(6, keys.size)
        // Ligne 1 sens 0 : la forme 3 (16 courses) bat la forme 8 (9 courses).
        val shape3 = shapePoints("3")
        val chosen = PolylineCodec.decode(data.shapes.first { it.lineRef == "bordeaux:Line:01:LOC" && it.directionRef == "0" }.polyline)
        assertEquals(shape3.first().first, chosen.first().latitude, 1e-4)
        assertEquals(shape3.last().second, chosen.last().longitude, 1e-4)
    }

    private fun shapePoints(id: String): List<Pair<Double, Double>> =
        GtfsSample.text("shapes.txt").lines().drop(1).filter { it.startsWith("$id,") }.map {
            val f = it.split(',')
            f[1].toDouble() to f[2].toDouble()
        }

    @Test
    fun `le terminus est le trip_headsign le plus frequent`() {
        val shape = data.shapes.first { it.lineRef == "bordeaux:Line:01:LOC" && it.directionRef == "0" }
        assertEquals("MERIGNAC BEAUDESERT", shape.headsign)
        assertTrue(data.shapes.all { !it.headsign.isNullOrBlank() })
    }

    @Test
    fun `les traces sont simplifies et restent a moins de 10 m environ des points d'origine`() {
        val shape = data.shapes.first { it.lineRef == "bordeaux:Line:34:LOC" && it.directionRef == "0" }
        val simplified = PolylineCodec.decode(shape.polyline)
        assertEquals(shape.pointCount, simplified.size)
        val original = shapePoints("193")
        assertTrue(simplified.size < original.size)
        assertTrue(simplified.size >= 2)
        // Chaque point simplifié provient de l'original (à la précision du codage près).
        simplified.forEach { p -> assertTrue(original.any { (la, lo) -> distanceMeters(p.latitude, p.longitude, la, lo) < 2.0 }) }
    }

    @Test
    fun `un quai sans information d'accessibilite herite de sa zone`() {
        val files = GtfsSample.files(
            mapOf(
                "stops.txt" to """
                    stop_id,stop_name,stop_lat,stop_lon,location_type,parent_station,wheelchair_boarding
                    ZA,Zone A,44.8,-0.6,1,,1
                    Q1,Quai 1,44.8,-0.6,0,ZA,0
                    Q2,Quai 2,44.8,-0.6,0,ZA,2
                """.trimIndent(),
            ),
        )
        val stops = parser.parse(files).stops.associateBy { it.stopRef }
        assertEquals(Wheelchair.Accessible, stops.getValue("bordeaux:StopPoint:BP:Q1:LOC").wheelchair)
        assertEquals(Wheelchair.NotAccessible, stops.getValue("bordeaux:StopPoint:BP:Q2:LOC").wheelchair)
    }

    @Test
    fun `lignes invalides ecartees sans exception, colonnes optionnelles absentes tolerees`() {
        val files = GtfsSample.files(
            mapOf(
                "stops.txt" to "stop_id,stop_name,stop_lat,stop_lon\nA,Bon,44.8,-0.6\nB,SansCoord,,\nC,Zero,0,0\nD,Hors,95,0.1\n,SansId,44.8,-0.6\nE,\"Avec, virgule\",44.81,-0.61\n",
                "routes.txt" to "route_id,route_short_name,route_color\n01,1,ZZZZZZ\n",
                "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon\n9,44.8,-0.6\n9,x,y\n9,44.81,-0.61\n",
                "trips.txt" to "route_id,direction_id,shape_id\n01,0,9\n01,,9\n99,0,9\n",
            ),
        )
        val result = parser.parse(files)
        assertEquals(listOf("A", "E"), result.stops.map { it.stopRef.substringAfter("BP:").substringBefore(":LOC") })
        assertEquals("Avec, virgule", result.stops.last().name)
        assertNull("couleur invalide ignorée", result.routes.single().colorHex)
        // Ligne inconnue écartée (la direction manquante vaut 0) ; la forme à 2 points valides est conservée.
        assertEquals(1, result.shapes.size)
        assertEquals(2, result.shapes.single().pointCount)
        assertNull(result.shapes.single().headsign)
    }

    @Test
    fun `un trip sans direction_id n'est pas exclu - direction 0 par defaut`() {
        // Colonne direction_id retirée de trips.txt (facultative dans le GTFS) : aucune course ne doit disparaître.
        val trips = GtfsSample.text("trips.txt").lines().filter { it.isNotBlank() }.joinToString("\n") { line ->
            line.split(',').filterIndexed { i, _ -> i != 4 }.joinToString(",")
        }
        val without = parser.parse(GtfsSample.files(mapOf("trips.txt" to trips)))
        assertEquals(data.timetable.trips.size, without.timetable.trips.size)
        assertTrue(without.timetable.trips.isNotEmpty())
        assertTrue(without.timetable.patterns.all { it.directionRef == "0" })
        assertTrue(without.shapes.all { it.directionRef == "0" })
        // Une cellule vide est traitée comme l'absence : sens 0.
        val empty = parser.parse(GtfsSample.files(mapOf("trips.txt" to "route_id,service_id,trip_id,direction_id\n01,ineobus:16,b_268435471_16,\n")))
        assertEquals("0", empty.shapes.single().directionRef)
    }

    @Test
    fun `un couple sans forme valide est conserve avec son terminus mais sans trace`() {
        val files = GtfsSample.files(
            mapOf(
                "routes.txt" to "route_id,route_short_name\n01,1\n",
                "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon\n9,44.8,-0.6\n",
                "trips.txt" to "route_id,direction_id,shape_id,trip_headsign\n01,0,9,Terminus\n",
            ),
        )
        val shape = parser.parse(files).shapes.single()
        assertEquals(0, shape.pointCount)
        assertEquals(0, shape.polyline.size)
        assertEquals("Terminus", shape.headsign)
    }

    @Test
    fun `fichier manquant, vide ou colonne obligatoire absente - GtfsFormatException`() {
        assertThrows(GtfsFormatException::class.java) { parser.parse(GtfsSample.files(mapOf("trips.txt" to null))) }
        assertThrows(GtfsFormatException::class.java) { parser.parse(GtfsSample.files(mapOf("stop_times.txt" to null))) }
        assertThrows(GtfsFormatException::class.java) { parser.parse(GtfsSample.files(mapOf("stops.txt" to ""))) }
        assertThrows(GtfsFormatException::class.java) { parser.parse(GtfsSample.files(mapOf("stops.txt" to "stop_id,stop_name\nA,B\n"))) }
    }

    @Test
    fun `validate refuse un GTFS sans ligne, sans arret, sans trace ou sans horaires`() {
        GtfsParser.validate(data)
        assertThrows(GtfsFormatException::class.java) { GtfsParser.validate(data.copy(routes = emptyList())) }
        assertThrows(GtfsFormatException::class.java) { GtfsParser.validate(data.copy(stops = emptyList())) }
        assertThrows(GtfsFormatException::class.java) { GtfsParser.validate(data.copy(shapes = emptyList())) }
        assertThrows(GtfsFormatException::class.java) { GtfsParser.validate(data.copy(timetable = dev.karmakat.tbmieux.domain.GtfsTimetable.EMPTY)) }
    }

    @Test
    fun `parseZip lit stop_times qui suit trips et ignore les autres fichiers de l'archive`() {
        val zip = GtfsSample.zip(extra = listOf("fare_media.txt" to "a,b\n1,2\n".toByteArray()))
        val result = parser.parseZip(ByteArrayInputStream(zip))
        assertEquals(3, result.routes.size)
        assertEquals(data.timetable.trips.size, result.timetable.trips.size)
        assertTrue(result.timetable.trips.isNotEmpty())
    }

    @Test
    fun `parseZipFile lit l'archive en acces direct quel que soit l'ordre des fichiers`() {
        val file = java.io.File.createTempFile("gtfs", ".zip")
        try {
            // stop_times.txt AVANT trips.txt : refusé en lecture séquentielle, accepté en accès direct.
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { z ->
                for (name in listOf("stop_times.txt", "calendar.txt", "calendar_dates.txt", "trips.txt", "shapes.txt", "routes.txt", "stops.txt")) {
                    z.putNextEntry(java.util.zip.ZipEntry(name))
                    z.write(GtfsSample.text(name).toByteArray())
                    z.closeEntry()
                }
            }
            file.writeBytes(out.toByteArray())
            assertThrows(GtfsFormatException::class.java) { parser.parseZip(ByteArrayInputStream(out.toByteArray())) }
            assertEquals(data.timetable.trips.size, parser.parseZipFile(file).timetable.trips.size)
            file.writeBytes("<html>erreur</html>".toByteArray())
            assertThrows(GtfsFormatException::class.java) { parser.parseZipFile(file) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun `parseZip accepte un autre ordre et un dossier dans l'archive`() {
        val zip = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { z ->
                for (name in listOf("calendar.txt", "trips.txt", "stop_times.txt", "shapes.txt", "routes.txt", "stops.txt")) {
                    z.putNextEntry(java.util.zip.ZipEntry("gtfs/$name"))
                    z.write(GtfsSample.text(name).toByteArray())
                    z.closeEntry()
                }
            }
        }.toByteArray()
        val result = parser.parseZip(ByteArrayInputStream(zip))
        assertEquals(6, result.shapes.size)
        assertTrue(result.timetable.trips.isNotEmpty())
    }

    @Test
    fun `parseZip refuse un fichier qui n'est pas un zip ou un zip incomplet`() {
        assertThrows(GtfsFormatException::class.java) { parser.parseZip(ByteArrayInputStream("<html>erreur</html>".toByteArray())) }
        assertThrows(GtfsFormatException::class.java) { parser.parseZip(ByteArrayInputStream(ByteArray(0))) }
        assertThrows(GtfsFormatException::class.java) { parser.parseZip(ByteArrayInputStream(GtfsSample.zip(mapOf("shapes.txt" to null)))) }
    }

    @Test
    fun `parseZip refuse un zip tronque sans rien renvoyer de partiel`() {
        val zip = GtfsSample.zip()
        assertThrows(java.io.IOException::class.java) { parser.parseZip(ByteArrayInputStream(zip.copyOf(zip.size / 2))) }
        assertFalse(zip.isEmpty())
        assertNotNull(data)
    }

    private class CountingStream(stream: InputStream) : FilterInputStream(stream) {
        var count = 0L
        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }
}
