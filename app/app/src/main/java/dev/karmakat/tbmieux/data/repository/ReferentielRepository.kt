package dev.karmakat.tbmieux.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.api.decodeStopPointsDiscovery
import dev.karmakat.tbmieux.data.db.ReferentielDao
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.data.mapper.toEntities
import dev.karmakat.tbmieux.domain.ReferentielInfoSource
import dev.karmakat.tbmieux.domain.SEARCH_NORMALIZATION_VERSION
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Référentiels lignes/arrêts : téléchargement, conversion, remplacement atomique en base. */
class ReferentielRepository(
    private val api: TbmApi,
    private val dao: ReferentielDao,
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock = Clock.systemUTC(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReferentielInfoSource {
    /** Date de la dernière mise à jour réussie ; `null` si jamais effectuée. */
    override val lastUpdated: Flow<Instant?> = dataStore.data.map { prefs ->
        prefs[LAST_UPDATED_KEY]?.let(Instant::ofEpochMilli)
    }

    override val lineCount: Flow<Int> get() = dao.observeLineCount()

    override val stopPointCount: Flow<Int> get() = dao.observeStopPointCount()

    /** Vrai tant qu'aucune ligne ou aucun arrêt n'est en cache. */
    suspend fun isEmpty(): Boolean = withContext(ioDispatcher) {
        dao.countLines() == 0 || dao.countStopPoints() == 0
    }

    /**
     * Vrai si les référentiels doivent être (re)téléchargés sans attendre la tâche périodique : base vide,
     * aucune mise à jour enregistrée, mise à jour de plus de [MAX_AGE], ou normalisation de recherche
     * différente de celle utilisée lors du dernier téléchargement.
     */
    suspend fun needsRefresh(): Boolean {
        if (isEmpty()) return true
        val prefs = dataStore.data.first()
        val last = prefs[LAST_UPDATED_KEY]?.let(Instant::ofEpochMilli) ?: return true
        if (prefs[NORMALIZATION_VERSION_KEY] != SEARCH_NORMALIZATION_VERSION) return true
        return Duration.between(last, clock.instant()) > MAX_AGE
    }

    /**
     * Recoupe les favoris avec le référentiel en place (après une mise à jour de l'application, par exemple) ; sans effet
     * si le référentiel est vide. Les favoris ne sont jamais supprimés.
     */
    suspend fun reconcileFavorites() = withContext(ioDispatcher) { dao.reconcileFavoriteObsolescence() }

    /**
     * Télécharge lignes et arrêts, puis remplace la base en une transaction.
     * @throws TbmApiException en cas d'erreur réseau/HTTP/réponse illisible ou vide ; la base reste alors inchangée.
     */
    suspend fun refresh() = withContext(ioDispatcher) {
        val lines = apiCall { api.linesDiscovery() }.toDomain()
        val stops = apiCall { decodeStopPointsDiscovery(api.stopPointsDiscovery()) }.toDomain()
        // Garde-fou : ne jamais vider le cache à cause d'une réponse vide ou tronquée.
        if (lines.isEmpty() || stops.stopPoints.isEmpty()) {
            throw TbmApiException("Référentiels vides reçus de l'API (lignes=${lines.size}, arrêts=${stops.stopPoints.size})")
        }
        val entities = toEntities(lines, stops)
        // Seuil de plausibilité : une réponse non vide mais tronquée ne doit pas écraser un cache sain (le cache n'est pas vidé).
        val existingLines = dao.countLines()
        val existingStops = dao.countStopPoints()
        if (!isPlausibleUpdate(existingLines, entities.lines.size) || !isPlausibleUpdate(existingStops, entities.stopPoints.size)) {
            throw TbmApiException(
                "Référentiels tronqués reçus de l'API (lignes ${entities.lines.size}/$existingLines, arrêts ${entities.stopPoints.size}/$existingStops)",
            )
        }
        dao.replaceAll(
            lines = entities.lines,
            directions = entities.directions,
            areas = entities.areas,
            stopPoints = entities.stopPoints,
            stopPointLines = entities.stopPointLines,
        )
        dataStore.edit {
            it[LAST_UPDATED_KEY] = clock.millis()
            it[NORMALIZATION_VERSION_KEY] = SEARCH_NORMALIZATION_VERSION
        }
    }

    companion object {
        /** Une mise à jour dont le nombre d'éléments tombe sous cette part de l'existant non vide est refusée. */
        const val MIN_PLAUSIBLE_RATIO = 0.5

        /**
         * Vrai si [incoming] éléments sont plausibles face à [existing] déjà en cache : toujours vrai quand le cache est vide ;
         * sinon [incoming] doit atteindre au moins 50 % de [existing].
         */
        fun isPlausibleUpdate(existing: Int, incoming: Int): Boolean =
            existing <= 0 || incoming >= existing * MIN_PLAUSIBLE_RATIO

        /** Au-delà, on force un téléchargement (repli si la tâche périodique ne s'exécute jamais). */
        val MAX_AGE: Duration = Duration.ofDays(7)

        private val LAST_UPDATED_KEY = longPreferencesKey("referentiel_last_updated_epoch_ms")
        private val NORMALIZATION_VERSION_KEY = intPreferencesKey("referentiel_normalization_version")
    }
}
