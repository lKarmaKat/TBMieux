package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.normalizeForSearch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ReferentielDaoTest {

    private lateinit var db: TbmDatabase
    private lateinit var dao: ReferentielDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.referentielDao()
    }

    @After
    fun tearDown() = db.close()

    private fun area(ref: String, name: String) = StopAreaEntity(ref, name, normalizeForSearch(name))

    private suspend fun seed(suffix: String = "") {
        dao.replaceAll(
            lines = listOf(LineEntity("L1", "1", "Lianes 1$suffix"), LineEntity("L2", "2", "Tram 2")),
            directions = listOf(
                LineDirectionEntity("L1", "0", "MERIGNAC BEAUDESERT"),
                LineDirectionEntity("L1", "1", "ARTIGUES BLANCHERIE"),
            ),
            areas = listOf(
                area("A1", "Manège"),
                area("A2", "Gare Saint-Jean"),
                area("A3", "Le Manège Nord"),
                area("A4", "100% Vélo_Parc"),
                area("A5", "Cimetière d’Eysines"),
                area("A6", "Cœur de Bastide"),
            ),
            stopPoints = listOf(
                StopPointEntity("S1", "A1", "Manège", 44.0, -0.5),
                StopPointEntity("S2", "A1", "Manège", 44.1, -0.6),
                StopPointEntity("S3", "A2", "Gare Saint-Jean", 44.2, -0.7),
                StopPointEntity("S4", null, "Inactif", 44.3, -0.8),
            ),
            stopPointLines = listOf(
                StopPointLineEntity("S1", "L1"),
                StopPointLineEntity("S1", "L2"),
                StopPointLineEntity("S2", "L1"),
                StopPointLineEntity("S3", "L2"),
            ),
        )
    }

    @Test
    fun `recherche insensible a la casse et aux accents`() = runBlocking {
        seed()
        for (query in listOf("manège", "MANEGE", "manege", "Manège")) {
            assertEquals(query, listOf("A1", "A3"), dao.searchAreas(query).map { it.areaRef })
        }
        assertEquals(listOf("A2"), dao.searchAreas("st-jean".replace("st", "saint")).map { it.areaRef })
    }

    @Test
    fun `recherche insensible aux separateurs et ligatures`() = runBlocking {
        seed()
        assertEquals(listOf("A2"), dao.searchAreas("saint jean").map { it.areaRef })
        assertEquals(listOf("A2"), dao.searchAreas("Gare  Saint-Jean").map { it.areaRef })
        assertEquals(listOf("A5"), dao.searchAreas("d'eysines").map { it.areaRef })
        assertEquals(listOf("A5"), dao.searchAreas("d’eysines").map { it.areaRef })
        assertEquals(listOf("A6"), dao.searchAreas("cœur").map { it.areaRef })
        assertEquals(listOf("A6"), dao.searchAreas("coeur").map { it.areaRef })
    }

    @Test
    fun `recherche prefixe avant contenu`() = runBlocking {
        seed()
        // « Le Manège Nord » contient « manege » mais ne commence pas par : il vient après « Manège ».
        assertEquals(listOf("A1", "A3"), dao.searchAreas("mane").map { it.areaRef })
        assertEquals(listOf("A3"), dao.searchAreas("nord").map { it.areaRef })
    }

    @Test
    fun `recherche vide ou sans resultat et caracteres speciaux`() = runBlocking {
        seed()
        assertTrue(dao.searchAreas("   ").isEmpty())
        assertTrue(dao.searchAreas("zzz").isEmpty())
        assertEquals(listOf("A4"), dao.searchAreas("100%").map { it.areaRef })
        assertEquals(listOf("A4"), dao.searchAreas("velo_p").map { it.areaRef })
        assertEquals(listOf("A4"), dao.searchAreas("%").map { it.areaRef }) // « % » littéral, pas un joker
        assertEquals(1, dao.searchAreas("manege", limit = 1).size)
    }

    @Test
    fun `arrets d'une zone avec leurs lignes`() = runBlocking {
        seed()
        val stops = dao.stopPointsOfArea("A1")
        assertEquals(listOf("S1", "S2"), stops.map { it.stopPoint.stopPointRef })
        assertEquals(listOf("L1", "L2"), stops[0].lineRefs)
        assertEquals(listOf("L1"), stops[1].lineRefs)
        assertEquals(listOf("L1", "L2"), dao.linesOfArea("A1").map { it.lineRef })
        assertEquals(listOf("L2"), dao.linesOfArea("A2").map { it.lineRef })
        assertNull(dao.getStopPoint("S4")!!.stopPoint.areaRef)
    }

    @Test
    fun `lignes et directions`() = runBlocking {
        seed()
        assertEquals(listOf("L1", "L2"), dao.allLines().map { it.lineRef })
        val l1 = dao.getLineWithDirections("L1")!!
        assertEquals(listOf("MERIGNAC BEAUDESERT", "ARTIGUES BLANCHERIE"), l1.directions.sortedBy { it.directionRef }.map { it.label })
        assertTrue(dao.getLineWithDirections("L2")!!.directions.isEmpty())
        assertEquals(2, dao.directionsOfLine("L1").size)
    }

    @Test
    fun `remplacement idempotent et atomique`() = runBlocking {
        seed()
        seed()
        assertEquals(2, dao.countLines())
        assertEquals(4, dao.countStopPoints())
        assertEquals(6, dao.countAreas())
        assertEquals(2, dao.observeLineCount().first())
        // Un second remplacement change le contenu sans le cumuler.
        seed(suffix = " bis")
        assertEquals("Lianes 1 bis", dao.allLines().first().name)
        assertEquals(2, dao.countLines())
        // Un remplacement qui échoue en cours de route (clé primaire en double) laisse l'ancien contenu intact.
        val failed = runCatching {
            dao.replaceAll(
                lines = listOf(LineEntity("X", "x", "x"), LineEntity("X", "x", "x")),
                directions = emptyList(),
                areas = emptyList(),
                stopPoints = emptyList(),
                stopPointLines = emptyList(),
            )
        }
        assertTrue(failed.isFailure)
        assertEquals(listOf("L1", "L2"), dao.allLines().map { it.lineRef })
        assertEquals(4, dao.countStopPoints())
    }
}
