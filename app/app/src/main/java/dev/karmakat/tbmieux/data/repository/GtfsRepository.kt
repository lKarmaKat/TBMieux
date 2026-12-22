package dev.karmakat.tbmieux.data.repository

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.karmakat.tbmieux.data.db.GtfsDao
import dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity
import dev.karmakat.tbmieux.data.db.GtfsRouteEntity
import dev.karmakat.tbmieux.data.db.GtfsPatternEntity
import dev.karmakat.tbmieux.data.db.GtfsPatternStopEntity
import dev.karmakat.tbmieux.data.db.GtfsServiceDateEntity
import dev.karmakat.tbmieux.data.db.GtfsServiceEntity
import dev.karmakat.tbmieux.data.db.GtfsStopEntity
import dev.karmakat.tbmieux.data.db.GtfsTimeProfileEntity
import dev.karmakat.tbmieux.data.db.GtfsTimetableRows
import dev.karmakat.tbmieux.data.db.GtfsTripEntity
import dev.karmakat.tbmieux.data.gtfs.GtfsFiles
import dev.karmakat.tbmieux.data.gtfs.GtfsFormatException
import dev.karmakat.tbmieux.data.gtfs.GtfsParser
import dev.karmakat.tbmieux.data.gtfs.PolylineCodec
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.GtfsData
import dev.karmakat.tbmieux.domain.GtfsLookup
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.LineMode
import dev.karmakat.tbmieux.domain.lineModeOfRouteType
import dev.karmakat.tbmieux.domain.Wheelchair
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Flux GTFS statique TBM (clé open data publique de la documentation, aucun secret). */
const val TBM_GTFS_URL = "https://bdx.mecatran.com/utw/ws/gtfsfeed/static/bordeaux?apiKey=opendata-bordeaux-metropole-flux-gtfs-rt"

enum class GtfsRefreshOutcome {
    /** Moins d'un jour depuis la dernière tentative : aucune requête. */
    Skipped,

    /** Le serveur a répondu 304 : les données stockées sont à jour. */
    NotModified,

    /** Nouveau GTFS validé et stocké. */
    Updated,
}

/**
 * GTFS statique : téléchargement (au plus une vérification par jour, requête conditionnelle ETag / Last-Modified), import en flux,
 * validation, remplacement transactionnel. **Une réponse invalide ne vide jamais le cache** : toute erreur est levée avant la
 * moindre écriture, et l'écriture est une seule transaction Room.
 */
class GtfsRepository(
    private val client: OkHttpClient,
    private val dao: GtfsDao,
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock,
    private val cacheDir: File,
    private val url: String = TBM_GTFS_URL,
    /** Extrait embarqué (assets) : repli si le téléchargement est impossible. */
    private val embedded: (() -> GtfsFiles?)? = null,
    private val parser: GtfsParser = GtfsParser(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : GtfsLookup {

    /** Vrai si aucun GTFS n'est stocké. */
    suspend fun isEmpty(): Boolean = withContext(ioDispatcher) { dao.countRoutes() == 0 || dao.countQuays() == 0 }

    /** Courses écartées (sans heure exploitable, sans service...) par le dernier import réseau : diagnostic, jamais bloquant. */
    @Volatile
    var lastSkippedTrips: Int = 0
        private set

    /** Origine des données stockées : « network », « embedded » ou `null` si rien. */
    suspend fun source(): String? = dataStore.data.first()[SOURCE_KEY]

    /**
     * Vrai si une tentative de téléchargement est permise : toute tentative (réussie ou non : échec réseau, HTTP, réponse invalide,
     * coupure) est horodatée, et une tentative de moins de 24 h la rend fausse. Seule exception : aucune donnée du tout, où l'on
     * réessaie, dans la limite de [MAX_EMPTY_ATTEMPTS_PER_DAY] tentatives par fenêtre de 24 h.
     */
    suspend fun needsRefresh(): Boolean = attemptAllowed(dataStore.data.first(), isEmpty(), noTimetable(), clock.instant())

    /**
     * Vrai si le GTFS stocké n'a pas d'horaires : base de la version précédente (C1, migration 7 vers 8) ou extrait sans `stop_times`.
     * Le GTFS doit alors être ré-importé même si la dernière tentative date de moins d'un jour, sans requête conditionnelle (un 304
     * laisserait les horaires absents), mais au plus une tentative réseau toutes les [NO_TIMETABLE_INTERVAL] (jamais de boucle).
     */
    private suspend fun noTimetable(): Boolean = dao.countTrips() == 0

    private fun attemptAllowed(prefs: Preferences, empty: Boolean, noTimetable: Boolean, now: Instant): Boolean {
        val last = prefs[LAST_CHECK_KEY]?.let(Instant::ofEpochMilli)
        if (!empty && noTimetable) return last == null || now < last || Duration.between(last, now) >= NO_TIMETABLE_INTERVAL
        if (empty) {
            val windowStart = prefs[WINDOW_START_KEY]?.let(Instant::ofEpochMilli) ?: return true
            if (Duration.between(windowStart, now) >= CHECK_INTERVAL) return true
            return (prefs[WINDOW_COUNT_KEY] ?: 0) < MAX_EMPTY_ATTEMPTS_PER_DAY
        }
        return last == null || Duration.between(last, now) >= CHECK_INTERVAL
    }

    /** Horodate une tentative (en gardant ETag / Last-Modified) ; la fenêtre de 24 h sert au plafond sans données. */
    private suspend fun recordAttempt(extra: (androidx.datastore.preferences.core.MutablePreferences) -> Unit = {}) {
        val now = clock.millis()
        dataStore.edit {
            val start = it[WINDOW_START_KEY]
            if (start == null || now - start >= CHECK_INTERVAL.toMillis() || now < start) {
                it[WINDOW_START_KEY] = now
                it[WINDOW_COUNT_KEY] = 1
            } else {
                it[WINDOW_COUNT_KEY] = (it[WINDOW_COUNT_KEY] ?: 0) + 1
            }
            it[LAST_CHECK_KEY] = now
            extra(it)
        }
    }

    /**
     * Vérifie puis, si besoin, télécharge et remplace le GTFS.
     * @param force ignore le plafond (action explicite).
     * @throws GtfsFormatException réponse invalide : rien n'a été écrit.
     * @throws IOException erreur réseau ou HTTP : rien n'a été écrit.
     */
    suspend fun refresh(force: Boolean = false): GtfsRefreshOutcome = withContext(ioDispatcher) {
        val prefs = dataStore.data.first()
        val empty = dao.countRoutes() == 0 || dao.countQuays() == 0
        // Sans horaires (base de C1) : pas de requête conditionnelle (un 304 laisserait la base sans horaires) et une tentative par 6 h.
        val noTimetable = !empty && noTimetable()
        val incomplete = empty || noTimetable
        if (!force && !attemptAllowed(prefs, empty, noTimetable, clock.instant())) return@withContext GtfsRefreshOutcome.Skipped
        val request = Request.Builder().url(url).header("Accept", "application/zip, */*").apply {
            // Requête conditionnelle seulement si on a déjà des données complètes issues du réseau (sinon un 304 laisserait la base vide).
            if (!incomplete && prefs[SOURCE_KEY] == SOURCE_NETWORK) {
                prefs[ETAG_KEY]?.let { header("If-None-Match", it) }
                prefs[LAST_MODIFIED_KEY]?.let { header("If-Modified-Since", it) }
            }
        }.build()
        val temp = File.createTempFile("gtfs", ".zip", cacheDir)
        try {
            // Bloquant : interruptible, donc annulé avec la coroutine (l'appel OkHttp est annulé dans `download`).
            val download = try {
                runInterruptible { download(request, temp) }
            } catch (e: IOException) {
                // L'interruption d'une lecture OkHttp est une InterruptedIOException : si la coroutine est annulée, c'est une annulation.
                currentCoroutineContext().ensureActive()
                throw e
            }
            if (download == null) {
                recordAttempt()
                return@withContext GtfsRefreshOutcome.NotModified
            }
            val (etag, lastModified) = download
            currentCoroutineContext().ensureActive()
            // Accès direct à l'archive locale : `stop_times.txt` (200 Mo) est lu en flux, jamais en entier en mémoire.
            val data = parser.parseZipFile(temp)
            GtfsParser.validate(data)
            lastSkippedTrips = data.timetable.skippedTrips
            if (lastSkippedTrips > 0) Log.w(TAG, "GTFS : ${lastSkippedTrips} course(s) écartée(s) de stop_times.txt")
            // Seuil de plausibilité : une archive tronquée mais non vide ne doit pas écraser un cache sain issu du réseau.
            if (!empty && prefs[SOURCE_KEY] == SOURCE_NETWORK) checkPlausible(data, checkTrips = !incomplete)
            currentCoroutineContext().ensureActive()
            store(data)
            recordAttempt {
                it[SOURCE_KEY] = SOURCE_NETWORK
                if (etag != null) it[ETAG_KEY] = etag else it.remove(ETAG_KEY)
                if (lastModified != null) it[LAST_MODIFIED_KEY] = lastModified else it.remove(LAST_MODIFIED_KEY)
            }
            GtfsRefreshOutcome.Updated
        } catch (e: CancellationException) {
            // Une annulation n'est pas une tentative échouée : elle n'est jamais comptée, jamais avalée.
            throw e
        } catch (e: Exception) {
            // Échec (réseau, HTTP, réponse invalide, coupure, base) : la tentative est horodatée, ETag et cache restent intacts.
            withContext(NonCancellable) { runCatching { recordAttempt() } }
            throw e
        } finally {
            temp.delete()
        }
    }

    /**
     * Repli : importe l'extrait embarqué quand rien n'est stocké. Sans effet si des données existent déjà.
     * @return vrai si l'extrait a été importé.
     */
    suspend fun loadEmbeddedIfEmpty(): Boolean = withContext(ioDispatcher) {
        if (dao.countRoutes() > 0 && dao.countQuays() > 0) return@withContext false
        val files = embedded?.invoke() ?: return@withContext false
        val data = try {
            parser.parse(files).also { GtfsParser.validate(it) }
        } catch (e: GtfsFormatException) {
            return@withContext false
        }
        // Re-vérifie « vide » dans la transaction : un téléchargement concurrent ne doit jamais être écrasé par l'extrait.
        val written = dao.replaceAllIfEmpty(
            routes = data.routes.map { GtfsRouteEntity(it.lineRef, it.routeId, it.shortName, it.colorHex, it.textColorHex, it.routeType) },
            stops = data.stops.map {
                GtfsStopEntity(it.stopRef, it.parentRef, it.name, it.latitude, it.longitude, it.locationType, it.wheelchair.code)
            },
            shapes = data.shapes.map { GtfsLineShapeEntity(it.lineRef, it.directionRef, it.headsign, it.pointCount, it.polyline) },
            timetable = timetableRows(data),
        )
        // La date de tentative n'est PAS posée : un vrai téléchargement reste dû.
        if (written) dataStore.edit { it[SOURCE_KEY] = SOURCE_EMBEDDED }
        written
    }

    /** Télécharge dans [target] ; renvoie (ETag, Last-Modified), ou `null` pour un 304. Bloquant. */
    private fun download(request: Request, target: File): Pair<String?, String?>? {
        val call = client.newCall(request)
        try {
            call.execute().use { response ->
                if (response.code == 304) return null
                if (!response.isSuccessful) throw IOException("GTFS : réponse HTTP ${response.code}")
                val body = response.body ?: throw GtfsFormatException("GTFS : réponse sans corps")
                var total = 0L
                body.byteStream().use { input ->
                    target.outputStream().buffered().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > MAX_DOWNLOAD_BYTES) throw GtfsFormatException("GTFS : archive trop volumineuse")
                            out.write(buffer, 0, n)
                        }
                    }
                }
                return response.header("ETag") to response.header("Last-Modified")
            }
        } catch (e: InterruptedIOException) {
            call.cancel()
            throw e
        }
    }

    private suspend fun checkPlausible(data: GtfsData, checkTrips: Boolean) {
        // Le nombre de courses varie avec les saisons (vacances, été) : seul un effondrement (moins de 20 % ou aucune course) est refusé.
        val trips = dao.countTrips()
        val incomingTrips = data.timetable.trips.size
        if (checkTrips && trips > 0 && (incomingTrips <= 0 || incomingTrips < trips * MIN_TRIPS_RATIO)) {
            throw GtfsFormatException("GTFS tronqué (courses $incomingTrips/$trips)")
        }
        val routes = dao.countRoutes()
        val quays = dao.countQuays()
        val traced = dao.countTracedShapes()
        if (!ReferentielRepository.isPlausibleUpdate(routes, data.routes.size) ||
            !ReferentielRepository.isPlausibleUpdate(quays, data.stops.count { it.locationType == 0 }) ||
            !ReferentielRepository.isPlausibleUpdate(traced, data.tracedShapeCount)
        ) {
            throw GtfsFormatException(
                "GTFS tronqué (lignes ${data.routes.size}/$routes, arrêts ${data.stops.count { it.locationType == 0 }}/$quays, " +
                    "tracés ${data.tracedShapeCount}/$traced)",
            )
        }
    }

    private suspend fun store(data: GtfsData) {
        dao.replaceAll(
            routes = data.routes.map { GtfsRouteEntity(it.lineRef, it.routeId, it.shortName, it.colorHex, it.textColorHex, it.routeType) },
            stops = data.stops.map {
                GtfsStopEntity(it.stopRef, it.parentRef, it.name, it.latitude, it.longitude, it.locationType, it.wheelchair.code)
            },
            shapes = data.shapes.map { GtfsLineShapeEntity(it.lineRef, it.directionRef, it.headsign, it.pointCount, it.polyline) },
            timetable = timetableRows(data),
        )
    }

    // --- Lecture ------------------------------------------------------------------------------------------------

    override suspend fun routeColors(): Map<String, RouteColors> = withContext(ioDispatcher) {
        dao.allRoutes().associate { it.lineRef to RouteColors(it.color, it.textColor, it.routeType) }
    }

    override fun changes(): kotlinx.coroutines.flow.Flow<Unit> = dao.observeGtfsRows().map { }

    override suspend fun lineModes(): Map<String, LineMode> = withContext(ioDispatcher) {
        dao.allRoutes().mapNotNull { route -> lineModeOfRouteType(route.routeType)?.let { route.shortName to it } }.toMap()
    }

    override suspend fun shape(lineRef: String, directionRef: String): List<GeoPoint> = withContext(ioDispatcher) {
        dao.shape(lineRef, directionRef)?.polyline?.takeIf { it.isNotEmpty() }?.let(PolylineCodec::decode).orEmpty()
    }

    override suspend fun headsign(lineRef: String, directionRef: String): String? = withContext(ioDispatcher) {
        dao.shape(lineRef, directionRef)?.headsign
    }

    override suspend fun wheelchair(stopPointRef: String): Wheelchair = withContext(ioDispatcher) {
        dao.stops(listOf(stopPointRef)).firstOrNull()?.let { Wheelchair.of(it.wheelchair) } ?: Wheelchair.Unknown
    }

    companion object {
        /** Passe du modèle compact aux lignes Room (les identifiants sont les positions dans les listes). */
        internal fun timetableRows(data: GtfsData): GtfsTimetableRows {
            val t = data.timetable
            return GtfsTimetableRows(
                services = t.services.mapIndexed { i, s -> GtfsServiceEntity(i, s.serviceId, s.weekdays, s.startDate, s.endDate) },
                serviceDates = t.serviceDates.map { GtfsServiceDateEntity(it.serviceNum, it.date, it.added) },
                patterns = t.patterns.mapIndexed { i, p -> GtfsPatternEntity(i, p.lineRef, p.directionRef, p.stopRefs.size, p.lastStopName) },
                patternStops = t.patterns.flatMapIndexed { i, p -> p.stopRefs.mapIndexed { idx, ref -> GtfsPatternStopEntity(i, idx, ref) } },
                profiles = t.profiles.mapIndexed { i, p -> GtfsTimeProfileEntity(i, p.patternId, p.offsets) },
                trips = t.trips.mapIndexed { i, r -> GtfsTripEntity(i, r.serviceNum, r.patternId, r.profileId, r.startSeconds) },
            )
        }

        /** Une archive dont le nombre de courses tombe sous cette part du stock est tronquée (variation saisonnière tolérée). */
        const val MIN_TRIPS_RATIO = 0.2

        /** Base sans horaires (C1 ou extrait embarqué) : une tentative réseau au plus par cet intervalle. */
        val NO_TIMETABLE_INTERVAL: Duration = Duration.ofHours(6)

        /** Sans aucune donnée stockée : tentatives permises par fenêtre de 24 h. */
        const val MAX_EMPTY_ATTEMPTS_PER_DAY = 4

        /** Une tentative de téléchargement au plus par jour (specs/09 §5), échec compris. */
        val CHECK_INTERVAL: Duration = Duration.ofDays(1)

        /** Garde-fou : le GTFS TBM pèse ~23 Mo ; au-delà de 150 Mo on abandonne. */
        const val MAX_DOWNLOAD_BYTES = 150L * 1024 * 1024

        private const val TAG = "GtfsRepository"

        const val SOURCE_NETWORK = "network"
        const val SOURCE_EMBEDDED = "embedded"

        private val ETAG_KEY = stringPreferencesKey("gtfs_etag")
        private val LAST_MODIFIED_KEY = stringPreferencesKey("gtfs_last_modified")
        private val LAST_CHECK_KEY = longPreferencesKey("gtfs_last_check_epoch_ms")
        private val WINDOW_START_KEY = longPreferencesKey("gtfs_attempt_window_start_epoch_ms")
        private val WINDOW_COUNT_KEY = intPreferencesKey("gtfs_attempt_window_count")
        private val SOURCE_KEY = stringPreferencesKey("gtfs_source")
    }
}
