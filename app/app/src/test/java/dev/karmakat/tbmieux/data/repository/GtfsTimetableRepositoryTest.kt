package dev.karmakat.tbmieux.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.GtfsPatternEntity
import dev.karmakat.tbmieux.data.db.GtfsPatternStopEntity
import dev.karmakat.tbmieux.data.db.GtfsRouteEntity
import dev.karmakat.tbmieux.data.db.GtfsServiceEntity
import dev.karmakat.tbmieux.data.db.GtfsStopEntity
import dev.karmakat.tbmieux.data.db.GtfsTimeProfileEntity
import dev.karmakat.tbmieux.data.db.GtfsTimetableRows
import dev.karmakat.tbmieux.data.db.GtfsTripEntity
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.gtfs.GtfsFormatException
import dev.karmakat.tbmieux.data.gtfs.TimeProfileCodec
import dev.karmakat.tbmieux.testutil.GtfsSample
import dev.karmakat.tbmieux.testutil.TestClock
import java.io.File
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

/** Horaires théoriques : lecture de Room, jour de service, ré-import d'une base de la version précédente. Serveur local seulement. */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class GtfsTimetableRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var db: TbmDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var repo: GtfsRepository
    private lateinit var timetable: GtfsTimetableRepository
    private val clock = TestClock()

    private val blancherie = "bordeaux:StopPoint:BP:7553:LOC"
    private val line1 = "bordeaux:Line:01:LOC"

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TbmDatabase::class.java)
            .allowMainThreadQueries().build()
        scope = CoroutineScope(Dispatchers.IO)
        repo = GtfsRepository(
            client = TbmApiFactory.createGtfsOkHttpClient("TBMieux/test"),
            dao = db.gtfsDao(),
            dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(tmp.root, "gtfs.preferences_pb") }),
            clock = clock,
            cacheDir = tmp.newFolder(),
            url = server.url("/gtfs.zip").toString(),
            embedded = { GtfsSample.files() },
        )
        timetable = GtfsTimetableRepository(db.gtfsDao())
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        server.shutdown()
    }

    private fun zipResponse() = MockResponse().setBody(Buffer().write(GtfsSample.zip())).setHeader("ETag", "\"v1\"")

    private fun hhmm(seconds: Int) = "%02d:%02d".format(seconds / 3600, seconds / 60 % 60)

    @Test
    fun `sans GTFS ou avec un GTFS sans horaires - rien n'est disponible, sans erreur`() = runBlocking {
        assertFalse(timetable.isAvailable())
        assertEquals(emptyList<Any>(), timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2026, 12, 16)))
        assertNull(timetable.course(1, null))
    }

    @Test
    fun `mercredi 16 decembre - les passages du service ineobus 16 a Blancherie`() = runBlocking {
        repo.loadEmbeddedIfEmpty()
        assertTrue(timetable.isAvailable())
        val passages = timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2026, 12, 16))
        assertEquals(listOf("05:00", "05:30", "05:50"), passages.map { hhmm(it.secondsOfDay) })
        assertTrue(passages.all { it.terminus == "Beaudésert" })
        assertEquals(passages.map { it.secondsOfDay }.sorted(), passages.map { it.secondsOfDay })
        // Le mardi (autre service) et le jeudi donnent d'autres courses, le dimanche aucune de ce service.
        assertEquals(3, timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2026, 12, 15)).size)
        assertEquals(emptyList<Any>(), timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2026, 12, 20)))
    }

    @Test
    fun `le sens, la ligne et l'arret filtrent les passages`() = runBlocking {
        repo.loadEmbeddedIfEmpty()
        val date = LocalDate.of(2026, 12, 16)
        assertEquals(emptyList<Any>(), timetable.passagesOn(blancherie, line1, "1", date).filter { it.terminus == "Beaudésert" })
        assertEquals(emptyList<Any>(), timetable.passagesOn(blancherie, "bordeaux:Line:34:LOC", "0", date))
        assertEquals(emptyList<Any>(), timetable.passagesOn("bordeaux:StopPoint:BP:nope:LOC", line1, "0", date))
    }

    @Test
    fun `le samedi, le service du samedi circule et les exceptions retirent un service`() = runBlocking {
        repo.loadEmbeddedIfEmpty()
        val saturday = timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2027, 1, 2))
        assertTrue(saturday.isNotEmpty())
        // Lundi 15 février 2027 : service Lun-Mer retiré par calendar_dates.
        assertEquals(emptyList<Any>(), timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2027, 2, 15)))
        assertTrue(timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2027, 2, 8)).isNotEmpty())
    }

    @Test
    fun `sequences d'arrets du couple - ordre des quais de la course, base vide ou couple inconnu sans erreur`() = runBlocking {
        assertEquals(emptyList<Any>(), timetable.stopSequences(line1, "0"))
        repo.loadEmbeddedIfEmpty()
        val sequences = timetable.stopSequences(line1, "0")
        assertTrue(sequences.isNotEmpty())
        val longest = sequences.maxBy { it.size }
        assertEquals(51, longest.size)
        // Ordre de la course : 9829 puis 7553 (Blancherie) puis 6829.
        assertEquals(listOf("bordeaux:StopPoint:BP:9829:LOC", blancherie, "bordeaux:StopPoint:BP:6829:LOC"), longest.take(3))
        val after = dev.karmakat.tbmieux.domain.stopsAfter(sequences, blancherie)
        assertTrue("bordeaux:StopPoint:BP:6829:LOC" in after)
        assertFalse("bordeaux:StopPoint:BP:9829:LOC" in after)
        assertFalse(blancherie in after)
        assertEquals(emptyList<Any>(), timetable.stopSequences("bordeaux:Line:ZZ:LOC", "0"))
        assertEquals(emptyList<Any>(), timetable.stopSequences(line1, "9"))
    }

    @Test
    fun `le detail d'une course liste ses arrets dans l'ordre avec leurs heures et l'arret de montee`() = runBlocking {
        repo.loadEmbeddedIfEmpty()
        val first = timetable.passagesOn(blancherie, line1, "0", LocalDate.of(2026, 12, 16)).first()
        val course = timetable.course(first.tripId, first.stopIndex)!!
        assertEquals(line1, course.lineRef)
        assertEquals("0", course.directionRef)
        assertEquals(51, course.stops.size)
        assertEquals(1, course.boardingIndex)
        assertEquals("Blancherie", course.boarding!!.name)
        assertEquals("05:00", hhmm(course.boarding!!.seconds))
        assertEquals("05:01", hhmm(course.stops[2].seconds))
        assertEquals("Beaudésert", course.terminus)
        assertEquals("05:57", hhmm(course.stops.last().seconds))
        assertEquals(course.stops.map { it.seconds }.sorted(), course.stops.map { it.seconds })
        assertNotNull(course.stops[1].latitude)
        // Course disparue (GTFS remplacé) : null, jamais d'exception ; indice de montée invalide ignoré.
        assertNull(timetable.course(999_999, 0))
        assertNull(timetable.course(first.tripId, 999)!!.boardingIndex)
    }

    @Test
    fun `un service de nuit est rattache a son jour - 25h10 apparait a 1h10 le lendemain`() = runBlocking {
        val route = GtfsRouteEntity(line1, "01", "1", null, null, 3)
        val stops = listOf("A", "B", "C", "D").map { GtfsStopEntity("bordeaux:StopPoint:BP:$it:LOC", null, "Arrêt $it", 44.8, -0.6, 0, 0) }
        val offsets = TimeProfileCodec.encode(intArrayOf(0, 15 * 60, 80 * 60, 90 * 60))
        db.gtfsDao().replaceAll(
            listOf(route), stops, emptyList(),
            GtfsTimetableRows(
                services = listOf(GtfsServiceEntity(0, "tous", 0b1111111, 20261201, 20261231)),
                serviceDates = emptyList(),
                patterns = listOf(GtfsPatternEntity(0, line1, "0", 4, "Arrêt D")),
                patternStops = stops.mapIndexed { i, s -> GtfsPatternStopEntity(0, i, s.stopRef) },
                profiles = listOf(GtfsTimeProfileEntity(0, 0, offsets)),
                // Départ à 23:50 de A ; B à 00:05 (24:05) ; C à 01:10 (25:10).
                trips = listOf(GtfsTripEntity(0, 0, 0, 0, 23 * 3600 + 50 * 60)),
            ),
        )
        val d16 = LocalDate.of(2026, 12, 16)
        assertEquals(listOf("23:50"), timetable.passagesOn("bordeaux:StopPoint:BP:A:LOC", line1, "0", d16).map { hhmm(it.secondsOfDay) })
        // À B : le 16 il n'y a PAS 24:05 ; à 00:05 le 16 on voit la course du service du 15, et le 17 celle du 16.
        assertEquals(listOf("00:05"), timetable.passagesOn("bordeaux:StopPoint:BP:B:LOC", line1, "0", d16).map { hhmm(it.secondsOfDay) })
        val c17 = timetable.passagesOn("bordeaux:StopPoint:BP:C:LOC", line1, "0", d16.plusDays(1))
        assertEquals(listOf("01:10"), c17.map { hhmm(it.secondsOfDay) })
        // Le 1er jour de validité (1er décembre), la veille (30 novembre) n'a pas de service : pas de passage de nuit le 1er à 01:10.
        assertEquals(
            emptyList<Any>(),
            timetable.passagesOn("bordeaux:StopPoint:BP:C:LOC", line1, "0", LocalDate.of(2026, 12, 1)).filter { it.secondsOfDay < 6 * 3600 },
        )
        // Le détail de la course garde les heures de service, au-delà de 24 h.
        val course = timetable.course(0, 2)!!
        assertEquals(25 * 3600 + 10 * 60, course.stops[2].seconds)
    }

    private suspend fun seedNightLine(): List<String> {
        val route = GtfsRouteEntity(line1, "01", "1", null, null, 3)
        val stops = listOf("A", "B", "C").map { GtfsStopEntity("bordeaux:StopPoint:BP:$it:LOC", null, "Arrêt $it", 44.8, -0.6, 0, 0) }
        // Départ de A à 23:00 ; B à 27:10 (4 h 10 plus tard) ; C, le terminus, à 27:40.
        val offsets = TimeProfileCodec.encode(intArrayOf(0, 4 * 3600 + 10 * 60, 4 * 3600 + 40 * 60))
        db.gtfsDao().replaceAll(
            listOf(route), stops, emptyList(),
            GtfsTimetableRows(
                services = listOf(GtfsServiceEntity(0, "tous", 0b1111111, 20260301, 20261231)),
                serviceDates = emptyList(),
                patterns = listOf(GtfsPatternEntity(0, line1, "0", 3, "Arrêt C")),
                patternStops = stops.mapIndexed { i, s -> GtfsPatternStopEntity(0, i, s.stopRef) },
                profiles = listOf(GtfsTimeProfileEntity(0, 0, offsets)),
                trips = listOf(GtfsTripEntity(0, 0, 0, 0, 23 * 3600)),
            ),
        )
        return stops.map { it.stopRef }
    }

    @Test
    fun `le service de la veille suit midi moins 12 h - changement d'heure du 29 mars 2026`() = runBlocking {
        val (_, b, _) = seedNightLine()
        suspend fun at(d: LocalDate) = timetable.passagesOn(b, line1, "0", d).map { hhmm(it.secondsOfDay) }
        // Jour ordinaire (veille le 27, jour de 24 h) : 27:10 devient 03:10.
        assertEquals(listOf("03:10"), at(LocalDate.of(2026, 3, 28)))
        // Le 29 mars (23 h, saut de 02:00 à 03:00) : 27:10 après minuit du 28 tombe à 04:10 à l'horloge murale.
        assertEquals(listOf("04:10"), at(LocalDate.of(2026, 3, 29)))
        // Le 30 mars : le service du 29 part de « midi moins 12 h » = 23:00 le 28, donc 27:10 = 03:10 (heure d'été).
        assertEquals(listOf("03:10"), at(LocalDate.of(2026, 3, 30)))
    }

    @Test
    fun `le service de la veille suit midi moins 12 h - changement d'heure du 25 octobre 2026`() = runBlocking {
        val (_, b, _) = seedNightLine()
        suspend fun at(d: LocalDate) = timetable.passagesOn(b, line1, "0", d).map { hhmm(it.secondsOfDay) }
        assertEquals(listOf("03:10"), at(LocalDate.of(2026, 10, 24)))
        // Le 25 octobre (25 h, retour de 03:00 à 02:00) : 27:10 après minuit du 24 tombe à 02:10 (heure d'hiver).
        assertEquals(listOf("02:10"), at(LocalDate.of(2026, 10, 25)))
        // Le 26 : le service du 25 (jour de 25 h) part de « midi moins 12 h » = 01:00 le 25, donc 27:10 = 03:10 le 26.
        assertEquals(listOf("03:10"), at(LocalDate.of(2026, 10, 26)))
        assertEquals(listOf("03:10"), at(LocalDate.of(2026, 10, 27)))
    }

    @Test
    fun `une course qui termine a l'arret n'est pas un passage`() = runBlocking {
        val (a, b, c) = seedNightLine()
        val d = LocalDate.of(2026, 12, 16)
        assertEquals(listOf("23:00"), timetable.passagesOn(a, line1, "0", d).map { hhmm(it.secondsOfDay) })
        assertEquals(1, timetable.passagesOn(b, line1, "0", d.plusDays(1)).size)
        assertEquals("terminus : aucun passage", emptyList<Any>(), timetable.passagesOn(c, line1, "0", d.plusDays(1)))
        assertEquals(emptyList<Any>(), db.gtfsDao().tripsAt(c, line1, "0", listOf(0)))
    }

    @Test
    fun `l'extrait embarque est signale comme partiel`() = runBlocking {
        val partial = GtfsTimetableRepository(db.gtfsDao(), isEmbedded = { repo.source() == GtfsRepository.SOURCE_EMBEDDED })
        assertFalse(partial.isPartial())
        repo.loadEmbeddedIfEmpty()
        assertTrue(partial.isPartial())
        server.enqueue(zipResponse())
        repo.refresh()
        assertFalse("GTFS complet du réseau", partial.isPartial())
    }

    // --- Base de la version précédente (C1) : ré-import des horaires -----------------------------------------------------

    private suspend fun seedC1Database() {
        // Un GTFS de C1 : lignes, arrêts et tracés, mais aucune table d'horaires.
        val data = dev.karmakat.tbmieux.data.gtfs.GtfsParser().parse(GtfsSample.files())
        db.gtfsDao().replaceAll(
            routes = data.routes.map { GtfsRouteEntity(it.lineRef, it.routeId, it.shortName, it.colorHex, it.textColorHex, it.routeType) },
            stops = data.stops.map { GtfsStopEntity(it.stopRef, it.parentRef, it.name, it.latitude, it.longitude, it.locationType, it.wheelchair.code) },
            shapes = data.shapes.map { dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity(it.lineRef, it.directionRef, it.headsign, it.pointCount, it.polyline) },
        )
    }

    @Test
    fun `une base de C1 sans horaires declenche un re-import sans requete conditionnelle, meme apres une tentative recente`() = runBlocking {
        // Premier import complet puis simulation de la mise à jour de l'application : les tables d'horaires sont vides.
        server.enqueue(zipResponse())
        repo.refresh()
        db.openHelper.writableDatabase.execSQL("DELETE FROM gtfs_trip")
        assertEquals(0, db.gtfsDao().countTrips())
        assertFalse("sans horaires mais tentative de moins de 6 h : pas de boucle", repo.needsRefresh())
        clock.advance(Duration.ofHours(7))
        assertTrue("sans horaires : ré-import dû malgré la tentative d'il y a moins d'un jour", repo.needsRefresh())
        server.enqueue(zipResponse())
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
        server.takeRequest()
        val request = server.takeRequest()
        assertNull("pas de requête conditionnelle : un 304 laisserait les horaires absents", request.getHeader("If-None-Match"))
        assertTrue(db.gtfsDao().countTrips() > 0)
        assertFalse("horaires présents : une tentative par jour", repo.needsRefresh())
    }

    @Test
    fun `base de C1 - le re-import est plafonne par jour et un echec garde le GTFS de C1`() = runBlocking {
        seedC1Database()
        assertEquals(0, db.gtfsDao().countTrips())
        val routesBefore = db.gtfsDao().countRoutes()
        repeat(3) {
            assertTrue(repo.needsRefresh())
            server.enqueue(MockResponse().setBody("<html>erreur</html>"))
            assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
            assertFalse("une seule tentative réseau par 6 h sans horaires", repo.needsRefresh())
            assertEquals(GtfsRefreshOutcome.Skipped, repo.refresh())
            clock.advance(Duration.ofHours(6).plusMinutes(1))
        }
        assertEquals(3, server.requestCount)
        // Les échecs n'ont rien vidé : couleurs, arrêts et tracés de C1 restent utilisables.
        assertEquals(routesBefore, db.gtfsDao().countRoutes())
        assertTrue(db.gtfsDao().countQuays() > 100)
        assertEquals("00B1EB", repo.routeColors().getValue(line1).backgroundHex)
        assertTrue(repo.needsRefresh())
    }

    @Test
    fun `une archive sans horaires est refusee et le cache est conserve`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val trips = db.gtfsDao().countTrips()
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setBody(Buffer().write(GtfsSample.zip(mapOf("stop_times.txt" to null)))))
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        assertEquals(trips, db.gtfsDao().countTrips())
        assertTrue(timetable.isAvailable())
    }

    @Test
    fun `une baisse saisonniere du nombre de courses est acceptee et comptee, un effondrement est refuse`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val before = db.gtfsDao().countTrips()
        // Moitié des courses (vacances) : plausible.
        val lines = GtfsSample.text("stop_times.txt").lines().filter { it.isNotBlank() }
        val tripIds = lines.drop(1).map { it.substringBefore(',') }.distinct()
        val keep = tripIds.take(tripIds.size / 2).toSet()
        val half = (listOf(lines.first()) + lines.drop(1).filter { it.substringBefore(',') in keep }).joinToString("\n")
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setBody(Buffer().write(GtfsSample.zip(mapOf("stop_times.txt" to half)))).setHeader("ETag", "\"v2\""))
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
        val after = db.gtfsDao().countTrips()
        assertTrue("moins de courses mais pas de rejet ($after/$before)", after in 1 until before)
        // Plus de la moitié de courses écartées (trips.txt absent de stop_times) : comptées, sans exception.
        assertTrue(repo.lastSkippedTrips >= 0)
        // Une seule course sur ~31 (moins de 20 %) : tronqué, cache conservé.
        val one = (listOf(lines.first()) + lines.drop(1).filter { it.substringBefore(',') == tripIds.first() }).joinToString("\n")
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setBody(Buffer().write(GtfsSample.zip(mapOf("stop_times.txt" to one)))))
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        assertEquals(after, db.gtfsDao().countTrips())
    }

    @Test
    fun `les courses de stop_times absentes de trips sont comptees comme ecartees sans planter`() = runBlocking {
        val extra = GtfsSample.text("stop_times.txt").trimEnd() + "\nfantome,05:00:00,05:00:00,7553,1\nfantome,05:05:00,05:05:00,9829,2\n"
        server.enqueue(MockResponse().setBody(Buffer().write(GtfsSample.zip(mapOf("stop_times.txt" to extra)))))
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
        assertEquals(1, repo.lastSkippedTrips)
    }

    @Test
    fun `une archive aux horaires tronques est refusee, un remplacement complet est accepte`() = runBlocking {
        server.enqueue(zipResponse())
        repo.refresh()
        val before = db.gtfsDao().countTrips()
        clock.advance(Duration.ofDays(2))
        val few = GtfsSample.text("stop_times.txt").lines().take(60).joinToString("\n")
        server.enqueue(MockResponse().setBody(Buffer().write(GtfsSample.zip(mapOf("stop_times.txt" to few)))).setHeader("ETag", "\"v2\""))
        assertThrows(GtfsFormatException::class.java) { runBlocking { repo.refresh() } }
        assertEquals("cache conservé", before, db.gtfsDao().countTrips())
        clock.advance(Duration.ofDays(2))
        server.enqueue(MockResponse().setBody(Buffer().write(GtfsSample.zip())).setHeader("ETag", "\"v3\""))
        assertEquals(GtfsRefreshOutcome.Updated, repo.refresh())
        assertEquals(before, db.gtfsDao().countTrips())
    }
}
