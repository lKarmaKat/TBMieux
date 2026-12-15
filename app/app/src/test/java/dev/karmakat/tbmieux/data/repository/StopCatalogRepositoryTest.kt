package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.LineDirectionEntity
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.domain.normalizeForSearch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class StopCatalogRepositoryTest {

    private lateinit var db: TbmDatabase
    private lateinit var catalog: StopCatalogRepository

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        catalog = StopCatalogRepository(db.referentielDao(), kotlinx.coroutines.Dispatchers.Unconfined)
        fun area(ref: String, name: String) = StopAreaEntity(ref, name, normalizeForSearch(name))
        db.referentielDao().replaceAll(
            lines = listOf(
                LineEntity("L1", "1", "Lianes 1"),
                LineEntity("L10", "10", "Bus 10"),
                LineEntity("LA", "A", "Tram A"),
            ),
            directions = listOf(LineDirectionEntity("L1", "1", "ARTIGUES")),
            areas = listOf(
                area("Q1", "Quinconces"),
                area("Q2", "Quinconces"),
                area("Q3", "Quinconces"),
                area("M1", "Manège"),
                area("D1", "Dépôt fantôme"),
            ),
            stopPoints = listOf(
                StopPointEntity("QS1", "Q1", "Quinconces", 0.0, 0.0),
                StopPointEntity("QS2", "Q2", "Quinconces", 0.0, 0.0),
                StopPointEntity("QS3", "Q2", "Quinconces", 0.0, 0.0), // arrêt physique sans ligne
                StopPointEntity("MS1", "M1", "Manège", 0.0, 0.0),
                StopPointEntity("DS1", "D1", "Dépôt fantôme", 0.0, 0.0), // zone sans aucune ligne
            ),
            stopPointLines = listOf(
                StopPointLineEntity("QS1", "LA"),
                StopPointLineEntity("QS1", "L10"),
                StopPointLineEntity("QS2", "L1"),
                StopPointLineEntity("QS2", "L10"),
                StopPointLineEntity("MS1", "L1"),
            ),
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `une seule ligne de resultat par nom avec toutes les zones et lignes triees`() = runBlocking {
        val groups = catalog.searchStops("QUINCONCES")
        assertEquals(1, groups.size)
        assertEquals(setOf("Q1", "Q2", "Q3"), groups[0].areaRefs.toSet())
        assertEquals(listOf("1", "10", "A"), groups[0].lines.map { it.code })
    }

    @Test
    fun `sous-chaine insensible aux accents et saisie echappee`() = runBlocking {
        assertEquals(listOf("Manège"), catalog.searchStops("nege").map { it.name })
        assertTrue(catalog.searchStops("100%").isEmpty())
        assertTrue(catalog.searchStops("%").isEmpty())
        assertTrue(catalog.searchStops("_").isEmpty())
    }

    @Test
    fun `zones sans ligne non proposees`() = runBlocking {
        assertTrue(catalog.searchStops("fantome").isEmpty())
    }

    @Test
    fun `arrets physiques du groupe sans ceux qui n'ont pas de ligne`() = runBlocking {
        val group = catalog.searchStops("quinconces").single()
        val stops = catalog.stopPointsOf(group.areaRefs)
        assertEquals(listOf("QS1", "QS2"), stops.map { it.stopPointRef })
        assertEquals(listOf("10", "A"), stops[0].lines.map { it.code })
        assertEquals(listOf("1", "10"), stops[1].lines.map { it.code })
    }

    @Test
    fun `directions connues et etat vide`() = runBlocking {
        assertEquals(listOf("ARTIGUES"), catalog.knownDirections("L1").map { it.label })
        assertTrue(catalog.knownDirections("L10").isEmpty())
        assertEquals(false, catalog.isEmpty.first())
        db.referentielDao().replaceAll(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(true, catalog.isEmpty.first())
    }
}
