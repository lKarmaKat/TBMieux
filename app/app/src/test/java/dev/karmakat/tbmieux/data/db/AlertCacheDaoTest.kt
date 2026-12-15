package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import dev.karmakat.tbmieux.data.repository.RoomAlertCache
import dev.karmakat.tbmieux.domain.Alert
import dev.karmakat.tbmieux.domain.AlertChannel
import java.time.Instant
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
class AlertCacheDaoTest {

    private lateinit var db: TbmDatabase
    private lateinit var dao: AlertCacheDao
    private lateinit var cache: RoomAlertCache

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.alertCacheDao()
        cache = RoomAlertCache(db)
    }

    @After
    fun tearDown() = db.close()

    private fun row(id: String, line: String, validUntil: Long? = null, channel: String = "Perturbation", fetchedAt: Long = 1_000) =
        AlertCacheEntity(id, 1, channel, line, "court $id", "long $id", validUntil, fetchedAt)

    private fun fetch(at: Long = 1_000, response: Long? = 990) = AlertFetchEntity(fetchedAt = at, responseAt = response)

    private fun alert(id: String, line: String, validUntil: Instant? = null) =
        Alert(id, 1, AlertChannel.Perturbation, line, "court $id", "long $id", validUntil)

    @Test
    fun `remplacement atomique de l'ensemble, un message sur deux lignes occupe deux lignes`() = runBlocking {
        dao.replaceAll(fetch(), listOf(row("m1", "L1"), row("m1", "L2"), row("m2", "L1")))
        assertEquals(listOf("m1/L1", "m1/L2", "m2/L1"), dao.getAll().map { "${it.messageId}/${it.lineRef}" })

        dao.replaceAll(fetch(at = 2_000, response = null), listOf(row("m3", "L9", fetchedAt = 2_000)))

        assertEquals(listOf("m3/L9"), dao.getAll().map { "${it.messageId}/${it.lineRef}" })
        assertEquals(AlertFetchEntity(1, 2_000, null), dao.getFetch())
    }

    @Test
    fun `un jeu valide sans aucun message remplace l'ancien et garde la date`() = runBlocking {
        dao.replaceAll(fetch(), listOf(row("m1", "L1")))
        dao.replaceAll(fetch(at = 5_000), emptyList())
        assertTrue(dao.getAll().isEmpty())
        assertEquals(5_000L, dao.getFetch()!!.fetchedAt)
    }

    @Test
    fun `une transaction annulee laisse l'ancien jeu intact`() = runBlocking {
        dao.replaceAll(fetch(), listOf(row("m1", "L1")))
        runCatching {
            db.withTransaction {
                dao.replaceAll(fetch(at = 9_000), listOf(row("nouveau", "L2")))
                error("panne en cours de transaction")
            }
        }
        assertEquals(listOf("m1"), dao.getAll().map { it.messageId })
        assertEquals(1_000L, dao.getFetch()!!.fetchedAt)
    }

    @Test
    fun `purge des messages echus, bornes exactes, sans fin de validite conserve`() = runBlocking {
        dao.replaceAll(
            fetch(),
            listOf(
                row("echu", "L1", validUntil = 99),
                row("pile", "L1", validUntil = 100), // validUntil == now : plus actif, purgé
                row("juste-apres", "L1", validUntil = 101),
                row("sans-fin", "L1", validUntil = null),
            ),
        )
        assertEquals(2, dao.purgeExpired(100))
        assertEquals(setOf("juste-apres", "sans-fin"), dao.getAll().map { it.messageId }.toSet())
        assertEquals(1_000L, dao.getFetch()!!.fetchedAt) // la date de récupération n'est pas purgée
    }

    @Test
    fun `observation - jamais charge puis jeu complet, sans etat intermediaire entre deux recuperations`() = runBlocking {
        cache.observe().test {
            val initial = awaitItem()
            assertTrue(initial.alerts.isEmpty())
            assertNull(initial.fetchedAt)

            cache.replaceAll(Instant.ofEpochMilli(1_000), Instant.ofEpochMilli(990), listOf(alert("a", "L1"), alert("b", "L1"), alert("c", "L2")))
            val first = awaitItem()
            assertEquals(setOf("a/L1", "b/L1", "c/L2"), first.alerts.map { "${it.id}/${it.lineRef}" }.toSet())
            assertEquals(Instant.ofEpochMilli(1_000), first.fetchedAt)
            assertEquals(Instant.ofEpochMilli(990), first.responseAt)

            cache.replaceAll(Instant.ofEpochMilli(2_000), null, listOf(alert("d", "L3")))
            val second = awaitItem()
            // Ni jeu vide, ni mélange des deux jeux : le nouveau jeu arrive d'un bloc avec sa date.
            assertEquals(listOf("d/L3"), second.alerts.map { "${it.id}/${it.lineRef}" })
            assertEquals(Instant.ofEpochMilli(2_000), second.fetchedAt)
            assertNull(second.responseAt)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `observation - un jeu vide valide garde sa date de recuperation`() = runBlocking {
        cache.replaceAll(Instant.ofEpochMilli(1_000), null, listOf(alert("a", "L1")))
        cache.observe().test {
            assertEquals(1, awaitItem().alerts.size)
            cache.replaceAll(Instant.ofEpochMilli(3_000), null, emptyList())
            val empty = awaitItem()
            assertTrue(empty.alerts.isEmpty())
            assertEquals(Instant.ofEpochMilli(3_000), empty.fetchedAt)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `la purge est observee et le cache survit au remplacement des referentiels`() = runBlocking {
        cache.replaceAll(Instant.ofEpochMilli(1_000), null, listOf(alert("a", "L1", Instant.ofEpochMilli(100)), alert("b", "L1")))
        cache.observe().test {
            assertEquals(2, awaitItem().alerts.size)
            assertEquals(1, cache.purgeExpired(Instant.ofEpochMilli(100)))
            assertEquals(listOf("b"), awaitItem().alerts.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
        db.referentielDao().replaceAll(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(1, dao.getAll().size)
        assertEquals(Instant.ofEpochMilli(1_000), cache.lastFetchedAt())
    }

    @Test
    fun `aller-retour domaine entite, canal inconnu ramene a Information`() = runBlocking {
        dao.replaceAll(fetch(), listOf(row("m", "L1", channel = "Autre")))
        cache.observe().test {
            assertEquals(AlertChannel.Information, awaitItem().alerts.single().channel)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
