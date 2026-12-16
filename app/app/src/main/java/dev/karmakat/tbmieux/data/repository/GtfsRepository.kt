package dev.karmakat.tbmieux.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.karmakat.tbmieux.data.db.GtfsDao
import dev.karmakat.tbmieux.data.db.GtfsLineShapeEntity
import dev.karmakat.tbmieux.data.db.GtfsRouteEntity
import dev.karmakat.tbmieux.data.db.GtfsStopEntity
import dev.karmakat.tbmieux.data.gtfs.GtfsFiles
import dev.karmakat.tbmieux.data.gtfs.GtfsFormatException
import dev.karmakat.tbmieux.data.gtfs.GtfsParser
import dev.karmakat.tbmieux.data.gtfs.PolylineCodec
import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.GtfsData
import dev.karmakat.tbmieux.domain.GtfsLookup
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.Wheelchair
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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
    /** Moins d'un jour depuis la dernière vérification : aucune requête. */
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

    /** Origine des données stockées : « network », « embedded » ou `null` si rien. */
    suspend fun source(): String? = dataStore.data.first()[SOURCE_KEY]

    /** Vrai si une vérification est due (rien en base, extrait embarqué seul, ou dernière vérification de plus d'un jour). */
    suspend fun needsRefresh(): Boolean {
        if (isEmpty()) return true
        val prefs = dataStore.data.first()
        if (prefs[SOURCE_KEY] != SOURCE_NETWORK) return true
        val last = prefs[LAST_CHECK_KEY]?.let(Instant::ofEpochMilli) ?: return true
        return Duration.between(last, clock.instant()) >= CHECK_INTERVAL
    }

    /**
     * Vérifie puis, si besoin, télécharge et remplace le GTFS.
     * @param force ignore le plafond d'une vérification par jour (action explicite).
     * @throws GtfsFormatException réponse invalide : rien n'a été écrit.
     * @throws IOException erreur réseau ou HTTP : rien n'a été écrit.
     */
    suspend fun refresh(force: Boolean = false): GtfsRefreshOutcome = withContext(ioDispatcher) {
        val prefs = dataStore.data.first()
        val empty = dao.countRoutes() == 0 || dao.countQuays() == 0
        val now = clock.instant()
        val lastCheck = prefs[LAST_CHECK_KEY]?.let(Instant::ofEpochMilli)
        if (!force && !empty && prefs[SOURCE_KEY] == SOURCE_NETWORK && lastCheck != null &&
            Duration.between(lastCheck, now) < CHECK_INTERVAL
        ) {
            return@withContext GtfsRefreshOutcome.Skipped
        }
        val request = Request.Builder().url(url).header("Accept", "application/zip, */*").apply {
            // Requête conditionnelle seulement si on a déjà des données issues du réseau (sinon un 304 laisserait la base vide).
            if (!empty && prefs[SOURCE_KEY] == SOURCE_NETWORK) {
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
                dataStore.edit { it[LAST_CHECK_KEY] = clock.millis() }
                return@withContext GtfsRefreshOutcome.NotModified
            }
            val (etag, lastModified) = download
            currentCoroutineContext().ensureActive()
            val data = temp.inputStream().use { parser.parseZip(it) }
            GtfsParser.validate(data)
            // Seuil de plausibilité : une archive tronquée mais non vide ne doit pas écraser un cache sain issu du réseau.
            if (!empty && prefs[SOURCE_KEY] == SOURCE_NETWORK) checkPlausible(data)
            currentCoroutineContext().ensureActive()
            store(data)
            dataStore.edit {
                it[SOURCE_KEY] = SOURCE_NETWORK
                it[LAST_CHECK_KEY] = clock.millis()
                it[LAST_SUCCESS_KEY] = clock.millis()
                if (etag != null) it[ETAG_KEY] = etag else it.remove(ETAG_KEY)
                if (lastModified != null) it[LAST_MODIFIED_KEY] = lastModified else it.remove(LAST_MODIFIED_KEY)
            }
            GtfsRefreshOutcome.Updated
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
        store(data)
        // La date de vérification n'est PAS posée : un vrai téléchargement reste dû.
        dataStore.edit { it[SOURCE_KEY] = SOURCE_EMBEDDED }
        true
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

    private suspend fun checkPlausible(data: GtfsData) {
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
        )
    }

    // --- Lecture ------------------------------------------------------------------------------------------------

    override suspend fun routeColors(): Map<String, RouteColors> = withContext(ioDispatcher) {
        dao.allRoutes().associate { it.lineRef to RouteColors(it.color, it.textColor) }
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
        /** Une vérification au plus par jour (specs/09 §5). */
        val CHECK_INTERVAL: Duration = Duration.ofDays(1)

        /** Garde-fou : le GTFS TBM pèse ~23 Mo ; au-delà de 150 Mo on abandonne. */
        const val MAX_DOWNLOAD_BYTES = 150L * 1024 * 1024

        const val SOURCE_NETWORK = "network"
        const val SOURCE_EMBEDDED = "embedded"

        private val ETAG_KEY = stringPreferencesKey("gtfs_etag")
        private val LAST_MODIFIED_KEY = stringPreferencesKey("gtfs_last_modified")
        private val LAST_CHECK_KEY = longPreferencesKey("gtfs_last_check_epoch_ms")
        private val LAST_SUCCESS_KEY = longPreferencesKey("gtfs_last_success_epoch_ms")
        private val SOURCE_KEY = stringPreferencesKey("gtfs_source")
    }
}
