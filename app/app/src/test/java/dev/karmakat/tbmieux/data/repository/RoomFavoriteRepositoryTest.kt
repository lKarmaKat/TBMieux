package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.NewFavorite
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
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
class RoomFavoriteRepositoryTest {

    private lateinit var db: TbmDatabase
    private lateinit var repository: RoomFavoriteRepository
    private val createdAt = Instant.parse("2026-12-15T09:30:00Z")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomFavoriteRepository(db.favoriteDao(), Clock.fixed(createdAt, ZoneOffset.UTC))
    }

    @After
    fun tearDown() = db.close()

    private fun new(stop: String) = NewFavorite(stop, "L1", "1", "Arrêt $stop", "1", "ARTIGUES BLANCHERIE")

    @Test
    fun `ajout puis suppression puis annulation conserve id, position et date de creation`() = runBlocking {
        for (stop in listOf("S1", "S2", "S3")) assertTrue(repository.add(new(stop)) is AddFavoriteResult.Added)
        val before = repository.favorites.first()
        assertEquals(listOf(0, 1, 2), before.map { it.position })
        assertEquals(createdAt, before[1].createdAt)

        val removed = repository.remove(before[1].id)!!
        assertEquals(before[1], removed)
        assertEquals(listOf("S1", "S3"), repository.favorites.first().map { it.stopPointRef })

        assertEquals(AddFavoriteResult.Added(removed.id), repository.restore(removed))
        assertEquals(before, repository.favorites.first())
        assertNull(repository.remove(9_999))
    }

    @Test
    fun `doublon et reordonnancement via le depot`() = runBlocking {
        repository.add(new("S1")); repository.add(new("S2"))
        assertEquals(AddFavoriteResult.AlreadyPresent, repository.add(new("S1")))
        val ids = repository.favorites.first().map { it.id }
        repository.reorder(ids.reversed())
        assertEquals(listOf("S2", "S1"), repository.favorites.first().map { it.stopPointRef })
    }
}
