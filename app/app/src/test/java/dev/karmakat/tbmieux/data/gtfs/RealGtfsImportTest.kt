package dev.karmakat.tbmieux.data.gtfs

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Mesure sur le vrai GTFS TBM déjà téléchargé hors dépôt (`/home/user/gtfs-dl/gtfs.zip`, ~23 Mo) : durée, poids, plausibilité.
 * Ignoré si le fichier est absent (CI) ; ne fait AUCUN appel réseau.
 */
class RealGtfsImportTest {

    private val zip = File("/home/user/gtfs-dl/gtfs.zip")

    @Test
    fun `import du vrai GTFS - quantites plausibles, poids et duree mesures`() {
        assumeTrue("GTFS réel absent", zip.isFile)
        val runtime = Runtime.getRuntime()
        System.gc()
        val before = runtime.totalMemory() - runtime.freeMemory()
        val start = System.nanoTime()
        val data = zip.inputStream().use { GtfsParser().parseZip(it) }
        val millis = (System.nanoTime() - start) / 1_000_000
        val after = runtime.totalMemory() - runtime.freeMemory()
        GtfsParser.validate(data)
        val blobBytes = data.shapes.sumOf { it.polyline.size }
        val points = data.shapes.sumOf { it.pointCount }
        println(
            "GTFS réel : ${millis} ms ; ${data.routes.size} lignes, ${data.stops.count { it.locationType == 0 }} quais, " +
                "${data.stops.count { it.locationType == 1 }} zones, ${data.shapes.size} couples (${data.tracedShapeCount} tracés), " +
                "$points points simplifiés, $blobBytes octets de blobs ; delta mémoire ~${(after - before) / 1024 / 1024} Mo",
        )
        assertTrue(data.routes.size > 150)
        assertTrue(data.stops.count { it.locationType == 0 } > 4000)
        assertTrue(data.tracedShapeCount > 150)
        // Ligne 34 : un tracé par sens, courbe simplifiée bien sous le million de points d'origine.
        val line34 = data.shapes.filter { it.lineRef == "bordeaux:Line:34:LOC" }
        assertEquals(setOf("0", "1"), line34.map { it.directionRef }.toSet())
        assertTrue(points < 100_000)
        assertTrue("blobs sous 500 Ko", blobBytes < 500_000)
    }
}
