package dev.karmakat.tbmieux.widget

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.repository.RoomFavoriteRepository
import dev.karmakat.tbmieux.data.repository.RoomWidgetConfigRepository
import dev.karmakat.tbmieux.domain.AddFavoriteResult
import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.NewFavorite
import dev.karmakat.tbmieux.domain.StopDepartures
import dev.karmakat.tbmieux.testutil.TestClock
import dev.karmakat.tbmieux.testutil.TestWidgetDependencies
import dev.karmakat.tbmieux.testutil.WidgetTestApplication
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/**
 * Lecture complète widget -> cache (vraie base Room pour favoris et configuration) : ce que `provideGlance` compose.
 * Couvre le cycle de vie « supprimer un favori / annuler la suppression » sans perte de la configuration du widget.
 */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
@Config(application = WidgetTestApplication::class)
class WidgetLoadModelTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = context as WidgetTestApplication
    private val clock = TestClock()
    private lateinit var db: TbmDatabase
    private lateinit var base: TestWidgetDependencies
    private lateinit var favorites: RoomFavoriteRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, TbmDatabase::class.java).allowMainThreadQueries().build()
        favorites = RoomFavoriteRepository(db.favoriteDao())
        base = TestWidgetDependencies(clock = clock)
        val roomConfig = RoomWidgetConfigRepository(db.widgetConfigDao())
        app.deps = object : WidgetDependencies by base {
            override val favoriteRepository = favorites
            override val widgetConfig = roomConfig
        }
    }

    @After
    fun tearDown() = db.close()

    private fun addFavorite(stop: String = "S1") = runBlocking {
        (favorites.add(NewFavorite(stop, "L1", "0", "Manège", "1", "ARTIGUES")) as AddFavoriteResult.Added).id
    }

    private fun cacheDeparture(stop: String = "S1", ageSeconds: Long = 30, inMinutes: Long = 6) {
        val fetched = clock.instant().minusSeconds(ageSeconds)
        val at = clock.instant().plus(Duration.ofMinutes(inMinutes))
        base.departureCache.put(StopDepartures(stop, fetched, fetched, listOf(Departure("L1", "0", null, "J", at, at))))
    }

    private fun loadModels(appWidgetId: Int = 7) = runBlocking { TbmieuxWidget.loadModels(context, appWidgetId) }

    private fun load(appWidgetId: Int = 7) = loadModels(appWidgetId).compact

    @Test
    fun `widget non configure - invite a configurer`() {
        val model = load()
        assertEquals(WidgetTarget.Configure, model.target)
        assertEquals(7, model.appWidgetId)
    }

    @Test
    fun `widget configure - lit favori, cache et message`() {
        val id = addFavorite()
        runBlocking { RoomWidgetConfigRepository(db.widgetConfigDao()).setFavorites(7, listOf(id)) }
        cacheDeparture()
        val model = load()
        assertEquals("6 min", model.primaryText)
        assertEquals("Manège", model.stopName)
        assertEquals(WidgetTarget.Favorite(id), model.target)
        assertEquals(false, model.refreshing)
    }

    @Test
    fun `chaque widget affiche son propre favori`() {
        val a = addFavorite("S1")
        val b = addFavorite("S2")
        runBlocking {
            val config = RoomWidgetConfigRepository(db.widgetConfigDao())
            config.setFavorites(7, listOf(a))
            config.setFavorites(8, listOf(b))
        }
        cacheDeparture("S1", inMinutes = 3)
        cacheDeparture("S2", inMinutes = 9)
        assertEquals("3 min", load(7).primaryText)
        assertEquals("9 min", load(8).primaryText)
    }

    @Test
    fun `favori supprime - le widget passe a Aucun favori, annuler la suppression le retablit sans reconfigurer`() {
        val id = addFavorite()
        runBlocking { RoomWidgetConfigRepository(db.widgetConfigDao()).setFavorites(7, listOf(id)) }
        cacheDeparture()
        val removed = runBlocking { favorites.remove(id) }!!
        assertEquals(WidgetTarget.Configure, load().target)

        runBlocking { favorites.restore(removed) } // « Annuler » : même identifiant
        val model = load()
        assertEquals(WidgetTarget.Favorite(id), model.target)
        assertEquals("6 min", model.primaryText)
    }

    @Test
    fun `donnee de 6 min - heure de passage et mise a jour`() {
        val id = addFavorite()
        runBlocking { RoomWidgetConfigRepository(db.widgetConfigDao()).setFavorites(7, listOf(id)) }
        cacheDeparture(ageSeconds = 360, inMinutes = 10)
        val model = load()
        assertEquals("13:10", model.primaryText)
        assertEquals("màj 12:54", model.updatedText)
        assertTrue(model.updatedRequired)
    }

    @Test
    fun `l'indicateur d'actualisation recent apparait, perime disparait`() {
        base.widgetRefreshState.started = clock.instant().minusSeconds(5)
        assertTrue(load().refreshing)
        base.widgetRefreshState.started = clock.instant().minusSeconds(120)
        assertEquals(false, load().refreshing)
    }

    @Test
    fun `plusieurs favoris - la liste suit l'ordre configure et le compact montre le premier`() {
        val a = addFavorite("S1")
        val b = addFavorite("S2")
        val c = addFavorite("S3")
        runBlocking { RoomWidgetConfigRepository(db.widgetConfigDao()).setFavorites(7, listOf(c, a, b)) }
        cacheDeparture("S1", inMinutes = 3)
        cacheDeparture("S2", inMinutes = 9)
        cacheDeparture("S3", inMinutes = 5)
        val models = loadModels()
        assertEquals(listOf(c, a, b), models.list.rows.map { it.favoriteId })
        assertEquals(listOf("5 min"), models.list.rows[0].passages.take(1))
        assertEquals(WidgetTarget.Favorite(c), models.compact.target)
        assertEquals("màj 12:59", models.list.updatedText)
    }

    @Test
    fun `deux widgets de listes differentes avec les memes favoris`() {
        val a = addFavorite("S1")
        val b = addFavorite("S2")
        runBlocking {
            val config = RoomWidgetConfigRepository(db.widgetConfigDao())
            config.setFavorites(7, listOf(a, b))
            config.setFavorites(8, listOf(b))
        }
        cacheDeparture("S1")
        cacheDeparture("S2")
        assertEquals(listOf(a, b), loadModels(7).list.rows.map { it.favoriteId })
        assertEquals(listOf(b), loadModels(8).list.rows.map { it.favoriteId })
    }

    @Test
    fun `un favori supprime disparait de la liste, les autres restent`() {
        val a = addFavorite("S1")
        val b = addFavorite("S2")
        runBlocking { RoomWidgetConfigRepository(db.widgetConfigDao()).setFavorites(7, listOf(a, b)) }
        cacheDeparture("S1")
        cacheDeparture("S2")
        runBlocking { favorites.remove(a) }
        assertEquals(listOf(b), loadModels().list.rows.map { it.favoriteId })
    }
}
