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
 * Migrations 1 -> 2 et 2 -> 3. Une base de l'ancienne version est fabriquée à partir du schéma exporté (`1.json`,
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
            assertEquals(3, db.version)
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
    fun `migration 1 vers 3 enchaine les deux migrations`() {
        createVersion(1) { db ->
            db.execSQL("INSERT INTO line (lineRef, code, name) VALUES ('L1', '1', 'Lianes 1')")
        }
        val room = openCurrent()
        try {
            assertEquals(3, room.openHelper.writableDatabase.version)
            runBlocking { assertEquals(1, room.referentielDao().countLines()) }
        } finally {
            room.close()
        }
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
