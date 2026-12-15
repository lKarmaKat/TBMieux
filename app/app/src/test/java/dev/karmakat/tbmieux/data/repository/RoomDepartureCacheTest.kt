package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.domain.Departure
import java.time.Instant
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
class RoomDepartureCacheTest {
    private lateinit var db: TbmDatabase
    private lateinit var cache: RoomDepartureCache
    private val t = Instant.parse("2026-12-15T12:00:00Z")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        cache = RoomDepartureCache(db.departureCacheDao())
    }

    @After
    fun tearDown() = db.close()

    private fun dep(journey: String?, offsetSeconds: Long, expected: Boolean = true) = Departure(
        "L1", "0", "Artigues", journey,
        expectedAt = if (expected) t.plusSeconds(offsetSeconds + 30) else null,
        aimedAt = t.plusSeconds(offsetSeconds),
    )

    @Test
    fun `aller-retour des passages avec heures prevue et theorique`() = runBlocking {
        cache.replaceStop("S1", responseAt = t, fetchedAt = t.plusSeconds(2), departures = listOf(dep("J1", 60), dep(null, 120, expected = false)))

        val stop = cache.observe(listOf("S1", "S2")).first().single()
        assertEquals("S1", stop.stopPointRef)
        assertEquals(t, stop.responseAt)
        assertEquals(t.plusSeconds(2), stop.fetchedAt)
        assertEquals(2, stop.departures.size)
        val first = stop.departures.first { it.journeyRef == "J1" }
        assertEquals(t.plusSeconds(90), first.expectedAt)
        assertEquals(t.plusSeconds(60), first.aimedAt)
        assertEquals("Artigues", first.directionName)
        val theoretical = stop.departures.single { it.journeyRef != "J1" }
        assertEquals(null, theoretical.expectedAt)
    }

    @Test
    fun `ResponseTimestamp absent est conserve null`() = runBlocking {
        cache.replaceStop("S1", responseAt = null, fetchedAt = t, departures = emptyList())
        val stop = cache.observe(listOf("S1")).first().single()
        assertEquals(null, stop.responseAt)
        assertTrue(stop.departures.isEmpty())
    }

    @Test
    fun `purge et conservation`() = runBlocking {
        cache.replaceStop("S1", t, t, listOf(dep("vieux", -600), dep("futur", 600)))
        cache.replaceStop("S2", t, t, listOf(dep("x", 60)))
        cache.purgeExpired(t.minusSeconds(120))
        assertEquals(listOf("futur"), cache.observe(listOf("S1")).first().single().departures.map { it.journeyRef })
        cache.retainStops(listOf("S2"))
        assertTrue(cache.observe(listOf("S1")).first().isEmpty())
        assertEquals(1, cache.observe(listOf("S2")).first().size)
    }
}
