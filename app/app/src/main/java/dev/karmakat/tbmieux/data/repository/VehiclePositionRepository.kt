package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.api.VehiclePositionsApi
import dev.karmakat.tbmieux.data.api.apiCall
import dev.karmakat.tbmieux.data.gtfsrt.VehiclePositionsDecoder
import dev.karmakat.tbmieux.domain.VehicleFeed
import dev.karmakat.tbmieux.domain.VehiclePositionSource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Positions des bus, **en mémoire seulement**. Un seul téléchargement à la fois pour tous les écrans, et pas plus d'une
 * tentative (réussie ou non) par [ttl]. Un échec conserve les positions précédentes ; une tentative annulée ne compte pas.
 */
class VehiclePositionRepository(
    private val api: VehiclePositionsApi,
    private val clock: Clock,
    private val ttl: Duration = DEFAULT_TTL,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : VehiclePositionSource {

    private val mutex = Mutex()
    private var feed = VehicleFeed()
    private var attemptedAt: Instant? = null

    override suspend fun current(): VehicleFeed = mutex.withLock {
        if (isFresh()) return@withLock feed
        feed = try {
            val positions = withContext(dispatcher) {
                VehiclePositionsDecoder.decode(apiCall { api.vehiclePositions().use { it.bytes() } })
            }
            VehicleFeed(positions = positions, fetchedAt = clock.instant())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            feed.copy(lastFailed = true)
        }
        attemptedAt = clock.instant()
        feed
    }

    /** Une horloge qui recule rend le cache périmé plutôt qu'éternel. */
    private fun isFresh(): Boolean {
        val at = attemptedAt ?: return false
        val now = clock.instant()
        return !at.isAfter(now) && at.plus(ttl).isAfter(now)
    }

    companion object {
        val DEFAULT_TTL: Duration = Duration.ofSeconds(15)
    }
}
