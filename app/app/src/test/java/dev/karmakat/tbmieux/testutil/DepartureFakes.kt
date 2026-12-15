package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.domain.Departure
import dev.karmakat.tbmieux.domain.DepartureBatch
import dev.karmakat.tbmieux.domain.DepartureCache
import dev.karmakat.tbmieux.domain.DepartureSource
import dev.karmakat.tbmieux.domain.StopDepartures
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Horloge de test modifiable (à avancer en même temps que le temps virtuel des coroutines). */
class TestClock(start: Instant = Instant.parse("2026-12-15T12:00:00Z")) : Clock() {
    @Volatile
    var now: Instant = start

    fun advance(duration: Duration) {
        now = now.plus(duration)
    }

    override fun getZone(): ZoneId = ZoneId.of("UTC")
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
}

/** Cache en mémoire avec la sémantique du DAO (remplacement par arrêt, purge, conservation). */
class FakeDepartureCache : DepartureCache {
    private val state = MutableStateFlow<Map<String, StopDepartures>>(emptyMap())
    val current: Map<String, StopDepartures> get() = state.value
    var writeError: Exception? = null
    var retainError: Exception? = null
    var purgeError: Exception? = null
    val writes = mutableListOf<String>()
    var purgedBefore: Instant? = null

    /** Nombre d'observations ouvertes (une relance inutile de l'observation Room se voit ici). */
    var observeCount = 0

    override fun observe(stopPointRefs: Collection<String>): Flow<List<StopDepartures>> {
        observeCount++
        return state.map { map -> stopPointRefs.distinct().sorted().mapNotNull { map[it] } }
    }

    override suspend fun replaceStop(stopPointRef: String, responseAt: Instant?, fetchedAt: Instant, departures: List<Departure>) {
        writeError?.let { throw it }
        writes += stopPointRef
        state.value = state.value + (stopPointRef to StopDepartures(stopPointRef, responseAt, fetchedAt, departures))
    }

    override suspend fun purgeExpired(before: Instant) {
        purgeError?.let { throw it }
        purgedBefore = before
        state.value = state.value.mapValues { (_, stop) ->
            stop.copy(departures = stop.departures.filter { (it.expectedAt ?: it.aimedAt)?.let { t -> t >= before } == true })
        }
    }

    override suspend fun retainStops(stopPointRefs: Collection<String>) {
        retainError?.let { throw it }
        state.value = state.value.filterKeys { it in stopPointRefs }
    }

    fun put(stop: StopDepartures) {
        state.value = state.value + (stop.stopPointRef to stop)
    }
}

/** Source de passages scriptée : réponses ou erreurs par arrêt, journal des appels, comportement personnalisable. */
class FakeDepartureSource : DepartureSource {
    data class Call(val stopPointRef: String, val lineRef: String?)

    val calls = mutableListOf<Call>()
    val batches = mutableMapOf<String, DepartureBatch>()
    val errors = mutableMapOf<String, Exception>()

    /** Appelé avant la réponse (pour simuler une latence ou suspendre). */
    var beforeAnswer: suspend (String) -> Unit = {}

    override suspend fun fetch(stopPointRef: String, lineRef: String?): DepartureBatch {
        calls += Call(stopPointRef, lineRef)
        beforeAnswer(stopPointRef)
        errors[stopPointRef]?.let { throw it }
        return batches[stopPointRef] ?: DepartureBatch(stopPointRef, responseAt = null, departures = emptyList())
    }
}
