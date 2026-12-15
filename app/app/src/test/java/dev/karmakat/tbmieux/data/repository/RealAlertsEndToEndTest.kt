package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import dev.karmakat.tbmieux.TestResources
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.domain.AlertRefreshResult
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.RefreshAlerts
import dev.karmakat.tbmieux.domain.active
import dev.karmakat.tbmieux.testutil.FakeFavoriteRepository
import dev.karmakat.tbmieux.testutil.FakeLineDirectory
import dev.karmakat.tbmieux.testutil.MainDispatcherRule
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.ui.alerts.AlertsUiState
import dev.karmakat.tbmieux.ui.alerts.AlertsViewModel
import java.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/**
 * De bout en bout sur la réponse réelle (`/tmp/msg.json`, ignoré si absente) : serveur simulé → [RefreshAlerts] → Room réel → E4.
 * Aucun appel à l'API TBM réelle.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RealAlertsEndToEndTest {
    @get:Rule
    val main = MainDispatcherRule(UnconfinedTestDispatcher())

    private lateinit var server: MockWebServer
    private lateinit var db: TbmDatabase
    private lateinit var cache: RoomAlertCache
    private val clock = TestClock()
    private lateinit var refresh: RefreshAlerts

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        val client = TbmApiFactory.createOkHttpClient("TBMieux/test", retryDelayMillis = 1, sleeper = {})
        val api = TbmApiFactory.createApi(client, server.url("/utw/ws/siri/2.0/bordeaux/"))
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        cache = RoomAlertCache(db)
        refresh = RefreshAlerts(AlertRepository(api).asRefreshSource(), cache, clock)
        clock.advance(Duration.ofMinutes(5)) // proche de l'horodatage de la réponse réelle (12:04:46)
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    private suspend fun ReceiveTurbine<AlertsUiState>.awaitUntil(condition: (AlertsUiState) -> Boolean): AlertsUiState {
        while (true) awaitItem().let { if (condition(it)) return it }
    }

    @Test
    fun `reponse reelle - 201 couples en base, E4 en mode favoris puis en mode reseau`() = runBlocking {
        val file = TestResources.realData("/tmp/msg.json")
        assumeTrue("copie réelle absente", file != null)
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(file!!.readText()))
        val result = refresh(force = true)
        assertTrue(result.toString(), result is AlertRefreshResult.Refreshed)

        val stored = cache.observe().first().alerts
        assertEquals(201, stored.size)
        assertEquals(77, stored.map { it.id }.distinct().size)
        val active = stored.active(clock.instant())
        val widest = active.groupBy { it.id }.maxByOrNull { it.value.size }!!
        assertEquals(63, widest.value.size)

        val favoriteLine = widest.value.first().lineRef
        val favorites = FakeFavoriteRepository().also { it.add(NewFavorite("S1", favoriteLine, "0", "Arrêt", "x", "Dir")) }
        val viewModel = AlertsViewModel(favorites, cache, FakeLineDirectory(), refresh, clock)
        viewModel.uiState.test {
            val mine = awaitUntil { it.loaded && it.messages.isNotEmpty() }
            assertTrue(mine.groups.isEmpty())
            val expectedForLine = active.filter { it.lineRef == favoriteLine }.map { it.id }.distinct()
            assertEquals(expectedForLine.toSet(), mine.messages.map { it.alert.id }.toSet())
            assertEquals(expectedForLine.size, mine.messages.size) // une carte par message, pas une par couple
            assertTrue(mine.messages.all { it.lineCodes.size == 1 }) // seule la ligne favorite est listée

            viewModel.setShowAllLines(true)
            val network = awaitUntil { it.showAllLines && it.groups.isNotEmpty() }
            val multi = network.messages.first { it.alert.id == widest.key }
            assertEquals(63, multi.lineCodes.size)
            val cards = network.messages.size + network.groups.sumOf { it.alerts.size }
            val multiIds = active.groupBy { it.id }.filterValues { it.size >= 4 }.keys
            assertEquals(multiIds, network.messages.map { it.alert.id }.toSet())
            assertEquals(multiIds.size + active.count { it.id !in multiIds }, cards)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
