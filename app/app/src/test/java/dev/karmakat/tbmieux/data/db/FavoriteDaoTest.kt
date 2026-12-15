package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
class FavoriteDaoTest {

    private lateinit var db: TbmDatabase
    private lateinit var dao: FavoriteDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.favoriteDao()
    }

    @After
    fun tearDown() = db.close()

    private fun fav(stop: String, line: String = "L1", direction: String = "0") = FavoriteEntity(
        stopPointRef = stop,
        lineRef = line,
        directionRef = direction,
        stopName = "Arrêt $stop",
        lineCode = line.removePrefix("L"),
        directionLabel = "Direction $direction",
        position = 99, // ignorée : le DAO place en fin de liste
        createdAt = 1_000,
    )

    private suspend fun stops() = dao.observeAll().first().map { it.stopPointRef }

    private suspend fun assertNoGap() {
        assertEquals((0 until dao.count()).toList(), dao.getAll().map { it.position })
    }

    private suspend fun seed(vararg stops: String): List<Long> =
        stops.map { (dao.insertIfAbsent(fav(it)) as AddFavoriteResult.Added).id }

    @Test
    fun `insertion en fin de liste avec positions consecutives`() = runBlocking {
        seed("S1", "S2", "S3")
        assertEquals(listOf("S1", "S2", "S3"), stops())
        assertNoGap()
    }

    @Test
    fun `doublon refuse avec resultat explicite et sans effet`() = runBlocking {
        val first = dao.insertIfAbsent(fav("S1"))
        assertTrue(first is AddFavoriteResult.Added)
        assertEquals(AddFavoriteResult.AlreadyPresent, dao.insertIfAbsent(fav("S1")))
        assertEquals(1, dao.count())
        // Un autre sens ou une autre ligne n'est pas un doublon.
        assertTrue(dao.insertIfAbsent(fav("S1", direction = "1")) is AddFavoriteResult.Added)
        assertTrue(dao.insertIfAbsent(fav("S1", line = "L2")) is AddFavoriteResult.Added)
        assertEquals(3, dao.count())
        assertNoGap()
    }

    @Test
    fun `suppression referme le trou de positions`() = runBlocking {
        val ids = seed("S1", "S2", "S3", "S4")
        val removed = dao.delete(ids[1])
        assertEquals("S2", removed!!.stopPointRef)
        assertEquals(1, removed.position)
        assertEquals(listOf("S1", "S3", "S4"), stops())
        assertNoGap()
        assertNull(dao.delete(ids[1]))
        assertNoGap()
    }

    @Test
    fun `annulation de suppression reinsere a la meme position`() = runBlocking {
        val ids = seed("S1", "S2", "S3")
        for ((index, id) in ids.withIndex()) {
            val removed = dao.delete(id)!!
            assertTrue(dao.restore(removed) is AddFavoriteResult.Added)
            assertEquals("index $index", listOf("S1", "S2", "S3"), stops())
            assertNoGap()
        }
        assertEquals(ids, dao.getAll().map { it.id })
    }

    @Test
    fun `annulation apres plusieurs suppressions borne la position`() = runBlocking {
        val ids = seed("S1", "S2", "S3")
        val last = dao.delete(ids[2])!!
        dao.delete(ids[1])
        assertTrue(dao.restore(last) is AddFavoriteResult.Added)
        assertEquals(listOf("S1", "S3"), stops())
        assertNoGap()
    }

    @Test
    fun `annulation refusee si un favori identique a ete recree`() = runBlocking {
        val ids = seed("S1", "S2")
        val removed = dao.delete(ids[0])!!
        dao.insertIfAbsent(fav("S1"))
        assertEquals(AddFavoriteResult.AlreadyPresent, dao.restore(removed))
        assertEquals(listOf("S2", "S1"), stops())
        assertNoGap()
    }

    @Test
    fun `reordonnancement atomique`() = runBlocking {
        val ids = seed("S1", "S2", "S3", "S4")
        dao.reorder(listOf(ids[3], ids[0], ids[2], ids[1]))
        assertEquals(listOf("S4", "S1", "S3", "S2"), stops())
        assertNoGap()
    }

    @Test
    fun `reordonnancement tolere identifiants inconnus doublons et liste partielle`() = runBlocking {
        val ids = seed("S1", "S2", "S3")
        dao.reorder(listOf(ids[2], 9_999, ids[2]))
        assertEquals(listOf("S3", "S1", "S2"), stops())
        assertNoGap()
        dao.reorder(emptyList())
        assertEquals(listOf("S3", "S1", "S2"), stops())
    }

    @Test
    fun `positions sans trou apres une suite d'operations melangees`() = runBlocking {
        val ids = seed("S1", "S2", "S3", "S4", "S5")
        dao.delete(ids[0]); assertNoGap()
        dao.reorder(listOf(ids[4], ids[1], ids[3], ids[2])); assertNoGap()
        val removed = dao.delete(ids[3])!!; assertNoGap()
        dao.insertIfAbsent(fav("S6")); assertNoGap()
        dao.restore(removed); assertNoGap()
        assertEquals(listOf("S5", "S2", "S4", "S3", "S6"), stops())
    }

    @Test
    fun `les favoris survivent au remplacement des referentiels`() = runBlocking {
        seed("S1")
        db.referentielDao().replaceAll(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(listOf("S1"), stops())
    }
}
