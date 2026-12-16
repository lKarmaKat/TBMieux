package dev.karmakat.tbmieux.data.gtfs

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.repository.GtfsRepository
import dev.karmakat.tbmieux.data.repository.GtfsTimetableRepository
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/**
 * Mesure sur le vrai GTFS TBM déjà téléchargé hors dépôt (`/home/user/gtfs-dl/gtfs.zip`, ~23 Mo) : durée d'import (analyse + écriture
 * Room), poids de la base, plausibilité. Ignoré si le fichier est absent (CI) ; ne fait AUCUN appel réseau.
 */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RealGtfsImportTest {

    private val zip = File("/home/user/gtfs-dl/gtfs.zip")

    @Test
    fun `import du vrai GTFS - quantites plausibles, poids et duree mesures`() {
        assumeTrue("GTFS réel absent", zip.isFile)
        val runtime = Runtime.getRuntime()
        System.gc()
        val before = runtime.totalMemory() - runtime.freeMemory()
        val start = System.nanoTime()
        val data = GtfsParser().parseZipFile(zip)
        val parseMillis = (System.nanoTime() - start) / 1_000_000
        val after = runtime.totalMemory() - runtime.freeMemory()
        GtfsParser.validate(data)
        val blobBytes = data.shapes.sumOf { it.polyline.size }
        val points = data.shapes.sumOf { it.pointCount }
        val t = data.timetable
        println(
            "GTFS réel : analyse ${parseMillis} ms ; ${data.routes.size} lignes, ${data.stops.count { it.locationType == 0 }} quais, " +
                "${data.stops.count { it.locationType == 1 }} zones, ${data.shapes.size} couples (${data.tracedShapeCount} tracés), " +
                "$points points simplifiés, $blobBytes octets de blobs ; delta mémoire ~${(after - before) / 1024 / 1024} Mo",
        )
        println(
            "Horaires : ${t.trips.size} courses, ${t.patterns.size} séquences (${t.patterns.sumOf { it.stopRefs.size }} arrêts), " +
                "${t.profiles.size} profils (${t.profiles.sumOf { it.offsets.size }} octets), ${t.services.size} services, ${t.serviceDates.size} exceptions",
        )
        assertTrue(data.routes.size > 150)
        assertTrue(data.stops.count { it.locationType == 0 } > 4000)
        assertTrue(data.tracedShapeCount > 150)
        // Ligne 34 : un tracé par sens, courbe simplifiée bien sous le million de points d'origine.
        val line34 = data.shapes.filter { it.lineRef == "bordeaux:Line:34:LOC" }
        assertEquals(setOf("0", "1"), line34.map { it.directionRef }.toSet())
        assertTrue(points < 100_000)
        assertTrue("blobs sous 500 Ko", blobBytes < 500_000)
        // Horaires : 68 377 courses du flux, déduplication des séquences et profils.
        assertTrue(t.trips.size > 60_000)
        assertTrue("séquences d'arrêts dédupliquées (${t.patterns.size})", t.patterns.size < 2_000)
        assertTrue("profils dédupliqués (${t.profiles.size})", t.profiles.size < 30_000)

        // Écriture Room dans un fichier : durée et poids de la base.
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("real-gtfs.db")
        val db = Room.databaseBuilder(context, TbmDatabase::class.java, "real-gtfs.db").allowMainThreadQueries().build()
        try {
            val startWrite = System.nanoTime()
            runBlocking {
                db.gtfsDao().replaceAll(
                    routes = data.routes.map { dev.karmakat.tbmieux.data.db.GtfsRouteEntity(it.lineRef, it.routeId, it.shortName, it.colorHex, it.textColorHex, it.routeType) },
                    stops = data.stops.map { dev.karmakat.tbmieux.data.db.GtfsStopEntity(it.stopRef, it.parentRef, it.name, it.latitude, it.longitude, it.locationType, it.wheelchair.code) },
                    shapes = data.shapes.map { dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity(it.lineRef, it.directionRef, it.headsign, it.pointCount, it.polyline) },
                    timetable = GtfsRepository.timetableRows(data),
                )
            }
            val writeMillis = (System.nanoTime() - startWrite) / 1_000_000
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
            val file = context.getDatabasePath("real-gtfs.db")
            println("Écriture Room : $writeMillis ms ; import total ${parseMillis + writeMillis} ms ; base ${file.length() / 1024} Ko")
            assertTrue("base sous 40 Mo (${file.length()})", file.length() < 40L * 1024 * 1024)
            assertEquals(t.trips.size, runBlocking { db.gtfsDao().countTrips() })

            // Lecture : passages d'un jour pour un quai de la ligne 1 (premier quai du premier sens).
            val repo = GtfsTimetableRepository(db.gtfsDao())
            val pattern = t.patterns.first { it.lineRef == "bordeaux:Line:01:LOC" && it.directionRef == "0" }
            val stop = pattern.stopRefs[pattern.stopRefs.size / 2]
            val q = System.nanoTime()
            val day = runBlocking { repo.passagesOn(stop, "bordeaux:Line:01:LOC", "0", LocalDate.of(2026, 12, 16)) }
            println("Passages ligne 1 sens 0 à $stop le 16/12/2026 : ${day.size} en ${(System.nanoTime() - q) / 1_000_000} ms")
            assertTrue(day.size > 20)
        } finally {
            db.close()
            context.deleteDatabase("real-gtfs.db")
        }
    }
}
