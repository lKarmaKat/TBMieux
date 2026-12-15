package dev.karmakat.tbmieux.data.db

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.repository.ReferentielRepository
import dev.karmakat.tbmieux.domain.normalizeForSearch
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/** Favoris obsolètes (S7) : marqués à la mise à jour du référentiel, jamais supprimés, jamais à tort. */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class FavoriteObsolescenceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var db: TbmDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        scope = CoroutineScope(Dispatchers.IO)
        server = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        server.shutdown()
    }

    private fun fav(stop: String, line: String) = FavoriteEntity(
        stopPointRef = stop, lineRef = line, directionRef = "0", stopName = "Arrêt $stop", lineCode = "1",
        directionLabel = "Sens", position = 0, createdAt = 1_000,
    )

    private suspend fun seedFavorites() {
        db.favoriteDao().insertIfAbsent(fav("S1", "L1"))
        db.favoriteDao().insertIfAbsent(fav("S2", "L1"))
        db.favoriteDao().insertIfAbsent(fav("S1", "L9"))
        db.favoriteDao().insertIfAbsent(fav("S9", "L9"))
    }

    private suspend fun replace(
        lines: List<String> = listOf("L1"),
        stops: List<String> = listOf("S1", "S2"),
        links: List<Pair<String, String>> = stops.flatMap { stop -> lines.map { stop to it } },
    ) = db.referentielDao().replaceAll(
        lines = lines.map { LineEntity(it, "1", "Ligne $it") },
        directions = emptyList(),
        areas = listOf(StopAreaEntity("A", "Zone", normalizeForSearch("Zone"))),
        stopPoints = stops.map { StopPointEntity(it, "A", "Arrêt $it", 0.0, 0.0) },
        stopPointLines = links.map { StopPointLineEntity(it.first, it.second) },
    )

    private suspend fun obsoleteByStopAndLine(): Map<String, Boolean> =
        db.favoriteDao().getAll().associate { "${it.stopPointRef}/${it.lineRef}" to it.obsolete }

    @Test
    fun `referentiel vide au premier lancement - aucun favori n'est marque`() = runBlocking {
        seedFavorites()
        replace(lines = emptyList(), stops = emptyList())
        db.referentielDao().reconcileFavoriteObsolescence()
        assertEquals(4, db.favoriteDao().getAll().size)
        assertEquals(setOf(false), obsoleteByStopAndLine().values.toSet())
    }

    @Test
    fun `lignes seules ou arrets seuls vides - aucun favori n'est marque`() = runBlocking {
        seedFavorites()
        replace(lines = listOf("L1"), stops = emptyList())
        assertEquals(setOf(false), obsoleteByStopAndLine().values.toSet())
        replace(lines = emptyList(), stops = listOf("S1"))
        assertEquals(setOf(false), obsoleteByStopAndLine().values.toSet())
    }

    @Test
    fun `mise a jour valide - arret ou ligne disparu marque le favori sans le supprimer`() = runBlocking {
        seedFavorites()
        replace()
        assertEquals(
            mapOf("S1/L1" to false, "S2/L1" to false, "S1/L9" to true, "S9/L9" to true),
            obsoleteByStopAndLine(),
        )
        // Marqué, jamais supprimé.
        assertEquals(4, db.favoriteDao().getAll().size)
    }

    @Test
    fun `l'arret seul disparu rend le favori obsolete`() = runBlocking {
        seedFavorites()
        replace(stops = listOf("S1"))
        assertEquals(true, obsoleteByStopAndLine()["S2/L1"])
        assertEquals(false, obsoleteByStopAndLine()["S1/L1"])
    }

    @Test
    fun `l'arret ou la ligne qui reapparait leve la marque`() = runBlocking {
        seedFavorites()
        replace(stops = listOf("S1"))
        replace(stops = listOf("S1", "S2"))
        assertEquals(false, obsoleteByStopAndLine()["S2/L1"])
    }

    @Test
    fun `arret existant qui ne dessert plus la ligne - favori marque puis marque levee si le couple revient`() = runBlocking {
        seedFavorites()
        replace(lines = listOf("L1", "L9"), stops = listOf("S1", "S2", "S9"), links = listOf("S1" to "L1", "S1" to "L9", "S9" to "L9"))
        // S2 existe, L1 existe, mais S2 ne dessert plus L1.
        assertEquals(
            mapOf("S1/L1" to false, "S2/L1" to true, "S1/L9" to false, "S9/L9" to false),
            obsoleteByStopAndLine(),
        )
        replace(lines = listOf("L1", "L9"), stops = listOf("S1", "S2", "S9"), links = listOf("S1" to "L1", "S2" to "L1", "S1" to "L9", "S9" to "L9"))
        assertEquals(setOf(false), obsoleteByStopAndLine().values.toSet())
    }

    @Test
    fun `liaisons vides - aucun favori n'est marque`() = runBlocking {
        seedFavorites()
        replace(links = emptyList())
        assertEquals(setOf(false), obsoleteByStopAndLine().values.toSet())
    }

    @Test
    fun `homonymes - meme nom mais identifiants differents, le favori est suivi par identifiant`() = runBlocking {
        db.favoriteDao().insertIfAbsent(fav("S1", "L1"))
        db.favoriteDao().insertIfAbsent(fav("S2", "L1"))
        // Le référentiel ne contient plus S1 mais un autre arrêt S1bis portant exactement le même nom ; S2 est inchangé.
        db.referentielDao().replaceAll(
            lines = listOf(LineEntity("L1", "1", "Ligne L1")),
            directions = emptyList(),
            areas = listOf(StopAreaEntity("A", "Zone", normalizeForSearch("Zone"))),
            stopPoints = listOf(
                StopPointEntity("S1bis", "A", "Arrêt S1", 0.0, 0.0),
                StopPointEntity("S2", "A", "Arrêt S2", 0.0, 0.0),
            ),
            stopPointLines = listOf(StopPointLineEntity("S1bis", "L1"), StopPointLineEntity("S2", "L1")),
        )
        assertEquals(mapOf("S1/L1" to true, "S2/L1" to false), obsoleteByStopAndLine())
    }

    @Test
    fun `le flux des favoris emet le marquage`() = runBlocking {
        seedFavorites()
        replace()
        assertEquals(2, db.favoriteDao().observeAll().first().count { it.obsolete })
    }

    @Test
    fun `mise a jour invalide du referentiel - rien n'est marque`() = runBlocking {
        seedFavorites()
        replace()
        val before = obsoleteByStopAndLine()
        val client = TbmApiFactory.createOkHttpClient("TBMieux/test", retryDelayMillis = 1, sleeper = {})
        val api = TbmApiFactory.createApi(client, server.url("/utw/ws/siri/2.0/bordeaux/"))
        val dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "ds.preferences_pb") })
        val repository = ReferentielRepository(api, db.referentielDao(), dataStore)
        // Lignes valides mais arrêts vides : refus avant toute écriture.
        server.enqueue(json(TestResources.example("lines-discovery.json")))
        server.enqueue(json("""{"Siri":{"StopPointsDelivery":{"AnnotatedStopPointRef":[]}}}"""))
        assertThrows(TbmApiException::class.java) { runBlocking { repository.refresh() } }
        assertEquals(before, obsoleteByStopAndLine())
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun `mise a jour reelle - favoris d'identifiants inconnus marques, favoris valides conserves`() = runBlocking {
        seedFavorites()
        val client = TbmApiFactory.createOkHttpClient("TBMieux/test", retryDelayMillis = 1, sleeper = {})
        val api = TbmApiFactory.createApi(client, server.url("/utw/ws/siri/2.0/bordeaux/"))
        val dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "ds2.preferences_pb") })
        val repository = ReferentielRepository(api, db.referentielDao(), dataStore)
        server.enqueue(json(TestResources.example("lines-discovery.json")))
        server.enqueue(json(TestResources.example("stoppoints-discovery.json")))
        repository.refresh()
        // Les identifiants S1/L1... n'existent pas dans le vrai référentiel : tous marqués, aucun supprimé.
        assertEquals(setOf(true), obsoleteByStopAndLine().values.toSet())
        assertEquals(4, db.favoriteDao().getAll().size)
    }
}
