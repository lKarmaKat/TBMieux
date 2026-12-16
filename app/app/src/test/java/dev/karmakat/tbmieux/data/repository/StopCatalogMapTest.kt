package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.LineEntity
import dev.karmakat.tbmieux.data.db.StopAreaEntity
import dev.karmakat.tbmieux.data.db.StopPointEntity
import dev.karmakat.tbmieux.data.db.StopPointLineEntity
import dev.karmakat.tbmieux.data.db.TbmDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/** Arrêts de la carte et arrêt renvoyé à l'ajout de favori, sur le vrai Room. */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class StopCatalogMapTest {
    private lateinit var db: TbmDatabase
    private lateinit var catalog: StopCatalogRepository

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java).allowMainThreadQueries().build()
        catalog = StopCatalogRepository(db.referentielDao(), kotlinx.coroutines.Dispatchers.Unconfined)
        db.referentielDao().replaceAll(
            lines = listOf(LineEntity("L1", "1", "Lianes 1"), LineEntity("L10", "10", "Bus 10")),
            directions = emptyList(),
            areas = listOf(StopAreaEntity("A1", "Manège", "manege")),
            stopPoints = listOf(
                StopPointEntity("S1", "A1", "Manège", 44.84, -0.64),
                StopPointEntity("S2", null, "Sans zone", 44.85, -0.65),
                StopPointEntity("S3", "A1", "Inactif", 44.86, -0.66),
            ),
            stopPointLines = listOf(StopPointLineEntity("S1", "L10"), StopPointLineEntity("S1", "L1"), StopPointLineEntity("S2", "L1")),
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `arrets de la carte - desservis seulement, avec coordonnees et lignes en tri naturel`() = runBlocking {
        val stops = catalog.mapStops().sortedBy { it.stopPointRef }
        assertEquals(listOf("S1", "S2"), stops.map { it.stopPointRef })
        assertEquals(44.84, stops[0].latitude, 0.0)
        assertEquals(listOf("1", "10"), stops[0].lines.map { it.code })
        assertNull("un arret sans zone mais desservi reste affichable", stops[1].areaRef)
    }

    @Test
    fun `arret choisi sur la carte - retrouve avec ses lignes, inconnu ou inactif refuses`() = runBlocking {
        assertEquals(listOf("1", "10"), catalog.stopPoint("S1")!!.lines.map { it.code })
        assertEquals("Manège", catalog.stopPoint("S1")!!.name)
        assertNull(catalog.stopPoint("S3"))
        assertNull(catalog.stopPoint("inconnu"))
    }

    @Test
    fun `referentiel vide - aucune exception, liste vide`() = runBlocking {
        db.referentielDao().replaceAll(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(emptyList<Any>(), catalog.mapStops())
        assertNull(catalog.stopPoint("S1"))
    }
}
