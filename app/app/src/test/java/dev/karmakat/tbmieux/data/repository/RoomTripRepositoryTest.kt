package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.domain.ActivationRange
import dev.karmakat.tbmieux.domain.Itinerary
import dev.karmakat.tbmieux.domain.Step
import dev.karmakat.tbmieux.domain.Trip
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RoomTripRepositoryTest {
    private lateinit var db: TbmDatabase
    private lateinit var repo: RoomTripRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = RoomTripRepository(db.tripDao())
    }

    @After
    fun tearDown() = db.close()

    private fun step(board: String, alight: String, margin: Int = 2) =
        Step("L$board", board, "S$board", "Arrêt $board", "0", "Aller", "S$alight", "Arrêt $alight", margin)

    private fun trip(
        name: String,
        itineraries: List<Itinerary> = listOf(Itinerary(listOf(step("A", "B")))),
        range: ActivationRange? = ActivationRange(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), LocalTime.of(6, 30), LocalTime.of(12, 0)),
        id: Long = 0,
    ) = Trip(id, name, 0, itineraries, range)

    private suspend fun names() = repo.trips.first().map { it.name }

    private suspend fun assertNoGap() {
        assertEquals((0 until db.tripDao().count()).toList(), repo.trips.first().map { it.position })
    }

    @Test
    fun `creer puis relire conserve tout le contenu dans l'ordre`() = runBlocking {
        val itineraries = listOf(
            Itinerary(listOf(step("A", "B"), step("B", "C", margin = 5), step("C", "D", margin = 0))),
            Itinerary(listOf(step("E", "F"))),
        )
        val id = repo.save(trip("Aller travail", itineraries))!!
        val loaded = repo.get(id)!!
        assertEquals("Aller travail", loaded.name)
        assertEquals(0, loaded.position)
        // La marge de la 1re étape est remise à 0 (ignorée), les autres sont conservées.
        assertEquals(listOf(0, 5, 0), loaded.itineraries[0].steps.map { it.walkMarginMinutes })
        assertEquals(listOf("SA", "SB", "SC"), loaded.itineraries[0].steps.map { it.boardStopRef })
        assertEquals(listOf("SE"), loaded.itineraries[1].steps.map { it.boardStopRef })
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), loaded.range!!.days)
        assertEquals(LocalTime.of(6, 30), loaded.range!!.start)
        assertEquals(LocalTime.of(12, 0), loaded.range!!.end)
        assertEquals(listOf(loaded), repo.trips.first())
    }

    @Test
    fun `une fin a 24h00 est stockee en 1440 minutes et relue a l'identique`() = runBlocking {
        val id = repo.save(trip("Journee", range = ActivationRange.allDay(setOf(DayOfWeek.MONDAY))))!!
        assertEquals(1440, db.tripDao().getById(id)!!.trip.rangeEndMinute)
        assertEquals(dev.karmakat.tbmieux.domain.END_OF_DAY, repo.get(id)!!.range!!.end)
        assertEquals(LocalTime.MIN, repo.get(id)!!.range!!.start)
    }

    @Test
    fun `un trajet sans plage est relu sans plage`() = runBlocking {
        val id = repo.save(trip("Toujours", range = null))!!
        assertNull(repo.get(id)!!.range)
    }

    @Test
    fun `les trajets sont ajoutes en fin de liste`() = runBlocking {
        repo.save(trip("1")); repo.save(trip("2")); repo.save(trip("3"))
        assertEquals(listOf("1", "2", "3"), names())
        assertNoGap()
    }

    @Test
    fun `modifier remplace le contenu et garde la position`() = runBlocking {
        val first = repo.save(trip("1"))!!
        repo.save(trip("2"))
        repo.save(trip("1 bis", listOf(Itinerary(listOf(step("X", "Y"))), Itinerary(listOf(step("Z", "W")))), id = first))
        assertEquals(listOf("1 bis", "2"), names())
        assertEquals(2, repo.get(first)!!.itineraries.size)
        // Les anciennes lignes ne subsistent pas.
        assertEquals(2, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM trip_itinerary WHERE tripId = $first").use { it.moveToFirst(); it.getInt(0) })
        assertNoGap()
    }

    @Test
    fun `modifier un trajet disparu n'ecrit rien`() = runBlocking {
        assertNull(repo.save(trip("fantome", id = 99)))
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `supprimer referme le trou et supprime itineraires et etapes en cascade`() = runBlocking {
        val ids = listOf("1", "2", "3").map { repo.save(trip(it))!! }
        assertEquals("2", repo.delete(ids[1])!!.name)
        assertEquals(listOf("1", "3"), names())
        assertNoGap()
        assertEquals(2, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM trip_step").use { it.moveToFirst(); it.getInt(0) })
        assertNull(repo.delete(ids[1]))
    }

    @Test
    fun `reordonner applique l'ordre sans trou et ignore les inconnus`() = runBlocking {
        val (a, b, c) = listOf("1", "2", "3").map { repo.save(trip(it))!! }
        repo.reorder(listOf(c, 999, a))
        assertEquals(listOf("3", "1", "2"), names())
        assertNoGap()
        repo.reorder(listOf(b))
        assertEquals(listOf("2", "3", "1"), names())
        assertNoGap()
    }

    @Test
    fun `un trajet invalide est refuse sans rien ecrire`() {
        runBlocking {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.save(trip("  ")) } }
            assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.save(trip("x", range = ActivationRange(emptySet(), LocalTime.of(6, 0), LocalTime.of(7, 0)))) } }
            assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.save(trip("x", itineraries = emptyList())) } }
            assertEquals(emptyList<String>(), names())
        }
    }

    @Test
    fun `les favoris ne sont pas touches par les trajets`() = runBlocking {
        repo.save(trip("1"))
        assertEquals(0, db.favoriteDao().count())
    }
}
