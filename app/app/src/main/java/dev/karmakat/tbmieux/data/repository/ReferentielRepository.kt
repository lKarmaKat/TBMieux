package dev.karmakat.tbmieux.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.api.decodeStopPointsDiscovery
import dev.karmakat.tbmieux.data.db.ReferentielDao
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.data.mapper.toEntities
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Référentiels lignes/arrêts : téléchargement, conversion, remplacement atomique en base. */
class ReferentielRepository(
    private val api: TbmApi,
    private val dao: ReferentielDao,
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock = Clock.systemUTC(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Date de la dernière mise à jour réussie ; `null` si jamais effectuée. */
    val lastUpdated: Flow<Instant?> = dataStore.data.map { prefs ->
        prefs[LAST_UPDATED_KEY]?.let(Instant::ofEpochMilli)
    }

    val lineCount: Flow<Int> get() = dao.observeLineCount()

    val stopPointCount: Flow<Int> get() = dao.observeStopPointCount()

    /** Vrai tant qu'aucune ligne ou aucun arrêt n'est en cache. */
    suspend fun isEmpty(): Boolean = withContext(ioDispatcher) {
        dao.countLines() == 0 || dao.countStopPoints() == 0
    }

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
        dao.replaceAll(
            lines = entities.lines,
            directions = entities.directions,
            areas = entities.areas,
            stopPoints = entities.stopPoints,
            stopPointLines = entities.stopPointLines,
        )
        dataStore.edit { it[LAST_UPDATED_KEY] = clock.millis() }
    }

    private companion object {
        val LAST_UPDATED_KEY = longPreferencesKey("referentiel_last_updated_epoch_ms")
    }
}
