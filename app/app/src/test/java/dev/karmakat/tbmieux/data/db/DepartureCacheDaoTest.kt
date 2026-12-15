package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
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
class DepartureCacheDaoTest {

    private lateinit var db: TbmDatabase
    private lateinit var dao: DepartureCacheDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.departureCacheDao()
    }

    @After
    fun tearDown() = db.close()

    private fun dep(stop: String, journey: String, expected: Long?, aimed: Long? = expected, line: String = "L1", direction: String = "0") =
        DepartureCacheEntity(stop, line, direction, journey, expected, aimed, "Dir $direction")

    private fun fetch(stop: String, responseAt: Long? = 1_000, fetchedAt: Long = 1_100) = StopFetchEntity(stop, responseAt, fetchedAt)

    private suspend fun journeys(stop: String) =
        dao.getAllDepartures().filter { it.stopPointRef == stop }.map { it.journeyRef }

    @Test
    fun `remplacement d'un arret ecarte l'ancien jeu sans toucher aux autres arrets`() = runBlocking {
        dao.replaceStop(fetch("S1"), listOf(dep("S1", "A", 10), dep("S1", "B", 20)))
        dao.replaceStop(fetch("S2"), listOf(dep("S2", "X", 30)))

        dao.replaceStop(fetch("S1", responseAt = 2_000, fetchedAt = 2_100), listOf(dep("S1", "C", 40)))

        assertEquals(listOf("C"), journeys("S1"))
        assertEquals(listOf("X"), journeys("S2"))
        assertEquals(StopFetchEntity("S1", 2_000, 2_100), dao.getAllFetches().first { it.stopPointRef == "S1" })
    }

    @Test
    fun `un arret sans passage garde sa date d'actualisation`() = runBlocking {
        dao.replaceStop(fetch("S1"), listOf(dep("S1", "A", 10)))
        dao.replaceStop(fetch("S1", responseAt = null, fetchedAt = 3_000), emptyList())

        assertEquals(emptyList<String>(), journeys("S1"))
        assertEquals(listOf(StopFetchEntity("S1", null, 3_000)), dao.getAllFetches())
    }

    @Test
    fun `un passage d'un autre arret est refuse`() = runBlocking {
        val failure = runCatching { dao.replaceStop(fetch("S1"), listOf(dep("S2", "A", 10))) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(dao.getAllFetches().isEmpty())
    }

    @Test
    fun `la cle primaire distingue ligne, direction et course`() = runBlocking {
        dao.replaceStop(
            fetch("S1"),
            listOf(
                dep("S1", "J", 10, line = "L1", direction = "0"),
                dep("S1", "J", 20, line = "L1", direction = "1"),
                dep("S1", "J", 30, line = "L2", direction = "0"),
                dep("S1", "J#2", 40, line = "L1", direction = "0"),
            ),
        )
        assertEquals(4, dao.getAllDepartures().size)
    }

    @Test
    fun `observation limitee aux arrets demandes et reemise a chaque ecriture`() = runBlocking {
        dao.replaceStop(fetch("S1"), listOf(dep("S1", "A", 10)))
        dao.replaceStop(fetch("S2"), listOf(dep("S2", "X", 30)))
        dao.replaceStop(fetch("S3"), listOf(dep("S3", "Y", 50)))

        dao.observeStops(listOf("S1", "S2")).test {
            val first = awaitItem()
            assertEquals(listOf("S1", "S2"), first.map { it.fetch.stopPointRef })
            assertEquals(listOf("A"), first[0].departures.map { it.journeyRef })

            dao.replaceStop(fetch("S1", fetchedAt = 5_000), listOf(dep("S1", "B", 11), dep("S1", "C", 12)))
            val second = awaitItem()
            // Instantané cohérent : nouvelle date ET nouveau jeu en même temps.
            assertEquals(5_000L, second[0].fetch.fetchedAt)
            assertEquals(setOf("B", "C"), second[0].departures.map { it.journeyRef }.toSet())
            cancelAndIgnoreRemainingEvents()
        }
        dao.observeStops(emptyList()).test {
            assertEquals(emptyList<StopFetchWithDepartures>(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `purge des passages echus selon l'heure prevue sinon theorique`() = runBlocking {
        dao.replaceStop(
            fetch("S1"),
            listOf(
                dep("S1", "vieux", expected = 99, aimed = 500), // prévue prioritaire : échu
                dep("S1", "limite", expected = 100, aimed = 0), // pile au seuil : conservé
                dep("S1", "theorique-echu", expected = null, aimed = 50),
                dep("S1", "theorique-ok", expected = null, aimed = 150),
                dep("S1", "sans-heure", expected = null, aimed = null),
                dep("S1", "futur", expected = 1_000),
            ),
        )
        dao.purgeExpired(100)
        assertEquals(setOf("limite", "theorique-ok", "futur"), journeys("S1").toSet())
        // La date d'actualisation n'est pas purgée.
        assertEquals(1, dao.getAllFetches().size)
    }

    @Test
    fun `suppression des donnees des arrets qui ne sont plus favoris`() = runBlocking {
        dao.replaceStop(fetch("S1"), listOf(dep("S1", "A", 10)))
        dao.replaceStop(fetch("S2"), listOf(dep("S2", "X", 30)))
        dao.replaceStop(fetch("S3"), listOf(dep("S3", "Y", 50)))

        dao.retainStops(listOf("S2"))

        assertEquals(listOf("S2"), dao.getAllFetches().map { it.stopPointRef })
        assertEquals(listOf("X"), dao.getAllDepartures().map { it.journeyRef })

        dao.retainStops(emptyList())
        assertTrue(dao.getAllFetches().isEmpty())
        assertTrue(dao.getAllDepartures().isEmpty())
    }

    @Test
    fun `le cache des passages survit au remplacement des referentiels et aux favoris`() = runBlocking {
        dao.replaceStop(fetch("S1"), listOf(dep("S1", "A", 10)))
        db.referentielDao().replaceAll(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(listOf("A"), journeys("S1"))
    }
}
