package dev.karmakat.tbmieux.data.db

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/**
 * Migrations 1 -> 2, 2 -> 3, 3 -> 4, 4 -> 5 et 5 -> 6. Une base de l'ancienne version est fabriquée à partir du schéma exporté (`1.json`,
 * `2.json` : DDL réel de la version publiée), remplie, puis ouverte par Room avec les migrations de production : Room valide
 * alors le schéma obtenu contre les entités actuelles (= `2.json`) et échoue en cas d'écart.
 * (`MigrationTestHelper` n'est pas utilisé : il lit les schémas dans les assets, que Robolectric ne fournit
 * pas pour les tests unitaires.)
 */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class MigrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(DB)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(DB)
    }

    private fun schemaDdl(version: Int): List<String> {
        val dir = checkNotNull(System.getProperty("tbmieux.schemas.dir")) { "propriété tbmieux.schemas.dir absente" }
        val database = JSONObject(File(dir, "$version.json").readText()).getJSONObject("database")
        val entities = database.getJSONArray("entities")
        return (0 until entities.length()).flatMap { i ->
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            val indices = entity.optJSONArray("indices")
            listOf(entity.getString("createSql").replace("\${TABLE_NAME}", table)) +
                (0 until (indices?.length() ?: 0)).map {
                    indices!!.getJSONObject(it).getString("createSql").replace("\${TABLE_NAME}", table)
                }
        }
    }

    private fun createVersion(version: Int, fill: (SupportSQLiteDatabase) -> Unit) {
        val ddl = schemaDdl(version)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(DB)
                .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                    override fun onCreate(db: SupportSQLiteDatabase) = ddl.forEach(db::execSQL)
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase.also(fill)
        helper.close()
    }

    private fun openCurrent(): TbmDatabase =
        Room.databaseBuilder(context, TbmDatabase::class.java, DB)
            .addMigrations(*TbmDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()

    @Test
    fun `le schema 1 exporte ne contient pas la table des favoris`() {
        assertEquals(false, schemaDdl(1).any { "favorite" in it })
        assertEquals(true, schemaDdl(2).any { "favorite" in it })
    }

    @Test
    fun `migration 1 vers 2 conserve les referentiels et cree la table des favoris`() {
        createVersion(1) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
            db.execSQL("INSERT INTO line_direction (lineRef, directionRef, label) VALUES ('L1', '0', 'MERIGNAC')")
            db.execSQL("INSERT INTO stop_area (areaRef, name, normalizedName) VALUES ('A1', 'Manège', 'manege')")
            db.execSQL("INSERT INTO stop_point (stopPointRef, areaRef, name, latitude, longitude) VALUES ('S1', 'A1', 'Manège', 44.0, -0.5)")
            db.execSQL("INSERT INTO stop_point_line (stopPointRef, lineRef) VALUES ('S1', 'L1')")
        }

        val room = openCurrent()
        try {
            val db = room.openHelper.writableDatabase // déclenche la migration et la validation du schéma
            assertEquals(TbmDatabase.VERSION, db.version)
            fun count(table: String) = db.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
            assertEquals(1, count("line"))
            assertEquals(1, count("line_direction"))
            assertEquals(1, count("stop_area"))
            assertEquals(1, count("stop_point"))
            assertEquals(1, count("stop_point_line"))
            assertEquals(0, count("favorite"))

            // Les DAO fonctionnent sur la base migrée.
            runBlocking {
                assertEquals(listOf("Manège"), room.referentielDao().searchAreas("manege").map { it.name })
                val insert = "INSERT INTO favorite (stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete) " +
                    "VALUES ('S1', 'L1', '0', 'Manège', '1', 'MERIGNAC', 0, 0, 0)"
                db.execSQL(insert)
                assertEquals(1, room.favoriteDao().count())
                // L'index unique (stopPointRef, lineRef, directionRef) est en place.
                assertThrows(SQLiteConstraintException::class.java) { db.execSQL(insert) }
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `migration 2 vers 3 conserve les favoris et cree le cache des passages`() {
        createVersion(2) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
            db.execSQL(
                "INSERT INTO favorite (stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete) " +
                    "VALUES ('S1', 'L1', '0', 'Manège', '1', 'MERIGNAC', 0, 1234, 0)",
            )
        }

        val room = openCurrent()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(TbmDatabase.VERSION, db.version)
            runBlocking {
                // Les favoris et référentiels survivent à la migration.
                val favorites = room.favoriteDao().getAll()
                assertEquals(listOf("S1"), favorites.map { it.stopPointRef })
                assertEquals(1234L, favorites.single().createdAt)
                assertEquals(1, room.referentielDao().countLines())

                // Les nouvelles tables sont utilisables via le DAO (le schéma a été validé par Room à l'ouverture).
                room.departureCacheDao().replaceStop(
                    StopFetchEntity("S1", responseAt = 10, fetchedAt = 20),
                    listOf(DepartureCacheEntity("S1", "L1", "0", "J1", expectedAt = 1_000, aimedAt = 900, directionName = "MERIGNAC")),
                )
                assertEquals(1, room.departureCacheDao().getAllDepartures().size)
                assertEquals(1, room.departureCacheDao().getAllFetches().size)
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `migration 1 vers 3 enchaine les deux premieres migrations`() {
        createVersion(1) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
        }
        val room = openCurrent()
        try {
            assertEquals(TbmDatabase.VERSION, room.openHelper.writableDatabase.version)
            runBlocking { assertEquals(1, room.referentielDao().countLines()) }
        } finally {
            room.close()
        }
    }

    @Test
    fun `migration 3 vers 4 conserve favoris, referentiels et passages et cree le cache des perturbations`() {
        createVersion(3) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
            db.execSQL(
                "INSERT INTO favorite (stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete) " +
                    "VALUES ('S1', 'L1', '0', 'Manège', '1', 'MERIGNAC', 0, 1234, 0)",
            )
            db.execSQL("INSERT INTO departure_cache (stopPointRef, lineRef, directionRef, journeyRef, expectedAt, aimedAt, directionName) VALUES ('S1', 'L1', '0', 'J1', 1000, 900, 'MERIGNAC')")
            db.execSQL("INSERT INTO stop_fetch (stopPointRef, responseAt, fetchedAt) VALUES ('S1', 10, 20)")
        }

        val room = openCurrent()
        try {
            val db = room.openHelper.writableDatabase // migration puis validation du schéma par Room
            assertEquals(TbmDatabase.VERSION, db.version)
            runBlocking {
                assertEquals(listOf("S1"), room.favoriteDao().getAll().map { it.stopPointRef })
                assertEquals(1, room.referentielDao().countLines())
                assertEquals(1, room.departureCacheDao().getAllDepartures().size)
                assertEquals(1, room.departureCacheDao().getAllFetches().size)

                // Les nouvelles tables sont vides au départ, puis utilisables.
                assertEquals(emptyList<AlertCacheEntity>(), room.alertCacheDao().getAll())
                assertEquals(null, room.alertCacheDao().getFetch())
                room.alertCacheDao().replaceAll(
                    AlertFetchEntity(fetchedAt = 20, responseAt = 10),
                    listOf(
                        AlertCacheEntity("m1", 1, "Perturbation", "L1", "court", "long", validUntil = null, fetchedAt = 20),
                        AlertCacheEntity("m1", 1, "Perturbation", "L2", "court", "long", validUntil = 5_000, fetchedAt = 20),
                    ),
                )
                assertEquals(2, room.alertCacheDao().getAll().size)
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `migration 1 vers 4 enchaine les trois migrations`() {
        createVersion(1) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
        }
        val room = openCurrent()
        try {
            assertEquals(TbmDatabase.VERSION, room.openHelper.writableDatabase.version)
            runBlocking {
                assertEquals(1, room.referentielDao().countLines())
                room.alertCacheDao().replaceAll(AlertFetchEntity(fetchedAt = 1, responseAt = null), emptyList())
                assertEquals(1L, room.alertCacheDao().getFetch()!!.fetchedAt)
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `le schema 4 exporte contient le cache des perturbations sans cle etrangere`() {
        val ddl = schemaDdl(4)
        assertEquals(true, ddl.any { "alert_cache" in it && "PRIMARY KEY(`messageId`, `lineRef`)" in it })
        assertEquals(true, ddl.any { "alert_fetch" in it })
        assertEquals(false, ddl.any { "FOREIGN KEY" in it })
        assertEquals(false, schemaDdl(3).any { "alert_cache" in it })
    }

    @Test
    fun `migration 4 vers 5 conserve favoris et caches et cree la configuration des widgets`() {
        createVersion(4) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
            db.execSQL(
                "INSERT INTO favorite (id, stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete) " +
                    "VALUES (7, 'S1', 'L1', '0', 'Manège', '1', 'MERIGNAC', 0, 1234, 0)",
            )
            db.execSQL("INSERT INTO departure_cache (stopPointRef, lineRef, directionRef, journeyRef, expectedAt, aimedAt, directionName) VALUES ('S1', 'L1', '0', 'J1', 1000, 900, 'MERIGNAC')")
            db.execSQL("INSERT INTO stop_fetch (stopPointRef, responseAt, fetchedAt) VALUES ('S1', 10, 20)")
            db.execSQL("INSERT INTO alert_cache (messageId, version, channel, lineRef, shortText, longText, validUntil, fetchedAt) VALUES ('m1', 1, 'Perturbation', 'L1', 'court', 'long', NULL, 20)")
            db.execSQL("INSERT INTO alert_fetch (id, fetchedAt, responseAt) VALUES (1, 20, 10)")
        }

        val room = openCurrent()
        try {
            val db = room.openHelper.writableDatabase // migration puis validation du schéma par Room
            assertEquals(TbmDatabase.VERSION, db.version)
            runBlocking {
                assertEquals(listOf(7L), room.favoriteDao().getAll().map { it.id })
                assertEquals(1, room.referentielDao().countLines())
                assertEquals(1, room.departureCacheDao().getAllDepartures().size)
                assertEquals(1, room.alertCacheDao().getAll().size)

                // La nouvelle table est vide au départ, puis utilisable, et l'index sur appWidgetId existe.
                assertEquals(emptyList<WidgetConfigEntity>(), room.widgetConfigDao().getAll())
                assertEquals(listOf(7L), room.widgetConfigDao().setFavorites(42, listOf(7L)))
                assertEquals(listOf(42), room.widgetConfigDao().configuredWidgetIds())
                db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_widget_config_appWidgetId'")
                    .use { assertEquals(1, it.count) }
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `migration 1 vers la version courante enchaine toutes les migrations`() {
        createVersion(1) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
        }
        val room = openCurrent()
        try {
            assertEquals(TbmDatabase.VERSION, room.openHelper.writableDatabase.version)
            runBlocking {
                assertEquals(1, room.referentielDao().countLines())
                assertEquals(emptyList<Int>(), room.widgetConfigDao().configuredWidgetIds())
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `le schema 5 exporte contient la configuration des widgets sans cle etrangere`() {
        val ddl = schemaDdl(5)
        assertEquals(true, ddl.any { "widget_config" in it && "PRIMARY KEY(`appWidgetId`, `favoriteId`)" in it })
        assertEquals(true, ddl.any { "index_widget_config_appWidgetId" in it })
        assertEquals(false, ddl.any { "FOREIGN KEY" in it })
        assertEquals(false, schemaDdl(4).any { "widget_config" in it })
    }

    @Test
    fun `migration 5 vers 6 est additive - favoris et widgets conserves, tables de trajets creees avec cascade`() {
        createVersion(5) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
            db.execSQL(
                "INSERT INTO favorite (id, stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete) " +
                    "VALUES (7, 'S1', 'L1', '0', 'Manège', '1', 'MERIGNAC', 0, 1234, 0)",
            )
            db.execSQL("INSERT INTO widget_config (appWidgetId, favoriteId, position) VALUES (42, 7, 0)")
            db.execSQL("INSERT INTO alert_fetch (id, fetchedAt, responseAt) VALUES (1, 20, 10)")
        }

        val room = openCurrent()
        try {
            val db = room.openHelper.writableDatabase // migration puis validation du schéma par Room
            assertEquals(TbmDatabase.VERSION, db.version)
            runBlocking {
                // Rien n'est perdu.
                assertEquals(listOf(7L), room.favoriteDao().getAll().map { it.id })
                assertEquals(listOf(42), room.widgetConfigDao().configuredWidgetIds())
                assertEquals(1, room.referentielDao().countLines())
                assertEquals(0, room.alertCacheDao().getAll().size) // cache des perturbations vide mais utilisable
                // Les trajets démarrent vides puis fonctionnent, avec cascade.
                assertEquals(0, room.tripDao().count())
                val tripId = room.tripDao().save(
                    TripEntity(name = "Aller", position = 0, rangeDays = 31, rangeStartMinute = 390, rangeEndMinute = 720),
                    listOf(listOf(step("A"), step("B"))),
                )!!
                fun count(table: String) = db.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }
                assertEquals(1, count("trip_itinerary"))
                assertEquals(2, count("trip_step"))
                room.tripDao().delete(tripId)
                assertEquals(0, count("trip_itinerary"))
                assertEquals(0, count("trip_step"))
                assertEquals(1, room.favoriteDao().count())
            }
            for (index in listOf("index_trip_itinerary_tripId", "index_trip_step_itineraryId")) {
                db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = '$index'").use { assertEquals(1, it.count) }
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `le schema 6 exporte contient les trois tables de trajets avec cascade et index`() {
        val ddl = schemaDdl(6)
        assertEquals(true, ddl.any { "`rangeStartMinute` INTEGER" in it })
        assertEquals(2, ddl.count { "ON DELETE CASCADE" in it })
        assertEquals(true, ddl.any { "index_trip_itinerary_tripId" in it })
        assertEquals(true, ddl.any { "index_trip_step_itineraryId" in it })
        assertEquals(true, ddl.any { "`walkMarginMinutes` INTEGER NOT NULL" in it })
        assertEquals(false, schemaDdl(5).any { "trip" in it })
        // Les tables existantes sont inchangées entre 5 et 6.
        assertEquals(schemaDdl(5).sorted(), schemaDdl(6).filterNot { "trip" in it }.sorted())
    }

    @Test
    fun `migration 6 vers 7 est additive - favoris, trajets et referentiels conserves, tables GTFS creees et utilisables`() {
        createVersion(6) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
            db.execSQL(
                "INSERT INTO favorite (id, stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete) " +
                    "VALUES (7, 'S1', 'L1', '0', 'Manège', '1', 'MERIGNAC', 0, 1234, 0)",
            )
            db.execSQL("INSERT INTO trip (id, name, position) VALUES (3, 'Aller', 0)")
            db.execSQL("INSERT INTO trip_itinerary (id, tripId, position) VALUES (4, 3, 0)")
        }
        val room = openCurrent()
        try {
            val db = room.openHelper.writableDatabase // migration puis validation du schéma par Room
            assertEquals(TbmDatabase.VERSION, db.version)
            runBlocking {
                assertEquals(listOf(7L), room.favoriteDao().getAll().map { it.id })
                assertEquals(1, room.referentielDao().countLines())
                assertEquals(1, room.tripDao().count())
                // Les trois tables démarrent vides puis fonctionnent.
                assertEquals(0, room.gtfsDao().countRoutes())
                room.gtfsDao().replaceAll(
                    listOf(GtfsRouteEntity("bordeaux:Line:01:LOC", "01", "1", "00B1EB", "FFFFFF", 3)),
                    listOf(GtfsStopEntity("bordeaux:StopPoint:BP:1:LOC", "bordeaux:StopPoint:BP:Z:LOC", "Un", 44.8, -0.6, 0, 0)),
                    listOf(GtfsLineShapeEntity("bordeaux:Line:01:LOC", "0", "T", 2, byteArrayOf(1, 2, 3))),
                )
                assertEquals(1, room.gtfsDao().countQuays())
                assertEquals(1, room.gtfsDao().countTracedShapes())
                assertEquals(3, room.gtfsDao().shape("bordeaux:Line:01:LOC", "0")!!.polyline.size)
            }
            db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_gtfs_stop_parentRef'").use { assertEquals(1, it.count) }
        } finally {
            room.close()
        }
    }

    @Test
    fun `le schema 7 exporte ajoute les trois tables GTFS sans toucher aux autres`() {
        val ddl = schemaDdl(7)
        assertEquals(true, ddl.any { "gtfs_route" in it })
        assertEquals(true, ddl.any { "gtfs_stop" in it && "index_gtfs_stop_parentRef" !in it })
        assertEquals(true, ddl.any { "`polyline` BLOB NOT NULL" in it })
        assertEquals(false, ddl.any { "FOREIGN KEY" in it && "gtfs" in it })
        assertEquals(false, schemaDdl(6).any { "gtfs" in it })
        assertEquals(schemaDdl(6).sorted(), schemaDdl(7).filterNot { "gtfs" in it }.sorted())
    }

    @Test
    fun `migration 7 vers 8 est additive - favoris et GTFS de C1 conserves, tables d'horaires creees vides puis utilisables`() {
        createVersion(7) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
            db.execSQL(
                "INSERT INTO favorite (id, stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete) " +
                    "VALUES (7, 'S1', 'L1', '0', 'Manège', '1', 'MERIGNAC', 0, 1234, 0)",
            )
            db.execSQL("INSERT INTO trip (id, name, position) VALUES (3, 'Aller', 0)")
            db.execSQL("INSERT INTO gtfs_route (lineRef, routeId, shortName, color, textColor, routeType) VALUES ('bordeaux:Line:01:LOC', '01', '1', '00B1EB', 'FFFFFF', 3)")
            db.execSQL(
                "INSERT INTO gtfs_stop (stopRef, parentRef, name, latitude, longitude, locationType, wheelchair) " +
                    "VALUES ('bordeaux:StopPoint:BP:1:LOC', NULL, 'Un', 44.8, -0.6, 0, 1)",
            )
        }
        val room = openCurrent()
        try {
            val db = room.openHelper.writableDatabase // migration puis validation du schéma par Room
            assertEquals(8, db.version)
            runBlocking {
                assertEquals(listOf(7L), room.favoriteDao().getAll().map { it.id })
                assertEquals(1, room.tripDao().count())
                // Le GTFS de C1 est intact mais n'a pas d'horaires : c'est ce qui déclenche le ré-import.
                assertEquals(1, room.gtfsDao().countRoutes())
                assertEquals(1, room.gtfsDao().countQuays())
                assertEquals(0, room.gtfsDao().countTrips())
                // Les six tables fonctionnent.
                room.gtfsDao().replaceAll(
                    listOf(GtfsRouteEntity("bordeaux:Line:01:LOC", "01", "1", "00B1EB", "FFFFFF", 3)),
                    listOf(GtfsStopEntity("bordeaux:StopPoint:BP:1:LOC", null, "Un", 44.8, -0.6, 0, 0)),
                    emptyList(),
                    GtfsTimetableRows(
                        services = listOf(GtfsServiceEntity(0, "S", 31, 20261201, 20271231)),
                        serviceDates = listOf(GtfsServiceDateEntity(0, 20261225, false)),
                        patterns = listOf(GtfsPatternEntity(0, "bordeaux:Line:01:LOC", "0", 2, "Fin")),
                        patternStops = listOf(
                            GtfsPatternStopEntity(0, 0, "bordeaux:StopPoint:BP:1:LOC"),
                            GtfsPatternStopEntity(0, 1, "bordeaux:StopPoint:BP:2:LOC"),
                        ),
                        profiles = listOf(GtfsTimeProfileEntity(0, 0, byteArrayOf(60))),
                        trips = listOf(GtfsTripEntity(0, 0, 0, 0, 36_000)),
                    ),
                )
                assertEquals(1, room.gtfsDao().countTrips())
                val rows = room.gtfsDao().tripsAt("bordeaux:StopPoint:BP:1:LOC", "bordeaux:Line:01:LOC", "0", listOf(0))
                assertEquals(listOf(36_000), rows.map { it.startSeconds })
                assertEquals(1, room.gtfsDao().serviceDatesOn(20261225).size)
            }
            for (index in listOf("index_gtfs_service_date_date", "index_gtfs_pattern_stop_stopRef", "index_gtfs_trip_patternId_serviceNum")) {
                db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = '$index'").use { assertEquals(1, it.count) }
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun `le schema 8 exporte ajoute six tables d'horaires sans toucher aux autres ni cle etrangere`() {
        val ddl = schemaDdl(8)
        val added = listOf("gtfs_service", "gtfs_service_date", "gtfs_pattern", "gtfs_pattern_stop", "gtfs_time_profile", "gtfs_trip")
        added.forEach { table -> assertEquals(table, true, ddl.any { "CREATE TABLE IF NOT EXISTS `$table`" in it }) }
        assertEquals(false, schemaDdl(7).any { "gtfs_trip" in it || "gtfs_service" in it })
        assertEquals(false, ddl.any { "FOREIGN KEY" in it && "gtfs" in it })
        val newTables = Regex("`gtfs_(service|service_date|pattern|pattern_stop|time_profile|trip)`")
        assertEquals(schemaDdl(7).sorted(), ddl.filterNot { newTables.containsMatchIn(it) }.sorted())
    }

    private fun step(stop: String) = TripStepEntity(
        itineraryId = 0, position = 0, lineRef = "L1", lineCode = "1", boardStopRef = stop, boardStopName = stop,
        directionRef = "0", directionLabel = "Aller", alightStopRef = "Z$stop", alightStopName = "Z$stop", walkMarginMinutes = 2,
    )

    @Test
    fun `aucune migration destructive en production`() {
        val source = java.io.File(System.getProperty("user.dir"), "src/main/java/dev/karmakat/tbmieux/data/db/TbmDatabase.kt").readText()
        assertEquals(false, "fallbackToDestructiveMigration" in source.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n"))
        assertEquals(listOf(1 to 2, 2 to 3, 3 to 4, 4 to 5, 5 to 6, 6 to 7, 7 to 8), TbmDatabase.MIGRATIONS.map { it.startVersion to it.endVersion })
    }

    @Test
    fun `le schema 3 exporte contient le cache des passages sans cle etrangere`() {
        val ddl = schemaDdl(3)
        assertEquals(true, ddl.any { "departure_cache" in it })
        assertEquals(true, ddl.any { "stop_fetch" in it })
        assertEquals(false, ddl.any { "FOREIGN KEY" in it })
        assertEquals(false, schemaDdl(2).any { "departure_cache" in it })
    }

    private companion object {
        const val DB = "migration-test"
    }
}
