package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class WidgetConfigDaoTest {

    private lateinit var db: TbmDatabase
    private lateinit var dao: WidgetConfigDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.widgetConfigDao()
    }

    @After
    fun tearDown() = db.close()

    private fun favorite(stop: String) = FavoriteEntity(
        stopPointRef = stop, lineRef = "L1", directionRef = "0", stopName = stop, lineCode = "1",
        directionLabel = "D", position = 0, createdAt = 0,
    )

    private fun addFavorites(vararg stops: String): List<Long> = runBlocking { stops.map { db.favoriteDao().insertIfAbsent(favorite(it)).let { r -> (r as dev.karmakat.tbmieux.domain.AddFavoriteResult.Added).id } } }

    @Test
    fun `une liste vide au depart`() = runBlocking {
        assertEquals(emptyList<Long>(), dao.getFavoriteIds(1))
        assertEquals(emptyList<Int>(), dao.configuredWidgetIds())
    }

    @Test
    fun `l'ordre donne est conserve et la liste est remplacee atomiquement`() = runBlocking {
        val (a, b, c) = addFavorites("A", "B", "C")
        assertEquals(listOf(c, a), dao.setFavorites(5, listOf(c, a)))
        assertEquals(listOf(c, a), dao.getFavoriteIds(5))
        dao.setFavorites(5, listOf(b))
        assertEquals(listOf(b), dao.getFavoriteIds(5))
        assertEquals(listOf(0), dao.getAll().map { it.position })
    }

    @Test
    fun `doublons et favoris inexistants sont ecartes`() = runBlocking {
        val (a, b) = addFavorites("A", "B")
        assertEquals(listOf(b, a), dao.setFavorites(5, listOf(b, 999L, a, b)))
        assertEquals(listOf(b, a), dao.getFavoriteIds(5))
        assertEquals(listOf(0, 1), dao.getAll().map { it.position })
    }

    @Test
    fun `une liste vide efface la configuration du widget`() = runBlocking {
        val (a) = addFavorites("A")
        dao.setFavorites(5, listOf(a))
        dao.setFavorites(5, emptyList())
        assertEquals(emptyList<Int>(), dao.configuredWidgetIds())
    }

    @Test
    fun `les widgets sont independants et leur liste est triee par identifiant`() = runBlocking {
        val (a, b) = addFavorites("A", "B")
        dao.setFavorites(9, listOf(a, b))
        dao.setFavorites(3, listOf(b))
        assertEquals(listOf(3, 9), dao.configuredWidgetIds())
        assertEquals(listOf(a, b), dao.getFavoriteIds(9))
        assertEquals(listOf(b), dao.getFavoriteIds(3))
        dao.deleteWidget(9)
        assertEquals(listOf(3), dao.configuredWidgetIds())
        assertEquals(listOf(b), dao.getFavoriteIds(3))
    }

    @Test
    fun `observe reemet apres chaque ecriture`() = runBlocking {
        val (a, b) = addFavorites("A", "B")
        assertEquals(emptyList<Long>(), dao.observeFavoriteIds(1).first())
        dao.setFavorites(1, listOf(a, b))
        assertEquals(listOf(a, b), dao.observeFavoriteIds(1).first())
    }

    @Test
    fun `supprimer un favori ne touche pas la configuration (pas de cascade) et l'annulation la retrouve`() = runBlocking {
        val (a, b) = addFavorites("A", "B")
        dao.setFavorites(1, listOf(a, b))
        val removed = checkNotNull(db.favoriteDao().delete(a))
        // Aucune cascade : la ligne de configuration est toujours là...
        assertEquals(listOf(a, b), dao.getFavoriteIds(1))
        // ... et l'annulation de la suppression (même identifiant) rend le favori au widget, dans son ordre.
        db.favoriteDao().restore(removed)
        assertEquals(listOf(a, b), dao.getFavoriteIds(1))
        assertEquals(0, dao.purgeOrphans(listOf(1)))
    }

    @Test
    fun `la purge retire les favoris disparus et les widgets inconnus`() = runBlocking {
        val (a, b) = addFavorites("A", "B")
        dao.setFavorites(1, listOf(a, b))
        dao.setFavorites(2, listOf(a))
        dao.setFavorites(3, listOf(b))
        db.favoriteDao().delete(a)
        // Widget 1 : perd A ; widget 2 : perd A (devient vide) ; widget 3 : retiré du système.
        assertEquals(3, dao.purgeOrphans(listOf(1, 2)))
        assertEquals(listOf(b), dao.getFavoriteIds(1))
        assertEquals(emptyList<Long>(), dao.getFavoriteIds(2))
        assertEquals(emptyList<Long>(), dao.getFavoriteIds(3))
    }

    @Test
    fun `la purge sans aucun widget vivant vide la table`() = runBlocking {
        val (a) = addFavorites("A")
        dao.setFavorites(1, listOf(a))
        assertEquals(1, dao.purgeOrphans(emptyList()))
        assertEquals(emptyList<Int>(), dao.configuredWidgetIds())
    }
}
