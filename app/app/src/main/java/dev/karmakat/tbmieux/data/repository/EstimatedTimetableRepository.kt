package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiException
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.mapper.toDomain
import dev.karmakat.tbmieux.domain.EstimatedTimetable
import dev.karmakat.tbmieux.domain.RefreshFailure
import dev.karmakat.tbmieux.domain.TimetableFetchException
import dev.karmakat.tbmieux.domain.TimetableSource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * Horaires de course (estimated-timetable, ~120 Ko) par couple ligne + sens, **en mémoire seulement** (pas de Room).
 *
 * - Cache de [ttl] (60 s par défaut), mesuré avec l'horloge injectée ; jamais de requête tant qu'il est frais.
 * - Single-flight : des appelants simultanés pour la même clé partagent UNE requête ; si tous annulent, elle est annulée.
 * - Une réponse invalide ou un échec ne touchent jamais le cache ; après un échec, aucune nouvelle requête pour cette clé
 *   avant [failureCooldown] (l'échec est rejoué tel quel) : pas de boucle sur le serveur.
 * - Chargé à la demande uniquement : rien n'est lancé à la construction.
 * - La requête, le décodage et le mapping s'exécutent sur [dispatcher] (jamais sur le thread principal).
 */
class EstimatedTimetableRepository(
    private val api: TbmApi,
    private val clock: Clock,
    private val ttl: Duration = DEFAULT_TTL,
    private val failureCooldown: Duration = DEFAULT_FAILURE_COOLDOWN,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : TimetableSource {

    private data class Key(val lineRef: String, val directionRef: String)
    private class Cached(val fetchedAt: Instant, val timetable: EstimatedTimetable)
    private class Failure(val at: Instant, val error: Exception)
    private class Flight(val deferred: Deferred<EstimatedTimetable>) {
        var waiters = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()
    private val cache = HashMap<Key, Cached>()
    private val failures = HashMap<Key, Failure>()
    private val flights = HashMap<Key, Flight>()

    /** Nombre de requêtes réseau réellement lancées (tests et diagnostic). */
    val requestCount: Int get() = requests.get()
    private val requests = AtomicInteger()

    /**
     * @throws TbmApiException en cas d'erreur réseau, HTTP ou de réponse invalide (cache conservé).
     */
    suspend fun fetch(lineRef: String, directionRef: String): EstimatedTimetable {
        val key = Key(lineRef, directionRef)
        val flight: Flight
        synchronized(lock) {
            val now = clock.instant()
            cache[key]?.takeIf { !it.fetchedAt.plus(ttl).isBefore(now) && !it.fetchedAt.isAfter(now) }?.let { return it.timetable }
            failures[key]?.takeIf { it.at.plus(failureCooldown).isAfter(now) && !it.at.isAfter(now) }?.let { throw it.error }
            flight = flights.getOrPut(key) { Flight(startFlight(key)) }
            flight.waiters++
        }
        try {
            return flight.deferred.await()
        } finally {
            synchronized(lock) {
                flight.waiters--
                if (flight.waiters == 0 && flight.deferred.isActive) {
                    // Plus personne n'attend : on n'achève pas une requête de 120 Ko pour rien.
                    if (flights[key] === flight) flights.remove(key)
                    flight.deferred.cancel()
                }
            }
        }
    }

    private fun startFlight(key: Key): Deferred<EstimatedTimetable> = scope.async {
        try {
            requests.incrementAndGet()
            val timetable = apiCall { api.estimatedTimetable(key.lineRef, key.directionRef) }.toDomain(key.lineRef, key.directionRef)
            synchronized(lock) {
                cache[key] = Cached(clock.instant(), timetable)
                failures.remove(key)
            }
            timetable
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            synchronized(lock) { failures[key] = Failure(clock.instant(), e) }
            throw e
        } finally {
            synchronized(lock) {
                // Seulement notre propre vol : un vol annulé puis remplacé ne doit pas retirer son remplaçant.
                if (flights[key]?.deferred === coroutineContext[Job]) flights.remove(key)
            }
        }
    }

    /** Source pour `ComputeTripResults` : les erreurs d'API sont classées en réseau / serveur. */
    override suspend fun timetable(lineRef: String, directionRef: String): EstimatedTimetable = try {
        fetch(lineRef, directionRef)
    } catch (e: TbmApiException) {
        throw TimetableFetchException(
            failure = if (e.isNetworkError) RefreshFailure.Network else RefreshFailure.Server,
            message = e.message ?: "Erreur de l'API TBM",
            cause = e,
        )
    }

    companion object {
        val DEFAULT_TTL: Duration = Duration.ofSeconds(60)
        val DEFAULT_FAILURE_COOLDOWN: Duration = Duration.ofSeconds(15)
    }
}
